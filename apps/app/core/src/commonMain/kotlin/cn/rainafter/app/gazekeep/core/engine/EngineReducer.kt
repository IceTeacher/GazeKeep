package cn.rainafter.app.gazekeep.core.engine

import cn.rainafter.app.gazekeep.core.backend.ExtendResult
import cn.rainafter.app.gazekeep.core.backend.MIN_CAPTURE_WINDOW_MS
import cn.rainafter.app.gazekeep.core.backend.TimeoutDeadline
import cn.rainafter.app.gazekeep.core.backend.captureWakeAtUptime
import cn.rainafter.app.gazekeep.core.model.Attention
import cn.rainafter.app.gazekeep.core.model.BackendId
import cn.rainafter.app.gazekeep.core.model.FrameVerdict
import cn.rainafter.app.gazekeep.core.model.GazeConfig
import cn.rainafter.app.gazekeep.core.model.PowerConnectionState
import cn.rainafter.app.gazekeep.core.model.toLegacyBoolean
import cn.rainafter.app.gazekeep.core.policy.GateDecision
import cn.rainafter.app.gazekeep.core.policy.LeadBackoff
import cn.rainafter.app.gazekeep.core.policy.SkipReason

/**
 * 引擎唯一修改状态的入口；Android 侧只负责把副作用结果重新投递成事件。
 */
object EngineReducer {
  // 锁屏等场景下系统只把截止时间推后数毫秒；超过该差值才视为新的截止周期。
  private const val GATE_SKIP_JITTER_MS = 1_000L

  fun reduce(snapshot: EngineSnapshot, event: EngineEvent, now: Long): Transition = when (event) {
    is EngineEvent.ConfigChanged -> configChanged(snapshot, event.config)

    EngineEvent.BackendSwitching -> Transition(
      snapshot.copy(state = EngineState.Disabled),
      listOf(EngineEffect.CancelCapture, EngineEffect.CancelWake, EngineEffect.CancelHoldLimit),
    )

    is EngineEvent.BackendSelected -> backendChanged(snapshot, event.backend)

    EngineEvent.ScreenOff -> screenOff(snapshot)

    EngineEvent.ScreenOn, EngineEvent.KeyguardDismissed -> screenOn(snapshot)

    is EngineEvent.DeadlineUpdated -> deadlineUpdated(snapshot, event.deadline, now)

    is EngineEvent.ScheduledWakeFired -> if ((snapshot.state as? EngineState.Armed)?.wakeAt ==
      event.atUptime
    ) {
      wakeTimer(snapshot)
    } else {
      Transition(snapshot)
    }

    is EngineEvent.HoldLimitReached -> when {
      snapshot.state is EngineState.ScreenOff -> Transition(snapshot)

      snapshot.state is EngineState.Disabled -> if (!isHoldLimitExempt(snapshot.config, snapshot.context) &&
        snapshot.context.holdStartUptime == event.startUptime
      ) {
        Transition(snapshot.copy(context = snapshot.context.copy(forcedYieldPending = true)))
      } else {
        Transition(snapshot)
      }

      !isHoldLimitExempt(snapshot.config, snapshot.context) &&
        snapshot.context.holdStartUptime == event.startUptime -> maxHold(snapshot, now)

      else -> Transition(snapshot)
    }

    is EngineEvent.UserActivity -> userActivity(snapshot, event.uptime)

    is EngineEvent.ChargingChanged -> chargingChanged(snapshot, event.connection, event.powerEpoch)

    is EngineEvent.GateResult -> if (event.deadline != null &&
      (snapshot.state as? EngineState.Gating)?.deadline != event.deadline
    ) {
      Transition(snapshot)
    } else if (snapshot.state !is EngineState.Gating) {
      Transition(snapshot)
    } else {
      val acceptPower = event.powerConnection != null && event.powerEpoch >= snapshot.context.powerEpoch
      val nextPowerConnection = if (acceptPower) event.powerConnection else snapshot.context.powerConnection
      val nextPowerEpoch = if (acceptPower) {
        maxOf(snapshot.context.powerEpoch, event.powerEpoch)
      } else {
        snapshot.context.powerEpoch
      }
      val synced = snapshot.copy(
        context = snapshot.context.copy(
          foregroundPackage = event.foregroundPackage,
          powerConnection = nextPowerConnection,
          powerEpoch = nextPowerEpoch,
          batteryPercent = event.batteryPercent ?: snapshot.context.batteryPercent,
          powerSaveMode = event.powerSaveMode ?: snapshot.context.powerSaveMode,
        ),
      )
      val cleared = clearHoldLimitIfExempt(synced)
      val next = gateResult(cleared.snapshot, event.result, now)
      next.copy(effects = cleared.effects + next.effects)
    }

    is EngineEvent.CaptureFinished -> captureFinished(snapshot, event, now)

    is EngineEvent.CaptureAborted -> if (event.token != null &&
      (snapshot.state as? EngineState.Capturing)?.deadline?.token != event.token
    ) {
      Transition(snapshot)
    } else {
      captureAborted(snapshot, event, now)
    }

    is EngineEvent.ExtendFinished -> if (event.token != null &&
      (snapshot.state as? EngineState.Extending)?.deadline?.token != event.token
    ) {
      Transition(snapshot)
    } else {
      extendFinished(snapshot, event.result, now)
    }

    EngineEvent.CameraPermissionLost -> disabled(snapshot, Alert.CameraPermissionLost)
  }

  private fun clearExemptHoldContext(snapshot: EngineSnapshot): EngineSnapshot =
    if (isHoldLimitExempt(snapshot.config, snapshot.context)) {
      snapshot.copy(context = snapshot.context.copy(holdStartUptime = null, forcedYieldPending = false))
    } else {
      snapshot
    }

  private fun configChanged(snapshot: EngineSnapshot, config: GazeConfig): Transition {
    val updated = snapshot.copy(config = config)
    return if (!config.enabled) {
      disabled(
        clearExemptHoldContext(updated),
        alert = null,
        clearAlerts = listOf(
          Alert.BackendUnavailable,
          Alert.BackendFailed,
          Alert.CameraUnavailable,
          Alert.CameraPermissionLost,
        ),
      )
    } else if (!updated.cameraPermissionGranted || updated.backend == null) {
      disabled(
        clearExemptHoldContext(updated),
        if (updated.backend == null) Alert.BackendUnavailable else Alert.CameraPermissionLost,
      )
    } else {
      clearHoldLimitIfExempt(updated)
    }
  }

  private fun backendChanged(snapshot: EngineSnapshot, backend: BackendId?): Transition {
    val updated = clearExemptHoldContext(snapshot.copy(backend = backend))
    return if (backend == null || !updated.config.enabled || !updated.cameraPermissionGranted) {
      val alert = when {
        !updated.config.enabled -> null
        backend == null -> Alert.BackendUnavailable
        else -> Alert.CameraPermissionLost
      }
      val clearAlerts = buildList {
        if (!updated.config.enabled || backend != null) {
          add(Alert.BackendUnavailable)
          add(Alert.BackendFailed)
        }
        if (updated.cameraPermissionGranted) {
          add(Alert.CameraPermissionLost)
        }
      }
      disabled(updated, alert, clearAlerts)
    } else {
      val effects = listOf(
        EngineEffect.CancelCapture,
        EngineEffect.CancelWake,
        EngineEffect.CancelHoldLimit,
        EngineEffect.Release,
        EngineEffect.ClearAlert(Alert.BackendUnavailable),
        EngineEffect.ClearAlert(Alert.BackendFailed),
        EngineEffect.ClearAlert(Alert.CameraPermissionLost),
      )
      Transition(
        updated.copy(
          state = EngineState.Yielded(YieldReason.WaitingDeadline),
          context = updated.context.copy(holdStartUptime = null, lookingStreak = 0, darkUnknownStreak = 0),
        ),
        effects,
      )
    }
  }

  // 暗光 Unknown 不保亮，下一轮必经息屏或触摸；只有非暗光采集结果才清零暗光累计。
  private fun screenOff(snapshot: EngineSnapshot): Transition = Transition(
    snapshot.copy(
      state = EngineState.ScreenOff,
      context = EngineContext(
        darkUnknownStreak = snapshot.context.darkUnknownStreak,
        powerConnection = snapshot.context.powerConnection,
        powerEpoch = snapshot.context.powerEpoch,
        batteryPercent = snapshot.context.batteryPercent,
        powerSaveMode = snapshot.context.powerSaveMode,
      ),
    ),
    listOf(EngineEffect.CancelCapture, EngineEffect.CancelWake, EngineEffect.CancelHoldLimit, EngineEffect.Release),
  )

  private fun screenOn(snapshot: EngineSnapshot): Transition {
    if (snapshot.state !is EngineState.ScreenOff) return Transition(snapshot)
    if (!snapshot.config.enabled || snapshot.backend == null || !snapshot.cameraPermissionGranted) {
      return Transition(snapshot.copy(state = EngineState.Disabled))
    }
    return Transition(
      snapshot.copy(
        state = EngineState.Yielded(YieldReason.WaitingDeadline),
        context = snapshot.context.copy(holdStartUptime = null),
      ),
    )
  }

  private fun deadlineUpdated(snapshot: EngineSnapshot, deadline: TimeoutDeadline, now: Long): Transition {
    if (snapshot.state is EngineState.Disabled ||
      snapshot.state is EngineState.ScreenOff
    ) {
      return Transition(snapshot)
    }
    val external = deadline.lastExternalActivityUptime
    if (external != null && external > (snapshot.context.lastExternalActivityUptime ?: -1L)) {
      val activity = userActivity(snapshot, external)
      val next = deadlineUpdated(activity.snapshot, deadline, now)
      return next.copy(effects = activity.effects + next.effects)
    }
    val cleared = clearHoldLimitIfExempt(snapshot)
    val base = cleared.snapshot
    if (!isHoldLimitExempt(base.config, base.context) && base.context.forcedYieldPending) {
      return maxHold(base, now).let { it.copy(effects = cleared.effects + it.effects) }
    }
    val skippedAt = base.context.skippedScreenOffAtUptime
    val current = base.state
    if (current is EngineState.Yielded &&
      current.reason is YieldReason.Gate &&
      skippedAt != null &&
      kotlin.math.abs(deadline.screenOffAtUptime - skippedAt) < GATE_SKIP_JITTER_MS
    ) {
      return Transition(
        base.copy(context = base.context.copy(foregroundPackage = deadline.foregroundPackage)),
        cleared.effects,
      )
    }
    val remaining = deadline.screenOffAtUptime - now
    // 保留真实熄屏截止时间，只将检测提前到降亮之前。
    val wakeAt = deadline.captureWakeAtUptime(
      LeadBackoff.settings(
        base.config,
        base.context.lookingStreak,
      ).leadMillis,
    )
    val updated = base.copy(context = base.context.copy(foregroundPackage = deadline.foregroundPackage))
    val next = when {
      wakeAt > now -> {
        Transition(
          updated.copy(state = EngineState.Armed(deadline, wakeAt)),
          listOf(EngineEffect.ScheduleWake(wakeAt)),
        )
      }

      remaining > MIN_CAPTURE_WINDOW_MS -> {
        Transition(updated.copy(state = EngineState.Gating(deadline)), listOf(EngineEffect.RunGates(deadline)))
      }

      else -> Transition(
        updated.copy(state = EngineState.Yielded(YieldReason.TooLate)),
        listOf(
          EngineEffect.CancelCapture,
          EngineEffect.Release,
          EngineEffect.Record(
            updated.record(
              now = now,
              reason = DecisionReason.TooLate,
              attention = null,
              extended = false,
              latencyMs = null,
              deadlineScreenOffAtUptime = deadline.screenOffAtUptime,
            ),
          ),
        ),
      )
    }
    return next.copy(effects = cleared.effects + next.effects)
  }

  private fun wakeTimer(snapshot: EngineSnapshot): Transition = when (val state = snapshot.state) {
    is EngineState.Armed -> Transition(
      snapshot.copy(state = EngineState.Gating(state.deadline)),
      listOf(EngineEffect.RunGates(state.deadline)),
    )

    else -> Transition(snapshot)
  }

  private fun userActivity(snapshot: EngineSnapshot, uptime: Long): Transition {
    if (snapshot.state is EngineState.ScreenOff || snapshot.state is EngineState.Disabled) {
      return Transition(
        snapshot.copy(
          context = snapshot.context.copy(
            lastExternalActivityUptime = uptime,
            holdStartUptime = null,
            skippedScreenOffAtUptime = null,
            lookingStreak = 0,
            forcedYieldPending = false,
          ),
        ),
      )
    }
    val context = snapshot.context.copy(
      lastExternalActivityUptime = uptime,
      holdStartUptime = null,
      skippedScreenOffAtUptime = null,
      lookingStreak = 0,
      forcedYieldPending = false,
      captureLatencyMs = null,
      captureCameraOpenMs = null,
      captureInferenceMs = null,
      captureRetriedFastFallback = false,
    )
    val next = snapshot.copy(state = EngineState.Yielded(YieldReason.WaitingDeadline), context = context)
    val effects = buildList {
      addAll(
        listOf(EngineEffect.CancelCapture, EngineEffect.CancelWake, EngineEffect.CancelHoldLimit, EngineEffect.Release),
      )
      // 采集中被真实触摸作废的一轮同样记录，日志才能解释这次采样的去向。
      val capturing = snapshot.state as? EngineState.Capturing
      if (capturing != null) {
        add(
          EngineEffect.Record(
            next.record(
              now = uptime,
              reason = DecisionReason.Aborted,
              attention = null,
              extended = false,
              latencyMs = null,
              abortReason = AbortReason.Cancelled,
              attemptedCamera = true,
              deadlineScreenOffAtUptime = capturing.deadline.screenOffAtUptime,
            ),
          ),
        )
      }
    }
    return Transition(next, effects)
  }

  private fun gateResult(snapshot: EngineSnapshot, result: GateDecision, now: Long): Transition {
    val state = snapshot.state
    if (state !is EngineState.Gating) return Transition(snapshot)
    if (result is GateDecision.Skip) {
      val next = snapshot.copy(
        state = EngineState.Yielded(YieldReason.Gate(result.reason)),
        context = snapshot.context.copy(skippedScreenOffAtUptime = state.deadline.screenOffAtUptime),
      )
      return Transition(
        next,
        listOf(
          EngineEffect.Release,
          EngineEffect.Record(
            next.record(
              now = now,
              reason = DecisionReason.GateSkipped,
              attention = null,
              extended = false,
              latencyMs = null,
              skipReason = result.reason,
              deadlineScreenOffAtUptime = state.deadline.screenOffAtUptime,
            ),
          ),
        ),
      )
    }
    if (!isHoldLimitExempt(snapshot.config, snapshot.context) &&
      (snapshot.context.forcedYieldPending || holdExpired(snapshot, now))
    ) {
      return maxHold(snapshot, now)
    }
    val settings = LeadBackoff.settings(
      snapshot.config,
      snapshot.context.lookingStreak,
    )
    val abortAt = minOf(state.deadline.screenOffAtUptime - 200L, now + 1_600L)
    val plan = CapturePlan(
      maxFrames = settings.maxFrames,
      frameIntervalMs = 150L,
      abortAtUptime = abortAt,
      sensitivity = snapshot.config.sensitivity,
      fastFirstFrame = settings.fastFirstFrame,
    )
    return Transition(
      snapshot.copy(
        state = EngineState.Capturing(state.deadline, abortAt),
        context = snapshot.context.copy(
          captureLatencyMs = null,
          captureCameraOpenMs = null,
          captureInferenceMs = null,
          captureRetriedFastFallback = false,
        ),
      ),
      listOf(EngineEffect.StartCapture(plan)),
    )
  }

  private fun captureFinished(snapshot: EngineSnapshot, event: EngineEvent.CaptureFinished, now: Long): Transition {
    val state = snapshot.state
    if (state !is EngineState.Capturing ||
      (event.token != null && state.deadline.token != event.token)
    ) {
      return Transition(snapshot)
    }
    if (holdExpired(snapshot, now)) {
      return maxHold(
        snapshot = snapshot,
        now = now,
        latencyMs = event.latencyMs,
        cameraOpenMs = event.cameraOpenMs,
        inferenceMs = event.inferenceMs,
        retriedFastFallback = event.fastFallback,
      )
    }
    if (event.attention == Attention.Looking) {
      return Transition(
        snapshot.copy(
          state = EngineState.Extending(state.deadline),
          context = snapshot.context.copy(
            captureLatencyMs = event.latencyMs,
            captureCameraOpenMs = event.cameraOpenMs,
            captureInferenceMs = event.inferenceMs,
            captureRetriedFastFallback = event.fastFallback,
          ),
        ),
        listOf(EngineEffect.Extend(state.deadline.token)),
      )
    }
    val dark = event.attention == Attention.Unknown && event.frames.count {
      it is FrameVerdict.NotLooking &&
        it.reason == FrameVerdict.Reason.TooDark
    } >= 2
    val context = if (dark) {
      snapshot.context.copy(lookingStreak = 0, darkUnknownStreak = snapshot.context.darkUnknownStreak + 1)
    } else {
      snapshot.context.copy(lookingStreak = 0, darkUnknownStreak = 0)
    }
    val next = snapshot.copy(
      state = EngineState.Yielded(YieldReason.NotLooking(event.attention)),
      context = context,
    )
    val reason = if (event.attention == Attention.Unknown) DecisionReason.Unknown else DecisionReason.NotLooking
    return Transition(
      next,
      listOf(
        EngineEffect.Release,
        EngineEffect.ClearAlert(Alert.CameraUnavailable),
        EngineEffect.ClearAlert(Alert.CameraPermissionLost),
        EngineEffect.Record(
          next.record(
            now = now,
            reason = reason,
            attention = event.attention,
            extended = false,
            latencyMs = event.latencyMs,
            frameReason = event.frames.filterIsInstance<FrameVerdict.NotLooking>().firstOrNull()?.reason,
            attemptedCamera = true,
            cameraOpenMs = event.cameraOpenMs,
            inferenceMs = event.inferenceMs,
            retriedFastFallback = event.fastFallback,
            deadlineScreenOffAtUptime = state.deadline.screenOffAtUptime,
          ),
        ),
      ),
    )
  }

  private fun captureAborted(snapshot: EngineSnapshot, event: EngineEvent.CaptureAborted, now: Long): Transition {
    val state = snapshot.state as? EngineState.Capturing ?: return Transition(snapshot)
    val reason = event.reason
    val next = snapshot.copy(state = EngineState.Yielded(YieldReason.Aborted(reason)))
    val effects = buildList {
      add(EngineEffect.Release)
      add(
        EngineEffect.Record(
          next.record(
            now = now,
            reason = DecisionReason.Aborted,
            attention = null,
            extended = false,
            latencyMs = event.latencyMs,
            abortReason = reason,
            attemptedCamera = true,
            cameraOpenMs = event.cameraOpenMs,
            inferenceMs = event.inferenceMs,
            retriedFastFallback = event.fastFallback,
            deadlineScreenOffAtUptime = state.deadline.screenOffAtUptime,
          ),
        ),
      )
      if (reason == AbortReason.CameraInUse ||
        reason == AbortReason.CameraDisabled ||
        reason == AbortReason.PermissionLost ||
        reason == AbortReason.Error
      ) {
        add(EngineEffect.Notify(Alert.CameraUnavailable))
      }
    }
    return Transition(next, effects)
  }

  private fun extendFinished(snapshot: EngineSnapshot, result: ExtendResult, now: Long): Transition {
    val state = snapshot.state as? EngineState.Extending ?: return Transition(snapshot)
    val deadlineScreenOffAt = state.deadline.screenOffAtUptime
    return when (result) {
      ExtendResult.Done -> {
        val exempt = isHoldLimitExempt(snapshot.config, snapshot.context)
        val start = if (exempt) null else snapshot.context.holdStartUptime ?: now
        val maxHoldMs = snapshot.config.maxHoldMinutes * 60_000L
        val forced = !exempt && start != null && maxHoldMs > 0L && now - start >= maxHoldMs
        val context = snapshot.context.copy(
          holdStartUptime = start,
          lookingStreak = snapshot.context.lookingStreak + 1,
          darkUnknownStreak = 0,
          forcedYieldPending = forced,
          extendFailures = 0,
        )
        val next = snapshot.copy(state = EngineState.Yielded(YieldReason.WaitingDeadline), context = context)
        Transition(
          next,
          buildList {
            if (!exempt && snapshot.context.holdStartUptime == null && maxHoldMs > 0L && start != null) {
              add(EngineEffect.ScheduleHoldLimit(start, start + maxHoldMs))
            }
            add(EngineEffect.ClearAlert(Alert.BackendUnavailable))
            add(EngineEffect.ClearAlert(Alert.BackendFailed))
            add(EngineEffect.ClearAlert(Alert.CameraUnavailable))
            add(EngineEffect.ClearAlert(Alert.CameraPermissionLost))
            add(
              EngineEffect.Record(
                next.record(
                  now = now,
                  reason = DecisionReason.Extended,
                  attention = Attention.Looking,
                  extended = true,
                  latencyMs = snapshot.context.captureLatencyMs,
                  attemptedCamera = true,
                  cameraOpenMs = snapshot.context.captureCameraOpenMs,
                  inferenceMs = snapshot.context.captureInferenceMs,
                  retriedFastFallback = snapshot.context.captureRetriedFastFallback,
                  deadlineScreenOffAtUptime = deadlineScreenOffAt,
                ),
              ),
            )
          },
        )
      }

      ExtendResult.Stale -> {
        val next = snapshot.copy(state = EngineState.Yielded(YieldReason.ExtendFailed))
        Transition(
          next,
          listOf(
            EngineEffect.Release,
            EngineEffect.ClearAlert(Alert.CameraUnavailable),
            EngineEffect.ClearAlert(Alert.CameraPermissionLost),
            EngineEffect.Record(
              next.record(
                now = now,
                reason = DecisionReason.StaleExtend,
                attention = Attention.Looking,
                extended = false,
                latencyMs = null,
                attemptedCamera = true,
                cameraOpenMs = snapshot.context.captureCameraOpenMs,
                inferenceMs = snapshot.context.captureInferenceMs,
                retriedFastFallback = snapshot.context.captureRetriedFastFallback,
                deadlineScreenOffAtUptime = deadlineScreenOffAt,
              ),
            ),
          ),
        )
      }

      is ExtendResult.Failed -> {
        val next = snapshot.copy(
          state = EngineState.Yielded(YieldReason.ExtendFailed),
          context = snapshot.context.copy(extendFailures = snapshot.context.extendFailures + 1),
        )
        val effects = buildList {
          add(EngineEffect.Release)
          add(EngineEffect.ClearAlert(Alert.CameraUnavailable))
          add(EngineEffect.ClearAlert(Alert.CameraPermissionLost))
          add(
            EngineEffect.Record(
              next.record(
                now = now,
                reason = DecisionReason.FailedExtend,
                attention = Attention.Looking,
                extended = false,
                latencyMs = null,
                attemptedCamera = true,
                cameraOpenMs = snapshot.context.captureCameraOpenMs,
                inferenceMs = snapshot.context.captureInferenceMs,
                retriedFastFallback = snapshot.context.captureRetriedFastFallback,
                deadlineScreenOffAtUptime = deadlineScreenOffAt,
              ),
            ),
          )
          if (next.context.extendFailures >= 2) add(EngineEffect.Notify(Alert.BackendFailed))
        }
        Transition(next, effects)
      }
    }
  }

  private fun chargingChanged(
    snapshot: EngineSnapshot,
    connection: PowerConnectionState,
    powerEpoch: Long,
  ): Transition {
    if (powerEpoch < snapshot.context.powerEpoch) return Transition(snapshot)
    val updated = snapshot.copy(
      context = snapshot.context.copy(
        powerConnection = connection,
        powerEpoch = powerEpoch,
      ),
    )
    return clearHoldLimitIfExempt(updated)
  }

  private fun isHoldLimitExempt(config: GazeConfig, context: EngineContext): Boolean = config.maxHoldMinutes <= 0 ||
    (config.unlimitedHoldWhileCharging && context.powerConnection == PowerConnectionState.Connected)

  private fun clearHoldLimitIfExempt(snapshot: EngineSnapshot): Transition {
    if (!isHoldLimitExempt(snapshot.config, snapshot.context)) return Transition(snapshot)
    val hasPendingLimit = snapshot.context.holdStartUptime != null ||
      snapshot.context.forcedYieldPending ||
      snapshot.state == EngineState.Yielded(YieldReason.MaxHold)
    if (!hasPendingLimit) return Transition(snapshot)
    val nextState = if (snapshot.state == EngineState.Yielded(YieldReason.MaxHold)) {
      EngineState.Yielded(YieldReason.WaitingDeadline)
    } else {
      snapshot.state
    }
    return Transition(
      snapshot.copy(
        state = nextState,
        context = snapshot.context.copy(holdStartUptime = null, forcedYieldPending = false),
      ),
      listOf(EngineEffect.CancelHoldLimit),
    )
  }

  private fun holdExpired(snapshot: EngineSnapshot, now: Long): Boolean {
    if (isHoldLimitExempt(snapshot.config, snapshot.context)) return false
    val maxHoldMs = snapshot.config.maxHoldMinutes * 60_000L
    if (maxHoldMs <= 0L) return false
    return snapshot.context.holdStartUptime?.let { now - it >= maxHoldMs } == true
  }

  private fun maxHold(
    snapshot: EngineSnapshot,
    now: Long,
    latencyMs: Long? = null,
    cameraOpenMs: Long? = null,
    inferenceMs: Long? = null,
    retriedFastFallback: Boolean = false,
  ): Transition {
    val wasCapturing = snapshot.state is EngineState.Capturing
    val next = snapshot.copy(
      state = EngineState.Yielded(YieldReason.MaxHold),
      context = snapshot.context.copy(forcedYieldPending = true),
    )
    return Transition(
      next,
      listOf(
        EngineEffect.CancelCapture,
        EngineEffect.CancelWake,
        EngineEffect.CancelHoldLimit,
        EngineEffect.ForceRelease,
        EngineEffect.Record(
          next.record(
            now = now,
            reason = DecisionReason.MaxHold,
            attention = null,
            extended = false,
            latencyMs = latencyMs,
            attemptedCamera = wasCapturing,
            cameraOpenMs = cameraOpenMs,
            inferenceMs = inferenceMs,
            retriedFastFallback = retriedFastFallback,
            inMaxHoldLimit = true,
          ),
        ),
      ),
    )
  }

  private fun disabled(snapshot: EngineSnapshot, alert: Alert?, clearAlerts: List<Alert> = emptyList()): Transition {
    val next = snapshot.copy(state = EngineState.Disabled)
    val effects = buildList {
      add(EngineEffect.CancelCapture)
      add(EngineEffect.CancelWake)
      add(EngineEffect.CancelHoldLimit)
      add(EngineEffect.Release)
      clearAlerts.forEach { add(EngineEffect.ClearAlert(it)) }
      if (alert != null) add(EngineEffect.Notify(alert))
    }
    return Transition(next, effects)
  }

  private fun EngineSnapshot.record(
    now: Long,
    reason: DecisionReason,
    attention: Attention?,
    extended: Boolean,
    latencyMs: Long?,
    skipReason: SkipReason? = null,
    abortReason: AbortReason? = null,
    frameReason: FrameVerdict.Reason? = null,
    attemptedCamera: Boolean = false,
    cameraOpenMs: Long? = null,
    inferenceMs: Long? = null,
    retriedFastFallback: Boolean = false,
    inMaxHoldLimit: Boolean = false,
    deadlineScreenOffAtUptime: Long? = null,
  ): DecisionRecord = DecisionRecord(
    uptime = now,
    foregroundPackage = context.foregroundPackage,
    attention = attention,
    reason = reason,
    backend = backend,
    extended = extended,
    latencyMs = latencyMs,
    skipReason = skipReason,
    abortReason = abortReason,
    frameReason = frameReason,
    attemptedCamera = attemptedCamera,
    cameraOpenMs = cameraOpenMs,
    inferenceMs = inferenceMs,
    retriedFastFallback = retriedFastFallback,
    batteryPercent = context.batteryPercent,
    isCharging = context.powerConnection.toLegacyBoolean(),
    powerConnection = context.powerConnection,
    powerSaveMode = context.powerSaveMode,
    inMaxHoldLimit = inMaxHoldLimit,
    deadlineScreenOffAtUptime = deadlineScreenOffAtUptime,
  )
}
