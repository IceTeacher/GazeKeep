package cn.rainafter.app.gazekeep.core.diagnostic

import cn.rainafter.app.gazekeep.core.backend.BackendRecoveryState
import cn.rainafter.app.gazekeep.core.engine.DecisionReason
import cn.rainafter.app.gazekeep.core.engine.DecisionRecord
import cn.rainafter.app.gazekeep.core.model.AppFilterMode
import cn.rainafter.app.gazekeep.core.model.Attention
import cn.rainafter.app.gazekeep.core.model.BackendId
import cn.rainafter.app.gazekeep.core.model.BackendLock
import cn.rainafter.app.gazekeep.core.model.FrameVerdict
import cn.rainafter.app.gazekeep.core.model.GazeConfig
import cn.rainafter.app.gazekeep.core.model.PowerConnectionState
import cn.rainafter.app.gazekeep.core.model.Readiness
import cn.rainafter.app.gazekeep.core.model.SetupStep
import cn.rainafter.app.gazekeep.core.policy.SkipReason
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class DiagnosticEvaluatorTest {
  private fun healthyInput(
    config: GazeConfig = GazeConfig(
      enabled = true,
      appFilterMode = AppFilterMode.Whitelist,
      whitelistPackages = setOf("example.reader"),
    ),
    lastRecord: DecisionRecord? = DecisionRecord(
      uptime = 12_000L,
      foregroundPackage = "example.reader",
      attention = Attention.Looking,
      reason = DecisionReason.Extended,
      backend = BackendId.Shizuku,
      extended = true,
      latencyMs = 450L,
      attemptedCamera = true,
    ),
  ) = DiagnosticInput(
    config = config,
    cameraGranted = true,
    selfTestPassed = true,
    serviceRunning = true,
    activeBackend = BackendId.Shizuku,
    backends = mapOf(
      BackendId.Lsposed to Readiness.NeedsSetup(SetupStep.InstallFramework),
      BackendId.Shizuku to Readiness.Ready,
      BackendId.Accessibility to Readiness.NeedsSetup(SetupStep.EnableAccessibilityService),
    ),
    cameraAvailability = CameraAvailabilityStatus.Available,
    batteryPercent = 80,
    powerConnection = PowerConnectionState.Disconnected,
    powerSaveMode = false,
    lastRecord = lastRecord,
  )

  @Test
  fun evaluatesThirteenCheckItemsAndPrioritizesActionableBlocksOverSafeYields() {
    val report = DiagnosticEvaluator.evaluate(healthyInput())
    assertEquals(13, report.checks.size)
    assertEquals(DiagnosticReason.NormalExtended, report.primary.reason)
    assertTrue(
      report.checks.any {
        it.id == DiagnosticCheckId.ActiveBackend &&
          it.reason == DiagnosticReason.NormalExtended
      },
    )
    assertEquals(ScopeHitStatus.InScope, report.lastForegroundScopeStatus)
    assertFalse(report.scopeIssueEmptyWhitelist)

    // Missing camera permission takes highest priority over empty whitelist and killed service.
    val missingPermission = DiagnosticEvaluator.evaluate(
      healthyInput(
        config = GazeConfig(enabled = true, whitelistPackages = emptySet()),
      ).copy(cameraGranted = false, selfTestPassed = false, serviceRunning = false),
    )
    assertEquals(DiagnosticReason.ErrorPermissionDenied, missingPermission.primary.reason)
    assertEquals(DiagnosticAction.OpenAppDetails, missingPermission.primaryAction)

    // Self-test pending outranks disabled/service killed.
    val selfTestPending = DiagnosticEvaluator.evaluate(
      healthyInput().copy(selfTestPassed = false, serviceRunning = false),
    )
    assertEquals(DiagnosticReason.RuntimeSelfTestPending, selfTestPending.primary.reason)
    assertEquals(DiagnosticAction.OpenSelfTest, selfTestPending.primaryAction)

    // Unexpected stop when enabled & permitted & self-tested reports service killed.
    val serviceKilled = DiagnosticEvaluator.evaluate(
      healthyInput().copy(serviceRunning = false, unexpectedStopDetected = true),
    )
    assertEquals(DiagnosticReason.RuntimeServiceKilled, serviceKilled.primary.reason)
    assertEquals(DiagnosticAction.OpenRomBackgroundPolicy, serviceKilled.primaryAction)
    assertTrue(serviceKilled.primary.isFault)
  }

  @Test
  fun autoModeWithReadyFallbackDoesNotAlertOnHigherPriorityBackendFailure() {
    val autoFallbackReport = DiagnosticEvaluator.evaluate(
      healthyInput().copy(
        activeBackend = BackendId.Accessibility,
        backends = mapOf(
          BackendId.Lsposed to Readiness.Unavailable("hook_failed"),
          BackendId.Shizuku to Readiness.Unavailable("bind user service timed out"),
          BackendId.Accessibility to Readiness.Ready,
        ),
        recoveryStates = mapOf(
          BackendId.Shizuku to BackendRecoveryState.RateLimited("bind user service timed out", 6),
        ),
      ),
    )
    assertEquals(DiagnosticReason.NormalExtended, autoFallbackReport.primary.reason)

    // Locked Shizuku with bind timeout reports Shizuku bind timeout and offers OpenShizuku action.
    val lockedShizukuTimeout = DiagnosticEvaluator.evaluate(
      healthyInput(
        config = GazeConfig(
          enabled = true,
          backendLock = BackendLock.Shizuku,
          whitelistPackages = setOf("example.reader"),
        ),
      ).copy(
        activeBackend = null,
        backends = mapOf(
          BackendId.Lsposed to Readiness.Ready,
          BackendId.Shizuku to Readiness.Unavailable("bind user service timed out"),
          BackendId.Accessibility to Readiness.Ready,
        ),
        recoveryStates = mapOf(
          BackendId.Shizuku to BackendRecoveryState.Reconnecting(2, 2_000L, "bind user service timed out"),
        ),
      ),
    )
    assertEquals(DiagnosticReason.BackendBindTimeout, lockedShizukuTimeout.primary.reason)
    assertEquals(DiagnosticAction.OpenShizuku, lockedShizukuTimeout.primaryAction)
  }

  @Test
  fun nonEmptyWhitelistDoesNotFalseBlockBecauseDiagnosticsScreenItselfIsInForeground() {
    // Even if lastRecord was skipped earlier or whitelist has reader, opening Diagnostics must not judge live self-foreground as blocked.
    val withValidWhitelist = DiagnosticEvaluator.evaluate(
      healthyInput(
        config = GazeConfig(
          enabled = true,
          appFilterMode = AppFilterMode.Whitelist,
          whitelistPackages = setOf("example.reader"),
        ),
        lastRecord = DecisionRecord(
          uptime = 12_000L,
          foregroundPackage = "example.other",
          attention = null,
          reason = DecisionReason.GateSkipped,
          backend = BackendId.Shizuku,
          extended = false,
          latencyMs = null,
          skipReason = SkipReason.NotWhitelisted,
        ),
      ),
    )
    assertFalse(withValidWhitelist.scopeIssueEmptyWhitelist)
    assertEquals(ScopeHitStatus.NotWhitelisted, withValidWhitelist.lastForegroundScopeStatus)
    // Historical NotWhitelisted skip is not treated as a live SystemFault; user configuration issue is only empty whitelist.
    assertFalse(withValidWhitelist.primary.isFault)

    val withEmptyWhitelist = DiagnosticEvaluator.evaluate(
      healthyInput(
        config = GazeConfig(
          enabled = true,
          appFilterMode = AppFilterMode.Whitelist,
          whitelistPackages = emptySet(),
        ),
      ),
    )
    assertTrue(withEmptyWhitelist.scopeIssueEmptyWhitelist)
    assertEquals(DiagnosticReason.GateNotWhitelisted, withEmptyWhitelist.primary.reason)
    assertEquals(DiagnosticAction.OpenAppsScope, withEmptyWhitelist.primaryAction)
  }

  @Test
  fun safeYieldTooDarkNeverShowsAsSystemFaultAndCameraBusyTakesPriority() {
    val darkYield = DiagnosticEvaluator.evaluate(
      healthyInput(
        lastRecord = DecisionRecord(
          uptime = 12_000L,
          foregroundPackage = "example.reader",
          attention = Attention.Unknown,
          reason = DecisionReason.Unknown,
          backend = BackendId.Shizuku,
          extended = false,
          latencyMs = 120L,
          frameReason = FrameVerdict.Reason.TooDark,
          attemptedCamera = true,
        ),
      ),
    )
    assertEquals(DiagnosticReason.AttentionTooDark, darkYield.primary.reason)
    assertTrue(darkYield.primary.isSafeYield)
    assertFalse(darkYield.primary.isFault)

    val cameraBusy = DiagnosticEvaluator.evaluate(
      healthyInput().copy(cameraAvailability = CameraAvailabilityStatus.Busy),
    )
    assertEquals(DiagnosticReason.GateCameraBusy, cameraBusy.primary.reason)
    assertFalse(cameraBusy.primary.isFault)
  }

  @Test
  fun runningServiceWithoutActiveBackendNeverReportsNormalEvenWhenProbeStaleOrNoLastRecord() {
    // 复现 Auto 模式下 activeBackend 为 null、lastRecord 为 null 且探针残留 LSPosed Ready + Unrecoverable(register_denied) 的场景。
    val staleProbeAutoReport = DiagnosticEvaluator.evaluate(
      healthyInput(lastRecord = null).copy(
        activeBackend = null,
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
    assertEquals(DiagnosticReason.BackendUnavailable, staleProbeAutoReport.primary.reason)
    assertEquals(DiagnosticNature.ActionableBlock, staleProbeAutoReport.primary.nature)
    assertEquals(DiagnosticAction.OpenBackendSettings, staleProbeAutoReport.primaryAction)
    val staleActiveCheck = staleProbeAutoReport.checks.first { it.id == DiagnosticCheckId.ActiveBackend }
    assertTrue(staleActiveCheck.nature != DiagnosticNature.Success)

    // Auto 模式下所有后端均为 NeedsSetup 且 activeBackend 为 null、lastRecord 为 null。
    val allNeedsSetupReport = DiagnosticEvaluator.evaluate(
      healthyInput(lastRecord = null).copy(
        activeBackend = null,
        backends = mapOf(
          BackendId.Lsposed to Readiness.NeedsSetup(SetupStep.Reboot),
          BackendId.Shizuku to Readiness.NeedsSetup(SetupStep.GrantShizukuPermission),
          BackendId.Accessibility to Readiness.NeedsSetup(SetupStep.EnableAccessibilityService),
        ),
        recoveryStates = mapOf(
          BackendId.Lsposed to BackendRecoveryState.Unrecoverable(SetupStep.Reboot, "register_denied"),
        ),
      ),
    )
    assertEquals(DiagnosticReason.BackendUnavailable, allNeedsSetupReport.primary.reason)
    assertEquals(
      DiagnosticNature.ActionableBlock,
      allNeedsSetupReport.checks.first { it.id == DiagnosticCheckId.ActiveBackend }.nature,
    )

    // 锁定后端模式下服务运行但 activeBackend 为 null，即使探针显示 Ready 也不能报运行正常。
    val lockedUnconnectedReport = DiagnosticEvaluator.evaluate(
      healthyInput(
        config = GazeConfig(
          enabled = true,
          backendLock = BackendLock.Shizuku,
          whitelistPackages = setOf("example.reader"),
        ),
        lastRecord = null,
      ).copy(
        activeBackend = null,
        backends = mapOf(
          BackendId.Lsposed to Readiness.NeedsSetup(SetupStep.InstallFramework),
          BackendId.Shizuku to Readiness.Ready,
          BackendId.Accessibility to Readiness.NeedsSetup(SetupStep.EnableAccessibilityService),
        ),
      ),
    )
    assertEquals(DiagnosticReason.BackendUnavailable, lockedUnconnectedReport.primary.reason)
    assertTrue(
      lockedUnconnectedReport.checks.first { it.id == DiagnosticCheckId.ActiveBackend }.nature !=
        DiagnosticNature.Success,
    )
  }

  @Test
  fun unknownPowerConnectionNeverExemptsLowBatteryProtection() {
    val cfg = GazeConfig(
      enabled = true,
      appFilterMode = AppFilterMode.Whitelist,
      whitelistPackages = setOf("example.reader"),
      lowBatteryThreshold = 15,
    )
    val unknownLow = DiagnosticEvaluator.evaluate(
      healthyInput(config = cfg).copy(
        batteryPercent = 10,
        powerConnection = PowerConnectionState.Unknown,
      ),
    )
    assertEquals(DiagnosticReason.GateLowBattery, unknownLow.primary.reason)

    val connectedLow = DiagnosticEvaluator.evaluate(
      healthyInput(config = cfg).copy(
        batteryPercent = 10,
        powerConnection = PowerConnectionState.Connected,
      ),
    )
    assertEquals(DiagnosticReason.NormalExtended, connectedLow.primary.reason)
  }
}
