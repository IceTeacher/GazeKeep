package cn.rainafter.app.gazekeep.core.diagnostic

import cn.rainafter.app.gazekeep.core.backend.BackendRecoveryState
import cn.rainafter.app.gazekeep.core.engine.AbortReason
import cn.rainafter.app.gazekeep.core.engine.DecisionReason
import cn.rainafter.app.gazekeep.core.engine.DecisionRecord
import cn.rainafter.app.gazekeep.core.model.Attention
import cn.rainafter.app.gazekeep.core.model.FrameVerdict
import cn.rainafter.app.gazekeep.core.model.Readiness
import cn.rainafter.app.gazekeep.core.model.SetupStep
import cn.rainafter.app.gazekeep.core.policy.SkipReason
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class DiagnosticMapperTest {
  @Test
  fun catalogCoversEveryDiagnosticReason() {
    val reasons = DiagnosticCatalog.all.map { it.reason }.toSet()
    assertEquals(DiagnosticReason.entries.size, DiagnosticCatalog.all.size)
    assertEquals(DiagnosticReason.entries.size, reasons.size)
    DiagnosticReason.entries.forEach { reason ->
      val entry = DiagnosticCatalog.byReason(reason)
      assertEquals(entry.nature == DiagnosticNature.SafeYield, entry.isSafeYield)
      assertEquals(entry.nature == DiagnosticNature.SystemFault, entry.isFault)
    }
  }

  @Test
  fun everySkipAbortAndFrameReasonMapsWithoutFallbackOrMisclassification() {
    SkipReason.entries.forEach { skip ->
      val entry = DiagnosticMapper.fromSkipReason(skip)
      assertNotEquals(DiagnosticReason.ErrorUnknown, entry.reason)
      assertFalse(entry.isFault, "SkipReason.$skip must never be marked as SystemFault")
      if (skip == SkipReason.NotWhitelisted || skip == SkipReason.CameraBusy) {
        assertEquals(DiagnosticNature.ActionableBlock, entry.nature)
      } else {
        assertTrue(entry.isSafeYield, "SkipReason.$skip must be SafeYield")
      }
    }

    AbortReason.entries.forEach { abort ->
      val entry = DiagnosticMapper.fromAbortReason(abort)
      assertNotEquals(DiagnosticReason.ErrorUnknown, entry.reason)
      when (abort) {
        AbortReason.Deadline, AbortReason.Cancelled -> assertTrue(entry.isSafeYield)

        AbortReason.CameraInUse, AbortReason.PermissionLost -> assertEquals(
          DiagnosticNature.ActionableBlock,
          entry.nature,
        )

        AbortReason.CameraDisabled, AbortReason.Error -> assertTrue(entry.isFault)
      }
    }

    FrameVerdict.Reason.entries.forEach { frame ->
      val entry = DiagnosticMapper.fromFrameReason(frame)
      assertNotEquals(DiagnosticReason.ErrorUnknown, entry.reason)
      if (frame == FrameVerdict.Reason.ClassifierError) {
        assertTrue(entry.isFault)
        assertNotEquals(DiagnosticCategory.Attention, entry.category)
      } else {
        assertTrue(entry.isSafeYield, "FrameVerdict.Reason.$frame must be SafeYield")
        assertFalse(entry.isFault)
      }
    }
  }

  @Test
  fun everyDecisionReasonMapsConsistentlyAndSystemFaultsNeverDisguiseAsNotLooking() {
    DecisionReason.entries.forEach { reason ->
      val entry = when (reason) {
        DecisionReason.GateSkipped -> DiagnosticMapper.fromFields(
          reason,
          null,
          SkipReason.PowerSaveMode,
          null,
          null,
        )

        DecisionReason.Aborted -> DiagnosticMapper.fromFields(
          reason,
          null,
          null,
          AbortReason.Error,
          null,
        )

        DecisionReason.NotLooking -> DiagnosticMapper.fromFields(
          reason,
          Attention.Away,
          null,
          null,
          FrameVerdict.Reason.HeadTurned,
        )

        DecisionReason.Unknown -> DiagnosticMapper.fromFields(
          reason,
          Attention.Unknown,
          null,
          null,
          FrameVerdict.Reason.TooDark,
        )

        else -> DiagnosticMapper.fromFields(reason, null, null, null, null)
      }
      assertNotNull(entry)
      if (reason == DecisionReason.FailedExtend) {
        assertTrue(entry.isFault)
        assertNotEquals(DiagnosticCategory.Attention, entry.category)
      }
    }

    val classifierFailure = DiagnosticMapper.fromRecord(
      DecisionRecord(
        uptime = 100L,
        foregroundPackage = "example.reader",
        attention = Attention.Unknown,
        reason = DecisionReason.Unknown,
        backend = null,
        extended = false,
        latencyMs = 50L,
        frameReason = FrameVerdict.Reason.ClassifierError,
      ),
    )
    assertEquals(DiagnosticReason.ErrorClassifierError, classifierFailure.reason)
    assertTrue(classifierFailure.isFault)
    assertNotEquals(DiagnosticCategory.Attention, classifierFailure.category)
  }

  @Test
  fun mapsBackendReadinessAndRecoveryStatesAccurately() {
    assertEquals(
      DiagnosticReason.BackendBindTimeout,
      DiagnosticMapper.fromBackendState(
        Readiness.Unavailable("bind user service timed out"),
        BackendRecoveryState.Reconnecting(1, 1_000L, "bind user service timed out"),
      ).reason,
    )
    assertEquals(
      DiagnosticReason.BackendRestarting,
      DiagnosticMapper.fromBackendState(
        Readiness.Unavailable("restoring original timeout"),
        BackendRecoveryState.Idle,
      ).reason,
    )
    assertEquals(
      DiagnosticReason.BackendRestarting,
      DiagnosticMapper.fromBackendState(
        Readiness.NeedsSetup(SetupStep.StartShizuku),
        BackendRecoveryState.Reconnecting(2, 2_000L, "lost"),
      ).reason,
    )
    assertEquals(
      DiagnosticReason.BackendFailed,
      DiagnosticMapper.fromBackendState(
        Readiness.NeedsSetup(SetupStep.StartShizuku),
        BackendRecoveryState.RateLimited("lost", 6),
      ).reason,
    )
    assertEquals(
      DiagnosticReason.BackendUnavailable,
      DiagnosticMapper.fromBackendState(
        Readiness.NeedsSetup(SetupStep.EnableAccessibilityService),
        BackendRecoveryState.Idle,
      ).reason,
    )
  }
}
