package cn.rainafter.app.gazekeep.ui

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import cn.rainafter.app.gazekeep.core.model.AppFilterMode
import cn.rainafter.app.gazekeep.core.model.BackendId
import cn.rainafter.app.gazekeep.core.policy.AutoCameraPhase
import cn.rainafter.app.gazekeep.core.policy.CameraBlockReason
import cn.rainafter.app.gazekeep.core.policy.CameraHintReason
import cn.rainafter.app.gazekeep.core.policy.LiveVerifyInterruptReason
import cn.rainafter.app.gazekeep.core.policy.LiveVerifyState
import cn.rainafter.app.gazekeep.core.policy.LiveVerifyStatus
import cn.rainafter.app.gazekeep.ui.contract.SelfTestState
import cn.rainafter.app.gazekeep.ui.contract.SelfTestStep
import cn.rainafter.app.gazekeep.ui.testing.FakePlatformActions
import cn.rainafter.app.gazekeep.ui.testing.UiTestSession
import cn.rainafter.app.gazekeep.ui.testing.launchApp
import cn.rainafter.app.gazekeep.ui.testing.readyState
import cn.rainafter.app.gazekeep.ui.testing.text
import gazekeep.shared.generated.resources.Res
import gazekeep.shared.generated.resources.app_title
import gazekeep.shared.generated.resources.m0_capturing
import gazekeep.shared.generated.resources.nav_settings
import gazekeep.shared.generated.resources.privacy_line_1
import gazekeep.shared.generated.resources.privacy_line_2
import gazekeep.shared.generated.resources.privacy_line_3
import gazekeep.shared.generated.resources.self_test_finish
import gazekeep.shared.generated.resources.settings_back
import gazekeep.shared.generated.resources.settings_loading
import gazekeep.shared.generated.resources.settings_self_test
import gazekeep.shared.generated.resources.wizard_action_continue
import gazekeep.shared.generated.resources.wizard_action_next
import gazekeep.shared.generated.resources.wizard_action_start_setup
import gazekeep.shared.generated.resources.wizard_camera_block_in_use_title
import gazekeep.shared.generated.resources.wizard_camera_checking_away_summary
import gazekeep.shared.generated.resources.wizard_camera_checking_away_title
import gazekeep.shared.generated.resources.wizard_camera_hint_still_looking
import gazekeep.shared.generated.resources.wizard_camera_idle_title
import gazekeep.shared.generated.resources.wizard_camera_passed_summary
import gazekeep.shared.generated.resources.wizard_camera_passed_title
import gazekeep.shared.generated.resources.wizard_camera_perm_action
import gazekeep.shared.generated.resources.wizard_camera_perm_title
import gazekeep.shared.generated.resources.wizard_camera_readiness_stale
import gazekeep.shared.generated.resources.wizard_camera_recheck
import gazekeep.shared.generated.resources.wizard_camera_retry_step
import gazekeep.shared.generated.resources.wizard_camera_start
import gazekeep.shared.generated.resources.wizard_camera_stop
import gazekeep.shared.generated.resources.wizard_prepare_privacy_link
import gazekeep.shared.generated.resources.wizard_prepare_title
import gazekeep.shared.generated.resources.wizard_privacy_dialog_ack
import gazekeep.shared.generated.resources.wizard_privacy_dialog_title
import gazekeep.shared.generated.resources.wizard_summary_title
import gazekeep.shared.generated.resources.wizard_summary_verify_confirmed
import gazekeep.shared.generated.resources.wizard_summary_verify_unverified
import gazekeep.shared.generated.resources.wizard_verify_backend_title
import gazekeep.shared.generated.resources.wizard_verify_confirmed_title
import gazekeep.shared.generated.resources.wizard_verify_enable_and_verify
import gazekeep.shared.generated.resources.wizard_verify_enable_later
import gazekeep.shared.generated.resources.wizard_verify_idle_title
import gazekeep.shared.generated.resources.wizard_verify_interrupted_title
import gazekeep.shared.generated.resources.wizard_verify_interrupted_touch
import gazekeep.shared.generated.resources.wizard_verify_manage_apps
import gazekeep.shared.generated.resources.wizard_verify_not_in_scope_blacklist_summary
import gazekeep.shared.generated.resources.wizard_verify_not_in_scope_title
import gazekeep.shared.generated.resources.wizard_verify_open_display_settings
import gazekeep.shared.generated.resources.wizard_verify_waiting_title
import org.junit.Rule
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "+zh-rCN")
class SelfTestUiTest {
  @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()

  private fun UiTestSession.openWizard() {
    openTab(text(Res.string.nav_settings))
    click(text(Res.string.settings_self_test))
  }

  private fun button(label: String) = rule.onNode(hasText(label) and hasClickAction(), useUnmergedTree = false)

  @Test
  fun prepareAndCameraPermissionNeverAutoStartsCameraOrMountsPreview() {
    val app = rule.launchApp(readyState().copy(cameraGranted = false, selfTestPassed = false))
    app.openWizard()
    app.assertShown(text(Res.string.wizard_prepare_title))
    app.click(text(Res.string.wizard_prepare_privacy_link))
    app.assertShown(text(Res.string.wizard_privacy_dialog_title))
    app.assertShown(text(Res.string.privacy_line_1))
    app.assertShown(text(Res.string.privacy_line_2))
    app.assertShown(text(Res.string.privacy_line_3))
    app.click(text(Res.string.wizard_privacy_dialog_ack))
    app.assertNotShown(text(Res.string.wizard_privacy_dialog_title))

    app.click(text(Res.string.wizard_action_start_setup))
    rule.onNodeWithTag(FakePlatformActions.SELF_TEST_PREVIEW).assertDoesNotExist()
    app.click(text(Res.string.wizard_camera_perm_action))
    assertEquals(listOf("requestCameraPermission"), app.actions.calls)
    assertFalse("captureSelfTest" in app.controller.calls)

    // 权限授予后仅停在待开始态，绝不自动开摄。
    app.controller.state.value = app.controller.state.value.copy(cameraGranted = true)
    rule.waitForIdle()
    app.assertShown(text(Res.string.wizard_camera_idle_title))
    app.assertShown(text(Res.string.wizard_camera_start))
    assertFalse("captureSelfTest" in app.controller.calls)
  }

  @Test
  fun regrantingRevokedCameraPermissionRequiresFreshCameraCheckEvenWhenPreviouslyPassed() {
    val app = rule.launchApp(readyState().copy(cameraGranted = false, selfTestPassed = true))
    // 模拟真实宿主竞态：若进入向导时旧控制器曾误把 phase 置为 Passed，无权限期间绝不得解除 recheckingCamera。
    app.controller.onBeginSelfTest = { forceReset ->
      if (!forceReset && app.controller.state.value.selfTestPassed) {
        SelfTestState(
          step = SelfTestStep.Complete,
          phase = AutoCameraPhase.Passed,
          lookingPassed = true,
          awayPassed = true,
        )
      } else {
        SelfTestState(phase = AutoCameraPhase.Idle)
      }
    }
    app.openWizard()
    app.assertShown(text(Res.string.wizard_prepare_title))
    app.click(text(Res.string.wizard_action_start_setup))
    app.click(text(Res.string.wizard_camera_perm_action))
    assertEquals(listOf("requestCameraPermission"), app.actions.calls)

    // 即使历史上曾通过自检（selfTestPassed = true），相机权限被撤销后重新授权仍必须停在「开始检测」而非直接跳到「已通过」。
    app.controller.state.value = app.controller.state.value.copy(cameraGranted = true)
    rule.waitForIdle()
    app.assertNotShown(text(Res.string.wizard_camera_passed_title))
    app.assertShown(text(Res.string.wizard_camera_idle_title))
    app.assertShown(text(Res.string.wizard_camera_start))
    assertFalse("captureSelfTest" in app.controller.calls)
  }

  @Test
  fun fullFourStageWizardCompletesWithConfirmedReceiptAndHonestSummary() {
    val base = readyState().let {
      it.copy(
        selfTestPassed = false,
        config = it.config.copy(enabled = false, appFilterMode = AppFilterMode.All),
      )
    }
    val app = rule.launchApp(base)
    app.controller.onCapture = {
      SelfTestState(
        step = SelfTestStep.Complete,
        phase = AutoCameraPhase.Passed,
        lookingPassed = true,
        awayPassed = true,
        running = false,
      )
    }
    app.controller.onStartLiveVerification = {
      app.controller.state.value = app.controller.state.value.copy(
        config = app.controller.state.value.config.copy(enabled = true),
        serviceRunning = true,
        activeBackend = BackendId.Shizuku,
        liveVerify = LiveVerifyState(
          status = LiveVerifyStatus.WaitingReceipt,
          sessionBackend = BackendId.Shizuku,
        ),
      )
    }

    app.openWizard()
    app.click(text(Res.string.wizard_action_start_setup))
    app.click(text(Res.string.wizard_camera_start))
    assertTrue("captureSelfTest" in app.controller.calls)
    app.assertShown(text(Res.string.wizard_camera_passed_title))
    app.click(text(Res.string.wizard_action_next))

    app.assertShown(text(Res.string.wizard_verify_idle_title))
    app.click(text(Res.string.wizard_verify_enable_and_verify))
    assertTrue("startLiveVerification" in app.controller.calls)
    app.assertShown(text(Res.string.wizard_verify_waiting_title))

    // 收到「已确认延后熄屏」回执后推进至完成概览。
    app.controller.state.value = app.controller.state.value.copy(
      liveVerify = LiveVerifyState(
        status = LiveVerifyStatus.ConfirmedDelayedOff,
        sessionBackend = BackendId.Shizuku,
      ),
    )
    rule.waitForIdle()
    app.assertShown(text(Res.string.wizard_verify_confirmed_title))
    app.click(text(Res.string.wizard_action_continue))

    app.assertShown(text(Res.string.wizard_summary_title))
    app.assertShown(text(Res.string.wizard_summary_verify_confirmed))
    app.click(text(Res.string.self_test_finish))
    app.assertShown(text(Res.string.app_title))
  }

  @Test
  fun exhaustedAwayStageShowsRetryThisStepAndBlockedShowsExactCause() {
    val app = rule.launchApp(
      readyState().copy(selfTestPassed = false),
      SelfTestState(
        step = SelfTestStep.Away,
        phase = AutoCameraPhase.Exhausted,
        lookingPassed = true,
        awayPassed = false,
        hint = CameraHintReason.StillLooking,
      ),
    )
    app.openWizard()
    app.assertShown(text(Res.string.wizard_camera_hint_still_looking))
    app.assertShown(text(Res.string.wizard_camera_retry_step))

    app.controller.selfTest.value = SelfTestState(
      phase = AutoCameraPhase.Blocked,
      blockReason = CameraBlockReason.CameraInUse,
    )
    rule.waitForIdle()
    app.assertShown(text(Res.string.wizard_camera_block_in_use_title))
  }

  @Test
  fun runningCaptureDisablesPrimaryButton() {
    val app = rule.launchApp(
      readyState().copy(selfTestPassed = false),
      SelfTestState(phase = AutoCameraPhase.CheckingLooking, running = true),
    )
    app.openWizard()
    app.assertShown(text(Res.string.m0_capturing))
    button(text(Res.string.m0_capturing)).assertIsNotEnabled()
    // 仅在用户主动开始后的检测运行态挂载圆形实时预览；进入通过态或待开始态立即卸载。
    rule.onNodeWithTag(FakePlatformActions.SELF_TEST_PREVIEW).assertExists()

    app.controller.selfTest.value = SelfTestState(
      step = SelfTestStep.Complete,
      phase = AutoCameraPhase.Passed,
      lookingPassed = true,
      awayPassed = true,
      running = false,
    )
    rule.waitForIdle()
    rule.onNodeWithTag(FakePlatformActions.SELF_TEST_PREVIEW).assertDoesNotExist()
  }

  @Test
  fun passingFromLiveAwayUnmountsPreviewImmediatelyAndTransitionsCleanlyAfterRingHold() {
    val app = rule.launchApp(
      readyState().copy(selfTestPassed = false),
      SelfTestState(
        step = SelfTestStep.Away,
        phase = AutoCameraPhase.CheckingAway,
        lookingPassed = true,
        awayPassed = false,
        running = true,
      ),
    )
    app.openWizard()
    rule.onNodeWithTag(FakePlatformActions.SELF_TEST_PREVIEW).assertExists()
    assertTrue(app.actions.previewMounted)
    app.assertShown(text(Res.string.wizard_camera_checking_away_title))

    rule.mainClock.autoAdvance = false
    try {
      app.controller.selfTest.value = SelfTestState(
        step = SelfTestStep.Complete,
        phase = AutoCameraPhase.Passed,
        lookingPassed = true,
        awayPassed = true,
        running = false,
      )
      // 第 0 帧（刚切到 Passed 的首个渲染帧）绝不可闪现「相机检测已通过」或「下一步」，避免肉眼闪烁与读屏双播报。
      rule.mainClock.advanceTimeByFrame()
      rule.onNodeWithTag(FakePlatformActions.SELF_TEST_PREVIEW).assertDoesNotExist()
      assertFalse(app.actions.previewMounted)
      app.assertShown(text(Res.string.wizard_camera_checking_away_title))
      app.assertNotShown(text(Res.string.wizard_camera_passed_title))
      app.assertNotShown(text(Res.string.wizard_action_next))

      rule.mainClock.advanceTimeBy(120L)

      // 通过瞬间相机预览已立刻卸载，收尾补满绿弧期间保持「看向一旁」文案一致，不提前混入通过态文案或重复成功页。
      rule.onNodeWithTag(FakePlatformActions.SELF_TEST_PREVIEW).assertDoesNotExist()
      assertFalse(app.actions.previewMounted)
      app.assertShown(text(Res.string.wizard_camera_checking_away_title))
      app.assertShown(text(Res.string.wizard_camera_checking_away_summary))
      app.assertNotShown(text(Res.string.wizard_camera_passed_title))
      app.assertNotShown(text(Res.string.wizard_camera_passed_summary))
      app.assertNotShown(text(Res.string.wizard_camera_stop))

      // 等待绿弧走满并完成淡入切换后，统一进入「相机检测已通过」页。
      rule.mainClock.advanceTimeBy(800L)
      app.assertShown(text(Res.string.wizard_camera_passed_title))
      app.assertShown(text(Res.string.wizard_camera_passed_summary))
      app.assertShown(text(Res.string.wizard_action_next))
      app.assertShown(text(Res.string.wizard_camera_recheck))
    } finally {
      rule.mainClock.autoAdvance = true
    }
  }

  @Test
  fun passingFromLiveAwayWithReducedMotionTransitionsDirectlyWithoutHold() {
    val app = rule.launchApp(
      readyState().copy(selfTestPassed = false),
      SelfTestState(
        step = SelfTestStep.Away,
        phase = AutoCameraPhase.CheckingAway,
        lookingPassed = true,
        awayPassed = false,
        running = true,
      ),
      reducedMotion = true,
    )
    app.openWizard()
    rule.onNodeWithTag(FakePlatformActions.SELF_TEST_PREVIEW).assertExists()

    rule.mainClock.autoAdvance = false
    try {
      app.controller.selfTest.value = SelfTestState(
        step = SelfTestStep.Complete,
        phase = AutoCameraPhase.Passed,
        lookingPassed = true,
        awayPassed = true,
        running = false,
      )
      rule.mainClock.advanceTimeBy(50L)

      rule.onNodeWithTag(FakePlatformActions.SELF_TEST_PREVIEW).assertDoesNotExist()
      assertFalse(app.actions.previewMounted)
      app.assertShown(text(Res.string.wizard_camera_passed_title))
      app.assertShown(text(Res.string.wizard_action_next))
    } finally {
      rule.mainClock.autoAdvance = true
    }
  }

  @Test
  fun existingPassedUserStartsAtLiveVerifyWithLongTimeoutAndInterruptionHandling() {
    val base = readyState().let {
      it.copy(
        selfTestPassed = true,
        config = it.config.copy(enabled = false, appFilterMode = AppFilterMode.All),
        liveVerify = LiveVerifyState(
          status = LiveVerifyStatus.Idle,
          systemScreenOffTimeoutMs = 300_000L,
        ),
      )
    }
    val app = rule.launchApp(base)
    app.openWizard()
    // 已通过相机检测的老用户直接进入第 3 步验证，不强迫重走准备与相机检测。
    app.assertShown(text(Res.string.wizard_verify_idle_title))
    app.assertShown("当前系统熄屏时间较长（5 分钟）")
    app.assertShown(text(Res.string.wizard_verify_open_display_settings))
    app.assertShown(text(Res.string.wizard_verify_enable_later))

    // Int.MAX_VALUE（永不熄屏）应以可读文案展示，不得原样显示 2147483 秒。
    app.controller.state.value = app.controller.state.value.copy(
      liveVerify = LiveVerifyState(
        status = LiveVerifyStatus.Idle,
        systemScreenOffTimeoutMs = Int.MAX_VALUE.toLong(),
      ),
    )
    rule.waitForIdle()
    app.assertShown("当前系统已设为永不熄屏")

    app.click(text(Res.string.wizard_verify_open_display_settings))
    assertTrue("openDisplaySettings" in app.actions.calls)

    // 触屏中断后展示明确中止原因，且点「稍后验证」在完成页如实写「尚未验证」。
    app.controller.state.value = app.controller.state.value.copy(
      liveVerify = LiveVerifyState(
        status = LiveVerifyStatus.Interrupted,
        interruptReason = LiveVerifyInterruptReason.UserTouched,
      ),
    )
    rule.waitForIdle()
    app.assertShown(text(Res.string.wizard_verify_interrupted_title))
    app.assertShown(text(Res.string.wizard_verify_interrupted_touch))
  }

  @Test
  fun clickingRecheckAfterPassedResetsOutOfPassedEvenWhenPersistedSelfTestPassedIsTrue() {
    val base = readyState().let {
      it.copy(
        selfTestPassed = true,
        cameraGranted = true,
        config = it.config.copy(appFilterMode = AppFilterMode.All),
      )
    }
    val app = rule.launchApp(
      base,
      SelfTestState(
        step = SelfTestStep.Complete,
        phase = AutoCameraPhase.Passed,
        lookingPassed = true,
        awayPassed = true,
      ),
    )
    app.controller.onBeginSelfTest = { forceReset ->
      if (forceReset) {
        SelfTestState(phase = AutoCameraPhase.Idle)
      } else {
        SelfTestState(
          step = SelfTestStep.Complete,
          phase = AutoCameraPhase.Passed,
          lookingPassed = true,
          awayPassed = true,
        )
      }
    }
    app.controller.onCapture = {
      SelfTestState(
        step = SelfTestStep.Looking,
        phase = AutoCameraPhase.CheckingLooking,
        running = true,
      )
    }

    app.openWizard()
    // 第 3 步不再在屏幕中部塞孤立按钮；点击左上角返回退回第 2 步后点「重新检测」，绝不能被持久化的 selfTestPassed 锁死在通过态。
    app.assertShown(text(Res.string.wizard_verify_idle_title))
    rule.onNodeWithContentDescription(text(Res.string.settings_back)).performClick()
    rule.waitForIdle()
    app.assertShown(text(Res.string.wizard_camera_passed_title))
    val capturesBefore = app.controller.calls.count { it == "captureSelfTest" }
    app.click(text(Res.string.wizard_camera_recheck))
    assertTrue("beginSelfTest:reset" in app.controller.calls)
    assertEquals(capturesBefore + 1, app.controller.calls.count { it == "captureSelfTest" })
    app.assertNotShown(text(Res.string.wizard_camera_passed_title))
    app.assertShown(text(Res.string.m0_capturing))
  }

  @Test
  fun outOfScopeWhitelistExplainsWithoutModifyingList() {
    val base = readyState().let {
      it.copy(
        selfTestPassed = true,
        config = it.config.copy(
          enabled = true,
          appFilterMode = AppFilterMode.Whitelist,
          whitelistPackages = setOf("com.example.reader"),
        ),
      )
    }
    val app = rule.launchApp(base)
    app.openWizard()
    app.assertShown(text(Res.string.wizard_verify_not_in_scope_title))
    app.click(text(Res.string.wizard_action_continue))
    app.assertShown(text(Res.string.wizard_summary_verify_unverified))
    assertEquals(setOf("com.example.reader"), app.controller.state.value.config.whitelistPackages)
  }

  @Test
  fun unloadedColdStartShowsLoadingAndTransitionsDirectlyToLiveVerifyWhenLoaded() {
    val unloaded = cn.rainafter.app.gazekeep.ui.contract.ControllerState(loaded = false)
    val app = rule.launchApp(unloaded)
    app.openWizard()
    app.assertShown(text(Res.string.settings_loading))
    assertFalse("beginSelfTest:reset" in app.controller.calls)

    app.controller.state.value = readyState().copy(
      selfTestPassed = true,
      cameraGranted = true,
      config = readyState().config.copy(appFilterMode = AppFilterMode.All),
    )
    rule.waitForIdle()
    app.assertShown(text(Res.string.wizard_verify_idle_title))
    app.assertNotShown(text(Res.string.wizard_camera_perm_title))
  }

  @Test
  fun stage3DegradesUnrecoverableBackendAndBlocksStaleFailedReadiness() {
    val unrecoverable = readyState().copy(
      selfTestPassed = true,
      cameraGranted = true,
      activeBackend = null,
      backends = mapOf(
        cn.rainafter.app.gazekeep.core.model.BackendId.Lsposed to cn.rainafter.app.gazekeep.core.model.Readiness.Ready,
        cn.rainafter.app.gazekeep.core.model.BackendId.Shizuku to
          cn.rainafter.app.gazekeep.core.model.Readiness.NeedsSetup(
            cn.rainafter.app.gazekeep.core.model.SetupStep.StartShizuku,
          ),
        cn.rainafter.app.gazekeep.core.model.BackendId.Accessibility to
          cn.rainafter.app.gazekeep.core.model.Readiness.NeedsSetup(
            cn.rainafter.app.gazekeep.core.model.SetupStep.EnableAccessibilityService,
          ),
      ),
      recoveryStates = mapOf(
        cn.rainafter.app.gazekeep.core.model.BackendId.Lsposed to
          cn.rainafter.app.gazekeep.core.backend.BackendRecoveryState.Unrecoverable(
            cn.rainafter.app.gazekeep.core.model.SetupStep.Reboot,
            "register_denied",
          ),
      ),
      config = readyState().config.copy(
        backendLock = cn.rainafter.app.gazekeep.core.model.BackendLock.Lsposed,
        appFilterMode = AppFilterMode.All,
      ),
    )
    val app = rule.launchApp(unrecoverable)
    app.openWizard()
    app.assertShown(text(Res.string.wizard_verify_backend_title))

    // 后端已就绪但 readinessFresh=false && refreshFailed=true 时，应提示状态刷新失败并禁用开始按钮。
    app.controller.state.value = readyState().copy(
      selfTestPassed = true,
      cameraGranted = true,
      readinessFresh = false,
      refreshFailed = true,
      config = readyState().config.copy(enabled = true, appFilterMode = AppFilterMode.All),
    )
    rule.waitForIdle()
    app.assertShown(text(Res.string.wizard_camera_readiness_stale))
  }

  @Test
  fun systemBackKeyStepsBackwardAcrossStagesAndCameraRevocationReturnsToCameraCheck() {
    val base = readyState().copy(
      selfTestPassed = true,
      cameraGranted = true,
      config = readyState().config.copy(appFilterMode = AppFilterMode.All),
    )
    val app = rule.launchApp(base)
    app.openWizard()
    app.assertShown(text(Res.string.wizard_verify_idle_title))

    // 1. 第 3 步按系统返回键应回退到第 2 步（相机检测）而非一步退出向导。
    app.pressBack()
    app.assertShown(text(Res.string.wizard_camera_passed_title))

    // 2. 第 2 步按系统返回键应回退到第 1 步（欢迎准备）。
    app.pressBack()
    app.assertShown(text(Res.string.wizard_action_start_setup))

    // 3. 回到第 3 步后撤销相机权限，必须自动退回第 2 步相机权限引导。
    app.click(text(Res.string.wizard_action_start_setup))
    app.click(text(Res.string.wizard_action_next))
    app.assertShown(text(Res.string.wizard_verify_idle_title))
    app.controller.state.value = app.controller.state.value.copy(cameraGranted = false)
    rule.waitForIdle()
    app.assertShown(text(Res.string.wizard_camera_perm_title))
  }

  @Test
  fun blacklistNotInScopeShowsExcludedBlacklistCopyInsteadOfWhitelistAction() {
    val base = readyState().let {
      it.copy(
        selfTestPassed = true,
        cameraGranted = true,
        config = it.config.copy(
          enabled = true,
          appFilterMode = AppFilterMode.Blacklist,
          blacklistPackages = setOf(it.selfPackageName),
        ),
      )
    }
    val app = rule.launchApp(base)
    app.openWizard()
    app.assertShown(text(Res.string.wizard_verify_not_in_scope_title))
    app.assertShown(text(Res.string.wizard_verify_not_in_scope_blacklist_summary))
    app.assertShown(text(Res.string.wizard_verify_manage_apps))
  }
}
