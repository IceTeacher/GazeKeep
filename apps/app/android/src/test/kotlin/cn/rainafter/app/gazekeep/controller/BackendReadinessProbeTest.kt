package cn.rainafter.app.gazekeep.controller

import android.content.ComponentName
import cn.rainafter.app.gazekeep.core.backend.BackendRecoveryState
import cn.rainafter.app.gazekeep.core.model.BackendId
import cn.rainafter.app.gazekeep.core.model.Readiness
import cn.rainafter.app.gazekeep.core.model.SetupStep
import cn.rainafter.app.gazekeep.runtime.RuntimeStatus
import kotlinx.coroutines.runBlocking
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.shadows.ShadowLog
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

@RunWith(RobolectricTestRunner::class)
class BackendReadinessProbeTest {
  private val expected = ComponentName(
    "cn.rainafter.app.gazekeep",
    "cn.rainafter.app.gazekeep.backend.a11y.GazeA11yService",
  )

  @Test
  fun matchesFullAndShortAccessibilityComponentNames() {
    assertTrue(
      BackendReadinessProbe.isAccessibilityServiceListed(
        "com.other/com.other.Service:${expected.flattenToString()}",
        expected,
      ),
    )
    assertTrue(
      BackendReadinessProbe.isAccessibilityServiceListed(
        expected.flattenToShortString(),
        expected,
      ),
    )
    assertFalse(
      BackendReadinessProbe.isAccessibilityServiceListed(
        "com.other/.OtherService",
        expected,
      ),
    )
    assertFalse(BackendReadinessProbe.isAccessibilityServiceListed(null, expected))
  }

  @Test
  fun shizukuReadinessReflectsRuntimeFailureInsteadOfFalseReady() {
    val failed = Readiness.Unavailable("bind user service timed out")
    assertEquals(
      failed,
      BackendReadinessProbe.resolveShizukuReadiness(
        binderAlive = true,
        permissionGranted = true,
        runtimeStatus = RuntimeStatus(running = true, shizukuReadiness = failed),
      ),
    )
    assertEquals(
      Readiness.Ready,
      BackendReadinessProbe.resolveShizukuReadiness(
        binderAlive = true,
        permissionGranted = true,
        runtimeStatus = RuntimeStatus(running = true, shizukuReadiness = Readiness.NeedsSetup(SetupStep.StartShizuku)),
      ),
    )
    assertEquals(
      Readiness.NeedsSetup(SetupStep.StartShizuku),
      BackendReadinessProbe.resolveShizukuReadiness(
        binderAlive = false,
        permissionGranted = true,
        runtimeStatus = RuntimeStatus(running = true, shizukuReadiness = failed),
      ),
    )
  }

  @Test
  fun lsposedReadinessReflectsRuntimeFailureInsteadOfFalseReady() {
    val failed = Readiness.Unavailable("lsposed register unavailable")
    assertEquals(
      failed,
      BackendReadinessProbe.resolveLsposedReadiness(
        probed = Readiness.Ready,
        runtimeStatus = RuntimeStatus(running = true, backendReadiness = mapOf(BackendId.Lsposed to failed)),
      ),
    )
    assertEquals(
      Readiness.Ready,
      BackendReadinessProbe.resolveLsposedReadiness(
        probed = Readiness.Ready,
        runtimeStatus = RuntimeStatus(running = false, backendReadiness = mapOf(BackendId.Lsposed to failed)),
      ),
    )
    assertEquals(
      Readiness.NeedsSetup(SetupStep.Reboot),
      BackendReadinessProbe.resolveLsposedReadiness(
        probed = Readiness.NeedsSetup(SetupStep.Reboot),
        runtimeStatus = RuntimeStatus(running = true, backendReadiness = mapOf(BackendId.Lsposed to failed)),
      ),
    )
    assertEquals(
      Readiness.NeedsSetup(SetupStep.Reboot),
      BackendReadinessProbe.resolveLsposedReadiness(
        probed = Readiness.Ready,
        runtimeStatus = RuntimeStatus(
          running = true,
          backendReadiness = mapOf(BackendId.Lsposed to Readiness.NeedsSetup(SetupStep.Reboot)),
        ),
      ),
    )
    assertEquals(
      Readiness.NeedsSetup(SetupStep.Reboot),
      BackendReadinessProbe.resolveLsposedReadiness(
        probed = Readiness.Ready,
        runtimeStatus = RuntimeStatus(
          running = true,
          recoveryStates = mapOf(
            BackendId.Lsposed to BackendRecoveryState.Unrecoverable(SetupStep.Reboot, "register_denied"),
          ),
        ),
      ),
    )
    assertEquals(
      Readiness.Ready,
      BackendReadinessProbe.resolveLsposedReadiness(
        probed = Readiness.Ready,
        runtimeStatus = RuntimeStatus(
          running = true,
          backendReadiness = mapOf(BackendId.Lsposed to Readiness.Ready),
        ),
      ),
    )
  }

  @Test
  fun readIsolatesAccessibilityAndPermissionQueryExceptionsDistinctFromMissingSetup() = runBlocking {
    // 1. Settings.Secure 抛错时回退到 AccessibilityManager，不崩溃且可判 Ready。
    val settingsFailsProbe = BackendReadinessProbe(
      lsposedReadinessReader = { Readiness.NeedsSetup(SetupStep.InstallFramework) },
      indicatorReadinessReader = { false },
      shizukuBinderAlive = { false },
      shizukuPermissionGranted = { error("should not call checkSelfPermission when binder dead") },
      accessibilitySettingsReader = { throw SecurityException("settings blocked") },
      accessibilityManagerEnabledReader = { true },
      accessibilityConnected = { true },
      cameraPermissionReader = { true },
      expectedAccessibilityComponent = expected,
      runtimeStatusReader = { RuntimeStatus() },
    )
    val fallbackSnapshot = settingsFailsProbe.read()
    assertTrue(fallbackSnapshot.cameraGranted)
    assertTrue(fallbackSnapshot.cameraPermissionChecked)
    assertEquals(Readiness.Ready, fallbackSnapshot.backends[BackendId.Accessibility])
    assertEquals(Readiness.NeedsSetup(SetupStep.StartShizuku), fallbackSnapshot.backends[BackendId.Shizuku])
    assertFalse(fallbackSnapshot.isDegraded)

    // 2. 无障碍两路查询均抛错 + 相机权限查询抛错：必须显式区分系统查询异常，绝不伪装成 NeedsSetup / 未授权。
    ShadowLog.clear()
    val allFailProbe = BackendReadinessProbe(
      lsposedReadinessReader = { throw IllegalStateException("ipc dead") },
      indicatorReadinessReader = { throw IllegalStateException("ipc dead") },
      shizukuBinderAlive = { true },
      shizukuPermissionGranted = { throw SecurityException("shizuku ipc failed") },
      accessibilitySettingsReader = { throw SecurityException("settings denied") },
      accessibilityManagerEnabledReader = { throw RuntimeException("a11y manager dead") },
      accessibilityConnected = { false },
      cameraPermissionReader = { throw RuntimeException("pm dead") },
      expectedAccessibilityComponent = expected,
      runtimeStatusReader = { RuntimeStatus() },
    )
    val degradedSnapshot = allFailProbe.read()
    assertFalse(degradedSnapshot.cameraPermissionChecked)
    assertFalse(degradedSnapshot.indicatorChecked)
    assertTrue(degradedSnapshot.isDegraded)
    assertTrue(degradedSnapshot.backends[BackendId.Accessibility] is Readiness.Unavailable)
    assertTrue(degradedSnapshot.backends[BackendId.Lsposed] is Readiness.Unavailable)
    assertTrue(degradedSnapshot.backends[BackendId.Shizuku] is Readiness.Unavailable)
    assertEquals(
      setOf(BackendId.Lsposed, BackendId.Shizuku, BackendId.Accessibility),
      degradedSnapshot.failedBackends,
    )
    assertTrue(
      ShadowLog.getLogsForTag("GazeKeepProbe").isEmpty(),
      "探测异常不得在未开启调试日志时无条件写入 Android 系统日志",
    )
  }

  @Test
  fun indicatorProbeFailureOnlyDegradesOptionalCapabilityWithoutSystemLogs() = runBlocking {
    ShadowLog.clear()
    val probe = BackendReadinessProbe(
      lsposedReadinessReader = { Readiness.Ready },
      indicatorReadinessReader = { throw IllegalStateException("indicator ipc failed") },
      shizukuBinderAlive = { false },
      shizukuPermissionGranted = { false },
      accessibilitySettingsReader = { null },
      accessibilityManagerEnabledReader = { false },
      accessibilityConnected = { false },
      cameraPermissionReader = { true },
      expectedAccessibilityComponent = expected,
      runtimeStatusReader = { RuntimeStatus() },
    )

    val snapshot = probe.read()
    assertTrue(snapshot.cameraGranted)
    assertTrue(snapshot.cameraPermissionChecked)
    assertEquals(Readiness.Ready, snapshot.backends[BackendId.Lsposed])
    assertFalse(snapshot.indicatorChecked)
    assertFalse(snapshot.hideCameraIndicatorReady)
    assertTrue(snapshot.failedBackends.isEmpty())
    assertFalse(snapshot.isDegraded, "可选绿点能力探测失败不得将整份核心快照标为 degraded")
    assertTrue(
      ShadowLog.getLogsForTag("GazeKeepProbe").isEmpty(),
      "探测异常不得在未开启调试日志时无条件写入 Android 系统日志",
    )
  }
}
