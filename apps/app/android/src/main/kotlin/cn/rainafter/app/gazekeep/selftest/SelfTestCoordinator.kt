package cn.rainafter.app.gazekeep.selftest

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.SystemClock
import androidx.camera.core.Preview
import androidx.core.content.ContextCompat
import cn.rainafter.app.gazekeep.core.diagnostic.CameraAvailabilityStatus
import cn.rainafter.app.gazekeep.core.engine.AbortReason
import cn.rainafter.app.gazekeep.core.engine.CapturePlan
import cn.rainafter.app.gazekeep.core.model.Attention
import cn.rainafter.app.gazekeep.core.model.Sensitivity
import cn.rainafter.app.gazekeep.core.policy.AttentionVoter
import cn.rainafter.app.gazekeep.core.policy.AutoCameraPhase
import cn.rainafter.app.gazekeep.core.policy.AutoSelfTestMachine
import cn.rainafter.app.gazekeep.core.policy.AutoSelfTestSnapshot
import cn.rainafter.app.gazekeep.core.policy.CameraBlockReason
import cn.rainafter.app.gazekeep.core.policy.CameraWindowSample
import cn.rainafter.app.gazekeep.core.policy.VoteState
import cn.rainafter.app.gazekeep.engine.camera.CameraXFrameSource
import cn.rainafter.app.gazekeep.engine.camera.CaptureOutcome
import cn.rainafter.app.gazekeep.engine.camera.CaptureOwnershipCoordinator
import cn.rainafter.app.gazekeep.engine.camera.FrameSource
import cn.rainafter.app.gazekeep.engine.capture.AttentionCaptureSession
import cn.rainafter.app.gazekeep.engine.classify.FrameClassifier
import cn.rainafter.app.gazekeep.engine.classify.MlKitFrameClassifier
import cn.rainafter.app.gazekeep.engine.config.ConfigStore
import cn.rainafter.app.gazekeep.engine.gate.CameraAvailabilityProbe
import cn.rainafter.app.gazekeep.ui.contract.SelfTestState
import cn.rainafter.app.gazekeep.ui.contract.SelfTestStep
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull

/**
 * 统一向导自动双段相机检测协调器（有界圆形实时预览）：
 * - 授权或入页绝不自动开摄，仅响应用户主动点击 [capture]；
 * - 单次点击在有界前摄会话内自动串联「正视 → 1s 转头缓冲 → 移开视线」，避免窗口切换黑屏闪烁；
 * - 帧仍绝不出 ImageAnalysis.Analyzer 回调，不保存、不上传；
 * - 检测通过、离页、锁屏、退出或取消立即解绑相机、释放租约并丢弃迟到结果。
 */
class SelfTestCoordinator internal constructor(
  private val scope: CoroutineScope,
  private val frameSource: FrameSource,
  private val classifier: FrameClassifier,
  private val savePassed: suspend () -> Unit,
  private val clock: () -> Long = { SystemClock.uptimeMillis() },
  private val ownership: CaptureOwnershipCoordinator = CaptureOwnershipCoordinator(),
  private val cameraPermissionChecker: () -> Boolean = { true },
  private val cameraAvailabilityProbe: suspend () -> CameraAvailabilityStatus = { CameraAvailabilityStatus.Available },
  private val delayFn: suspend (Long) -> Unit = { delay(it) },
  private val transitionBufferMs: Long = AutoSelfTestMachine.TRANSITION_BUFFER_MS,
  private val windowRetryGapMs: Long = AutoSelfTestMachine.WINDOW_RETRY_GAP_MS,
  private val continuousGuidedSession: Boolean = false,
  private val awaitPreviewSurfaceTimeoutMs: Long = 0L,
) : AutoCloseable {
  constructor(
    context: Context,
    scope: CoroutineScope,
    store: ConfigStore,
    ownership: CaptureOwnershipCoordinator,
  ) : this(
    scope = scope,
    frameSource = CameraXFrameSource(context),
    classifier = MlKitFrameClassifier(),
    savePassed = store::completeSelfTest,
    ownership = ownership,
    cameraPermissionChecker = {
      runCatching {
        ContextCompat.checkSelfPermission(context.applicationContext, Manifest.permission.CAMERA) ==
          PackageManager.PERMISSION_GRANTED
      }.getOrDefault(false)
    },
    cameraAvailabilityProbe = { CameraAvailabilityProbe(context.applicationContext).probe() },
    continuousGuidedSession = true,
    awaitPreviewSurfaceTimeoutMs = PREVIEW_SURFACE_WAIT_MS,
  )

  private val stateLock = Any()
  private val mutableSelfTest = MutableStateFlow(SelfTestState())
  val state = mutableSelfTest.asStateFlow()
  private val previewSurfaceFlow = MutableStateFlow<Preview.SurfaceProvider?>(null)
  private var snapshot = AutoSelfTestSnapshot()
  private var testJob: Job? = null
  private var testActive = false
  private var lease: CaptureOwnershipCoordinator.Lease? = null
  private val generation = java.util.concurrent.atomic.AtomicLong(0L)

  @Volatile private var closed = false

  @Volatile private var foreground = true

  fun begin(alreadyPassed: Boolean = false) {
    synchronized(stateLock) {
      if (closed) return
      stopCaptureLocked(resetUnfinished = true)
      testActive = true
      snapshot = if (alreadyPassed) AutoSelfTestMachine.markAlreadyPassed() else AutoSelfTestSnapshot()
      publishLocked()
    }
  }

  /** 仅在用户主动点击「开始检测」挂载圆形预览视图时注入 SurfaceProvider，离页/结束立即置空。 */
  fun setPreviewSurface(provider: Preview.SurfaceProvider?) {
    synchronized(stateLock) {
      previewSurfaceFlow.value = provider
      (frameSource as? CameraXFrameSource)?.previewSurfaceProvider = provider
    }
  }

  /** 仅当当前挂载的仍是同一 PreviewView 的 provider 时置空，避免快速重建时旧视图 onDispose 清空新视图。 */
  fun clearPreviewSurface(expected: Preview.SurfaceProvider?) {
    synchronized(stateLock) {
      if (expected != null && previewSurfaceFlow.value !== expected) return
      previewSurfaceFlow.value = null
      (frameSource as? CameraXFrameSource)?.previewSurfaceProvider = null
    }
  }

  fun capture(sensitivity: Sensitivity) {
    val captureLease: CaptureOwnershipCoordinator.Lease
    val captureGeneration: Long
    synchronized(stateLock) {
      if (closed || !foreground || snapshot.running || snapshot.complete) return
      testActive = true
      captureLease = lease ?: ownership.claimSelfTest().also { lease = it }
      captureGeneration = generation.incrementAndGet()
      snapshot = AutoSelfTestMachine.start(snapshot)
      publishLocked()
    }

    val job = scope.launch {
      try {
        if (awaitPreviewSurfaceTimeoutMs > 0L && previewSurfaceFlow.value == null) {
          withTimeoutOrNull(awaitPreviewSurfaceTimeoutMs) {
            previewSurfaceFlow.first { it != null }
          }
          currentCoroutineContext().ensureActive()
          if (captureGeneration != generation.get() || closed || !foreground) return@launch
        }

        if (continuousGuidedSession) {
          runContinuousGuidedSession(captureLease, captureGeneration, sensitivity)
          return@launch
        }

        var stageStartedAt = clock()
        var probedAvailabilityThisRun = false
        while (synchronized(stateLock) { snapshot.running && captureGeneration == generation.get() }) {
          currentCoroutineContext().ensureActive()
          if (captureGeneration != generation.get() || closed || !foreground) return@launch

          // 缓冲阶段：等待用户自然转头，期间绝不采帧，也不把尚未转头的正视记作失败。
          val currentPhase = synchronized(stateLock) { snapshot.phase }
          if (currentPhase == AutoCameraPhase.TransitionBuffer) {
            delayFn(transitionBufferMs)
            currentCoroutineContext().ensureActive()
            val entered = synchronized(stateLock) {
              if (captureGeneration != generation.get() || closed || !foreground) return@synchronized false
              snapshot = AutoSelfTestMachine.enterAwayAfterBuffer(snapshot)
              stageStartedAt = clock()
              publishLocked()
              true
            }
            if (!entered) return@launch
            continue
          }

          if (!verifyPermissionAndAvailability(captureLease, captureGeneration, probedAvailabilityThisRun)) {
            return@launch
          }
          probedAvailabilityThisRun = true

          val sample = runSingleWindow(captureLease, sensitivity)
          currentCoroutineContext().ensureActive()
          if (captureGeneration != generation.get() || closed || !foreground) return@launch

          val elapsed = (clock() - stageStartedAt).coerceAtLeast(0L)
          val baseSnapshot = synchronized(stateLock) {
            if (captureGeneration != generation.get() || closed || !foreground) return@launch
            snapshot
          }
          val next = AutoSelfTestMachine.onWindowSample(baseSnapshot, sample, stageElapsedMs = elapsed)

          if (handleNextSnapshot(next, captureGeneration)) return@launch

          // 同一阶段下一次重试前留出短暂间隔，窗口之间相机保持完全释放。
          val shouldGap = synchronized(stateLock) {
            captureGeneration == generation.get() && snapshot.phase != AutoCameraPhase.TransitionBuffer
          }
          if (shouldGap && windowRetryGapMs > 0L) {
            delayFn(windowRetryGapMs)
          }
        }
      } catch (error: CancellationException) {
        throw error
      } catch (_: Exception) {
        synchronized(stateLock) {
          if (captureGeneration != generation.get() || closed) return@launch
          snapshot = AutoSelfTestMachine.markBlocked(snapshot, CameraBlockReason.CameraUnavailable)
          releaseLeaseLocked()
          publishLocked()
        }
      } finally {
        synchronized(stateLock) {
          if (captureGeneration == generation.get() && !snapshot.running) {
            releaseLeaseLocked()
          }
        }
      }
    }
    synchronized(stateLock) {
      if (captureGeneration == generation.get() && !closed) {
        testJob = job
      } else {
        job.cancel()
      }
    }
  }

  private suspend fun verifyPermissionAndAvailability(
    captureLease: CaptureOwnershipCoordinator.Lease,
    captureGeneration: Long,
    alreadyProbedThisRun: Boolean,
  ): Boolean {
    if (!cameraPermissionChecker()) {
      synchronized(stateLock) {
        if (captureGeneration != generation.get() || closed) return false
        snapshot = AutoSelfTestMachine.markBlocked(snapshot, CameraBlockReason.PermissionDenied)
        releaseLeaseLocked()
        publishLocked()
      }
      return false
    }
    if (!ownership.awaitHandoff(captureLease)) return false
    currentCoroutineContext().ensureActive()
    if (captureGeneration != generation.get() || closed || !foreground) return false

    val withinOwnReleaseGrace = ownership.wasReleasedWithin(OWN_CAMERA_RELEASE_GRACE_MS)
    if (!alreadyProbedThisRun && !withinOwnReleaseGrace) {
      val availability = try {
        cameraAvailabilityProbe()
      } catch (error: CancellationException) {
        throw error
      } catch (_: Exception) {
        CameraAvailabilityStatus.Unknown
      }
      currentCoroutineContext().ensureActive()
      if (captureGeneration != generation.get() || closed || !foreground) return false
      if (availability == CameraAvailabilityStatus.Busy) {
        synchronized(stateLock) {
          if (captureGeneration != generation.get() || closed) return false
          snapshot = AutoSelfTestMachine.markBlocked(snapshot, CameraBlockReason.CameraInUse)
          releaseLeaseLocked()
          publishLocked()
        }
        return false
      }
    }
    return true
  }

  private suspend fun handleNextSnapshot(next: AutoSelfTestSnapshot, captureGeneration: Long): Boolean {
    if (next.complete) {
      // 先释放租约再落盘，确保通过后立即释放相机；落盘失败时保留可重试态，不伪造通过。
      synchronized(stateLock) {
        if (captureGeneration != generation.get() || closed) return true
        releaseLeaseLocked()
      }
      try {
        savePassed()
      } catch (error: CancellationException) {
        throw error
      } catch (_: Exception) {
        synchronized(stateLock) {
          if (captureGeneration != generation.get() || closed) return true
          snapshot = AutoSelfTestMachine.markSaveFailed(next)
          publishLocked()
        }
        return true
      }
      currentCoroutineContext().ensureActive()
      synchronized(stateLock) {
        if (captureGeneration != generation.get() || closed) return true
        snapshot = next
        publishLocked()
      }
      return true
    }

    return synchronized(stateLock) {
      if (captureGeneration != generation.get() || closed || !foreground) return@synchronized true
      snapshot = next
      publishLocked()
      if (!snapshot.running) {
        releaseLeaseLocked()
        true
      } else {
        false
      }
    }
  }

  /**
   * 单次有界实时引导会话：在单个 CameraX Preview+ImageAnalysis 绑定周期内完成正视 → 转头缓冲 → 移开两段，
   * 避免窗口切换导致画面黑屏闪烁；通过、阻塞、耗尽或取消时回调返回 false 立即解绑相机。
   */
  private suspend fun runContinuousGuidedSession(
    captureLease: CaptureOwnershipCoordinator.Lease,
    captureGeneration: Long,
    sensitivity: Sensitivity,
  ) {
    if (!verifyPermissionAndAvailability(captureLease, captureGeneration, alreadyProbedThisRun = false)) return

    var stageStartedAt = clock()
    var bufferUntil = Long.MIN_VALUE
    var cooldownUntil = Long.MIN_VALUE
    var voter = AttentionVoter(maxFrames = 3, need = 2, fastFirstFrame = false)
    var sessionSnapshot = synchronized(stateLock) {
      if (captureGeneration != generation.get() || closed || !foreground) return
      snapshot
    }
    val sessionAbortAt = clock() + MAX_GUIDED_SESSION_MS

    val outcome = ownership.capture(captureLease) {
      frameSource.capture(
        CapturePlan(
          abortAtUptime = sessionAbortAt,
          sensitivity = sensitivity,
          maxFrames = Int.MAX_VALUE,
          frameIntervalMs = CONTINUOUS_FRAME_INTERVAL_MS,
          fastFirstFrame = false,
        ),
      ) { image ->
        if (captureGeneration != generation.get() || closed || !foreground || !sessionSnapshot.running) {
          return@capture false
        }
        val now = clock()

        // 转头缓冲期：保持圆形预览流畅不黑屏，但暂停判定，不把尚未转头的正视记作失败。
        if (sessionSnapshot.phase == AutoCameraPhase.TransitionBuffer) {
          if (now < bufferUntil) return@capture true
          val enteredAway = AutoSelfTestMachine.enterAwayAfterBuffer(sessionSnapshot)
          val published = synchronized(stateLock) {
            if (captureGeneration != generation.get() || closed || !foreground) return@synchronized false
            sessionSnapshot = enteredAway
            stageStartedAt = now
            voter = AttentionVoter(maxFrames = 3, need = 2, fastFirstFrame = false)
            snapshot = sessionSnapshot
            publishLocked()
            true
          }
          if (!published) return@capture false
        }

        // 未命中后的冷却期：保留实时预览供用户调整姿势，避免 3 窗预算在 1 秒内耗尽。
        if (now < cooldownUntil) return@capture true

        val verdict = runBlocking { classifier.classify(image, sensitivity) }
        // 后台推理返回后必须在临界区内再次校验代次与前台态，防止取消/锁屏后迟到帧把状态回写为 running=true。
        if (captureGeneration != generation.get() || closed || !foreground) return@capture false

        when (val voteState = voter.offer(verdict)) {
          VoteState.Continue -> true

          is VoteState.Decided -> {
            val sample = CameraWindowSample(
              completed = true,
              attention = voteState.attention,
              frames = voter.frames,
            )
            val elapsed = (now - stageStartedAt).coerceAtLeast(0L)
            val next = AutoSelfTestMachine.onWindowSample(
              current = sessionSnapshot,
              sample = sample,
              stageElapsedMs = elapsed,
              maxWindows = Int.MAX_VALUE,
              stageBudgetMs = AutoSelfTestMachine.CONTINUOUS_STAGE_BUDGET_MS,
            )
            voter = AttentionVoter(maxFrames = 3, need = 2, fastFirstFrame = false)

            synchronized(stateLock) {
              if (captureGeneration != generation.get() || closed || !foreground) return@synchronized false
              sessionSnapshot = next
              when {
                next.complete -> {
                  // 立即返回 false 先关闭并解绑相机，外层再执行释放租约与落盘，确保通过瞬间关摄。
                  false
                }

                !next.running -> {
                  snapshot = next
                  publishLocked()
                  false
                }

                next.phase == AutoCameraPhase.TransitionBuffer -> {
                  bufferUntil = now + transitionBufferMs
                  snapshot = next
                  publishLocked()
                  true
                }

                else -> {
                  cooldownUntil = now + CONTINUOUS_MISS_COOLDOWN_MS
                  snapshot = next
                  publishLocked()
                  true
                }
              }
            }
          }
        }
      }
    } ?: CaptureOutcome.Aborted(AbortReason.Cancelled)

    currentCoroutineContext().ensureActive()
    if (captureGeneration != generation.get() || closed || !foreground) return

    if (sessionSnapshot.complete) {
      handleNextSnapshot(sessionSnapshot, captureGeneration)
      return
    }

    if (outcome is CaptureOutcome.Aborted && sessionSnapshot.running) {
      val sample = CameraWindowSample(
        completed = false,
        attention = Attention.Unknown,
        frames = voter.frames,
        abortReason = outcome.reason,
      )
      val elapsed = (clock() - stageStartedAt).coerceAtLeast(0L)
      val next = AutoSelfTestMachine.onWindowSample(sessionSnapshot, sample, stageElapsedMs = elapsed)
      if (next.running) {
        synchronized(stateLock) {
          if (captureGeneration != generation.get() || closed) return
          snapshot = next.copy(phase = AutoCameraPhase.Exhausted, running = false)
          releaseLeaseLocked()
          publishLocked()
        }
      } else {
        handleNextSnapshot(next, captureGeneration)
      }
    } else if (sessionSnapshot.running) {
      synchronized(stateLock) {
        if (captureGeneration != generation.get() || closed) return
        snapshot = sessionSnapshot.copy(phase = AutoCameraPhase.Exhausted, running = false)
        releaseLeaseLocked()
        publishLocked()
      }
    }
  }

  private suspend fun runSingleWindow(
    captureLease: CaptureOwnershipCoordinator.Lease,
    sensitivity: Sensitivity,
  ): CameraWindowSample {
    val result = ownership.capture(captureLease) {
      AttentionCaptureSession(frameSource, classifier, clock).capture(
        CapturePlan(
          abortAtUptime = clock() + AutoSelfTestMachine.WINDOW_TIMEOUT_MS,
          sensitivity = sensitivity,
        ),
      )
    } ?: return CameraWindowSample(
      completed = false,
      attention = Attention.Unknown,
      abortReason = AbortReason.Cancelled,
    )
    return when (val outcome = result.outcome) {
      CaptureOutcome.Completed -> CameraWindowSample(
        completed = true,
        attention = result.attention,
        frames = result.frames,
      )

      is CaptureOutcome.Aborted -> CameraWindowSample(
        completed = false,
        attention = Attention.Unknown,
        frames = result.frames,
        abortReason = outcome.reason,
      )
    }
  }

  /** 返回前台时绝不自动恢复采集，必须由用户再次点击「开始检测」。 */
  fun resume() {
    synchronized(stateLock) {
      foreground = true
    }
  }

  /** 离页或锁屏：立即取消采样、释放租约、丢弃迟到结果；未完整通过者回到初始待开始态。 */
  fun pause() {
    synchronized(stateLock) {
      foreground = false
      stopCaptureLocked(resetUnfinished = !snapshot.complete)
    }
  }

  fun cancel() {
    synchronized(stateLock) {
      stopCaptureLocked(resetUnfinished = !snapshot.complete)
      testActive = false
    }
  }

  private fun stopCaptureLocked(resetUnfinished: Boolean) {
    generation.incrementAndGet()
    testJob?.cancel()
    testJob = null
    releaseLeaseLocked()
    snapshot = AutoSelfTestMachine.cancel(snapshot, resetUnfinished = resetUnfinished)
    publishLocked()
  }

  private fun releaseLeaseLocked() {
    lease?.close()
    lease = null
  }

  private fun publishLocked() {
    val step = when {
      snapshot.complete -> SelfTestStep.Complete
      snapshot.lookingPassed -> SelfTestStep.Away
      else -> SelfTestStep.Looking
    }
    mutableSelfTest.value = SelfTestState(
      step = step,
      phase = snapshot.phase,
      lookingPassed = snapshot.lookingPassed,
      awayPassed = snapshot.awayPassed,
      running = snapshot.running,
      windowAttempt = snapshot.windowAttempt,
      hint = snapshot.hint,
      blockReason = snapshot.blockReason,
      attention = snapshot.lastAttention,
      lastStepFailed = snapshot.phase == AutoCameraPhase.Exhausted || snapshot.phase == AutoCameraPhase.Blocked,
    )
  }

  override fun close() {
    if (closed) return
    closed = true
    cancel()
    frameSource.close()
    classifier.close()
  }

  private companion object {
    /** CameraX camera-pipe 解绑后底层设备延迟关闭约 1000ms，留出余量防自我误判。 */
    const val OWN_CAMERA_RELEASE_GRACE_MS = 1_500L
    const val PREVIEW_SURFACE_WAIT_MS = 350L
    const val MAX_GUIDED_SESSION_MS = 26_000L
    const val CONTINUOUS_FRAME_INTERVAL_MS = 240L
    const val CONTINUOUS_MISS_COOLDOWN_MS = 450L
  }
}
