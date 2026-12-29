package cn.rainafter.app.gazekeep.core.engine

import cn.rainafter.app.gazekeep.core.diagnostic.DiagnosticMapper
import cn.rainafter.app.gazekeep.core.diagnostic.DiagnosticReason
import cn.rainafter.app.gazekeep.core.model.Attention
import cn.rainafter.app.gazekeep.core.model.BackendId
import cn.rainafter.app.gazekeep.core.model.FrameVerdict
import cn.rainafter.app.gazekeep.core.model.PowerConnectionState
import cn.rainafter.app.gazekeep.core.policy.SkipReason

enum class Alert { BackendUnavailable, CameraPermissionLost, CameraUnavailable, BackendFailed }

enum class DecisionReason {
  GateSkipped,
  TooLate,
  NotLooking,
  Unknown,
  Aborted,
  Extended,
  StaleExtend,
  FailedExtend,
  MaxHold,
}

data class LastOutcome(
  val reason: DecisionReason,
  val skipReason: SkipReason? = null,
  val abortReason: AbortReason? = null,
  val frameReason: FrameVerdict.Reason? = null,
)

fun DecisionRecord.toLastOutcome(): LastOutcome = LastOutcome(
  reason = reason,
  skipReason = skipReason,
  abortReason = abortReason,
  frameReason = frameReason,
)

data class DecisionRecord(
  val uptime: Long,
  val foregroundPackage: String?,
  val attention: Attention?,
  val reason: DecisionReason,
  val backend: BackendId?,
  val extended: Boolean,
  val latencyMs: Long?,
  val skipReason: SkipReason? = null,
  val abortReason: AbortReason? = null,
  val frameReason: FrameVerdict.Reason? = null,
  val diagnosticReason: DiagnosticReason = DiagnosticMapper.fromFields(
    reason,
    attention,
    skipReason,
    abortReason,
    frameReason,
  ).reason,
  val attemptedCamera: Boolean = false,
  val cameraOpenMs: Long? = null,
  val inferenceMs: Long? = null,
  val retriedFastFallback: Boolean = false,
  val batteryPercent: Int? = null,
  val isCharging: Boolean? = null,
  val powerConnection: PowerConnectionState? = null,
  val powerSaveMode: Boolean? = null,
  val inMaxHoldLimit: Boolean = false,
  val recordId: Long = 0L,
  val deadlineScreenOffAtUptime: Long? = null,
)
