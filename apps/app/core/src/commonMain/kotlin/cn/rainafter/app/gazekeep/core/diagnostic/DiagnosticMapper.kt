package cn.rainafter.app.gazekeep.core.diagnostic

import cn.rainafter.app.gazekeep.core.backend.BackendRecoveryState
import cn.rainafter.app.gazekeep.core.engine.AbortReason
import cn.rainafter.app.gazekeep.core.engine.DecisionReason
import cn.rainafter.app.gazekeep.core.engine.DecisionRecord
import cn.rainafter.app.gazekeep.core.model.Attention
import cn.rainafter.app.gazekeep.core.model.FrameVerdict
import cn.rainafter.app.gazekeep.core.model.Readiness
import cn.rainafter.app.gazekeep.core.policy.SkipReason

object DiagnosticMapper {
  fun fromSkipReason(reason: SkipReason): DiagnosticEntry = DiagnosticCatalog.byReason(
    when (reason) {
      SkipReason.ScreenOff -> DiagnosticReason.GateScreenOff
      SkipReason.Locked -> DiagnosticReason.GateLocked
      SkipReason.PowerSaveMode -> DiagnosticReason.GatePowerSaveMode
      SkipReason.LowBattery -> DiagnosticReason.GateLowBattery
      SkipReason.NotWhitelisted -> DiagnosticReason.GateNotWhitelisted
      SkipReason.Blacklisted -> DiagnosticReason.GateBlacklisted
      SkipReason.ForegroundUnknown -> DiagnosticReason.GateForegroundUnknown
      SkipReason.InCall -> DiagnosticReason.GateInCall
      SkipReason.CameraSensitiveApp -> DiagnosticReason.GateCameraSensitiveApp
      SkipReason.CameraBusy -> DiagnosticReason.GateCameraBusy
      SkipReason.Pocket -> DiagnosticReason.GatePocket
      SkipReason.FaceDown -> DiagnosticReason.GateFaceDown
      SkipReason.TooDarkRepeatedly -> DiagnosticReason.GateTooDarkRepeatedly
    },
  )

  fun fromAbortReason(reason: AbortReason): DiagnosticEntry = DiagnosticCatalog.byReason(
    when (reason) {
      AbortReason.Deadline -> DiagnosticReason.RuntimeTooLate
      AbortReason.CameraInUse -> DiagnosticReason.GateCameraBusy
      AbortReason.CameraDisabled -> DiagnosticReason.ErrorCameraDisabled
      AbortReason.Cancelled -> DiagnosticReason.RuntimeCancelled
      AbortReason.PermissionLost -> DiagnosticReason.ErrorPermissionDenied
      AbortReason.Error -> DiagnosticReason.ErrorCaptureError
    },
  )

  fun fromFrameReason(reason: FrameVerdict.Reason): DiagnosticEntry = DiagnosticCatalog.byReason(
    when (reason) {
      FrameVerdict.Reason.NoFace -> DiagnosticReason.AttentionNoFace
      FrameVerdict.Reason.MultipleFaces -> DiagnosticReason.AttentionMultipleFaces
      FrameVerdict.Reason.FaceTooSmall -> DiagnosticReason.AttentionFaceTooSmall
      FrameVerdict.Reason.HeadTurned -> DiagnosticReason.AttentionHeadTurned
      FrameVerdict.Reason.EyesClosed -> DiagnosticReason.AttentionEyesClosed
      FrameVerdict.Reason.TooDark -> DiagnosticReason.AttentionTooDark
      FrameVerdict.Reason.ClassifierError -> DiagnosticReason.ErrorClassifierError
    },
  )

  fun fromFields(
    reason: DecisionReason,
    attention: Attention?,
    skipReason: SkipReason?,
    abortReason: AbortReason?,
    frameReason: FrameVerdict.Reason?,
  ): DiagnosticEntry = when (reason) {
    DecisionReason.Extended -> DiagnosticCatalog.byReason(DiagnosticReason.NormalExtended)

    DecisionReason.GateSkipped -> skipReason?.let(::fromSkipReason)
      ?: DiagnosticCatalog.byReason(DiagnosticReason.ErrorUnknown)

    DecisionReason.TooLate -> DiagnosticCatalog.byReason(DiagnosticReason.RuntimeTooLate)

    DecisionReason.MaxHold -> DiagnosticCatalog.byReason(DiagnosticReason.RuntimeMaxHold)

    DecisionReason.StaleExtend -> DiagnosticCatalog.byReason(DiagnosticReason.RuntimeStaleExtend)

    DecisionReason.FailedExtend -> DiagnosticCatalog.byReason(DiagnosticReason.BackendFailed)

    DecisionReason.Aborted -> abortReason?.let(::fromAbortReason)
      ?: DiagnosticCatalog.byReason(DiagnosticReason.ErrorCaptureError)

    DecisionReason.NotLooking,
    DecisionReason.Unknown,
    -> when {
      frameReason != null -> fromFrameReason(frameReason)

      reason == DecisionReason.NotLooking || attention == Attention.Away ->
        DiagnosticCatalog.byReason(DiagnosticReason.AttentionHeadTurned)

      else -> DiagnosticCatalog.byReason(DiagnosticReason.ErrorClassifierError)
    }
  }

  fun fromRecord(record: DecisionRecord): DiagnosticEntry =
    fromFields(record.reason, record.attention, record.skipReason, record.abortReason, record.frameReason)

  fun fromBackendState(readiness: Readiness?, recoveryState: BackendRecoveryState? = null): DiagnosticEntry {
    if (readiness is Readiness.Unavailable) {
      if (readiness.cause.contains("timed out", ignoreCase = true)) {
        return DiagnosticCatalog.byReason(DiagnosticReason.BackendBindTimeout)
      }
      if (readiness.cause.contains("restoring original timeout", ignoreCase = true)) {
        return DiagnosticCatalog.byReason(DiagnosticReason.BackendRestarting)
      }
    }
    return when (recoveryState) {
      is BackendRecoveryState.Reconnecting -> {
        if (recoveryState.reason.contains("timed out", ignoreCase = true)) {
          DiagnosticCatalog.byReason(DiagnosticReason.BackendBindTimeout)
        } else {
          DiagnosticCatalog.byReason(DiagnosticReason.BackendRestarting)
        }
      }

      is BackendRecoveryState.RateLimited ->
        DiagnosticCatalog.byReason(DiagnosticReason.BackendFailed)

      is BackendRecoveryState.Unrecoverable ->
        DiagnosticCatalog.byReason(DiagnosticReason.BackendUnavailable)

      is BackendRecoveryState.Idle,
      is BackendRecoveryState.Recovered,
      null,
      -> when (readiness) {
        Readiness.Ready -> DiagnosticCatalog.byReason(DiagnosticReason.NormalExtended)
        is Readiness.NeedsSetup, null -> DiagnosticCatalog.byReason(DiagnosticReason.BackendUnavailable)
        is Readiness.Unavailable -> DiagnosticCatalog.byReason(DiagnosticReason.BackendFailed)
      }
    }
  }
}
