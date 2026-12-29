package cn.rainafter.app.gazekeep.controller

import android.content.Intent
import android.os.BatteryManager
import android.os.Looper
import androidx.camera.core.ImageProxy
import cn.rainafter.app.gazekeep.core.backend.BackendRecoveryOutcome
import cn.rainafter.app.gazekeep.core.backend.BackendRecoveryRecord
import cn.rainafter.app.gazekeep.core.backend.BackendRecoveryState
import cn.rainafter.app.gazekeep.core.diagnostic.CameraAvailabilityStatus
import cn.rainafter.app.gazekeep.core.engine.CapturePlan
import cn.rainafter.app.gazekeep.core.engine.DecisionReason
import cn.rainafter.app.gazekeep.core.engine.DecisionRecord
import cn.rainafter.app.gazekeep.core.model.Attention
import cn.rainafter.app.gazekeep.core.model.BackendId
import cn.rainafter.app.gazekeep.core.model.BackendLock
import cn.rainafter.app.gazekeep.core.model.BatteryChargeActivity
import cn.rainafter.app.gazekeep.core.model.FrameVerdict
import cn.rainafter.app.gazekeep.core.model.GazeConfig
import cn.rainafter.app.gazekeep.core.model.PowerConnectionState
import cn.rainafter.app.gazekeep.core.model.PowerSnapshot
import cn.rainafter.app.gazekeep.core.model.Readiness
import cn.rainafter.app.gazekeep.core.model.Sensitivity
import cn.rainafter.app.gazekeep.core.model.SetupStep
import cn.rainafter.app.gazekeep.engine.camera.CaptureOutcome
import cn.rainafter.app.gazekeep.engine.camera.CaptureOwnershipCoordinator
import cn.rainafter.app.gazekeep.engine.camera.FrameSource
import cn.rainafter.app.gazekeep.engine.classify.FrameClassifier
import cn.rainafter.app.gazekeep.engine.config.ConfigStore
import cn.rainafter.app.gazekeep.engine.gate.AndroidPowerStateReader
import cn.rainafter.app.gazekeep.runtime.RuntimeStatusStore
import cn.rainafter.app.gazekeep.selftest.SelfTestCoordinator
import cn.rainafter.app.gazekeep.ui.contract.ControllerState
import cn.rainafter.app.gazekeep.ui.contract.UiNotice
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadows.ShadowLog
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

@RunWith(RobolectricTestRunner::class)
class AndroidGazeKeepControllerRecoveryTest {
  @After
  fun tearDown() {
    RuntimeStatusStore.resetForTest()
    runBlocking(Dispatchers.IO) {
      ConfigStore(RuntimeEnvironment.getApplication()).resetForTest()
    }
  }

  private fun createStore(enabled: Boolean): ConfigStore {
    val context = RuntimeEnvironment.getApplication()
    return ConfigStore(context).apply {
      runBlocking(Dispatchers.IO) {
        resetForTest()
        completeSelfTest()
        update { GazeConfig(enabled = enabled, backendLock = BackendLock.Auto) }
      }
    }
  }

  private fun readiness(
    cameraGranted: Boolean = true,
    shizuku: Readiness = Readiness.Ready,
  ): BackendReadinessSnapshot = BackendReadinessSnapshot(
    cameraGranted = cameraGranted,
    backends = mapOf(
      BackendId.Lsposed to Readiness.NeedsSetup(SetupStep.InstallFramework),
      BackendId.Shizuku to shizuku,
      BackendId.Accessibility to Readiness.NeedsSetup(SetupStep.EnableAccessibilityService),
    ),
    hideCameraIndicatorReady = false,
  )

  private fun pumpMain() {
    shadowOf(Looper.getMainLooper()).idle()
  }

  private fun awaitState(
    controller: AndroidGazeKeepController,
    timeoutMs: Long = 5_000L,
    predicate: (ControllerState) -> Boolean,
  ) {
    val deadline = System.currentTimeMillis() + timeoutMs
    while (!predicate(controller.state.value)) {
      check(System.currentTimeMillis() < deadline) {
        "Timed out waiting for state: ${controller.state.value}"
      }
      pumpMain()
      Thread.sleep(10)
    }
    pumpMain()
  }

  private fun runSuspendWithMainPump(block: suspend () -> Unit) {
    var failure: Throwable? = null
    val job = CoroutineScope(Dispatchers.Default).launch {
      try {
        block()
      } catch (t: Throwable) {
        failure = t
      }
    }
    val deadline = System.currentTimeMillis() + 5_000L
    while (!job.isCompleted) {
      check(System.currentTimeMillis() < deadline) { "Timed out waiting for coroutine" }
      pumpMain()
      Thread.sleep(10)
    }
    pumpMain()
    failure?.let { throw it }
  }

  private fun fakeSelfTestFactory(
    store: ConfigStore,
  ): (CoroutineScope, CaptureOwnershipCoordinator) -> SelfTestCoordinator {
    val source = object : FrameSource {
      override suspend fun capture(plan: CapturePlan, onFrame: (ImageProxy) -> Boolean) = CaptureOutcome.Completed
      override fun close() = Unit
    }
    val classifier = object : FrameClassifier {
      override suspend fun classify(image: ImageProxy, sensitivity: Sensitivity) = FrameVerdict.Looking
      override fun close() = Unit
    }
    return { scope, ownership ->
      SelfTestCoordinator(scope, source, classifier, store::completeSelfTest, { 0L }, ownership)
    }
  }

  @Test
  fun foregroundRefreshReconfiguresKilledServiceWithinCooldownBounds() {
    RuntimeStatusStore.resetForTest()
    val context = RuntimeEnvironment.getApplication()
    val store = createStore(enabled = true)
    var clock = 10_000L
    var reconfigureCalls = 0
    val controller = AndroidGazeKeepController(
      context = context,
      store = store,
      ownership = CaptureOwnershipCoordinator(),
      readinessReader = { readiness(cameraGranted = true) },
      reconfigureAction = { reconfigureCalls++ },
      stopAction = {},
      cameraAvailabilityProbe = { CameraAvailabilityStatus.Available },
      powerStateReader = {
        PowerSnapshot(
          batteryPercent = 80,
          connection = PowerConnectionState.Disconnected,
          chargeActivity = BatteryChargeActivity.Discharging,
          powerSaveMode = false,
        )
      },
      retryRateLimitedBackends = { false },
      uptimeClock = { clock },
      attachSystemListeners = false,
      syncIndicator = {},
      selfTestFactory = fakeSelfTestFactory(store),
    )
    try {
      awaitState(controller) { it.loaded && it.config.enabled && it.selfTestPassed }
      assertEquals(1, reconfigureCalls)

      RuntimeStatusStore.updateRunning(running = false, backend = null)
      RuntimeStatusStore.markUnexpectedStop()
      awaitState(controller) { it.unexpectedStopDetected && !it.serviceRunning }

      clock += 6_000L
      controller.refresh()
      pumpMain()
      assertEquals(2, reconfigureCalls)

      // 5 秒防抖窗口内不重复重启服务。
      clock += 1_000L
      controller.refresh()
      pumpMain()
      assertEquals(2, reconfigureCalls)

      // 超出 5 秒窗口后若仍异常停止，允许再次尝试自愈。
      clock += 5_000L
      controller.refresh()
      pumpMain()
      assertEquals(3, reconfigureCalls)
    } finally {
      controller.close()
    }
  }

  @Test
  fun foregroundRefreshDoesNotSelfHealWhenDisabledOrMissingPrerequisites() {
    RuntimeStatusStore.resetForTest()
    val context = RuntimeEnvironment.getApplication()
    val disabledStore = createStore(enabled = false)
    var reconfigureCalls = 0
    val disabledController = AndroidGazeKeepController(
      context = context,
      store = disabledStore,
      ownership = CaptureOwnershipCoordinator(),
      readinessReader = { readiness(cameraGranted = true) },
      reconfigureAction = { reconfigureCalls++ },
      stopAction = {},
      cameraAvailabilityProbe = { CameraAvailabilityStatus.Available },
      powerStateReader = { PowerSnapshot() },
      retryRateLimitedBackends = { false },
      uptimeClock = { 20_000L },
      attachSystemListeners = false,
      syncIndicator = {},
      selfTestFactory = fakeSelfTestFactory(disabledStore),
    )
    try {
      awaitState(disabledController) { it.loaded && !it.config.enabled }
      disabledController.refresh()
      pumpMain()
      assertEquals(0, reconfigureCalls)
    } finally {
      disabledController.close()
    }

    val noCamStore = createStore(enabled = true)
    var noCamCalls = 0
    val noCamController = AndroidGazeKeepController(
      context = context,
      store = noCamStore,
      ownership = CaptureOwnershipCoordinator(),
      readinessReader = { readiness(cameraGranted = false) },
      reconfigureAction = { noCamCalls++ },
      stopAction = {},
      cameraAvailabilityProbe = { CameraAvailabilityStatus.Unknown },
      powerStateReader = { PowerSnapshot() },
      retryRateLimitedBackends = { false },
      uptimeClock = { 20_000L },
      attachSystemListeners = false,
      syncIndicator = {},
      selfTestFactory = fakeSelfTestFactory(noCamStore),
    )
    try {
      awaitState(noCamController) { it.loaded && it.config.enabled }
      noCamCalls = 0
      RuntimeStatusStore.markUnexpectedStop()
      pumpMain()
      noCamController.refresh()
      pumpMain()
      assertEquals(0, noCamCalls)
    } finally {
      noCamController.close()
    }
  }

  @Test
  fun foregroundRefreshRetriesRateLimitedBackendsWhenServiceRunning() {
    RuntimeStatusStore.resetForTest()
    val context = RuntimeEnvironment.getApplication()
    val store = createStore(enabled = true)
    var clock = 30_000L
    var retryCalls = 0
    val controller = AndroidGazeKeepController(
      context = context,
      store = store,
      ownership = CaptureOwnershipCoordinator(),
      readinessReader = { readiness(cameraGranted = true, shizuku = Readiness.Unavailable("bind timeout")) },
      reconfigureAction = {},
      stopAction = {},
      cameraAvailabilityProbe = { CameraAvailabilityStatus.Available },
      powerStateReader = { PowerSnapshot() },
      retryRateLimitedBackends = {
        retryCalls++
        true
      },
      uptimeClock = { clock },
      attachSystemListeners = false,
      syncIndicator = {},
      selfTestFactory = fakeSelfTestFactory(store),
    )
    try {
      awaitState(controller) { it.loaded && it.config.enabled }
      RuntimeStatusStore.updateRunning(running = true, backend = null, startedAtUptime = 10_000L)
      RuntimeStatusStore.updateRecoveryState(
        BackendId.Shizuku,
        BackendRecoveryState.RateLimited(reason = "timeout", failedAttempts = 6),
      )
      awaitState(controller) {
        it.serviceRunning &&
          it.recoveryStates[BackendId.Shizuku] is BackendRecoveryState.RateLimited
      }

      controller.refresh()
      pumpMain()
      assertEquals(1, retryCalls)

      // 冷却窗口内不重复触发限频重试。
      clock += 1_000L
      controller.refresh()
      pumpMain()
      assertEquals(1, retryCalls)
    } finally {
      controller.close()
    }
  }

  @Test
  fun runDiagnosticsUpdatesNonInvasiveProbeAndClearDiagnosticsResetsRecords() {
    RuntimeStatusStore.resetForTest()
    val context = RuntimeEnvironment.getApplication()
    val store = createStore(enabled = true)
    val controller = AndroidGazeKeepController(
      context = context,
      store = store,
      ownership = CaptureOwnershipCoordinator(),
      readinessReader = { readiness(cameraGranted = true) },
      reconfigureAction = {},
      stopAction = {},
      cameraAvailabilityProbe = { CameraAvailabilityStatus.Busy },
      powerStateReader = {
        PowerSnapshot(
          batteryPercent = 42,
          connection = PowerConnectionState.Connected,
          chargeActivity = BatteryChargeActivity.Charging,
          powerSaveMode = true,
        )
      },
      retryRateLimitedBackends = { false },
      uptimeClock = { 55_000L },
      attachSystemListeners = false,
      syncIndicator = {},
      selfTestFactory = fakeSelfTestFactory(store),
    )
    try {
      awaitState(controller) { it.loaded && it.config.enabled }
      RuntimeStatusStore.recordDecisionRecord(
        DecisionRecord(
          uptime = 50_000L,
          foregroundPackage = "com.example.reader",
          attention = Attention.Away,
          reason = DecisionReason.NotLooking,
          backend = null,
          extended = false,
          latencyMs = 80L,
        ),
      )
      RuntimeStatusStore.updateRecoveryState(
        BackendId.Shizuku,
        BackendRecoveryState.Recovered(atUptime = 49_000L, attempts = 2),
        BackendRecoveryRecord(
          backend = BackendId.Shizuku,
          atUptime = 49_000L,
          triggerReason = "dead",
          attempts = 2,
          lastDelayMs = 2_000L,
          outcome = BackendRecoveryOutcome.Recovered,
        ),
      )
      RuntimeStatusStore.markUnexpectedStop()
      awaitState(controller) { it.lastRecord != null && it.lastRecovery != null && it.unexpectedStopDetected }

      runSuspendWithMainPump { controller.runDiagnostics() }
      val afterProbe = controller.state.value
      assertEquals(CameraAvailabilityStatus.Busy, afterProbe.diagnostics.cameraAvailability)
      assertEquals(42, afterProbe.diagnostics.batteryPercent)
      assertEquals(true, afterProbe.diagnostics.isCharging)
      assertEquals(true, afterProbe.diagnostics.powerSaveMode)
      assertTrue(afterProbe.unexpectedStopDetected)
    } finally {
      controller.close()
    }
  }

  @Test
  fun cameraGrantAutomaticallyUpdatesNoticeToSelfTestAndClearsOnCompletion() {
    RuntimeStatusStore.resetForTest()
    val context = RuntimeEnvironment.getApplication()
    val store = ConfigStore(context).apply {
      runBlocking(Dispatchers.IO) { resetForTest() }
    }
    var cameraGranted = false
    val controller = AndroidGazeKeepController(
      context = context,
      store = store,
      ownership = CaptureOwnershipCoordinator(),
      readinessReader = {
        readiness(cameraGranted = cameraGranted, shizuku = Readiness.NeedsSetup(SetupStep.GrantShizukuPermission))
      },
      reconfigureAction = {},
      stopAction = {},
      cameraAvailabilityProbe = { CameraAvailabilityStatus.Available },
      powerStateReader = { PowerSnapshot() },
      retryRateLimitedBackends = { false },
      uptimeClock = { 10_000L },
      attachSystemListeners = false,
      syncIndicator = {},
      selfTestFactory = fakeSelfTestFactory(store),
    )
    try {
      awaitState(controller) { it.loaded }
      controller.refresh()
      awaitState(controller) { it.notice == UiNotice.NeedsCamera }

      // 首次获取相机权限后无需手动点开启，首页自动给出自检提示。
      cameraGranted = true
      controller.refresh()
      awaitState(controller) { it.cameraGranted && it.notice == UiNotice.NeedsSelfTest }

      // 自检通过后，自动清除自检提示；修改无关设置也不误清有效提示。
      runSuspendWithMainPump {
        controller.beginSelfTest()
        controller.captureSelfTest()
      }
      controller.updateConfigForTest(leadMillis = 5_000L)
      assertEquals(UiNotice.NeedsSelfTest, controller.state.value.notice)

      runSuspendWithMainPump { store.completeSelfTest() }
      awaitState(controller) { it.selfTestPassed && it.notice == null }
    } finally {
      controller.close()
    }
  }

  @Test
  fun beginSelfTestDoesNotMarkAlreadyPassedWhenCameraPermissionIsRevoked() {
    RuntimeStatusStore.resetForTest()
    val context = RuntimeEnvironment.getApplication()
    val store = ConfigStore(context).apply {
      runBlocking(Dispatchers.IO) {
        resetForTest()
        completeSelfTest()
      }
    }
    var cameraGranted = false
    val controller = AndroidGazeKeepController(
      context = context,
      store = store,
      ownership = CaptureOwnershipCoordinator(),
      readinessReader = {
        readiness(cameraGranted = cameraGranted, shizuku = Readiness.Ready)
      },
      reconfigureAction = {},
      stopAction = {},
      cameraAvailabilityProbe = { CameraAvailabilityStatus.Available },
      powerStateReader = { PowerSnapshot() },
      retryRateLimitedBackends = { false },
      uptimeClock = { 10_000L },
      attachSystemListeners = false,
      syncIndicator = {},
      selfTestFactory = fakeSelfTestFactory(store),
    )
    try {
      awaitState(controller) { it.loaded && it.selfTestPassed && !it.cameraGranted }
      runSuspendWithMainPump { controller.beginSelfTest() }
      assertEquals(cn.rainafter.app.gazekeep.core.policy.AutoCameraPhase.Idle, controller.selfTest.value.phase)

      // 撤销后重新授予相机权限，向导进入待开始态而非直接跳过检测。
      cameraGranted = true
      controller.refresh()
      awaitState(controller) { it.cameraGranted }
      assertEquals(cn.rainafter.app.gazekeep.core.policy.AutoCameraPhase.Idle, controller.selfTest.value.phase)
    } finally {
      controller.close()
    }
  }

  @Test
  fun shizukuGrantSyncsRunningSessionAndTransitionsNoticeFromNeedsBackendToEmptyScope() {
    RuntimeStatusStore.resetForTest()
    val context = RuntimeEnvironment.getApplication()
    val store = createStore(enabled = true)
    var shizukuReady = false
    var syncCalls = 0
    val controller = AndroidGazeKeepController(
      context = context,
      store = store,
      ownership = CaptureOwnershipCoordinator(),
      readinessReader = {
        readiness(
          cameraGranted = true,
          shizuku = if (shizukuReady) Readiness.Ready else Readiness.NeedsSetup(SetupStep.GrantShizukuPermission),
        )
      },
      reconfigureAction = {},
      stopAction = {},
      cameraAvailabilityProbe = { CameraAvailabilityStatus.Available },
      powerStateReader = { PowerSnapshot() },
      retryRateLimitedBackends = { false },
      uptimeClock = { 20_000L },
      attachSystemListeners = false,
      syncIndicator = {},
      selfTestFactory = fakeSelfTestFactory(store),
      syncSessionBackends = {
        syncCalls++
        RuntimeStatusStore.updateBackendReadiness(BackendId.Shizuku, Readiness.Ready)
        RuntimeStatusStore.updateRunning(running = true, backend = BackendId.Shizuku, startedAtUptime = 1_000L)
        true
      },
    )
    try {
      awaitState(controller) { it.loaded && it.config.enabled }
      RuntimeStatusStore.updateBackendReadiness(
        BackendId.Shizuku,
        Readiness.NeedsSetup(SetupStep.GrantShizukuPermission),
      )
      RuntimeStatusStore.updateRunning(running = true, backend = null, startedAtUptime = 1_000L)
      controller.refresh()
      awaitState(controller) { it.notice == UiNotice.NeedsBackend }

      // 授予 Shizuku 权限后，refresh 自动触发运行态同步并切换为白名单为空提示。
      shizukuReady = true
      controller.refresh()
      awaitState(controller) { it.activeBackend == BackendId.Shizuku && it.notice == UiNotice.EmptyScope }
      assertEquals(1, syncCalls)

      // 选中应用后提示自动清除，修改其他参数也不会残留或误删。
      runSuspendWithMainPump {
        controller.updateConfig { it.copy(whitelistPackages = setOf("com.example.reader")) }
      }
      awaitState(controller) { it.config.whitelistPackages.isNotEmpty() && it.notice == null }
    } finally {
      controller.close()
    }
  }

  @Test
  fun concurrentRefreshCallsKeepLatestResultWithoutOutOfOrderOverwrite() {
    RuntimeStatusStore.resetForTest()
    val context = RuntimeEnvironment.getApplication()
    val store = createStore(enabled = false)
    val firstGate = CompletableDeferred<Unit>()
    var calls = 0
    val controller = AndroidGazeKeepController(
      context = context,
      store = store,
      ownership = CaptureOwnershipCoordinator(),
      readinessReader = {
        if (calls++ == 0) {
          firstGate.await()
          readiness(cameraGranted = false, shizuku = Readiness.NeedsSetup(SetupStep.StartShizuku))
        } else {
          readiness(cameraGranted = true, shizuku = Readiness.Ready)
        }
      },
      reconfigureAction = {},
      stopAction = {},
      cameraAvailabilityProbe = { CameraAvailabilityStatus.Available },
      powerStateReader = { PowerSnapshot() },
      retryRateLimitedBackends = { false },
      uptimeClock = { 30_000L },
      attachSystemListeners = false,
      syncIndicator = {},
      selfTestFactory = fakeSelfTestFactory(store),
    )
    try {
      awaitState(controller) { it.loaded }
      controller.refresh()
      controller.refresh()
      pumpMain()
      firstGate.complete(Unit)
      awaitState(controller) { it.cameraGranted && it.backends[BackendId.Shizuku] == Readiness.Ready }
    } finally {
      controller.close()
    }
  }

  @Test
  fun refreshAfterDiagnosticsUpdatesPowerStateAndCameraAvailability() {
    RuntimeStatusStore.resetForTest()
    val context = RuntimeEnvironment.getApplication()
    val store = createStore(enabled = true)
    var availability = CameraAvailabilityStatus.Busy
    var power = PowerSnapshot(
      batteryPercent = 18,
      connection = PowerConnectionState.Disconnected,
      chargeActivity = BatteryChargeActivity.Discharging,
      powerSaveMode = true,
    )
    val controller = AndroidGazeKeepController(
      context = context,
      store = store,
      ownership = CaptureOwnershipCoordinator(),
      readinessReader = { readiness(cameraGranted = true) },
      reconfigureAction = {},
      stopAction = {},
      cameraAvailabilityProbe = { availability },
      powerStateReader = { power },
      retryRateLimitedBackends = { false },
      uptimeClock = { 40_000L },
      attachSystemListeners = false,
      syncIndicator = {},
      selfTestFactory = fakeSelfTestFactory(store),
    )
    try {
      awaitState(controller) { it.loaded }
      runSuspendWithMainPump { controller.runDiagnostics() }
      assertEquals(CameraAvailabilityStatus.Busy, controller.state.value.diagnostics.cameraAvailability)
      assertEquals(true, controller.state.value.diagnostics.powerSaveMode)

      availability = CameraAvailabilityStatus.Available
      power = PowerSnapshot(
        batteryPercent = 19,
        connection = PowerConnectionState.Connected,
        chargeActivity = BatteryChargeActivity.Charging,
        powerSaveMode = false,
      )
      controller.refresh()
      awaitState(controller) {
        it.diagnostics.cameraAvailability == CameraAvailabilityStatus.Available &&
          it.diagnostics.isCharging == true &&
          it.diagnostics.powerSaveMode == false &&
          it.diagnostics.batteryPercent == 19
      }
    } finally {
      controller.close()
    }
  }

  @Test
  fun runtimeBackendReadinessChangeTriggersRefresh() {
    RuntimeStatusStore.resetForTest()
    val context = RuntimeEnvironment.getApplication()
    val store = createStore(enabled = true)
    var reads = 0
    val controller = AndroidGazeKeepController(
      context = context,
      store = store,
      ownership = CaptureOwnershipCoordinator(),
      readinessReader = {
        reads++
        readiness(cameraGranted = true)
      },
      reconfigureAction = {},
      stopAction = {},
      cameraAvailabilityProbe = { CameraAvailabilityStatus.Available },
      powerStateReader = { PowerSnapshot() },
      retryRateLimitedBackends = { false },
      uptimeClock = { 50_000L },
      attachSystemListeners = false,
      syncIndicator = {},
      selfTestFactory = fakeSelfTestFactory(store),
    )
    try {
      awaitState(controller) { it.loaded }
      val baselineReads = reads
      RuntimeStatusStore.updateBackendReadiness(
        BackendId.Lsposed,
        Readiness.Unavailable("lsposed register unavailable"),
      )
      awaitState(controller) { reads > baselineReads }
    } finally {
      controller.close()
    }
  }

  @Test
  fun runtimeRecoveryOrActiveBackendChangeRefreshesProbeAndSyncsNotice() {
    RuntimeStatusStore.resetForTest()
    val context = RuntimeEnvironment.getApplication()
    val store = createStore(enabled = true)
    var reads = 0
    val controller = AndroidGazeKeepController(
      context = context,
      store = store,
      ownership = CaptureOwnershipCoordinator(),
      readinessReader = {
        reads++
        val status = RuntimeStatusStore.status.value
        BackendReadinessSnapshot(
          cameraGranted = true,
          backends = mapOf(
            BackendId.Lsposed to BackendReadinessProbe.resolveLsposedReadiness(Readiness.Ready, status),
            BackendId.Shizuku to Readiness.NeedsSetup(SetupStep.GrantShizukuPermission),
            BackendId.Accessibility to Readiness.NeedsSetup(SetupStep.EnableAccessibilityService),
          ),
          hideCameraIndicatorReady = false,
        )
      },
      reconfigureAction = {},
      stopAction = {},
      cameraAvailabilityProbe = { CameraAvailabilityStatus.Available },
      powerStateReader = { PowerSnapshot() },
      retryRateLimitedBackends = { false },
      uptimeClock = { 55_000L },
      attachSystemListeners = false,
      syncIndicator = {},
      selfTestFactory = fakeSelfTestFactory(store),
    )
    try {
      RuntimeStatusStore.updateRunning(running = true, backend = BackendId.Lsposed, startedAtUptime = 1_000L)
      awaitState(controller) { it.loaded && it.activeBackend == BackendId.Lsposed }
      val afterStartReads = reads

      // 会话内切离活跃后端且恢复状态记录为 Unrecoverable(register_denied)，即使 backendReadiness 未变也触发刷新并展示 NeedsBackend。
      RuntimeStatusStore.updateRunning(running = true, backend = null, startedAtUptime = 1_000L)
      RuntimeStatusStore.updateRecoveryState(
        BackendId.Lsposed,
        BackendRecoveryState.Unrecoverable(SetupStep.Reboot, "register_denied"),
      )
      awaitState(controller) {
        reads > afterStartReads &&
          it.backends[BackendId.Lsposed] == Readiness.NeedsSetup(SetupStep.Reboot) &&
          it.notice == UiNotice.NeedsBackend
      }
    } finally {
      controller.close()
    }
  }

  @Test
  fun runDiagnosticsSelfHealsKilledServiceAndRetriesRateLimitedBackendsImmediately() {
    RuntimeStatusStore.resetForTest()
    val context = RuntimeEnvironment.getApplication()
    val store = createStore(enabled = true)
    var reconfigureCalls = 0
    var retryCalls = 0
    val controller = AndroidGazeKeepController(
      context = context,
      store = store,
      ownership = CaptureOwnershipCoordinator(),
      readinessReader = { readiness(cameraGranted = true, shizuku = Readiness.Unavailable("bind timeout")) },
      reconfigureAction = { reconfigureCalls++ },
      stopAction = {},
      cameraAvailabilityProbe = { CameraAvailabilityStatus.Available },
      powerStateReader = { PowerSnapshot() },
      retryRateLimitedBackends = {
        retryCalls++
        true
      },
      uptimeClock = { 60_000L },
      attachSystemListeners = false,
      syncIndicator = {},
      selfTestFactory = fakeSelfTestFactory(store),
    )
    try {
      awaitState(controller) { it.loaded && it.config.enabled }
      assertEquals(1, reconfigureCalls)

      // 冷却窗口内服务被杀时，runDiagnostics 应立即尝试自愈而非等待 5 秒冷却。
      RuntimeStatusStore.updateRunning(running = false, backend = null)
      RuntimeStatusStore.markUnexpectedStop()
      awaitState(controller) { it.unexpectedStopDetected && !it.serviceRunning }
      runSuspendWithMainPump { controller.runDiagnostics() }
      assertEquals(2, reconfigureCalls)

      // 运行中存在 RateLimited 后端且探针可见锁定后端不可用时，runDiagnostics 触发重试恢复。
      RuntimeStatusStore.updateRunning(running = true, backend = null, startedAtUptime = 10_000L)
      RuntimeStatusStore.updateRecoveryState(
        BackendId.Shizuku,
        BackendRecoveryState.RateLimited(reason = "timeout", failedAttempts = 6),
      )
      awaitState(controller) {
        it.serviceRunning &&
          it.recoveryStates[BackendId.Shizuku] is BackendRecoveryState.RateLimited
      }
      val beforeDiagRetries = retryCalls
      runSuspendWithMainPump { controller.runDiagnostics() }
      assertEquals(beforeDiagRetries + 1, retryCalls)
    } finally {
      controller.close()
    }
  }

  private fun AndroidGazeKeepController.updateConfigForTest(leadMillis: Long) {
    runSuspendWithMainPump { updateConfig { it.copy(leadMillis = leadMillis) } }
  }

  @Test
  fun refreshLoopSurvivesProbeFailureAndRecoversOnNextRefresh() {
    RuntimeStatusStore.resetForTest()
    val context = RuntimeEnvironment.getApplication()
    val store = createStore(enabled = true)
    var calls = 0
    var stopCalls = 0
    val controller = AndroidGazeKeepController(
      context = context,
      store = store,
      ownership = CaptureOwnershipCoordinator(),
      readinessReader = {
        calls++
        if (calls == 1) {
          throw IllegalStateException("transient readiness failure")
        }
        readiness(cameraGranted = true, shizuku = Readiness.Ready)
      },
      reconfigureAction = {},
      stopAction = { stopCalls++ },
      cameraAvailabilityProbe = { CameraAvailabilityStatus.Available },
      powerStateReader = {
        PowerSnapshot(
          batteryPercent = 75,
          connection = PowerConnectionState.Disconnected,
          chargeActivity = BatteryChargeActivity.Discharging,
          powerSaveMode = false,
        )
      },
      retryRateLimitedBackends = { false },
      uptimeClock = { 10_000L },
      attachSystemListeners = false,
      syncIndicator = {},
      selfTestFactory = fakeSelfTestFactory(store),
    )
    try {
      awaitState(controller) { it.loaded }
      controller.refresh()
      awaitState(controller) { calls >= 1 && it.refreshFailed && !it.readinessFresh }
      assertEquals(UiNotice.RefreshDegraded, controller.state.value.notice)
      assertEquals(0, stopCalls)

      controller.refresh()
      awaitState(controller) {
        calls >= 2 &&
          it.readinessFresh &&
          !it.refreshFailed &&
          it.cameraGranted &&
          it.backends[BackendId.Shizuku] == Readiness.Ready
      }
      assertEquals(0, stopCalls)
    } finally {
      controller.close()
    }
  }

  @Test
  fun continuousFailuresNeverWriteFakeDefaultsOrStopRunningBackend() {
    RuntimeStatusStore.resetForTest()
    val context = RuntimeEnvironment.getApplication()
    val store = createStore(enabled = true)
    var failReadiness = false
    var failPower = false
    var failCamera = false
    var stopCalls = 0
    val controller = AndroidGazeKeepController(
      context = context,
      store = store,
      ownership = CaptureOwnershipCoordinator(),
      readinessReader = {
        if (failReadiness) throw IllegalStateException("readiness exploded")
        readiness(cameraGranted = true, shizuku = Readiness.Ready)
      },
      reconfigureAction = {},
      stopAction = { stopCalls++ },
      cameraAvailabilityProbe = {
        if (failCamera) throw IllegalStateException("camera probe exploded")
        CameraAvailabilityStatus.Available
      },
      powerStateReader = {
        if (failPower) throw SecurityException("power probe exploded")
        PowerSnapshot(
          batteryPercent = 82,
          connection = PowerConnectionState.Connected,
          chargeActivity = BatteryChargeActivity.Charging,
          powerSaveMode = false,
        )
      },
      retryRateLimitedBackends = { false },
      uptimeClock = { 15_000L },
      attachSystemListeners = false,
      syncIndicator = {},
      selfTestFactory = fakeSelfTestFactory(store),
    )
    try {
      awaitState(controller) { it.loaded }
      runSuspendWithMainPump { controller.runDiagnostics() }
      assertTrue(controller.state.value.readinessFresh)
      assertFalse(controller.state.value.refreshFailed)
      assertTrue(controller.state.value.cameraGranted)
      assertEquals(Readiness.Ready, controller.state.value.backends[BackendId.Shizuku])
      assertEquals(82, controller.state.value.diagnostics.batteryPercent)
      assertEquals(true, controller.state.value.diagnostics.isCharging)
      assertEquals(CameraAvailabilityStatus.Available, controller.state.value.diagnostics.cameraAvailability)

      // 连续探针失败不得覆盖既有真实状态为默认值，也不得停止已运行的后端。
      failReadiness = true
      failPower = true
      failCamera = true
      repeat(3) {
        controller.refresh()
        pumpMain()
      }
      awaitState(controller) { !it.readinessFresh && it.refreshFailed }
      val degraded = controller.state.value
      assertTrue(degraded.cameraGranted)
      assertEquals(Readiness.Ready, degraded.backends[BackendId.Shizuku])
      assertEquals(82, degraded.diagnostics.batteryPercent)
      assertEquals(true, degraded.diagnostics.isCharging)
      assertEquals(CameraAvailabilityStatus.Available, degraded.diagnostics.cameraAvailability)
      assertEquals(UiNotice.RefreshDegraded, degraded.notice)
      assertEquals(0, stopCalls)
    } finally {
      controller.close()
    }
  }

  @Test
  fun closeCancelsInFlightRefreshWithoutLateWriteBack() {
    RuntimeStatusStore.resetForTest()
    val context = RuntimeEnvironment.getApplication()
    val store = createStore(enabled = false)
    val entered = CompletableDeferred<Unit>()
    val release = CompletableDeferred<Unit>()
    val controller = AndroidGazeKeepController(
      context = context,
      store = store,
      ownership = CaptureOwnershipCoordinator(),
      readinessReader = {
        entered.complete(Unit)
        release.await()
        readiness(cameraGranted = true, shizuku = Readiness.Ready)
      },
      reconfigureAction = {},
      stopAction = {},
      cameraAvailabilityProbe = { CameraAvailabilityStatus.Available },
      powerStateReader = {
        PowerSnapshot(
          batteryPercent = 50,
          connection = PowerConnectionState.Disconnected,
          chargeActivity = BatteryChargeActivity.Discharging,
          powerSaveMode = false,
        )
      },
      retryRateLimitedBackends = { false },
      uptimeClock = { 25_000L },
      attachSystemListeners = false,
      syncIndicator = {},
      selfTestFactory = fakeSelfTestFactory(store),
    )
    awaitState(controller) { it.loaded }
    controller.refresh()
    runSuspendWithMainPump { entered.await() }
    assertFalse(controller.state.value.cameraGranted)

    // 刷新挂起中途关闭控制器，释放门控后绝不能发生迟到写回。
    controller.close()
    release.complete(Unit)
    pumpMain()
    assertFalse(controller.state.value.cameraGranted)
    assertFalse(controller.state.value.readinessFresh)
  }

  @Test
  fun setEnabledRefusesStaleReadinessWhenProbeFailsAndSucceedsAfterRecovery() {
    RuntimeStatusStore.resetForTest()
    val context = RuntimeEnvironment.getApplication()
    val store = createStore(enabled = false)
    var failReadiness = false
    var stopCalls = 0
    val controller = AndroidGazeKeepController(
      context = context,
      store = store,
      ownership = CaptureOwnershipCoordinator(),
      readinessReader = {
        if (failReadiness) throw IllegalStateException("readiness unavailable")
        readiness(cameraGranted = true, shizuku = Readiness.Ready)
      },
      reconfigureAction = {},
      stopAction = { stopCalls++ },
      cameraAvailabilityProbe = { CameraAvailabilityStatus.Available },
      powerStateReader = {
        PowerSnapshot(
          batteryPercent = 70,
          connection = PowerConnectionState.Disconnected,
          chargeActivity = BatteryChargeActivity.Discharging,
          powerSaveMode = false,
        )
      },
      retryRateLimitedBackends = { false },
      uptimeClock = { 30_000L },
      attachSystemListeners = false,
      syncIndicator = {},
      selfTestFactory = fakeSelfTestFactory(store),
    )
    try {
      awaitState(controller) { it.loaded }
      controller.refresh()
      awaitState(controller) { it.readinessFresh && it.cameraGranted }

      // 先让探针失败使新鲜度降级，随后尝试启用不得沿用旧缓存通过检查，也不得误停服务。
      failReadiness = true
      controller.refresh()
      awaitState(controller) { !it.readinessFresh && it.refreshFailed }

      runSuspendWithMainPump { controller.setEnabled(true) }
      assertFalse(controller.state.value.config.enabled)
      assertFalse(controller.state.value.readinessFresh)
      assertEquals(0, stopCalls)

      // 探针恢复后再次启用应自动重新探测并成功启用。
      failReadiness = false
      runSuspendWithMainPump { controller.setEnabled(true) }
      awaitState(controller) { it.config.enabled && it.readinessFresh && !it.refreshFailed }
      assertEquals(0, stopCalls)
    } finally {
      controller.close()
    }
  }

  @Test
  fun powerBroadcastFailureIsIsolatedAndDoesNotOverwriteExistingDiagnostics() {
    RuntimeStatusStore.resetForTest()
    val context = RuntimeEnvironment.getApplication()
    val store = createStore(enabled = true)
    var failPower = false
    var stopCalls = 0
    val controller = AndroidGazeKeepController(
      context = context,
      store = store,
      ownership = CaptureOwnershipCoordinator(),
      readinessReader = { readiness(cameraGranted = true, shizuku = Readiness.Ready) },
      reconfigureAction = {},
      stopAction = { stopCalls++ },
      cameraAvailabilityProbe = { CameraAvailabilityStatus.Available },
      powerStateReader = {
        if (failPower) throw RuntimeException("battery service error")
        PowerSnapshot(
          batteryPercent = 64,
          connection = PowerConnectionState.Connected,
          chargeActivity = BatteryChargeActivity.Charging,
          powerSaveMode = false,
        )
      },
      retryRateLimitedBackends = { false },
      uptimeClock = { 35_000L },
      attachSystemListeners = false,
      syncIndicator = {},
      selfTestFactory = fakeSelfTestFactory(store),
    )
    try {
      awaitState(controller) { it.loaded }
      controller.refresh()
      awaitState(controller) { it.diagnostics.batteryPercent == 64 && it.diagnostics.isCharging == true }

      failPower = true
      controller.handlePowerBroadcast()
      awaitState(controller) { it.refreshFailed }
      assertEquals(64, controller.state.value.diagnostics.batteryPercent)
      assertEquals(true, controller.state.value.diagnostics.isCharging)
      assertEquals(0, stopCalls)
    } finally {
      controller.close()
    }
  }

  @Test
  fun returningFromPermissionScreenRecoversAfterTransientFirstRefreshFailure() {
    RuntimeStatusStore.resetForTest()
    val context = RuntimeEnvironment.getApplication()
    val store = createStore(enabled = true)
    var reconfigureCalls = 0
    var phase = 0
    val controller = AndroidGazeKeepController(
      context = context,
      store = store,
      ownership = CaptureOwnershipCoordinator(),
      readinessReader = {
        when (phase) {
          0 -> readiness(cameraGranted = false, shizuku = Readiness.Ready)
          1 -> throw IllegalStateException("temporary permission query error")
          else -> readiness(cameraGranted = true, shizuku = Readiness.Ready)
        }
      },
      reconfigureAction = { reconfigureCalls++ },
      stopAction = {},
      cameraAvailabilityProbe = { CameraAvailabilityStatus.Available },
      powerStateReader = {
        PowerSnapshot(
          batteryPercent = 80,
          connection = PowerConnectionState.Disconnected,
          chargeActivity = BatteryChargeActivity.Discharging,
          powerSaveMode = false,
        )
      },
      retryRateLimitedBackends = { false },
      uptimeClock = { 45_000L },
      attachSystemListeners = false,
      syncIndicator = {},
      selfTestFactory = fakeSelfTestFactory(store),
    )
    try {
      awaitState(controller) { it.loaded }
      controller.refresh()
      awaitState(controller) { it.readinessFresh && !it.cameraGranted }
      val baselineReconfigures = reconfigureCalls

      // 首次返回刷新失败：保持降级提示，不崩溃。
      phase = 1
      controller.refresh()
      awaitState(controller) { !it.readinessFresh && it.notice == UiNotice.RefreshDegraded }

      // 下一次刷新恢复并确认已授权：清除降级并自动恢复引擎。
      phase = 2
      controller.refresh()
      awaitState(controller) { it.readinessFresh && !it.refreshFailed && it.cameraGranted }
      assertTrue(reconfigureCalls > baselineReconfigures)
    } finally {
      controller.close()
    }
  }

  @Test
  fun singleProbeFailureDoesNotBlockOtherProbesOrStopRunningBackend() {
    RuntimeStatusStore.resetForTest()
    val context = RuntimeEnvironment.getApplication()
    val store = createStore(enabled = true)
    var stopCalls = 0
    var powerShouldFail = true
    var cameraShouldFail = true
    val controller = AndroidGazeKeepController(
      context = context,
      store = store,
      ownership = CaptureOwnershipCoordinator(),
      readinessReader = { readiness(cameraGranted = true, shizuku = Readiness.Ready) },
      reconfigureAction = {},
      stopAction = { stopCalls++ },
      cameraAvailabilityProbe = {
        if (cameraShouldFail) throw IllegalStateException("camera probe failed")
        CameraAvailabilityStatus.Available
      },
      powerStateReader = {
        if (powerShouldFail) throw SecurityException("battery query failed")
        PowerSnapshot(
          batteryPercent = 66,
          connection = PowerConnectionState.Connected,
          chargeActivity = BatteryChargeActivity.Charging,
          powerSaveMode = false,
        )
      },
      retryRateLimitedBackends = { false },
      uptimeClock = { 20_000L },
      attachSystemListeners = false,
      syncIndicator = { throw IllegalStateException("indicator sync failed") },
      selfTestFactory = fakeSelfTestFactory(store),
    )
    try {
      awaitState(controller) { it.loaded }
      runSuspendWithMainPump { controller.runDiagnostics() }
      assertTrue(controller.state.value.cameraGranted)
      assertEquals(Readiness.Ready, controller.state.value.backends[BackendId.Shizuku])
      assertEquals(0, stopCalls)

      powerShouldFail = false
      cameraShouldFail = false
      controller.refresh()
      awaitState(controller) {
        it.diagnostics.batteryPercent == 66 &&
          it.diagnostics.isCharging == true &&
          it.diagnostics.cameraAvailability == CameraAvailabilityStatus.Available
      }
      assertEquals(0, stopCalls)
    } finally {
      controller.close()
    }
  }

  @Test
  fun powerBroadcastUpdatesThreeStatePowerWithoutMutatingHistoricalDecisionRecord() {
    RuntimeStatusStore.resetForTest()
    val context = RuntimeEnvironment.getApplication()
    val store = createStore(enabled = true)
    // 80% 充电保护停充（plugged = AC, status = NOT_CHARGING）与 100% 拔线残留 FULL 走统一解析器。
    var currentPower = AndroidPowerStateReader.parseValues(
      level = 80,
      scale = 100,
      plugged = BatteryManager.BATTERY_PLUGGED_AC,
      status = BatteryManager.BATTERY_STATUS_NOT_CHARGING,
      powerSaveMode = false,
    )
    val controller = AndroidGazeKeepController(
      context = context,
      store = store,
      ownership = CaptureOwnershipCoordinator(),
      readinessReader = { readiness(cameraGranted = true, shizuku = Readiness.Ready) },
      reconfigureAction = {},
      stopAction = {},
      cameraAvailabilityProbe = { CameraAvailabilityStatus.Available },
      powerStateReader = { currentPower },
      retryRateLimitedBackends = { false },
      uptimeClock = { 70_000L },
      attachSystemListeners = false,
      syncIndicator = {},
      selfTestFactory = fakeSelfTestFactory(store),
    )
    try {
      awaitState(controller) { it.loaded }
      RuntimeStatusStore.recordDecisionRecord(
        DecisionRecord(
          uptime = 65_000L,
          foregroundPackage = "com.example.reader",
          attention = Attention.Looking,
          reason = DecisionReason.Extended,
          backend = BackendId.Shizuku,
          extended = true,
          latencyMs = 120L,
          batteryPercent = 80,
          isCharging = true,
          powerConnection = PowerConnectionState.Connected,
        ),
      )
      controller.refresh()
      awaitState(controller) {
        it.diagnostics.powerConnection == PowerConnectionState.Connected &&
          it.diagnostics.chargeActivity == BatteryChargeActivity.PausedOrFull &&
          it.lastRecord?.powerConnection == PowerConnectionState.Connected
      }

      // 满电拔线且系统广播先于 sticky BATTERY_CHANGED 更新时，立即转为未接电，且历史 DecisionRecord 快照保持不变。
      controller.handlePowerBroadcast(Intent.ACTION_POWER_DISCONNECTED)
      awaitState(controller) {
        it.diagnostics.powerConnection == PowerConnectionState.Disconnected &&
          it.diagnostics.chargeActivity == BatteryChargeActivity.Discharging
      }
      assertEquals(PowerConnectionState.Connected, controller.state.value.lastRecord?.powerConnection)
      assertEquals(true, controller.state.value.lastRecord?.isCharging)

      // 100% 拔线残留 FULL（plugged = 0, status = FULL）严格保持未接电。
      currentPower = AndroidPowerStateReader.parseValues(
        level = 100,
        scale = 100,
        plugged = 0,
        status = BatteryManager.BATTERY_STATUS_FULL,
        powerSaveMode = false,
      )
      controller.refresh()
      awaitState(controller) {
        it.diagnostics.batteryPercent == 100 &&
          it.diagnostics.powerConnection == PowerConnectionState.Disconnected
      }
    } finally {
      controller.close()
    }
  }

  @Test
  fun captureSelfTestDoesNotOpenCameraIfPausedOrCancelledWhileProbingReadiness() {
    fun runScenario(interruptAction: (AndroidGazeKeepController) -> Unit, failureMessage: String) {
      RuntimeStatusStore.resetForTest()
      val context = RuntimeEnvironment.getApplication()
      val store = ConfigStore(context).apply {
        runBlocking(Dispatchers.IO) {
          resetForTest()
          update { GazeConfig(enabled = false, backendLock = BackendLock.Auto) }
        }
      }
      val ownership = CaptureOwnershipCoordinator()
      var captureCalls = 0
      val probeStarted = CompletableDeferred<Unit>()
      val probeGate = CompletableDeferred<Unit>()

      val controller = AndroidGazeKeepController(
        context = context,
        store = store,
        ownership = ownership,
        readinessReader = {
          probeStarted.complete(Unit)
          probeGate.await()
          readiness(cameraGranted = true, shizuku = Readiness.Ready)
        },
        reconfigureAction = {},
        stopAction = {},
        cameraAvailabilityProbe = { CameraAvailabilityStatus.Available },
        powerStateReader = { PowerSnapshot() },
        retryRateLimitedBackends = { false },
        uptimeClock = { 80_000L },
        attachSystemListeners = false,
        syncIndicator = {},
        selfTestFactory = { scope, coordinatorOwnership ->
          SelfTestCoordinator(
            scope = scope,
            frameSource = object : FrameSource {
              override suspend fun capture(plan: CapturePlan, onFrame: (ImageProxy) -> Boolean): CaptureOutcome {
                captureCalls++
                return CaptureOutcome.Completed
              }
              override fun close() = Unit
            },
            classifier = object : FrameClassifier {
              override suspend fun classify(image: ImageProxy, sensitivity: Sensitivity): FrameVerdict =
                FrameVerdict.Looking
              override fun close() = Unit
            },
            savePassed = {},
            clock = { 1_000L },
            ownership = coordinatorOwnership,
            delayFn = {},
          )
        },
      )
      try {
        awaitState(controller) { it.loaded }
        val callerScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        try {
          val job = callerScope.launch { controller.captureSelfTest() }
          val deadline = System.currentTimeMillis() + 3_000L
          while (!probeStarted.isCompleted && System.currentTimeMillis() < deadline) {
            pumpMain()
            Thread.sleep(10L)
          }
          assertTrue(probeStarted.isCompleted, "captureSelfTest 应先进入 readinessReader 挂起")
          interruptAction(controller)
          probeGate.complete(Unit)
          while (!job.isCompleted && System.currentTimeMillis() < deadline + 3_000L) {
            pumpMain()
            Thread.sleep(10L)
          }
          assertEquals(0, captureCalls, failureMessage)
          assertFalse(ownership.isSelfTestActive())
        } finally {
          callerScope.cancel()
        }
      } finally {
        probeGate.complete(Unit)
        controller.close()
      }
    }

    runScenario(
      interruptAction = { it.pauseSelfTest() },
      failureMessage = "挂起期间锁屏/退后台后绝不可在后台开启前摄",
    )
    runScenario(
      interruptAction = { it.cancelSelfTest() },
      failureMessage = "挂起期间离开向导取消后绝不可再开启前摄",
    )
  }

  @Test
  fun slowStaleRefreshNeverOverwritesNewerDiagnosticsReadinessSnapshot() {
    RuntimeStatusStore.resetForTest()
    val context = RuntimeEnvironment.getApplication()
    val store = createStore(enabled = false)
    val slowRefreshEntered = CompletableDeferred<Unit>()
    val slowRefreshGate = CompletableDeferred<Unit>()
    var callCount = 0

    val controller = AndroidGazeKeepController(
      context = context,
      store = store,
      ownership = CaptureOwnershipCoordinator(),
      readinessReader = {
        val current = ++callCount
        if (current == 1) {
          slowRefreshEntered.complete(Unit)
          slowRefreshGate.await()
          readiness(cameraGranted = false, shizuku = Readiness.NeedsSetup(SetupStep.StartShizuku))
        } else {
          readiness(cameraGranted = true, shizuku = Readiness.Ready)
        }
      },
      reconfigureAction = {},
      stopAction = {},
      cameraAvailabilityProbe = { CameraAvailabilityStatus.Available },
      powerStateReader = { PowerSnapshot() },
      retryRateLimitedBackends = { false },
      uptimeClock = { 85_000L },
      attachSystemListeners = false,
      syncIndicator = {},
      selfTestFactory = fakeSelfTestFactory(store),
    )
    try {
      awaitState(controller) { it.loaded }
      controller.refresh()
      val deadline = System.currentTimeMillis() + 3_000L
      while (!slowRefreshEntered.isCompleted && System.currentTimeMillis() < deadline) {
        pumpMain()
        Thread.sleep(10L)
      }

      // 在慢速 refresh 挂起期间，runDiagnostics 拿到较新的已授权 + Shizuku Ready 快照。
      runSuspendWithMainPump { controller.runDiagnostics() }
      assertTrue(controller.state.value.cameraGranted)
      assertEquals(Readiness.Ready, controller.state.value.backends[BackendId.Shizuku])

      // 放行旧的慢速 refresh，绝不可用过时快照覆写最新状态。
      slowRefreshGate.complete(Unit)
      repeat(20) {
        pumpMain()
        Thread.sleep(10L)
      }
      assertTrue(controller.state.value.cameraGranted, "过时 refresh 快照不得覆盖较新的 cameraGranted=true")
      assertEquals(Readiness.Ready, controller.state.value.backends[BackendId.Shizuku])
    } finally {
      slowRefreshGate.complete(Unit)
      controller.close()
    }
  }

  @Test
  fun startLiveVerificationRefreshesStaleReadinessWhenEnabledAndRespectsCancelDuringSuspend() {
    RuntimeStatusStore.resetForTest()
    val context = RuntimeEnvironment.getApplication()
    val store = ConfigStore(context).apply {
      runBlocking(Dispatchers.IO) {
        resetForTest()
        completeSelfTest()
        update {
          GazeConfig(
            enabled = true,
            backendLock = BackendLock.Auto,
            appFilterMode = cn.rainafter.app.gazekeep.core.model.AppFilterMode.All,
          )
        }
      }
    }
    RuntimeStatusStore.updateRunning(running = true, backend = BackendId.Shizuku, startedAtUptime = 1_000L)
    var probeCalls = 0
    val probeEntered = CompletableDeferred<Unit>()
    val probeGate = CompletableDeferred<Unit>()

    val controller = AndroidGazeKeepController(
      context = context,
      store = store,
      ownership = CaptureOwnershipCoordinator(),
      readinessReader = {
        probeCalls++
        if (probeCalls == 1) {
          probeEntered.complete(Unit)
          probeGate.await()
        }
        readiness(cameraGranted = true, shizuku = Readiness.Ready)
      },
      reconfigureAction = {},
      stopAction = {},
      cameraAvailabilityProbe = { CameraAvailabilityStatus.Available },
      powerStateReader = { PowerSnapshot() },
      retryRateLimitedBackends = { false },
      uptimeClock = { 90_000L },
      attachSystemListeners = false,
      syncIndicator = {},
      selfTestFactory = fakeSelfTestFactory(store),
    )
    try {
      awaitState(controller) { it.loaded && it.config.enabled && !it.readinessFresh }
      val callerScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
      try {
        // 1. 已启用但 readinessFresh=false 时挂起探测，期间取消实测，探测返回后绝不可再启动实测。
        val firstJob = callerScope.launch { controller.startLiveVerification() }
        val deadline = System.currentTimeMillis() + 3_000L
        while (!probeEntered.isCompleted && System.currentTimeMillis() < deadline) {
          pumpMain()
          Thread.sleep(10L)
        }
        controller.cancelLiveVerification()
        probeGate.complete(Unit)
        while (!firstJob.isCompleted && System.currentTimeMillis() < deadline + 3_000L) {
          pumpMain()
          Thread.sleep(10L)
        }
        assertEquals(
          cn.rainafter.app.gazekeep.core.policy.LiveVerifyStatus.Idle,
          controller.state.value.liveVerify.status,
        )

        // 2. 再次触发且未取消时，主动刷新就绪度后正常进入实测等待态。
        runSuspendWithMainPump { controller.startLiveVerification() }
        awaitState(controller) {
          it.liveVerify.status == cn.rainafter.app.gazekeep.core.policy.LiveVerifyStatus.WaitingReceipt
        }
      } finally {
        callerScope.cancel()
      }
    } finally {
      probeGate.complete(Unit)
      controller.close()
    }
  }

  @Test
  fun indicatorProbeFailureDegradesOptionalCapabilityWithoutBlockingEnableOrRecovery() {
    RuntimeStatusStore.resetForTest()
    val context = RuntimeEnvironment.getApplication()
    val store = createStore(enabled = false)
    var indicatorChecked = true
    var indicatorReady = true
    var reconfigureCalls = 0
    val syncedStates = mutableListOf<Boolean>()

    val controller = AndroidGazeKeepController(
      context = context,
      store = store,
      ownership = CaptureOwnershipCoordinator(),
      readinessReader = {
        BackendReadinessSnapshot(
          cameraGranted = true,
          backends = mapOf(
            BackendId.Lsposed to Readiness.Ready,
            BackendId.Shizuku to Readiness.NeedsSetup(SetupStep.StartShizuku),
            BackendId.Accessibility to Readiness.NeedsSetup(SetupStep.EnableAccessibilityService),
          ),
          hideCameraIndicatorReady = indicatorReady,
          cameraPermissionChecked = true,
          indicatorChecked = indicatorChecked,
          failedBackends = emptySet(),
        )
      },
      reconfigureAction = { reconfigureCalls++ },
      stopAction = {},
      cameraAvailabilityProbe = { CameraAvailabilityStatus.Available },
      powerStateReader = { PowerSnapshot() },
      retryRateLimitedBackends = { false },
      uptimeClock = { 95_000L },
      attachSystemListeners = false,
      syncIndicator = { syncedStates += it },
      selfTestFactory = fakeSelfTestFactory(store),
    )
    try {
      awaitState(controller) { it.loaded }
      controller.refresh()
      awaitState(controller) { it.readinessFresh && it.hideCameraIndicatorReady }

      // 绿点可选能力探测失败：仅降级该可选能力本身（hideCameraIndicatorReady -> false），不污染全局就绪度也不阻断启用。
      indicatorChecked = false
      indicatorReady = false
      controller.refresh()
      awaitState(controller) { !it.hideCameraIndicatorReady }
      assertTrue(controller.state.value.readinessFresh)
      assertFalse(controller.state.value.refreshFailed)
      assertNull(controller.state.value.notice)

      runSuspendWithMainPump { controller.setEnabled(true) }
      awaitState(controller) { it.config.enabled && it.readinessFresh && !it.refreshFailed }
      assertTrue(reconfigureCalls >= 1)
      assertFalse(controller.state.value.hideCameraIndicatorReady)

      // 下次探测恢复后，可选能力恢复就绪。
      indicatorChecked = true
      indicatorReady = true
      controller.refresh()
      awaitState(controller) { it.hideCameraIndicatorReady && it.readinessFresh }
    } finally {
      controller.close()
    }

    // 冷启动首次探测即遇到 indicatorChecked = false 时，同样不得阻断 setEnabled(true)。
    val coldStore = createStore(enabled = false)
    val coldController = AndroidGazeKeepController(
      context = context,
      store = coldStore,
      ownership = CaptureOwnershipCoordinator(),
      readinessReader = {
        BackendReadinessSnapshot(
          cameraGranted = true,
          backends = mapOf(
            BackendId.Lsposed to Readiness.Ready,
            BackendId.Shizuku to Readiness.NeedsSetup(SetupStep.StartShizuku),
            BackendId.Accessibility to Readiness.NeedsSetup(SetupStep.EnableAccessibilityService),
          ),
          hideCameraIndicatorReady = false,
          cameraPermissionChecked = true,
          indicatorChecked = false,
          failedBackends = emptySet(),
        )
      },
      reconfigureAction = {},
      stopAction = {},
      cameraAvailabilityProbe = { CameraAvailabilityStatus.Available },
      powerStateReader = { PowerSnapshot() },
      retryRateLimitedBackends = { false },
      uptimeClock = { 96_000L },
      attachSystemListeners = false,
      syncIndicator = {},
      selfTestFactory = fakeSelfTestFactory(coldStore),
    )
    try {
      awaitState(coldController) { it.loaded }
      runSuspendWithMainPump { coldController.setEnabled(true) }
      awaitState(coldController) { it.config.enabled && it.readinessFresh && !it.refreshFailed }
      assertFalse(coldController.state.value.hideCameraIndicatorReady)
    } finally {
      coldController.close()
    }
  }

  @Test
  fun unrelatedBackendFailureDoesNotBlockEnableWhileLockedOrCameraFailureStillBlocks() {
    RuntimeStatusStore.resetForTest()
    val context = RuntimeEnvironment.getApplication()
    val store = createStore(enabled = false)
    var captureCalls = 0
    var snapshot = BackendReadinessSnapshot(
      cameraGranted = true,
      backends = mapOf(
        BackendId.Lsposed to Readiness.Ready,
        BackendId.Shizuku to Readiness.Unavailable("shizuku_query_failed"),
        BackendId.Accessibility to Readiness.NeedsSetup(SetupStep.EnableAccessibilityService),
      ),
      hideCameraIndicatorReady = false,
      cameraPermissionChecked = true,
      indicatorChecked = true,
      failedBackends = setOf(BackendId.Shizuku),
    )

    val controller = AndroidGazeKeepController(
      context = context,
      store = store,
      ownership = CaptureOwnershipCoordinator(),
      readinessReader = { snapshot },
      reconfigureAction = {},
      stopAction = {},
      cameraAvailabilityProbe = { CameraAvailabilityStatus.Available },
      powerStateReader = { PowerSnapshot() },
      retryRateLimitedBackends = { false },
      uptimeClock = { 98_000L },
      attachSystemListeners = false,
      syncIndicator = {},
      selfTestFactory = { scope, coordinatorOwnership ->
        SelfTestCoordinator(
          scope = scope,
          frameSource = object : FrameSource {
            override suspend fun capture(plan: CapturePlan, onFrame: (ImageProxy) -> Boolean): CaptureOutcome {
              captureCalls++
              return CaptureOutcome.Completed
            }
            override fun close() = Unit
          },
          classifier = object : FrameClassifier {
            override suspend fun classify(image: ImageProxy, sensitivity: Sensitivity): FrameVerdict =
              FrameVerdict.Looking
            override fun close() = Unit
          },
          savePassed = {},
          clock = { 1_000L },
          ownership = coordinatorOwnership,
          delayFn = {},
        )
      },
    )
    try {
      awaitState(controller) { it.loaded }
      // 1. Auto 模式下 LSPosed 已就绪，仅无关的 Shizuku 探测失败：保留 refreshFailed 给诊断页，但不阻断核心启用。
      controller.refresh()
      awaitState(controller) { it.refreshFailed && it.backends[BackendId.Lsposed] == Readiness.Ready }
      assertTrue(controller.state.value.readinessFresh)
      assertNull(controller.state.value.notice)
      runSuspendWithMainPump { controller.setEnabled(true) }
      awaitState(controller) { it.config.enabled }

      // 2. 锁定到探测失败的 Shizuku 后，核心就绪度降级：阻断启用，但仅依赖相机权限的自检仍可正常启动。
      runSuspendWithMainPump {
        controller.setEnabled(false)
        controller.updateConfig { it.copy(backendLock = BackendLock.Shizuku) }
      }
      awaitState(controller) {
        !it.config.enabled && it.config.backendLock == BackendLock.Shizuku && !it.readinessFresh
      }
      assertEquals(UiNotice.RefreshDegraded, controller.state.value.notice)
      runSuspendWithMainPump { controller.setEnabled(true) }
      assertFalse(controller.state.value.config.enabled)

      runSuspendWithMainPump { controller.captureSelfTest() }
      assertTrue(captureCalls >= 1, "相机权限已确认时，锁定后端探测失败不应阻断相机自检")

      // 3. 相机权限探测失败时（即使历史 cameraGranted=true），必须同时阻断启用与相机自检。
      val capturesBeforeCameraFailure = captureCalls
      snapshot = snapshot.copy(cameraGranted = false, cameraPermissionChecked = false)
      controller.refresh()
      awaitState(controller) { !it.readinessFresh && it.refreshFailed }
      runSuspendWithMainPump { controller.setEnabled(true) }
      assertFalse(controller.state.value.config.enabled)
      runSuspendWithMainPump { controller.captureSelfTest() }
      assertEquals(capturesBeforeCameraFailure, captureCalls, "相机权限探测失败时不得沿用旧缓存打开相机")
    } finally {
      controller.close()
    }
  }

  @Test
  fun probeAndControllerErrorsNeverEmitUnconditionalSystemLogs() {
    ShadowLog.clear()
    RuntimeStatusStore.resetForTest()
    val context = RuntimeEnvironment.getApplication()
    val store = createStore(enabled = false)
    val launchedUncaught = CompletableDeferred<Unit>()

    val controller = AndroidGazeKeepController(
      context = context,
      store = store,
      ownership = CaptureOwnershipCoordinator(),
      readinessReader = { throw IllegalStateException("readiness exploded") },
      reconfigureAction = {},
      stopAction = {},
      cameraAvailabilityProbe = { throw IllegalStateException("camera probe exploded") },
      powerStateReader = { throw SecurityException("power probe exploded") },
      retryRateLimitedBackends = { false },
      uptimeClock = { 99_000L },
      attachSystemListeners = false,
      syncIndicator = { throw IllegalStateException("indicator sync exploded") },
      selfTestFactory = { scope, ownership ->
        scope.launch {
          launchedUncaught.complete(Unit)
          throw IllegalStateException("uncaught coroutine error")
        }
        fakeSelfTestFactory(store)(scope, ownership)
      },
    )
    try {
      awaitState(controller) { it.loaded }
      runSuspendWithMainPump { launchedUncaught.await() }
      controller.refresh()
      awaitState(controller) { it.refreshFailed && !it.readinessFresh }
      pumpMain()
      assertTrue(
        ShadowLog.getLogsForTag("GazeKeepProbe").isEmpty(),
        "探针异常在默认关闭调试日志时不得写入系统 logcat",
      )
      assertTrue(
        ShadowLog.getLogsForTag("GazeKeepController").isEmpty(),
        "控制器未捕获协程异常在默认关闭调试日志时不得写入系统 logcat",
      )
    } finally {
      controller.close()
    }
  }
}
