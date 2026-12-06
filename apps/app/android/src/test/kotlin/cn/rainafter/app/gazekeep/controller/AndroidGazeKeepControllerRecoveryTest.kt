package cn.rainafter.app.gazekeep.controller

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
import cn.rainafter.app.gazekeep.core.model.FrameVerdict
import cn.rainafter.app.gazekeep.core.model.Readiness
import cn.rainafter.app.gazekeep.core.model.Sensitivity
import cn.rainafter.app.gazekeep.core.model.SetupStep
import cn.rainafter.app.gazekeep.engine.camera.CaptureOutcome
import cn.rainafter.app.gazekeep.engine.camera.CaptureOwnershipCoordinator
import cn.rainafter.app.gazekeep.engine.camera.FrameSource
import cn.rainafter.app.gazekeep.engine.classify.FrameClassifier
import cn.rainafter.app.gazekeep.engine.config.ConfigStore
import cn.rainafter.app.gazekeep.runtime.RuntimeStatusStore
import cn.rainafter.app.gazekeep.selftest.SelfTestCoordinator
import cn.rainafter.app.gazekeep.ui.contract.ControllerState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

@RunWith(RobolectricTestRunner::class)
class AndroidGazeKeepControllerRecoveryTest {
  @After
  fun tearDown() {
    RuntimeStatusStore.resetForTest()
  }

  private fun createStore(enabled: Boolean): ConfigStore {
    val context = RuntimeEnvironment.getApplication()
    return ConfigStore(context).apply {
      runBlocking(Dispatchers.IO) {
        completeSelfTest()
        update { it.copy(enabled = enabled, backendLock = BackendLock.Auto) }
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
    val job = CoroutineScope(Dispatchers.Default).launch { block() }
    val deadline = System.currentTimeMillis() + 5_000L
    while (!job.isCompleted) {
      check(System.currentTimeMillis() < deadline) { "Timed out waiting for coroutine" }
      pumpMain()
      Thread.sleep(10)
    }
    pumpMain()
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
      powerStateReader = { PowerStateSnapshot(batteryPercent = 80, isCharging = false, powerSaveMode = false) },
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
      powerStateReader = { PowerStateSnapshot() },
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
      powerStateReader = { PowerStateSnapshot() },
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
      powerStateReader = { PowerStateSnapshot() },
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
      powerStateReader = { PowerStateSnapshot(batteryPercent = 42, isCharging = true, powerSaveMode = true) },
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
}
