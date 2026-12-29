package cn.rainafter.app.gazekeep.core.engine

import cn.rainafter.app.gazekeep.core.backend.ExtendResult
import cn.rainafter.app.gazekeep.core.backend.ExtendToken
import cn.rainafter.app.gazekeep.core.backend.TimeoutDeadline
import cn.rainafter.app.gazekeep.core.diagnostic.DiagnosticReason
import cn.rainafter.app.gazekeep.core.model.Attention
import cn.rainafter.app.gazekeep.core.model.BackendId
import cn.rainafter.app.gazekeep.core.model.FrameVerdict
import cn.rainafter.app.gazekeep.core.model.GazeConfig
import cn.rainafter.app.gazekeep.core.model.PowerConnectionState
import cn.rainafter.app.gazekeep.core.policy.GateDecision
import cn.rainafter.app.gazekeep.core.policy.SkipReason
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

class EngineReducerTest {
  private val deadline = TimeoutDeadline(20_000L, ExtendToken.Seq(7L), "demo.app")

  private fun ready(
    context: EngineContext = EngineContext(),
    state: EngineState = EngineState.Yielded(YieldReason.WaitingDeadline),
    config: GazeConfig = GazeConfig(enabled = true),
  ) = EngineSnapshot(state, context, config, BackendId.Accessibility)

  private fun capturing(snapshot: EngineSnapshot = ready()): EngineSnapshot {
    val armed = EngineReducer.reduce(snapshot, EngineEvent.DeadlineUpdated(deadline), 0L).snapshot
    val gating = EngineReducer.reduce(
      armed,
      EngineEvent.ScheduledWakeFired((armed.state as EngineState.Armed).wakeAt),
      12_000L,
    ).snapshot
    return EngineReducer.reduce(gating, EngineEvent.GateResult(GateDecision.Proceed), 12_100L).snapshot
  }

  @Test
  fun longTimeoutChecksBeforeDimmingAndKeepsRealScreenOffDeadline() {
    val longDeadline = deadline.copy(screenOffAtUptime = 60_000L, screenDimAtUptime = 48_000L)
    val armed = EngineReducer.reduce(ready(), EngineEvent.DeadlineUpdated(longDeadline), 0L)
    assertEquals(40_000L, assertIs<EngineState.Armed>(armed.snapshot.state).wakeAt)
    assertEquals(listOf(EngineEffect.ScheduleWake(40_000L)), armed.effects)

    // 系统在降亮前通知 App 后，reducer 不能再等到熄屏前八秒。
    val gating = EngineReducer.reduce(ready(), EngineEvent.DeadlineUpdated(longDeadline), 40_000L)
    assertEquals(longDeadline, assertIs<EngineState.Gating>(gating.snapshot.state).deadline)
    val capture = EngineReducer.reduce(gating.snapshot, EngineEvent.GateResult(GateDecision.Proceed), 40_100L)
    assertEquals(41_700L, assertIs<EngineState.Capturing>(capture.snapshot.state).abortAt)
    val result = EngineReducer.reduce(
      capture.snapshot,
      EngineEvent.CaptureFinished(Attention.Looking, emptyList(), 500L),
      40_600L,
    )
    assertEquals(listOf(EngineEffect.Extend(longDeadline.token)), result.effects)
  }

  @Test
  fun unknownBeforeDimmingStillYieldsWithoutExtending() {
    val longDeadline = deadline.copy(screenOffAtUptime = 60_000L, screenDimAtUptime = 48_000L)
    val gating = EngineReducer.reduce(ready(), EngineEvent.DeadlineUpdated(longDeadline), 40_000L)
    val capture = EngineReducer.reduce(gating.snapshot, EngineEvent.GateResult(GateDecision.Proceed), 40_100L)
    val result = EngineReducer.reduce(
      capture.snapshot,
      EngineEvent.CaptureFinished(Attention.Unknown, emptyList(), 500L),
      40_600L,
    )
    assertEquals(EngineState.Yielded(YieldReason.NotLooking(Attention.Unknown)), result.snapshot.state)
    assertTrue(result.effects.none { it is EngineEffect.Extend || it is EngineEffect.ScheduleWake })
    assertTrue(result.effects.any { it is EngineEffect.Release })
  }

  @Test
  fun missingOrInvalidDimmingTimeUsesScreenOffSchedule() {
    for (dimAt in listOf(null, -1L, 0L, 70_000L)) {
      val d = deadline.copy(screenOffAtUptime = 60_000L, screenDimAtUptime = dimAt)
      val result = EngineReducer.reduce(ready(), EngineEvent.DeadlineUpdated(d), 0L)
      assertEquals(52_000L, assertIs<EngineState.Armed>(result.snapshot.state).wakeAt)
    }
  }

  @Test
  fun latePreDimCallbackUsesRealScreenOffWindow() {
    val d = deadline.copy(screenOffAtUptime = 60_000L, screenDimAtUptime = 48_000L)
    val usable = EngineReducer.reduce(ready(), EngineEvent.DeadlineUpdated(d), 49_000L)
    assertIs<EngineState.Gating>(usable.snapshot.state)
    val tooLate = EngineReducer.reduce(ready(), EngineEvent.DeadlineUpdated(d), 58_000L)
    assertEquals(EngineState.Yielded(YieldReason.TooLate), tooLate.snapshot.state)
    assertTrue(tooLate.effects.none { it is EngineEffect.StartCapture || it is EngineEffect.Extend })
  }

  @Test
  fun unknownNeverProducesExtend() {
    val transition = EngineReducer.reduce(
      capturing(),
      EngineEvent.CaptureFinished(Attention.Unknown, emptyList(), 500L),
      13_000L,
    )
    assertIs<EngineState.Yielded>(transition.snapshot.state)
    assertTrue(transition.effects.none { it is EngineEffect.Extend })
    assertTrue(transition.effects.any { it is EngineEffect.Release })
  }

  @Test
  fun userActivityCancelsCaptureAndNeverExtends() {
    val transition = EngineReducer.reduce(capturing(), EngineEvent.UserActivity(13_100L), 13_100L)
    assertEquals(EngineState.Yielded(YieldReason.WaitingDeadline), transition.snapshot.state)
    assertTrue(transition.effects.any { it is EngineEffect.CancelCapture })
    assertTrue(transition.effects.none { it is EngineEffect.Extend })
    // 作废的这一轮必须留下记录，否则日志无法解释这次采样去向。
    val record = transition.effects.filterIsInstance<EngineEffect.Record>().single().record
    assertEquals(DecisionReason.Aborted, record.reason)
    assertEquals(AbortReason.Cancelled, record.abortReason)
    assertFalse(record.extended)
  }

  @Test
  fun userActivityBeforeNewDeadlineCancelsOldCaptureAndArmsNewWindow() {
    val activity = EngineReducer.reduce(capturing(), EngineEvent.UserActivity(13_100L), 13_100L)
    assertTrue(activity.effects.any { it is EngineEffect.CancelCapture })
    val newDeadline = deadline.copy(screenOffAtUptime = 73_100L, screenDimAtUptime = 55_100L)
    val scheduled = EngineReducer.reduce(activity.snapshot, EngineEvent.DeadlineUpdated(newDeadline), 13_100L)
    assertEquals(47_100L, assertIs<EngineState.Armed>(scheduled.snapshot.state).wakeAt)
    assertEquals(listOf(EngineEffect.ScheduleWake(47_100L)), scheduled.effects)
    val staleCapture = EngineReducer.reduce(
      scheduled.snapshot,
      EngineEvent.CaptureFinished(Attention.Looking, emptyList(), 500L),
      13_200L,
    )
    assertIs<EngineState.Armed>(staleCapture.snapshot.state)
    assertTrue(staleCapture.effects.none { it is EngineEffect.Extend })
  }

  @Test
  fun maxHoldYieldsOnNextGate() {
    val config = GazeConfig(enabled = true, maxHoldMinutes = 10)
    val context = EngineContext(holdStartUptime = 0L, lookingStreak = 3, forcedYieldPending = true)
    val gate = EngineReducer.reduce(
      ready(context = context, state = EngineState.Gating(deadline), config = config),
      EngineEvent.GateResult(GateDecision.Proceed),
      600_001L,
    )
    assertEquals(EngineState.Yielded(YieldReason.MaxHold), gate.snapshot.state)
    assertTrue(gate.effects.none { it is EngineEffect.StartCapture })
    // 到达上限是放弃保亮，后端不得推迟恢复临时设置。
    assertTrue(EngineEffect.ForceRelease in gate.effects)
    assertTrue(EngineEffect.Release !in gate.effects)
    assertTrue(gate.snapshot.context.forcedYieldPending)
  }

  @Test
  fun skippedGateReleasesAnExistingHold() {
    val result = EngineReducer.reduce(
      ready(state = EngineState.Gating(deadline)),
      EngineEvent.GateResult(GateDecision.Skip(SkipReason.CameraBusy)),
      12_000L,
    )
    assertTrue(EngineEffect.Release in result.effects)
  }

  @Test
  fun jitteredDeadlineAfterSkippedGateDoesNotGateAgain() {
    // 锁屏亮屏时系统每次只把截止时间推后几毫秒，不能每次都重新门控。
    val skipped = EngineReducer.reduce(
      EngineReducer.reduce(ready(), EngineEvent.DeadlineUpdated(deadline), 15_000L).snapshot,
      EngineEvent.GateResult(GateDecision.Skip(SkipReason.Locked)),
      15_010L,
    ).snapshot
    val jitter = EngineReducer.reduce(
      skipped,
      EngineEvent.DeadlineUpdated(deadline.copy(screenOffAtUptime = deadline.screenOffAtUptime + 5L)),
      15_200L,
    )
    assertIs<EngineState.Yielded>(jitter.snapshot.state)
    assertTrue(jitter.effects.isEmpty())
  }

  @Test
  fun newDeadlineCycleOrTouchAfterSkippedGateGatesAgain() {
    val skipped = EngineReducer.reduce(
      EngineReducer.reduce(ready(), EngineEvent.DeadlineUpdated(deadline), 15_000L).snapshot,
      EngineEvent.GateResult(GateDecision.Skip(SkipReason.Locked)),
      15_010L,
    ).snapshot
    val extended = deadline.copy(screenOffAtUptime = 31_000L)
    val nextCycle = EngineReducer.reduce(skipped, EngineEvent.DeadlineUpdated(extended), 26_000L)
    assertEquals(listOf(EngineEffect.RunGates(extended)), nextCycle.effects)

    val touched = deadline.copy(
      screenOffAtUptime = deadline.screenOffAtUptime + 5L,
      lastExternalActivityUptime = 15_100L,
    )
    val afterTouch = EngineReducer.reduce(skipped, EngineEvent.DeadlineUpdated(touched), 15_200L)
    assertIs<EngineState.Gating>(afterTouch.snapshot.state)
  }

  @Test
  fun unrelatedUnknownDoesNotCountAsDarkness() {
    val result = EngineReducer.reduce(
      capturing(ready(context = EngineContext(darkUnknownStreak = 1))),
      EngineEvent.CaptureFinished(Attention.Unknown, emptyList(), 500L),
      13_000L,
    )
    assertEquals(0, result.snapshot.context.darkUnknownStreak)
  }

  @Test
  fun forcedYieldIgnoresNewDeadlinesUntilScreenOffOrTouch() {
    val result = EngineReducer.reduce(
      ready(context = EngineContext(forcedYieldPending = true), state = EngineState.Yielded(YieldReason.MaxHold)),
      EngineEvent.DeadlineUpdated(deadline),
      0L,
    )
    assertEquals(EngineState.Yielded(YieldReason.MaxHold), result.snapshot.state)
    assertTrue(result.effects.none { it is EngineEffect.ScheduleWake || it is EngineEffect.RunGates })
  }

  @Test
  fun backoffEnablesFastFirstFrameWithThreeFramesAndEffectiveLead() {
    val start = ready(context = EngineContext(lookingStreak = 2))
    val armed = EngineReducer.reduce(start, EngineEvent.DeadlineUpdated(deadline), 0L).snapshot
    assertEquals(15_000L, assertIs<EngineState.Armed>(armed.state).wakeAt)
    val gating = EngineReducer.reduce(
      armed,
      EngineEvent.ScheduledWakeFired((armed.state as EngineState.Armed).wakeAt),
      15_000L,
    ).snapshot
    val captured = EngineReducer.reduce(gating, EngineEvent.GateResult(GateDecision.Proceed), 15_000L)
    val plan = captured.effects.filterIsInstance<EngineEffect.StartCapture>().single().plan
    assertEquals(3, plan.maxFrames)
    assertTrue(plan.fastFirstFrame)
  }

  @Test
  fun holdTimerReleasesAndRejectsLateCaptureAndOldTimer() {
    val active = capturing(ready(context = EngineContext(holdStartUptime = 100L)))
    val expired = EngineReducer.reduce(active, EngineEvent.HoldLimitReached(100L), 1_800_100L)
    assertEquals(EngineState.Yielded(YieldReason.MaxHold), expired.snapshot.state)
    assertTrue(EngineEffect.ForceRelease in expired.effects)
    val late = EngineReducer.reduce(
      expired.snapshot,
      EngineEvent.CaptureFinished(Attention.Looking, emptyList(), 10L),
      1_800_101L,
    )
    assertTrue(late.effects.none { it is EngineEffect.Extend })
    assertEquals(active, EngineReducer.reduce(active, EngineEvent.HoldLimitReached(99L), 200L).snapshot)
  }

  @Test
  fun onlyTwoDarkVotesAccumulateDarkFailures() {
    val frame = FrameVerdict.NotLooking(
      FrameVerdict.Reason.TooDark,
    )
    val result = EngineReducer.reduce(
      capturing(),
      EngineEvent.CaptureFinished(Attention.Unknown, listOf(frame, frame), 20L),
      13_000L,
    )
    assertEquals(1, result.snapshot.context.darkUnknownStreak)
  }

  private fun darkRound(snapshot: EngineSnapshot): EngineSnapshot {
    val dark = FrameVerdict.NotLooking(FrameVerdict.Reason.TooDark)
    return EngineReducer.reduce(
      capturing(snapshot),
      EngineEvent.CaptureFinished(Attention.Unknown, listOf(dark, dark), 500L),
      13_000L,
    ).snapshot
  }

  @Test
  fun darkStreakSurvivesTouchBetweenDarkRounds() {
    // 暗光 Unknown 不保亮，下一轮只能由触摸开启；触摸清零会让暗光门控永远无法触发。
    val first = darkRound(ready())
    val touched = EngineReducer.reduce(first, EngineEvent.UserActivity(14_000L), 14_000L).snapshot
    val second = darkRound(touched)
    assertEquals(2, second.context.darkUnknownStreak)
    assertEquals(0, second.context.lookingStreak)
  }

  @Test
  fun darkStreakSurvivesScreenOffButOtherContextResets() {
    val first = darkRound(ready(context = EngineContext(holdStartUptime = 100L, lookingStreak = 3)))
    val off = EngineReducer.reduce(first, EngineEvent.ScreenOff, 14_000L).snapshot
    assertEquals(1, off.context.darkUnknownStreak)
    assertEquals(null, off.context.holdStartUptime)
    assertEquals(0, off.context.lookingStreak)
    val on = EngineReducer.reduce(off, EngineEvent.ScreenOn, 15_000L).snapshot
    assertEquals(2, darkRound(on).context.darkUnknownStreak)
  }

  @Test
  fun oldCaptureTokenCannotExtendANewRound() {
    val active = capturing()
    val stale = EngineReducer.reduce(
      active,
      EngineEvent.CaptureFinished(Attention.Looking, emptyList(), 10L, ExtendToken.Seq(6L)),
      13_000L,
    )
    assertEquals(active, stale.snapshot)
    assertTrue(stale.effects.isEmpty())
  }

  @Test
  fun independentExternalActivityResetsLimitAndCancelsOldCapture() {
    val held =
      ready(
        context = EngineContext(holdStartUptime = 100L, forcedYieldPending = true, lastExternalActivityUptime = 10L),
        state = EngineState.Yielded(YieldReason.MaxHold),
      )
    val touched = EngineReducer.reduce(
      held,
      EngineEvent.DeadlineUpdated(deadline.copy(lastExternalActivityUptime = 500L)),
      500L,
    )
    assertFalse(touched.snapshot.context.forcedYieldPending)
    assertEquals(null, touched.snapshot.context.holdStartUptime)
    assertTrue(EngineEffect.CancelCapture in touched.effects)
    assertTrue(EngineEffect.Release in touched.effects)
    assertIs<EngineState.Armed>(touched.snapshot.state)
  }

  @Test
  fun firstExtendSchedulesLimitAndOldWakeCannotStartNewWindow() {
    val extending = EngineReducer.reduce(
      capturing(),
      EngineEvent.CaptureFinished(Attention.Looking, emptyList(), 25L),
      13_000L,
    ).snapshot
    val done = EngineReducer.reduce(extending, EngineEvent.ExtendFinished(ExtendResult.Done), 13_001L)
    assertEquals(
      EngineEffect.ScheduleHoldLimit(13_001L, 1_813_001L),
      done.effects.filterIsInstance<EngineEffect.ScheduleHoldLimit>().single(),
    )
    val armed = EngineReducer.reduce(ready(), EngineEvent.DeadlineUpdated(deadline), 0L).snapshot
    assertEquals(armed, EngineReducer.reduce(armed, EngineEvent.ScheduledWakeFired(11_999L), 12_000L).snapshot)
  }

  @Test
  fun screenOffReleasesAndStopsCapture() {
    val transition = EngineReducer.reduce(capturing(), EngineEvent.ScreenOff, 13_000L)
    assertEquals(EngineState.ScreenOff, transition.snapshot.state)
    assertTrue(transition.effects.any { it is EngineEffect.CancelCapture })
    assertTrue(transition.effects.any { it is EngineEffect.Release })
  }

  @Test
  fun switchingBackendDuringCaptureCannotExtend() {
    val transition = EngineReducer.reduce(capturing(), EngineEvent.BackendSelected(BackendId.Shizuku), 13_000L)
    assertTrue(transition.effects.none { it is EngineEffect.Extend })
    assertTrue(transition.effects.any { it is EngineEffect.Release })
    assertIs<EngineState.Yielded>(transition.snapshot.state)
  }

  @Test
  fun staleExtendIsYieldedAndNeverMarkedExtended() {
    val extending = EngineReducer.reduce(
      capturing(),
      EngineEvent.CaptureFinished(Attention.Looking, emptyList(), 500L),
      13_000L,
    ).snapshot
    val transition = EngineReducer.reduce(extending, EngineEvent.ExtendFinished(ExtendResult.Stale), 13_050L)
    assertEquals(EngineState.Yielded(YieldReason.ExtendFailed), transition.snapshot.state)
    val record = transition.effects.filterIsInstance<EngineEffect.Record>().single().record
    assertFalse(record.extended)
    assertEquals(DecisionReason.StaleExtend, record.reason)
  }

  @Test
  fun cameraAbortNotifiesWithoutExtending() {
    val transition = EngineReducer.reduce(
      capturing(),
      EngineEvent.CaptureAborted(AbortReason.CameraInUse),
      13_000L,
    )
    assertTrue(transition.effects.any { it == EngineEffect.Notify(Alert.CameraUnavailable) })
    assertTrue(transition.effects.none { it is EngineEffect.Extend })
  }

  @Test
  fun missingCameraPermissionNotifiesWhenBackendSelected() {
    val snapshot = ready().copy(cameraPermissionGranted = false)
    val transition = EngineReducer.reduce(snapshot, EngineEvent.BackendSelected(BackendId.Accessibility), 0L)
    assertEquals(EngineState.Disabled, transition.snapshot.state)
    assertTrue(transition.effects.any { it == EngineEffect.Notify(Alert.CameraPermissionLost) })
  }

  @Test
  fun smallOrZeroLeadBackoffNeverIncreasesConfiguredLead() {
    val twoSecondLead = ready(
      config = GazeConfig(enabled = true, leadMillis = 2_000L),
      context = EngineContext(lookingStreak = 2),
    )
    val armedTwo = EngineReducer.reduce(twoSecondLead, EngineEvent.DeadlineUpdated(deadline), 0L).snapshot
    assertEquals(17_500L, assertIs<EngineState.Armed>(armedTwo.state).wakeAt)

    val zeroLead = ready(
      config = GazeConfig(enabled = true, leadMillis = 0L),
      context = EngineContext(lookingStreak = 2),
    )
    val armedZero = EngineReducer.reduce(
      zeroLead,
      EngineEvent.DeadlineUpdated(deadline.copy(screenDimAtUptime = 15_000L)),
      0L,
    ).snapshot
    assertEquals(15_000L, assertIs<EngineState.Armed>(armedZero.state).wakeAt)
  }

  @Test
  fun unlimitedMaxHoldDoesNotScheduleOrTriggerHoldLimit() {
    val config = GazeConfig(enabled = true, maxHoldMinutes = 0)
    val extending = EngineReducer.reduce(
      capturing(ready(config = config)),
      EngineEvent.CaptureFinished(Attention.Looking, emptyList(), 25L),
      13_000L,
    ).snapshot
    val done = EngineReducer.reduce(extending, EngineEvent.ExtendFinished(ExtendResult.Done), 13_001L)
    assertTrue(done.effects.none { it is EngineEffect.ScheduleHoldLimit })
    assertFalse(done.snapshot.context.forcedYieldPending)

    val longHeld = ready(
      config = config,
      context = EngineContext(holdStartUptime = 100L, lookingStreak = 5),
      state = EngineState.Gating(deadline),
    )
    val gated = EngineReducer.reduce(longHeld, EngineEvent.GateResult(GateDecision.Proceed), 99_999_999L)
    assertIs<EngineState.Capturing>(gated.snapshot.state)
    val timerIgnored = EngineReducer.reduce(gated.snapshot, EngineEvent.HoldLimitReached(100L), 99_999_999L)
    assertIs<EngineState.Capturing>(timerIgnored.snapshot.state)
  }

  @Test
  fun backendRecoveryAndExtendClearStaleBackendAlerts() {
    val lost = EngineReducer.reduce(ready(), EngineEvent.BackendSelected(null), 100L)
    assertTrue(EngineEffect.Notify(Alert.BackendUnavailable) in lost.effects)

    val recovered = EngineReducer.reduce(lost.snapshot, EngineEvent.BackendSelected(BackendId.Shizuku), 200L)
    assertTrue(EngineEffect.ClearAlert(Alert.BackendUnavailable) in recovered.effects)
    assertTrue(EngineEffect.ClearAlert(Alert.BackendFailed) in recovered.effects)

    val extending = EngineReducer.reduce(
      capturing(recovered.snapshot),
      EngineEvent.CaptureFinished(Attention.Looking, emptyList(), 20L),
      13_000L,
    ).snapshot
    val done = EngineReducer.reduce(extending, EngineEvent.ExtendFinished(ExtendResult.Done), 13_050L)
    assertTrue(EngineEffect.ClearAlert(Alert.BackendUnavailable) in done.effects)
    assertTrue(EngineEffect.ClearAlert(Alert.BackendFailed) in done.effects)
    assertTrue(EngineEffect.ClearAlert(Alert.CameraUnavailable) in done.effects)
    assertTrue(EngineEffect.ClearAlert(Alert.CameraPermissionLost) in done.effects)
  }

  @Test
  fun disablingClearsAlertsInsteadOfNotifyingBackendUnavailableWhenBackendNull() {
    val noBackend = ready().copy(backend = null, state = EngineState.Disabled)
    val transition = EngineReducer.reduce(
      noBackend,
      EngineEvent.ConfigChanged(GazeConfig(enabled = false)),
      100L,
    )
    assertTrue(transition.effects.none { it is EngineEffect.Notify })
    assertTrue(EngineEffect.ClearAlert(Alert.BackendUnavailable) in transition.effects)
    assertTrue(EngineEffect.ClearAlert(Alert.BackendFailed) in transition.effects)
  }

  @Test
  fun normalCaptureClearsCameraAlerts() {
    val result = EngineReducer.reduce(
      capturing(),
      EngineEvent.CaptureFinished(Attention.Away, emptyList(), 50L),
      13_000L,
    )
    assertTrue(EngineEffect.ClearAlert(Alert.CameraUnavailable) in result.effects)
    assertTrue(EngineEffect.ClearAlert(Alert.CameraPermissionLost) in result.effects)
  }

  @Test
  fun backendSwitchingDisablesAndCancelsRoundWithoutAlertAndRejectsLateCapture() {
    val round = capturing()
    val switching = EngineReducer.reduce(round, EngineEvent.BackendSwitching, 13_000L)
    assertEquals(EngineState.Disabled, switching.snapshot.state)
    assertTrue(EngineEffect.CancelCapture in switching.effects)
    assertTrue(EngineEffect.CancelWake in switching.effects)
    assertTrue(EngineEffect.CancelHoldLimit in switching.effects)
    assertTrue(switching.effects.none { it is EngineEffect.Notify || it is EngineEffect.Extend })

    // 旧检测轮次的迟到结果不得再产生 Extend 或切换到无效扩展流程。
    val late = EngineReducer.reduce(
      switching.snapshot,
      EngineEvent.CaptureFinished(Attention.Looking, emptyList(), 50L),
      13_050L,
    )
    assertEquals(EngineState.Disabled, late.snapshot.state)
    assertTrue(late.effects.isEmpty())
  }

  @Test
  fun chargingHoldExemptionSkipsLimitAndPreservesAwayAndUnknownYields() {
    val config = GazeConfig(enabled = true, maxHoldMinutes = 10, unlimitedHoldWhileCharging = true)
    val extending = EngineReducer.reduce(
      capturing(ready(context = EngineContext(powerConnection = PowerConnectionState.Connected), config = config)),
      EngineEvent.CaptureFinished(Attention.Looking, emptyList(), 25L),
      13_000L,
    ).snapshot
    val done = EngineReducer.reduce(extending, EngineEvent.ExtendFinished(ExtendResult.Done), 13_001L)
    assertEquals(null, done.snapshot.context.holdStartUptime)
    assertFalse(done.snapshot.context.forcedYieldPending)
    assertTrue(done.effects.none { it is EngineEffect.ScheduleHoldLimit })

    val gated = EngineReducer.reduce(
      done.snapshot.copy(state = EngineState.Gating(deadline)),
      EngineEvent.GateResult(GateDecision.Proceed, powerConnection = PowerConnectionState.Connected),
      99_999_999L,
    )
    assertIs<EngineState.Capturing>(gated.snapshot.state)

    val ignoredTimer = EngineReducer.reduce(gated.snapshot, EngineEvent.HoldLimitReached(13_001L), 99_999_999L)
    assertIs<EngineState.Capturing>(ignoredTimer.snapshot.state)

    val away = EngineReducer.reduce(
      gated.snapshot,
      EngineEvent.CaptureFinished(Attention.Away, emptyList(), 30L),
      100_000_030L,
    )
    assertEquals(EngineState.Yielded(YieldReason.NotLooking(Attention.Away)), away.snapshot.state)
    assertTrue(away.effects.none { it is EngineEffect.Extend })
    assertTrue(EngineEffect.Release in away.effects)

    val unknown = EngineReducer.reduce(
      capturing(ready(context = EngineContext(powerConnection = PowerConnectionState.Connected), config = config)),
      EngineEvent.CaptureFinished(Attention.Unknown, emptyList(), 30L),
      100_000_100L,
    )
    assertEquals(EngineState.Yielded(YieldReason.NotLooking(Attention.Unknown)), unknown.snapshot.state)
    assertTrue(unknown.effects.none { it is EngineEffect.Extend })
    assertTrue(EngineEffect.Release in unknown.effects)
  }

  @Test
  fun pluggingInClearsActiveTimerAndUnlocksMaxHold() {
    val config = GazeConfig(enabled = true, maxHoldMinutes = 10, unlimitedHoldWhileCharging = true)
    val active = ready(
      context = EngineContext(holdStartUptime = 1_000L, powerConnection = PowerConnectionState.Disconnected),
      config = config,
    )
    val plugged = EngineReducer.reduce(
      active,
      EngineEvent.ChargingChanged(PowerConnectionState.Connected, powerEpoch = 1L),
      500_000L,
    )
    assertTrue(plugged.snapshot.context.isCharging)
    assertEquals(null, plugged.snapshot.context.holdStartUptime)
    assertFalse(plugged.snapshot.context.forcedYieldPending)
    assertTrue(EngineEffect.CancelHoldLimit in plugged.effects)
    val staleTimer = EngineReducer.reduce(plugged.snapshot, EngineEvent.HoldLimitReached(1_000L), 601_000L)
    assertEquals(plugged.snapshot, staleTimer.snapshot)

    val locked = ready(
      state = EngineState.Yielded(YieldReason.MaxHold),
      context = EngineContext(
        holdStartUptime = 1_000L,
        forcedYieldPending = true,
        powerConnection = PowerConnectionState.Disconnected,
      ),
      config = config,
    )
    val unlocked = EngineReducer.reduce(
      locked,
      EngineEvent.ChargingChanged(PowerConnectionState.Connected, powerEpoch = 1L),
      700_000L,
    )
    assertEquals(EngineState.Yielded(YieldReason.WaitingDeadline), unlocked.snapshot.state)
    assertEquals(null, unlocked.snapshot.context.holdStartUptime)
    assertFalse(unlocked.snapshot.context.forcedYieldPending)
    assertTrue(EngineEffect.CancelHoldLimit in unlocked.effects)
    val nextWindow = EngineReducer.reduce(unlocked.snapshot, EngineEvent.DeadlineUpdated(deadline), 0L)
    assertIs<EngineState.Armed>(nextWindow.snapshot.state)

    val lockedChargingDisabled = ready(
      state = EngineState.Yielded(YieldReason.MaxHold),
      context = EngineContext(
        holdStartUptime = 1_000L,
        forcedYieldPending = true,
        powerConnection = PowerConnectionState.Connected,
      ),
      config = config.copy(unlimitedHoldWhileCharging = false),
    )
    val unlockedByConfig = EngineReducer.reduce(lockedChargingDisabled, EngineEvent.ConfigChanged(config), 700_500L)
    assertEquals(EngineState.Yielded(YieldReason.WaitingDeadline), unlockedByConfig.snapshot.state)
    assertFalse(unlockedByConfig.snapshot.context.forcedYieldPending)
    assertTrue(EngineEffect.CancelHoldLimit in unlockedByConfig.effects)

    val gatedPluggedIn = EngineReducer.reduce(
      ready(
        state = EngineState.Gating(deadline),
        context = EngineContext(
          holdStartUptime = 1_000L,
          forcedYieldPending = true,
          powerConnection = PowerConnectionState.Disconnected,
        ),
        config = config,
      ),
      EngineEvent.GateResult(GateDecision.Proceed, powerConnection = PowerConnectionState.Connected),
      701_000L,
    )
    assertIs<EngineState.Capturing>(gatedPluggedIn.snapshot.state)
    assertTrue(gatedPluggedIn.snapshot.context.isCharging)
    assertEquals(null, gatedPluggedIn.snapshot.context.holdStartUptime)
    assertFalse(gatedPluggedIn.snapshot.context.forcedYieldPending)
    assertTrue(EngineEffect.CancelHoldLimit in gatedPluggedIn.effects)
    assertTrue(gatedPluggedIn.effects.any { it is EngineEffect.StartCapture })
  }

  @Test
  fun unpluggingRestartsFullHoldLimitWithoutCountingChargingTime() {
    val config = GazeConfig(enabled = true, maxHoldMinutes = 10, unlimitedHoldWhileCharging = true)
    val chargedExtend = EngineReducer.reduce(
      capturing(ready(context = EngineContext(powerConnection = PowerConnectionState.Connected), config = config)),
      EngineEvent.CaptureFinished(Attention.Looking, emptyList(), 20L),
      13_000L,
    ).snapshot.let {
      EngineReducer.reduce(it, EngineEvent.ExtendFinished(ExtendResult.Done), 13_050L).snapshot
    }
    assertEquals(null, chargedExtend.context.holdStartUptime)

    val unplugged = EngineReducer.reduce(
      chargedExtend,
      EngineEvent.ChargingChanged(PowerConnectionState.Disconnected, powerEpoch = 1L),
      3_600_000L,
    ).snapshot
    assertFalse(unplugged.context.isCharging)
    assertEquals(null, unplugged.context.holdStartUptime)

    val nextExtendReady = EngineReducer.reduce(
      capturing(unplugged),
      EngineEvent.CaptureFinished(Attention.Looking, emptyList(), 20L),
      3_613_000L,
    ).snapshot
    val firstUnpluggedDone = EngineReducer.reduce(
      nextExtendReady,
      EngineEvent.ExtendFinished(ExtendResult.Done),
      3_613_050L,
    )
    assertEquals(3_613_050L, firstUnpluggedDone.snapshot.context.holdStartUptime)
    assertTrue(
      EngineEffect.ScheduleHoldLimit(3_613_050L, 3_613_050L + 600_000L) in firstUnpluggedDone.effects,
    )

    val expired = EngineReducer.reduce(
      firstUnpluggedDone.snapshot,
      EngineEvent.HoldLimitReached(3_613_050L),
      4_213_050L,
    )
    assertEquals(EngineState.Yielded(YieldReason.MaxHold), expired.snapshot.state)
    assertTrue(EngineEffect.ForceRelease in expired.effects)

    // 即使未先收到广播，门控轮次检测到拔电同样立即同步 powerConnection 并自后续首次 Extend 重新计时。
    val gateUnplugged = EngineReducer.reduce(
      chargedExtend.copy(state = EngineState.Gating(deadline)),
      EngineEvent.GateResult(GateDecision.Proceed, powerConnection = PowerConnectionState.Disconnected),
      3_620_000L,
    )
    assertIs<EngineState.Capturing>(gateUnplugged.snapshot.state)
    assertFalse(gateUnplugged.snapshot.context.isCharging)
    val gateUnpluggedDone = EngineReducer.reduce(
      EngineReducer.reduce(
        gateUnplugged.snapshot,
        EngineEvent.CaptureFinished(Attention.Looking, emptyList(), 20L),
        3_620_500L,
      ).snapshot,
      EngineEvent.ExtendFinished(ExtendResult.Done),
      3_620_550L,
    )
    assertEquals(3_620_550L, gateUnpluggedDone.snapshot.context.holdStartUptime)
    assertTrue(
      EngineEffect.ScheduleHoldLimit(3_620_550L, 3_620_550L + 600_000L) in gateUnpluggedDone.effects,
    )
  }

  @Test
  fun chargingStateSurvivesScreenOffAndScreenOn() {
    val start = ready(
      context = EngineContext(
        powerConnection = PowerConnectionState.Connected,
        powerEpoch = 3L,
        darkUnknownStreak = 1,
        holdStartUptime = 100L,
      ),
    )
    val off = EngineReducer.reduce(start, EngineEvent.ScreenOff, 2_000L).snapshot
    assertTrue(off.context.isCharging)
    assertEquals(3L, off.context.powerEpoch)
    assertEquals(1, off.context.darkUnknownStreak)
    assertEquals(null, off.context.holdStartUptime)

    val on = EngineReducer.reduce(off, EngineEvent.ScreenOn, 3_000L).snapshot
    assertTrue(on.context.isCharging)
    assertEquals(3L, on.context.powerEpoch)
  }

  @Test
  fun exemptionClearsPendingMaxHoldAcrossDisabledBackendRecoveryAndDeadlineUpdated() {
    val config = GazeConfig(enabled = true, maxHoldMinutes = 10, unlimitedHoldWhileCharging = false)
    val lockedWhileCharging = ready(
      state = EngineState.Yielded(YieldReason.MaxHold),
      context = EngineContext(
        holdStartUptime = 1_000L,
        forcedYieldPending = true,
        powerConnection = PowerConnectionState.Connected,
      ),
      config = config,
    )
    // 路径 1：在无后端禁用期间满足充电豁免，恢复后端后首轮 DeadlineUpdated 不得误锁 MaxHold。
    val noBackend = EngineReducer.reduce(lockedWhileCharging, EngineEvent.BackendSelected(null), 50_000L).snapshot
    assertEquals(EngineState.Disabled, noBackend.state)
    val exemptWhileDisabled = EngineReducer.reduce(
      noBackend,
      EngineEvent.ConfigChanged(config.copy(unlimitedHoldWhileCharging = true)),
      50_100L,
    )
    assertEquals(null, exemptWhileDisabled.snapshot.context.holdStartUptime)
    assertFalse(exemptWhileDisabled.snapshot.context.forcedYieldPending)
    val recovered = EngineReducer.reduce(
      exemptWhileDisabled.snapshot,
      EngineEvent.BackendSelected(BackendId.Shizuku),
      50_200L,
    ).snapshot
    val afterRecoveryDeadline = EngineReducer.reduce(recovered, EngineEvent.DeadlineUpdated(deadline), 0L)
    assertIs<EngineState.Armed>(afterRecoveryDeadline.snapshot.state)

    // 路径 2：deadlineUpdated 入口直遇 forcedYieldPending 且当前豁免时，清理待锁定状态并正常预约。
    val directPendingWhileExempt = ready(
      state = EngineState.Yielded(YieldReason.WaitingDeadline),
      context = EngineContext(
        holdStartUptime = 1_000L,
        forcedYieldPending = true,
        powerConnection = PowerConnectionState.Connected,
      ),
      config = config.copy(unlimitedHoldWhileCharging = true),
    )
    val directDeadline = EngineReducer.reduce(directPendingWhileExempt, EngineEvent.DeadlineUpdated(deadline), 0L)
    assertFalse(directDeadline.snapshot.context.forcedYieldPending)
    assertEquals(null, directDeadline.snapshot.context.holdStartUptime)
    assertTrue(EngineEffect.CancelHoldLimit in directDeadline.effects)
    assertIs<EngineState.Armed>(directDeadline.snapshot.state)

    // 路径 3：未满足豁免时，后端闪断恢复仍保守维持 MaxHold 约束，不因重连绕过一次熄屏。
    val unexemptLocked = ready(
      state = EngineState.Yielded(YieldReason.MaxHold),
      context = EngineContext(
        holdStartUptime = 1_000L,
        forcedYieldPending = true,
        powerConnection = PowerConnectionState.Disconnected,
      ),
      config = config,
    )
    val droppedUnexempt = EngineReducer.reduce(unexemptLocked, EngineEvent.BackendSelected(null), 60_000L).snapshot
    val reconnectedUnexempt = EngineReducer.reduce(
      droppedUnexempt,
      EngineEvent.BackendSelected(BackendId.Shizuku),
      60_100L,
    ).snapshot
    val stillLocked = EngineReducer.reduce(reconnectedUnexempt, EngineEvent.DeadlineUpdated(deadline), 0L)
    assertEquals(EngineState.Yielded(YieldReason.MaxHold), stillLocked.snapshot.state)
    assertTrue(stillLocked.snapshot.context.forcedYieldPending)
  }

  @Test
  fun gateAndCaptureRecordsCarryTimingsFallbackBatteryAndMaxHoldTelemetry() {
    val armed = EngineReducer.reduce(ready(), EngineEvent.DeadlineUpdated(deadline), 0L).snapshot
    val gating = EngineReducer.reduce(
      armed,
      EngineEvent.ScheduledWakeFired((armed.state as EngineState.Armed).wakeAt),
      12_000L,
    ).snapshot

    val gateSkipped = EngineReducer.reduce(
      gating,
      EngineEvent.GateResult(
        result = GateDecision.Skip(SkipReason.PowerSaveMode),
        foregroundPackage = "demo.app",
        powerConnection = PowerConnectionState.Disconnected,
        batteryPercent = 42,
        powerSaveMode = true,
      ),
      12_100L,
    )
    val skipRecord = gateSkipped.effects.filterIsInstance<EngineEffect.Record>().single().record
    assertEquals(DiagnosticReason.GatePowerSaveMode, skipRecord.diagnosticReason)
    assertFalse(skipRecord.attemptedCamera)
    assertEquals(42, skipRecord.batteryPercent)
    assertEquals(false, skipRecord.isCharging)
    assertEquals(PowerConnectionState.Disconnected, skipRecord.powerConnection)
    assertEquals(true, skipRecord.powerSaveMode)
    assertFalse(skipRecord.inMaxHoldLimit)

    val captureState = EngineReducer.reduce(
      gating,
      EngineEvent.GateResult(
        result = GateDecision.Proceed,
        foregroundPackage = "demo.app",
        powerConnection = PowerConnectionState.Connected,
        batteryPercent = 88,
        powerSaveMode = false,
      ),
      12_100L,
    ).snapshot
    val extending = EngineReducer.reduce(
      captureState,
      EngineEvent.CaptureFinished(
        attention = Attention.Looking,
        frames = listOf(
          FrameVerdict.NotLooking(FrameVerdict.Reason.EyesClosed),
          FrameVerdict.Looking,
          FrameVerdict.Looking,
        ),
        latencyMs = 740L,
        token = deadline.token,
        cameraOpenMs = 390L,
        inferenceMs = 84L,
        fastFallback = true,
      ),
      12_840L,
    ).snapshot
    val extended = EngineReducer.reduce(
      extending,
      EngineEvent.ExtendFinished(ExtendResult.Done, deadline.token),
      12_900L,
    )
    val extendRecord = extended.effects.filterIsInstance<EngineEffect.Record>().single().record
    assertEquals(DiagnosticReason.NormalExtended, extendRecord.diagnosticReason)
    assertTrue(extendRecord.attemptedCamera)
    assertEquals(740L, extendRecord.latencyMs)
    assertEquals(390L, extendRecord.cameraOpenMs)
    assertEquals(84L, extendRecord.inferenceMs)
    assertTrue(extendRecord.retriedFastFallback)
    assertEquals(88, extendRecord.batteryPercent)
    assertEquals(true, extendRecord.isCharging)
    assertEquals(PowerConnectionState.Connected, extendRecord.powerConnection)
    assertEquals(false, extendRecord.powerSaveMode)
    assertEquals(deadline.screenOffAtUptime, extendRecord.deadlineScreenOffAtUptime)

    // Reaching max hold marks inMaxHoldLimit = true and yields without Extend.
    val hitMaxHold = EngineReducer.reduce(
      extended.snapshot.copy(
        config = extended.snapshot.config.copy(maxHoldMinutes = 1, unlimitedHoldWhileCharging = false),
      ),
      EngineEvent.HoldLimitReached(startUptime = 12_900L),
      72_900L,
    )
    val maxHoldRecord = hitMaxHold.effects.filterIsInstance<EngineEffect.Record>().single().record
    assertEquals(DiagnosticReason.RuntimeMaxHold, maxHoldRecord.diagnosticReason)
    assertTrue(maxHoldRecord.inMaxHoldLimit)
    assertFalse(maxHoldRecord.attemptedCamera)
    assertTrue(hitMaxHold.effects.none { it is EngineEffect.Extend })
  }

  @Test
  fun staleGateResultCannotOverwriteNewerUnplugChargingChangedEvent() {
    val config = GazeConfig(enabled = true, maxHoldMinutes = 10, unlimitedHoldWhileCharging = true)
    // 门控启动时（epoch=1）设备仍在接电，传感器等待中途用户拔电触发 ChargingChanged(Disconnected, epoch=2)。
    val gating = ready(
      state = EngineState.Gating(deadline),
      context = EngineContext(
        holdStartUptime = 1_000L,
        forcedYieldPending = true,
        powerConnection = PowerConnectionState.Connected,
        powerEpoch = 1L,
      ),
      config = config,
    )
    val unplugged = EngineReducer.reduce(
      gating,
      EngineEvent.ChargingChanged(PowerConnectionState.Disconnected, powerEpoch = 2L),
      12_050L,
    ).snapshot
    assertEquals(PowerConnectionState.Disconnected, unplugged.context.powerConnection)
    assertEquals(2L, unplugged.context.powerEpoch)

    // 旧代次（epoch=1）GateResult(Connected) 到达时绝不能覆盖拔电态，也不得解除 MaxHold。
    val afterStaleGate = EngineReducer.reduce(
      unplugged,
      EngineEvent.GateResult(
        result = GateDecision.Proceed,
        deadline = deadline,
        powerConnection = PowerConnectionState.Connected,
        powerEpoch = 1L,
      ),
      12_500L,
    )
    assertEquals(PowerConnectionState.Disconnected, afterStaleGate.snapshot.context.powerConnection)
    assertFalse(afterStaleGate.snapshot.context.isCharging)
    assertEquals(EngineState.Yielded(YieldReason.MaxHold), afterStaleGate.snapshot.state)
    assertTrue(EngineEffect.ForceRelease in afterStaleGate.effects)

    // Unknown 电源态绝不豁免 MaxHold。
    val unknownPower = ready(
      state = EngineState.Gating(deadline),
      context = EngineContext(
        holdStartUptime = 1_000L,
        forcedYieldPending = true,
        powerConnection = PowerConnectionState.Unknown,
        powerEpoch = 3L,
      ),
      config = config,
    )
    val unknownResult = EngineReducer.reduce(
      unknownPower,
      EngineEvent.GateResult(
        result = GateDecision.Proceed,
        deadline = deadline,
        powerConnection = PowerConnectionState.Unknown,
        powerEpoch = 3L,
      ),
      12_600L,
    )
    assertEquals(EngineState.Yielded(YieldReason.MaxHold), unknownResult.snapshot.state)
    assertTrue(EngineEffect.ForceRelease in unknownResult.effects)
  }

  @Test
  fun holdLimitReachedNeverEscapesDisabledState() {
    val activeDeadline = TimeoutDeadline(30_000L, ExtendToken.Seq(42L), "demo.app")
    val base = ready(
      state = EngineState.Armed(activeDeadline, wakeAt = 22_000L),
      context = EngineContext(holdStartUptime = 1_000L, powerConnection = PowerConnectionState.Disconnected),
    )

    val disabledCases = listOf(
      EngineReducer.reduce(base, EngineEvent.CameraPermissionLost, 10_000L).snapshot,
      EngineReducer.reduce(base, EngineEvent.BackendSwitching, 10_000L).snapshot,
      EngineReducer.reduce(base, EngineEvent.ConfigChanged(base.config.copy(enabled = false)), 10_000L).snapshot,
    )

    for (disabledSnapshot in disabledCases) {
      assertEquals(EngineState.Disabled, disabledSnapshot.state)
      val afterHoldLimit = EngineReducer.reduce(
        disabledSnapshot,
        EngineEvent.HoldLimitReached(startUptime = 1_000L),
        10_100L,
      )
      assertEquals(EngineState.Disabled, afterHoldLimit.snapshot.state)
      assertFalse(EngineEffect.ForceRelease in afterHoldLimit.effects)

      val afterUserTouch = EngineReducer.reduce(
        afterHoldLimit.snapshot,
        EngineEvent.UserActivity(uptime = 10_200L),
        10_200L,
      )
      assertEquals(EngineState.Disabled, afterUserTouch.snapshot.state)

      val afterDeadline = EngineReducer.reduce(
        afterUserTouch.snapshot,
        EngineEvent.DeadlineUpdated(activeDeadline.copy(token = ExtendToken.Seq(43L), screenOffAtUptime = 40_000L)),
        10_300L,
      )
      assertEquals(EngineState.Disabled, afterDeadline.snapshot.state)
      assertTrue(afterDeadline.effects.none { it is EngineEffect.ScheduleWake || it is EngineEffect.RunGates })
    }
  }

  @Test
  fun userActivityWhileDisabledClearsPendingMaxHoldBeforeRecovery() {
    val activeDeadline = TimeoutDeadline(30_000L, ExtendToken.Seq(50L), "demo.app")
    val config = GazeConfig(enabled = true, maxHoldMinutes = 10, unlimitedHoldWhileCharging = false)

    // 路径 A：后端切换进入 Disabled 后收到迟到 HoldLimitReached，期间用户触摸重置，恢复后首个 DeadlineUpdated 不得误锁 MaxHold。
    val switching = EngineReducer.reduce(
      ready(
        state = EngineState.Armed(activeDeadline, wakeAt = 22_000L),
        context = EngineContext(
          holdStartUptime = 1_000L,
          lookingStreak = 2,
          powerConnection = PowerConnectionState.Disconnected,
        ),
        config = config,
      ),
      EngineEvent.BackendSwitching,
      10_000L,
    ).snapshot
    val lateHold = EngineReducer.reduce(
      switching,
      EngineEvent.HoldLimitReached(startUptime = 1_000L),
      10_100L,
    ).snapshot
    assertTrue(lateHold.context.forcedYieldPending)

    val touchedWhileDisabled = EngineReducer.reduce(
      lateHold,
      EngineEvent.UserActivity(uptime = 10_200L),
      10_200L,
    ).snapshot
    assertEquals(EngineState.Disabled, touchedWhileDisabled.state)
    assertEquals(null, touchedWhileDisabled.context.holdStartUptime)
    assertFalse(touchedWhileDisabled.context.forcedYieldPending)
    assertEquals(0, touchedWhileDisabled.context.lookingStreak)

    val recovered = EngineReducer.reduce(
      touchedWhileDisabled,
      EngineEvent.BackendSelected(BackendId.Lsposed),
      10_300L,
    ).snapshot
    for (externalActivity in listOf(null, 10_200L)) {
      val nextDeadline = activeDeadline.copy(
        screenOffAtUptime = 40_000L,
        token = ExtendToken.Seq(51L),
        lastExternalActivityUptime = externalActivity,
      )
      val afterDeadline = EngineReducer.reduce(recovered, EngineEvent.DeadlineUpdated(nextDeadline), 10_400L)
      assertIs<EngineState.Armed>(afterDeadline.snapshot.state)
      assertFalse(afterDeadline.snapshot.context.forcedYieldPending)
      assertTrue(EngineEffect.ForceRelease !in afterDeadline.effects)
    }

    // 路径 B：已处于 MaxHold 锁定时后端闪断进入 Disabled，期间用户触摸后恢复也不得残留 MaxHold。
    val locked = ready(
      state = EngineState.Yielded(YieldReason.MaxHold),
      context = EngineContext(
        holdStartUptime = 1_000L,
        forcedYieldPending = true,
        powerConnection = PowerConnectionState.Disconnected,
      ),
      config = config,
    )
    val dropped = EngineReducer.reduce(locked, EngineEvent.BackendSelected(null), 20_000L).snapshot
    val touchedDuringDrop = EngineReducer.reduce(dropped, EngineEvent.UserActivity(20_100L), 20_100L).snapshot
    val reconnected = EngineReducer.reduce(
      touchedDuringDrop,
      EngineEvent.BackendSelected(BackendId.Shizuku),
      20_200L,
    ).snapshot
    val resumed = EngineReducer.reduce(
      reconnected,
      EngineEvent.DeadlineUpdated(activeDeadline.copy(screenOffAtUptime = 50_000L, token = ExtendToken.Seq(52L))),
      20_300L,
    )
    assertIs<EngineState.Armed>(resumed.snapshot.state)
    assertFalse(resumed.snapshot.context.forcedYieldPending)

    // 反例守卫：禁用态收到迟到 HoldLimitReached 但未发生用户活动时，恢复后仍须保守触发 MaxHold。
    val recoveredWithoutTouch = EngineReducer.reduce(
      lateHold,
      EngineEvent.BackendSelected(BackendId.Shizuku),
      10_300L,
    ).snapshot
    val stillMaxHold = EngineReducer.reduce(
      recoveredWithoutTouch,
      EngineEvent.DeadlineUpdated(activeDeadline.copy(screenOffAtUptime = 40_000L, token = ExtendToken.Seq(53L))),
      10_400L,
    )
    assertEquals(EngineState.Yielded(YieldReason.MaxHold), stillMaxHold.snapshot.state)
    assertTrue(stillMaxHold.snapshot.context.forcedYieldPending)
    assertTrue(EngineEffect.ForceRelease in stillMaxHold.effects)
  }
}
