package cn.rainafter.app.gazekeep.ui

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollTo
import cn.rainafter.app.gazekeep.core.backend.BackendRecoveryOutcome
import cn.rainafter.app.gazekeep.core.backend.BackendRecoveryRecord
import cn.rainafter.app.gazekeep.core.backend.BackendRecoveryState
import cn.rainafter.app.gazekeep.core.diagnostic.CameraAvailabilityStatus
import cn.rainafter.app.gazekeep.core.engine.DecisionReason
import cn.rainafter.app.gazekeep.core.engine.DecisionRecord
import cn.rainafter.app.gazekeep.core.model.AppFilterMode
import cn.rainafter.app.gazekeep.core.model.Attention
import cn.rainafter.app.gazekeep.core.model.BackendId
import cn.rainafter.app.gazekeep.core.model.BackendLock
import cn.rainafter.app.gazekeep.core.model.BatteryChargeActivity
import cn.rainafter.app.gazekeep.core.model.FrameVerdict
import cn.rainafter.app.gazekeep.core.model.PowerConnectionState
import cn.rainafter.app.gazekeep.core.model.Readiness
import cn.rainafter.app.gazekeep.core.model.SetupStep
import cn.rainafter.app.gazekeep.ui.contract.DiagnosticsSnapshot
import cn.rainafter.app.gazekeep.ui.testing.UiTestSession
import cn.rainafter.app.gazekeep.ui.testing.launchApp
import cn.rainafter.app.gazekeep.ui.testing.readyState
import cn.rainafter.app.gazekeep.ui.testing.text
import gazekeep.shared.generated.resources.Res
import gazekeep.shared.generated.resources.backend_open_diagnostics
import gazekeep.shared.generated.resources.diag_action_open_app_details
import gazekeep.shared.generated.resources.diag_action_open_apps
import gazekeep.shared.generated.resources.diag_action_open_backend
import gazekeep.shared.generated.resources.diag_action_open_selftest
import gazekeep.shared.generated.resources.diag_action_recheck
import gazekeep.shared.generated.resources.diag_banner_locked_backend_title
import gazekeep.shared.generated.resources.diag_last_recovery_title
import gazekeep.shared.generated.resources.diag_nature_actionable_block
import gazekeep.shared.generated.resources.diag_nature_safe_yield
import gazekeep.shared.generated.resources.diag_nature_system_fault
import gazekeep.shared.generated.resources.diag_reason_attention_too_dark_title
import gazekeep.shared.generated.resources.diag_reason_backend_restarting_title
import gazekeep.shared.generated.resources.diag_reason_backend_unavailable_title
import gazekeep.shared.generated.resources.diag_reason_error_permission_denied_title
import gazekeep.shared.generated.resources.diag_reason_gate_camera_busy_title
import gazekeep.shared.generated.resources.diag_reason_gate_not_whitelisted_title
import gazekeep.shared.generated.resources.diag_reason_normal_extended_title
import gazekeep.shared.generated.resources.diag_reason_runtime_self_test_pending_title
import gazekeep.shared.generated.resources.diag_section_backends
import gazekeep.shared.generated.resources.diag_section_checks
import gazekeep.shared.generated.resources.diag_section_environment
import gazekeep.shared.generated.resources.diag_section_last_decision
import gazekeep.shared.generated.resources.diag_section_primary
import gazekeep.shared.generated.resources.diag_stat_battery_connection_unknown
import gazekeep.shared.generated.resources.diag_stat_battery_discharging
import gazekeep.shared.generated.resources.diag_stat_battery_paused_or_full
import gazekeep.shared.generated.resources.diag_technical_toggle_show
import gazekeep.shared.generated.resources.diag_title
import gazekeep.shared.generated.resources.home_diagnostics_entry
import gazekeep.shared.generated.resources.m2_shizuku_needs_permission
import gazekeep.shared.generated.resources.m3_lsposed_reboot
import gazekeep.shared.generated.resources.nav_settings
import gazekeep.shared.generated.resources.settings_apps_whitelist_title
import gazekeep.shared.generated.resources.settings_backend
import gazekeep.shared.generated.resources.settings_backend_order
import gazekeep.shared.generated.resources.settings_diagnostics
import gazekeep.shared.generated.resources.settings_shizuku
import gazekeep.shared.generated.resources.wizard_prepare_title
import org.junit.Rule
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "+zh-rCN")
class DiagnosticsUiTest {
  @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()

  private fun UiTestSession.openDiagnosticsFromHome() {
    click(text(Res.string.home_diagnostics_entry))
  }

  private fun runningReadyState() = readyState().let {
    it.copy(
      config = it.config.copy(enabled = true, whitelistPackages = setOf("com.example.reader")),
      serviceRunning = true,
      activeBackend = BackendId.Shizuku,
      diagnostics = DiagnosticsSnapshot(
        cameraAvailability = CameraAvailabilityStatus.Available,
        batteryPercent = 82,
        powerConnection = PowerConnectionState.Disconnected,
        chargeActivity = BatteryChargeActivity.Discharging,
        powerSaveMode = false,
      ),
    )
  }

  @Test
  fun entriesFromHomeSettingsAndBackendOpenDiagnosticsAndTriggerProbe() {
    val unreadyBackends = mapOf(
      BackendId.Lsposed to Readiness.NeedsSetup(SetupStep.InstallFramework),
      BackendId.Shizuku to Readiness.NeedsSetup(SetupStep.StartShizuku),
      BackendId.Accessibility to Readiness.NeedsSetup(SetupStep.EnableAccessibilityService),
    )
    val app = rule.launchApp(readyState(backends = unreadyBackends))

    app.openDiagnosticsFromHome()
    app.assertShown(text(Res.string.diag_title))
    app.assertShown(text(Res.string.diag_section_primary))
    rule.onNodeWithText(text(Res.string.diag_section_environment)).performScrollTo()
    app.assertShown(text(Res.string.diag_section_environment))
    rule.onNodeWithText(text(Res.string.diag_section_checks)).performScrollTo()
    app.assertShown(text(Res.string.diag_section_checks))
    rule.onNodeWithText(text(Res.string.diag_section_backends)).performScrollTo()
    app.assertShown(text(Res.string.diag_section_backends))
    rule.onNodeWithText(text(Res.string.diag_section_last_decision)).performScrollTo()
    app.assertShown(text(Res.string.diag_section_last_decision))
    assertTrue("runDiagnostics" in app.controller.calls)

    app.pressBack()
    app.openTab(text(Res.string.nav_settings))
    app.click(text(Res.string.settings_diagnostics))
    app.assertShown(text(Res.string.diag_title))

    app.pressBack()
    app.click(text(Res.string.settings_backend))
    app.click(text(Res.string.backend_open_diagnostics))
    app.assertShown(text(Res.string.diag_title))
  }

  @Test
  fun entriesStayHiddenWhenHostDisablesDiagnostics() {
    val unreadyBackends = mapOf(
      BackendId.Lsposed to Readiness.NeedsSetup(SetupStep.InstallFramework),
      BackendId.Shizuku to Readiness.NeedsSetup(SetupStep.StartShizuku),
      BackendId.Accessibility to Readiness.NeedsSetup(SetupStep.EnableAccessibilityService),
    )
    val app = rule.launchApp(readyState(backends = unreadyBackends), diagnosticsSupported = false)
    app.assertNotShown(text(Res.string.home_diagnostics_entry))

    app.openTab(text(Res.string.nav_settings))
    app.assertNotShown(text(Res.string.settings_diagnostics))

    app.click(text(Res.string.settings_backend))
    app.assertNotShown(text(Res.string.backend_open_diagnostics))
  }

  @Test
  fun missingPermissionShowsActionAndOpensAppDetails() {
    val app = rule.launchApp(runningReadyState().copy(cameraGranted = false))
    app.openDiagnosticsFromHome()
    app.assertShown(text(Res.string.diag_reason_error_permission_denied_title))
    app.click(text(Res.string.diag_action_open_app_details))
    assertTrue("openAppDetailsSettings" in app.actions.calls)
  }

  @Test
  fun pendingSelfTestNavigatesToSelfTestScreen() {
    val app = rule.launchApp(runningReadyState().copy(selfTestPassed = false))
    app.openDiagnosticsFromHome()
    app.assertShown(text(Res.string.diag_reason_runtime_self_test_pending_title))
    app.click(text(Res.string.diag_action_open_selftest))
    app.assertShown(text(Res.string.wizard_prepare_title))
  }

  @Test
  fun unavailableAutoBackendNavigatesToBackendScreen() {
    val app = rule.launchApp(
      runningReadyState().copy(
        activeBackend = null,
        backends = mapOf(
          BackendId.Lsposed to Readiness.NeedsSetup(SetupStep.InstallFramework),
          BackendId.Shizuku to Readiness.NeedsSetup(SetupStep.StartShizuku),
          BackendId.Accessibility to Readiness.NeedsSetup(SetupStep.EnableAccessibilityService),
        ),
      ),
    )
    app.openDiagnosticsFromHome()
    app.assertShown(text(Res.string.diag_reason_backend_unavailable_title))
    app.click(text(Res.string.diag_action_open_backend))
    app.assertShown(text(Res.string.settings_backend_order))
  }

  @Test
  fun lockedShizukuNeedingPermissionShowsChannelSpecificGuidance() {
    val base = runningReadyState()
    val app = rule.launchApp(
      base.copy(
        config = base.config.copy(backendLock = BackendLock.Shizuku),
        activeBackend = null,
        backends = mapOf(
          BackendId.Lsposed to Readiness.Ready,
          BackendId.Shizuku to Readiness.NeedsSetup(SetupStep.GrantShizukuPermission),
          BackendId.Accessibility to Readiness.NeedsSetup(SetupStep.EnableAccessibilityService),
        ),
      ),
    )
    app.openDiagnosticsFromHome()
    val shizukuName = text(Res.string.settings_shizuku)
    val lockedHeadline = text(Res.string.diag_banner_locked_backend_title, shizukuName)
    val permissionStep = text(Res.string.m2_shizuku_needs_permission)
    app.assertShown(lockedHeadline)
    assertTrue(rule.onAllNodesWithText(permissionStep).fetchSemanticsNodes().isNotEmpty())
    app.assertNotShown(text(Res.string.diag_reason_backend_unavailable_title))
  }

  @Test
  fun emptyWhitelistNavigatesToAppsScope() {
    val base = runningReadyState()
    val app = rule.launchApp(
      base.copy(
        config = base.config.copy(appFilterMode = AppFilterMode.Whitelist, whitelistPackages = emptySet()),
      ),
    )
    app.openDiagnosticsFromHome()
    app.assertShown(text(Res.string.diag_reason_gate_not_whitelisted_title))
    app.click(text(Res.string.diag_action_open_apps))
    app.assertShown(text(Res.string.settings_apps_whitelist_title))
  }

  @Test
  fun cameraBusyAndSafeYieldAndReconnectingStatesUseAccurateNatureBadges() {
    val base = runningReadyState()
    val app = rule.launchApp(
      base.copy(
        diagnostics = base.diagnostics.copy(cameraAvailability = CameraAvailabilityStatus.Busy),
      ),
    )
    app.openDiagnosticsFromHome()
    app.assertShown(text(Res.string.diag_reason_gate_camera_busy_title))
    assertTrue(
      rule.onAllNodesWithText(text(Res.string.diag_nature_actionable_block)).fetchSemanticsNodes().isNotEmpty(),
    )
    app.assertNotShown(text(Res.string.diag_nature_system_fault))

    app.controller.state.value = base.copy(
      lastRecord = DecisionRecord(
        uptime = 4_000L,
        foregroundPackage = "com.example.reader",
        attention = Attention.Unknown,
        reason = DecisionReason.Unknown,
        backend = BackendId.Shizuku,
        extended = false,
        latencyMs = 120L,
        frameReason = FrameVerdict.Reason.TooDark,
      ),
    )
    rule.waitForIdle()
    app.assertShown(text(Res.string.diag_reason_attention_too_dark_title))
    assertTrue(rule.onAllNodesWithText(text(Res.string.diag_nature_safe_yield)).fetchSemanticsNodes().isNotEmpty())
    app.assertNotShown(text(Res.string.diag_nature_system_fault))

    app.controller.state.value = base.copy(
      activeBackend = null,
      backends = mapOf(
        BackendId.Lsposed to Readiness.NeedsSetup(SetupStep.InstallFramework),
        BackendId.Shizuku to Readiness.Unavailable("reconnecting"),
        BackendId.Accessibility to Readiness.NeedsSetup(SetupStep.EnableAccessibilityService),
      ),
      recoveryStates = mapOf(
        BackendId.Shizuku to BackendRecoveryState.Reconnecting(attempt = 1, nextDelayMs = 1_000L, reason = "dead"),
      ),
    )
    rule.waitForIdle()
    app.assertShown(text(Res.string.diag_reason_backend_restarting_title))
    assertTrue(rule.onAllNodesWithText(text(Res.string.diag_nature_system_fault)).fetchSemanticsNodes().isNotEmpty())
  }

  @Test
  fun recheckAndLatestDecisionRenderWithoutDiagnosticCodesTimestampsOrExport() {
    val state = runningReadyState().copy(
      lastRecord = DecisionRecord(
        uptime = 4_500L,
        foregroundPackage = "com.example.secretreader",
        attention = Attention.Looking,
        reason = DecisionReason.Extended,
        backend = BackendId.Shizuku,
        extended = true,
        latencyMs = 95L,
        attemptedCamera = true,
        cameraOpenMs = 30L,
        inferenceMs = 45L,
        retriedFastFallback = true,
      ),
      recoveryStates = mapOf(
        BackendId.Shizuku to BackendRecoveryState.Recovered(atUptime = 2_000L, attempts = 1),
      ),
      lastRecovery = BackendRecoveryRecord(
        backend = BackendId.Shizuku,
        atUptime = 2_000L,
        triggerReason = "dead",
        attempts = 1,
        lastDelayMs = 1_000L,
        outcome = BackendRecoveryOutcome.Recovered,
      ),
    )
    val app = rule.launchApp(state)
    app.openDiagnosticsFromHome()

    listOf("normal.extended", "诊断码", "最近检查", "服务运行时长", "脱敏").forEach { forbidden ->
      assertEquals(
        emptyList(),
        rule.onAllNodesWithText(forbidden, substring = true).fetchSemanticsNodes(),
        "Unexpected text visible: $forbidden",
      )
    }

    app.click(text(Res.string.diag_action_recheck))
    assertTrue(app.controller.calls.count { it == "runDiagnostics" } >= 2)

    rule.onNodeWithText(text(Res.string.diag_section_last_decision)).performScrollTo()
    app.assertShown(text(Res.string.diag_reason_normal_extended_title))
    // 工程参数默认折叠，不直接摊在普通用户视野中；展开「查看技术详情」后可查看耗时与恢复记录。
    assertEquals(emptyList(), rule.onAllNodesWithText("95ms", substring = true).fetchSemanticsNodes())
    rule.onNodeWithText(text(Res.string.diag_technical_toggle_show)).performScrollTo()
    app.click(text(Res.string.diag_technical_toggle_show))
    rule.onNodeWithText(text(Res.string.diag_last_recovery_title)).performScrollTo()
    app.assertShown(text(Res.string.diag_last_recovery_title))
    assertTrue(rule.onAllNodesWithText("95ms", substring = true).fetchSemanticsNodes().isNotEmpty())
  }

  @Test
  fun unrecoverableChannelMatchingNeedsSetupStepDoesNotRepeatSameGuidance() {
    val base = runningReadyState()
    val app = rule.launchApp(
      base.copy(
        activeBackend = BackendId.Accessibility,
        backends = mapOf(
          BackendId.Lsposed to Readiness.NeedsSetup(SetupStep.Reboot),
          BackendId.Shizuku to Readiness.NeedsSetup(SetupStep.GrantShizukuPermission),
          BackendId.Accessibility to Readiness.Ready,
        ),
        recoveryStates = mapOf(
          BackendId.Lsposed to BackendRecoveryState.Unrecoverable(SetupStep.Reboot, "main_hook_unready"),
        ),
      ),
    )
    app.openDiagnosticsFromHome()
    rule.onNodeWithText(text(Res.string.diag_section_backends)).performScrollTo()
    val rebootText = text(Res.string.m3_lsposed_reboot)
    app.assertShown(rebootText)
    assertEquals(
      emptyList(),
      rule.onAllNodesWithText("$rebootText · ", substring = true).fetchSemanticsNodes(),
      "Channel summary should not repeat identical reboot guidance",
    )
  }

  @Test
  fun runningServiceWithoutActiveBackendAndStaleProbeNeverReportsNormal() {
    val base = runningReadyState()
    val app = rule.launchApp(
      base.copy(
        config = base.config.copy(backendLock = BackendLock.Auto),
        activeBackend = null,
        lastRecord = null,
        backends = mapOf(
          BackendId.Lsposed to Readiness.Ready,
          BackendId.Shizuku to Readiness.NeedsSetup(SetupStep.GrantShizukuPermission),
          BackendId.Accessibility to Readiness.NeedsSetup(SetupStep.EnableAccessibilityService),
        ),
        recoveryStates = mapOf(
          BackendId.Lsposed to BackendRecoveryState.Unrecoverable(SetupStep.Reboot, "register_denied"),
        ),
      ),
    )
    app.openDiagnosticsFromHome()
    app.assertShown(text(Res.string.diag_reason_backend_unavailable_title))
    app.assertNotShown(text(Res.string.diag_reason_normal_extended_title))
  }

  @Test
  fun environmentBatteryRendersThreeStatePowerWithoutMisreportingUnknownAsUnplugged() {
    val base = runningReadyState()
    val app = rule.launchApp(
      base.copy(
        diagnostics = base.diagnostics.copy(
          batteryPercent = 80,
          powerConnection = PowerConnectionState.Connected,
          chargeActivity = BatteryChargeActivity.PausedOrFull,
        ),
      ),
    )
    app.openDiagnosticsFromHome()
    rule.onNodeWithText(text(Res.string.diag_section_environment)).performScrollTo()
    app.assertShown(text(Res.string.diag_stat_battery_paused_or_full, 80))

    app.controller.state.value = base.copy(
      diagnostics = base.diagnostics.copy(
        batteryPercent = 50,
        powerConnection = PowerConnectionState.Unknown,
        chargeActivity = BatteryChargeActivity.Unknown,
      ),
    )
    rule.waitForIdle()
    app.assertShown(text(Res.string.diag_stat_battery_connection_unknown, 50))
    app.assertNotShown(text(Res.string.diag_stat_battery_discharging, 50))
  }
}
