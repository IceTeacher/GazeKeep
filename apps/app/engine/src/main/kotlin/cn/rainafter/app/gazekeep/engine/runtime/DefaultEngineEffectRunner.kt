package cn.rainafter.app.gazekeep.engine.runtime

import android.util.Log
import cn.rainafter.app.gazekeep.core.backend.ExtendResult
import cn.rainafter.app.gazekeep.core.backend.KeepAwakeBackend
import cn.rainafter.app.gazekeep.core.engine.AbortReason
import cn.rainafter.app.gazekeep.core.engine.Alert
import cn.rainafter.app.gazekeep.core.engine.CapturePlan
import cn.rainafter.app.gazekeep.core.engine.DecisionRecord
import cn.rainafter.app.gazekeep.core.engine.EngineEffect
import cn.rainafter.app.gazekeep.core.engine.EngineEvent
import cn.rainafter.app.gazekeep.core.engine.EngineSnapshot
import cn.rainafter.app.gazekeep.core.engine.EngineState
import cn.rainafter.app.gazekeep.core.model.GazeConfig
import cn.rainafter.app.gazekeep.core.policy.GateContext
import cn.rainafter.app.gazekeep.core.policy.GateDecision
import cn.rainafter.app.gazekeep.core.policy.GatePolicy
import cn.rainafter.app.gazekeep.engine.camera.CaptureOutcome
import cn.rainafter.app.gazekeep.engine.capture.AttentionCaptureResult
import cn.rainafter.app.gazekeep.engine.gate.GateProbe
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.withLock

/** 所有异步副作用属于运行会话，关闭时先取消任务，再由会话释放硬件。 */
class DefaultEngineEffectRunner(
  parentScope: CoroutineScope,
  private val config: GazeConfig,
  private val gateProbe: GateProbe,
  private val scheduler: WakeScheduler,
  private val snapshot: () -> EngineSnapshot?,
  private val backend: () -> KeepAwakeBackend?,
  private val capture: suspend (CapturePlan) -> AttentionCaptureResult,
  private val onExtended: () -> Unit,
  private val onRecord: (DecisionRecord) -> Unit,
  private val onNotify: (Alert) -> Unit,
  private val onClearAlert: (Alert) -> Unit = {},
  // 释放可能写回临时超时（Shizuku 退路），由会话重新读取 deadline。
  private val onReleased: () -> Unit = {},
  private val powerEpochProvider: () -> Long = { snapshot()?.context?.powerEpoch ?: 0L },
) : EngineEffectRunner,
  AutoCloseable {
  private val jobs = kotlinx.coroutines.SupervisorJob(parentScope.coroutineContext[Job])
  private val scope = CoroutineScope(parentScope.coroutineContext + jobs)
  private var captureJob: Job? = null
  private var gateJob: Job? = null
  private var extendJob: Job? = null
  private var holdJob: Job? = null
  private val backendLock = kotlinx.coroutines.sync.Mutex()
  override suspend fun run(effect: EngineEffect, emit: (EngineEvent) -> Unit) {
    if (config.debugLogEnabled) Log.d(TAG, "effect=${logName(effect)}")
    when (effect) {
      is EngineEffect.ScheduleWake -> {
        scheduler.cancel()
        scheduler.schedule(effect.atUptime) { emit(EngineEvent.ScheduledWakeFired(effect.atUptime)) }
      }

      EngineEffect.CancelWake -> scheduler.cancel()

      is EngineEffect.ScheduleHoldLimit -> {
        holdJob?.cancel()
        holdJob = scope.launch {
          kotlinx.coroutines.delay((effect.atUptime - android.os.SystemClock.uptimeMillis()).coerceAtLeast(0L))
          emit(EngineEvent.HoldLimitReached(effect.startUptime))
        }
      }

      EngineEffect.CancelHoldLimit -> holdJob?.cancel()

      is EngineEffect.RunGates -> {
        gateJob?.cancel()
        gateJob = scope.launch {
          val snapshot = snapshot()
          val context = GateContext(snapshot?.context?.darkUnknownStreak ?: 0)
          // 在采集电源与传感器前快照单调代次，防止挂起期间的拔电事件被旧 GateResult 覆盖。
          val sampledPowerEpoch = powerEpochProvider()
          val base = gateProbe.collect()
          currentCoroutineContext().ensureActive()
          // 传感器值为 null 时 GatePolicy 不会因它们跳过；先判其余门控，放行后才打开传感器窗口。
          var input = base
          var decision = GatePolicy.decide(base, context, config)
          var sensorMs: Long? = null
          if (decision == GateDecision.Proceed) {
            val opened = System.nanoTime()
            input = gateProbe.withEnvironment(base, includeFaceDown = config.faceDownGateEnabled)
            sensorMs = (System.nanoTime() - opened) / 1_000_000
            currentCoroutineContext().ensureActive()
            decision = GatePolicy.decide(input, context, config)
          }
          if (config.debugLogEnabled) {
            // 传感器窗口只记耗时与是否取到读数，不记具体数值。
            Log.d(
              TAG,
              "gates interactive=${input.interactive} locked=${input.keyguardLocked} " +
                "foreground=${input.foregroundPackage != null} decision=${logName(decision)} " +
                "sensorMs=$sensorMs proximity=${input.proximityNear != null} lux=${input.lux != null} " +
                "faceDown=${input.faceDown != null}",
            )
          }
          emit(
            EngineEvent.GateResult(
              result = decision,
              foregroundPackage = input.foregroundPackage,
              deadline = effect.deadline,
              powerConnection = input.powerConnection,
              powerEpoch = sampledPowerEpoch,
              batteryPercent = input.batteryPercent,
              powerSaveMode = input.powerSaveMode,
            ),
          )
        }
      }

      is EngineEffect.StartCapture -> {
        captureJob?.cancel()
        val token = (snapshot()?.state as? EngineState.Capturing)?.deadline?.token
        captureJob = scope.launch {
          val result = try {
            capture(effect.plan)
          } catch (error: CancellationException) {
            // 已取消的旧采集不能向下一轮回灌错误事件。
            throw error
          } catch (_: Exception) {
            null
          }
          currentCoroutineContext().ensureActive()
          if (result == null) {
            emit(EngineEvent.CaptureAborted(AbortReason.Error, token))
          } else {
            val outcome = result.outcome
            if (config.debugLogEnabled) {
              // 分段耗时用于真机功耗基线；只含枚举与毫秒数。
              val timings = result.timings
              Log.d(
                TAG,
                "capture outcome=$outcome attention=${result.attention} frames=${result.frames} " +
                  "elapsed=${result.elapsedMs} firstFrame=${timings.firstFrameMs} " +
                  "classify=${timings.classifyMs} tail=${timings.tailMs}",
              )
            }
            val cameraOpenMs = result.timings.firstFrameMs
            val inferenceMs = result.timings.classifyMs.takeIf { it.isNotEmpty() }?.sum()
            when (outcome) {
              is CaptureOutcome.Completed -> {
                emit(
                  EngineEvent.CaptureFinished(
                    attention = result.attention,
                    frames = result.frames,
                    latencyMs = result.elapsedMs,
                    token = token,
                    cameraOpenMs = cameraOpenMs,
                    inferenceMs = inferenceMs,
                    fastFallback = result.retriedFastFallback,
                  ),
                )
              }

              is CaptureOutcome.Aborted -> emit(
                EngineEvent.CaptureAborted(
                  reason = outcome.reason,
                  token = token,
                  latencyMs = result.elapsedMs,
                  cameraOpenMs = cameraOpenMs,
                  inferenceMs = inferenceMs,
                  fastFallback = result.retriedFastFallback,
                ),
              )
            }
          }
        }
      }

      EngineEffect.CancelCapture -> {
        captureJob?.cancel()
        gateJob?.cancel()
        extendJob?.cancel()
      }

      is EngineEffect.Extend -> {
        val selected = backend()
        extendJob = scope.launch {
          val result =
            try {
              backendLock.withLock { selected?.extend(effect.token) }
            } catch (
              error: CancellationException,
            ) {
              throw error
            } catch (error: Exception) {
              ExtendResult.Failed(error)
            }
              ?: ExtendResult.Failed(IllegalStateException("backend unavailable"))
          if (config.debugLogEnabled) Log.d(TAG, "extend result=${logName(result)}")
          currentCoroutineContext().ensureActive()
          emit(EngineEvent.ExtendFinished(result, effect.token))
          if (result === ExtendResult.Done) {
            onExtended()
          }
        }
      }

      EngineEffect.Release -> {
        val selected = backend()
        backendLock.withLock { selected?.release() }
        onReleased()
      }

      EngineEffect.ForceRelease -> {
        val selected = backend()
        backendLock.withLock { selected?.forceRelease() }
        onReleased()
      }

      is EngineEffect.Record -> onRecord(effect.record)

      is EngineEffect.Notify -> onNotify(effect.alert)

      is EngineEffect.ClearAlert -> onClearAlert(effect.alert)
    }
  }

  /** 切换后端前取消并等待当前检测与延长任务完全退出，避免旧轮次误用新后端或抵消强制释放。 */
  suspend fun quiesce() {
    scheduler.cancel()
    gateJob?.cancelAndJoin()
    captureJob?.cancelAndJoin()
    extendJob?.cancelAndJoin()
    holdJob?.cancelAndJoin()
    backendLock.withLock {}
  }

  override fun close() {
    scheduler.cancel()
    jobs.cancel()
  }
  private companion object {
    const val TAG = "GazeKeepEngine"
  }
}
