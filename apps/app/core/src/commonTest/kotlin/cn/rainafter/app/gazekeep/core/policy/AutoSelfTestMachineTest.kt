package cn.rainafter.app.gazekeep.core.policy

import cn.rainafter.app.gazekeep.core.engine.AbortReason
import cn.rainafter.app.gazekeep.core.model.Attention
import cn.rainafter.app.gazekeep.core.model.FrameVerdict
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class AutoSelfTestMachineTest {
  @Test
  fun oneTapAdvancesLookingToBufferThenAwayWithNoFaceRule() {
    var state = AutoSelfTestSnapshot()
    assertEquals(AutoCameraPhase.Idle, state.phase)
    assertFalse(state.running)

    state = AutoSelfTestMachine.start(state)
    assertEquals(AutoCameraPhase.CheckingLooking, state.phase)
    assertTrue(state.running)

    // 第 1 段正视通过后自动切入缓冲态，无需再点按钮。
    state = AutoSelfTestMachine.onWindowSample(
      state,
      CameraWindowSample(completed = true, attention = Attention.Looking),
      stageElapsedMs = 600L,
    )
    assertEquals(AutoCameraPhase.TransitionBuffer, state.phase)
    assertTrue(state.lookingPassed)
    assertTrue(state.running)

    // 缓冲结束自动切入第 2 段。
    state = AutoSelfTestMachine.enterAwayAfterBuffer(state)
    assertEquals(AutoCameraPhase.CheckingAway, state.phase)

    // ADR-1：第 2 段允许 NoFace 投票产出的 Attention.Away 通过。
    state = AutoSelfTestMachine.onWindowSample(
      state,
      CameraWindowSample(
        completed = true,
        attention = Attention.Away,
        frames = listOf(FrameVerdict.NotLooking(FrameVerdict.Reason.NoFace)),
      ),
      stageElapsedMs = 500L,
    )
    assertEquals(AutoCameraPhase.Passed, state.phase)
    assertTrue(state.complete)
    assertFalse(state.running)
  }

  @Test
  fun awayStageNeverAcceptsTooDarkMultipleFacesOrAborted() {
    var state = AutoSelfTestMachine.enterAwayAfterBuffer(
      AutoSelfTestMachine.onWindowSample(
        AutoSelfTestMachine.start(AutoSelfTestSnapshot()),
        CameraWindowSample(completed = true, attention = Attention.Looking),
        stageElapsedMs = 400L,
      ),
    )

    // 连续 2 窗暗光 → 提示 TooDark，绝不视作移开。
    state = AutoSelfTestMachine.onWindowSample(
      state,
      CameraWindowSample(
        completed = true,
        attention = Attention.Unknown,
        frames = listOf(FrameVerdict.NotLooking(FrameVerdict.Reason.TooDark)),
      ),
      stageElapsedMs = 1_500L,
    )
    assertEquals(AutoCameraPhase.CheckingAway, state.phase)
    assertNull(state.hint)

    state = AutoSelfTestMachine.onWindowSample(
      state,
      CameraWindowSample(
        completed = true,
        attention = Attention.Unknown,
        frames = listOf(FrameVerdict.NotLooking(FrameVerdict.Reason.TooDark)),
      ),
      stageElapsedMs = 3_200L,
    )
    assertEquals(CameraHintReason.TooDark, state.hint)
    assertFalse(state.awayPassed)

    // 第 3 窗被 Deadline 中止 → 耗尽第 2 段预算，但保留本次已通过的第 1 段！
    state = AutoSelfTestMachine.onWindowSample(
      state,
      CameraWindowSample(completed = false, attention = Attention.Unknown, abortReason = AbortReason.Deadline),
      stageElapsedMs = 5_000L,
    )
    assertEquals(AutoCameraPhase.Exhausted, state.phase)
    assertFalse(state.running)
    assertTrue(state.lookingPassed)
    assertFalse(state.awayPassed)

    // 点击「重试这一步」直接从第 2 段继续，无需重做第 1 段。
    val retried = AutoSelfTestMachine.start(state)
    assertEquals(AutoCameraPhase.CheckingAway, retried.phase)
    assertTrue(retried.lookingPassed)
  }

  @Test
  fun explicitCameraBlockingStopsImmediatelyOnFirstWindow() {
    val started = AutoSelfTestMachine.start(AutoSelfTestSnapshot())
    val inUse = AutoSelfTestMachine.onWindowSample(
      started,
      CameraWindowSample(completed = false, attention = Attention.Unknown, abortReason = AbortReason.CameraInUse),
      stageElapsedMs = 200L,
    )
    assertEquals(AutoCameraPhase.Blocked, inUse.phase)
    assertEquals(CameraBlockReason.CameraInUse, inUse.blockReason)
    assertFalse(inUse.running)

    val denied = AutoSelfTestMachine.onWindowSample(
      started,
      CameraWindowSample(completed = false, attention = Attention.Unknown, abortReason = AbortReason.PermissionLost),
      stageElapsedMs = 100L,
    )
    assertEquals(CameraBlockReason.PermissionDenied, denied.blockReason)

    val disabled = AutoSelfTestMachine.onWindowSample(
      started,
      CameraWindowSample(completed = false, attention = Attention.Unknown, abortReason = AbortReason.CameraDisabled),
      stageElapsedMs = 100L,
    )
    assertEquals(CameraBlockReason.CameraDisabled, disabled.blockReason)

    val error = AutoSelfTestMachine.onWindowSample(
      started,
      CameraWindowSample(completed = false, attention = Attention.Unknown, abortReason = AbortReason.Error),
      stageElapsedMs = 100L,
    )
    assertEquals(AutoCameraPhase.Blocked, error.phase)
    assertEquals(CameraBlockReason.CameraUnavailable, error.blockReason)
    assertFalse(error.running)
  }

  @Test
  fun lookingStageSurfacesFaceTooSmallAndEyesClosedHintsAfterTwoWindows() {
    var state = AutoSelfTestMachine.start(AutoSelfTestSnapshot())
    repeat(2) {
      state = AutoSelfTestMachine.onWindowSample(
        state,
        CameraWindowSample(
          completed = true,
          attention = Attention.Away,
          frames = listOf(FrameVerdict.NotLooking(FrameVerdict.Reason.FaceTooSmall)),
        ),
        stageElapsedMs = 1_200L * (it + 1),
      )
    }
    assertEquals(CameraHintReason.FaceTooSmall, state.hint)

    var eyesState = AutoSelfTestMachine.start(AutoSelfTestSnapshot())
    repeat(2) {
      eyesState = AutoSelfTestMachine.onWindowSample(
        eyesState,
        CameraWindowSample(
          completed = true,
          attention = Attention.Away,
          frames = listOf(FrameVerdict.NotLooking(FrameVerdict.Reason.EyesClosed)),
        ),
        stageElapsedMs = 1_200L * (it + 1),
      )
    }
    assertEquals(CameraHintReason.EyesClosed, eyesState.hint)
  }

  @Test
  fun twoConsecutiveLookingWindowsInAwayStageShowStillLookingHint() {
    var state = AutoSelfTestMachine.enterAwayAfterBuffer(
      AutoSelfTestMachine.onWindowSample(
        AutoSelfTestMachine.start(AutoSelfTestSnapshot()),
        CameraWindowSample(completed = true, attention = Attention.Looking),
        stageElapsedMs = 300L,
      ),
    )
    state = AutoSelfTestMachine.onWindowSample(
      state,
      CameraWindowSample(completed = true, attention = Attention.Looking),
      stageElapsedMs = 1_200L,
    )
    assertNull(state.hint)
    state = AutoSelfTestMachine.onWindowSample(
      state,
      CameraWindowSample(completed = true, attention = Attention.Looking),
      stageElapsedMs = 2_400L,
    )
    assertEquals(CameraHintReason.StillLooking, state.hint)
  }

  @Test
  fun continuousBudgetAllowsExtendedReactionTimeBeforeExhaustingAtBudgetLimit() {
    var state = AutoSelfTestMachine.enterAwayAfterBuffer(
      AutoSelfTestMachine.onWindowSample(
        AutoSelfTestMachine.start(AutoSelfTestSnapshot()),
        CameraWindowSample(completed = true, attention = Attention.Looking),
        stageElapsedMs = 400L,
      ),
    )
    repeat(6) { index ->
      state = AutoSelfTestMachine.onWindowSample(
        current = state,
        sample = CameraWindowSample(completed = true, attention = Attention.Looking),
        stageElapsedMs = 900L * (index + 1),
        maxWindows = Int.MAX_VALUE,
        stageBudgetMs = AutoSelfTestMachine.CONTINUOUS_STAGE_BUDGET_MS,
      )
      assertEquals(AutoCameraPhase.CheckingAway, state.phase)
      assertTrue(state.running)
    }

    // 超过连续引导单阶段时间上限后正常耗尽并释放相机，保留第 1 段已通过记录。
    val exhausted = AutoSelfTestMachine.onWindowSample(
      current = state,
      sample = CameraWindowSample(completed = true, attention = Attention.Looking),
      stageElapsedMs = AutoSelfTestMachine.CONTINUOUS_STAGE_BUDGET_MS,
      maxWindows = Int.MAX_VALUE,
      stageBudgetMs = AutoSelfTestMachine.CONTINUOUS_STAGE_BUDGET_MS,
    )
    assertEquals(AutoCameraPhase.Exhausted, exhausted.phase)
    assertFalse(exhausted.running)
    assertTrue(exhausted.lookingPassed)
  }

  @Test
  fun classifierErrorBlocksHonestlyInsteadOfSuggestingAdjustPose() {
    val started = AutoSelfTestMachine.start(AutoSelfTestSnapshot())
    val blocked = AutoSelfTestMachine.onWindowSample(
      started,
      CameraWindowSample(
        completed = true,
        attention = Attention.Unknown,
        frames = listOf(
          FrameVerdict.NotLooking(FrameVerdict.Reason.ClassifierError),
          FrameVerdict.NotLooking(FrameVerdict.Reason.ClassifierError),
        ),
      ),
      stageElapsedMs = 300L,
    )
    assertEquals(AutoCameraPhase.Blocked, blocked.phase)
    assertEquals(CameraBlockReason.CameraUnavailable, blocked.blockReason)
    assertFalse(blocked.running)
    assertNull(blocked.hint)
  }

  @Test
  fun awayStagePrioritizesStillLookingAndClearsStaleHintWhenReasonChanges() {
    var state = AutoSelfTestMachine.enterAwayAfterBuffer(
      AutoSelfTestMachine.onWindowSample(
        AutoSelfTestMachine.start(AutoSelfTestSnapshot()),
        CameraWindowSample(completed = true, attention = Attention.Looking),
        stageElapsedMs = 300L,
      ),
    )
    // 连续 2 窗暗光后用户开灯，第 3 窗投票结果已是 Looking（混入 1 帧 TooDark）且耗尽预算。
    repeat(2) { index ->
      state = AutoSelfTestMachine.onWindowSample(
        state,
        CameraWindowSample(
          completed = true,
          attention = Attention.Unknown,
          frames = listOf(FrameVerdict.NotLooking(FrameVerdict.Reason.TooDark)),
        ),
        stageElapsedMs = 1_000L * (index + 1),
      )
    }
    assertEquals(CameraHintReason.TooDark, state.hint)

    val exhausted = AutoSelfTestMachine.onWindowSample(
      state,
      CameraWindowSample(
        completed = true,
        attention = Attention.Looking,
        frames = listOf(
          FrameVerdict.NotLooking(FrameVerdict.Reason.TooDark),
          FrameVerdict.Looking,
          FrameVerdict.Looking,
        ),
      ),
      stageElapsedMs = 3_200L,
    )
    assertEquals(AutoCameraPhase.Exhausted, exhausted.phase)
    assertEquals(CameraHintReason.StillLooking, exhausted.hint)
  }
}
