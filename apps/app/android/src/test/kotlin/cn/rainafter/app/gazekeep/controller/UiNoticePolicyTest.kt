package cn.rainafter.app.gazekeep.controller

import cn.rainafter.app.gazekeep.core.model.AppFilterMode
import cn.rainafter.app.gazekeep.core.model.BackendId
import cn.rainafter.app.gazekeep.core.model.BackendLock
import cn.rainafter.app.gazekeep.core.model.GazeConfig
import cn.rainafter.app.gazekeep.core.model.Readiness
import cn.rainafter.app.gazekeep.core.model.SetupStep
import cn.rainafter.app.gazekeep.ui.contract.UiNotice
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class UiNoticePolicyTest {
  private val readyBackends = mapOf(
    BackendId.Lsposed to Readiness.NeedsSetup(SetupStep.InstallFramework),
    BackendId.Shizuku to Readiness.Ready,
    BackendId.Accessibility to Readiness.NeedsSetup(SetupStep.EnableAccessibilityService),
  )

  private val unreadyBackends = mapOf(
    BackendId.Lsposed to Readiness.NeedsSetup(SetupStep.InstallFramework),
    BackendId.Shizuku to Readiness.NeedsSetup(SetupStep.GrantShizukuPermission),
    BackendId.Accessibility to Readiness.NeedsSetup(SetupStep.EnableAccessibilityService),
  )

  @Test
  fun waitsUntilConfigAndReadinessLoadBeforeShowingTransientNotices() {
    assertNull(
      resolveUiNotice(
        loaded = false,
        readinessLoaded = true,
        saveFailed = false,
        cameraGranted = false,
        selfTestPassed = false,
        config = GazeConfig(),
        backends = unreadyBackends,
        activeBackend = null,
      ),
    )
    assertNull(
      resolveUiNotice(
        loaded = true,
        readinessLoaded = false,
        saveFailed = false,
        cameraGranted = false,
        selfTestPassed = false,
        config = GazeConfig(),
        backends = emptyMap(),
        activeBackend = null,
      ),
    )
  }

  @Test
  fun derivesCameraThenSelfTestThenClearsWhenPassed() {
    val needsCamera = resolveUiNotice(
      loaded = true,
      readinessLoaded = true,
      saveFailed = false,
      cameraGranted = false,
      selfTestPassed = false,
      config = GazeConfig(),
      backends = unreadyBackends,
      activeBackend = null,
    )
    assertEquals(UiNotice.NeedsCamera, needsCamera)

    // 首次获得相机权限但未自检时自动切换到自检提示。
    val needsSelfTest = resolveUiNotice(
      loaded = true,
      readinessLoaded = true,
      saveFailed = false,
      cameraGranted = true,
      selfTestPassed = false,
      config = GazeConfig(),
      backends = unreadyBackends,
      activeBackend = null,
    )
    assertEquals(UiNotice.NeedsSelfTest, needsSelfTest)

    // 自检通过后（总开关尚未开启）提示自动清除。
    val cleared = resolveUiNotice(
      loaded = true,
      readinessLoaded = true,
      saveFailed = false,
      cameraGranted = true,
      selfTestPassed = true,
      config = GazeConfig(enabled = false),
      backends = unreadyBackends,
      activeBackend = null,
    )
    assertNull(cleared)
  }

  @Test
  fun derivesBackendAndScopeNoticesAccordingToSelectedBackendLock() {
    // Auto 模式下没有就绪后端且已开启时提示 NeedsBackend。
    assertEquals(
      UiNotice.NeedsBackend,
      resolveUiNotice(
        loaded = true,
        readinessLoaded = true,
        saveFailed = false,
        cameraGranted = true,
        selfTestPassed = true,
        config = GazeConfig(enabled = true, backendLock = BackendLock.Auto, whitelistPackages = emptySet()),
        backends = unreadyBackends,
        activeBackend = null,
      ),
    )

    // 手动锁定到未就绪的 Accessibility 时，即使 Shizuku 就绪也应提示 NeedsBackend。
    assertEquals(
      UiNotice.NeedsBackend,
      resolveUiNotice(
        loaded = true,
        readinessLoaded = true,
        saveFailed = false,
        cameraGranted = true,
        selfTestPassed = true,
        config = GazeConfig(enabled = true, backendLock = BackendLock.Accessibility, whitelistPackages = emptySet()),
        backends = readyBackends,
        activeBackend = null,
      ),
    )

    // Shizuku 就绪后若白名单为空则过渡到 EmptyScope；选入应用或改为全部应用后清除。
    assertEquals(
      UiNotice.EmptyScope,
      resolveUiNotice(
        loaded = true,
        readinessLoaded = true,
        saveFailed = false,
        cameraGranted = true,
        selfTestPassed = true,
        config = GazeConfig(enabled = true, backendLock = BackendLock.Auto, whitelistPackages = emptySet()),
        backends = readyBackends,
        activeBackend = BackendId.Shizuku,
      ),
    )
    assertNull(
      resolveUiNotice(
        loaded = true,
        readinessLoaded = true,
        saveFailed = false,
        cameraGranted = true,
        selfTestPassed = true,
        config = GazeConfig(
          enabled = true,
          backendLock = BackendLock.Auto,
          appFilterMode = AppFilterMode.Whitelist,
          whitelistPackages = setOf("com.example.reader"),
        ),
        backends = readyBackends,
        activeBackend = BackendId.Shizuku,
      ),
    )
    assertNull(
      resolveUiNotice(
        loaded = true,
        readinessLoaded = true,
        saveFailed = false,
        cameraGranted = true,
        selfTestPassed = true,
        config = GazeConfig(
          enabled = true,
          backendLock = BackendLock.Auto,
          appFilterMode = AppFilterMode.All,
          whitelistPackages = emptySet(),
        ),
        backends = readyBackends,
        activeBackend = BackendId.Shizuku,
      ),
    )
  }

  @Test
  fun saveFailedTakesPrecedenceAndRecoversToDerivedState() {
    assertEquals(
      UiNotice.SaveFailed,
      resolveUiNotice(
        loaded = false,
        readinessLoaded = false,
        saveFailed = true,
        cameraGranted = false,
        selfTestPassed = false,
        config = GazeConfig(),
        backends = emptyMap(),
        activeBackend = null,
      ),
    )
  }

  @Test
  fun refreshDegradedShowsWhenReadinessIsStaleAndFailed() {
    assertEquals(
      UiNotice.RefreshDegraded,
      resolveUiNotice(
        loaded = true,
        readinessLoaded = true,
        saveFailed = false,
        cameraGranted = true,
        selfTestPassed = true,
        config = GazeConfig(enabled = true),
        backends = readyBackends,
        activeBackend = BackendId.Shizuku,
        readinessFresh = false,
        refreshFailed = true,
      ),
    )
    // 就绪状态新鲜时，即使次级探针失败也不应误报为刷新降级而遮盖真实配置提示。
    assertEquals(
      UiNotice.NeedsCamera,
      resolveUiNotice(
        loaded = true,
        readinessLoaded = true,
        saveFailed = false,
        cameraGranted = false,
        selfTestPassed = false,
        config = GazeConfig(),
        backends = readyBackends,
        activeBackend = null,
        readinessFresh = true,
        refreshFailed = true,
      ),
    )
  }

  @Test
  fun needsSessionBackendSyncDetectsReadyProbeWhileRuntimeIsNeedsSetupOrLowerPriority() {
    // Auto 模式：探针发现 Shizuku 已就绪但运行态仍是 NeedsSetup（活跃为 null）。
    assertTrue(
      needsSessionBackendSync(
        lock = BackendLock.Auto,
        probedBackends = readyBackends,
        activeBackend = null,
        runtimeBackendReadiness = mapOf(
          BackendId.Lsposed to Readiness.NeedsSetup(SetupStep.InstallFramework),
          BackendId.Shizuku to Readiness.NeedsSetup(SetupStep.GrantShizukuPermission),
        ),
      ),
    )

    // Auto 模式：当前跑在 Accessibility，Shizuku 在探针侧已就绪但运行态仍未刷新。
    assertTrue(
      needsSessionBackendSync(
        lock = BackendLock.Auto,
        probedBackends = mapOf(
          BackendId.Lsposed to Readiness.NeedsSetup(SetupStep.InstallFramework),
          BackendId.Shizuku to Readiness.Ready,
          BackendId.Accessibility to Readiness.Ready,
        ),
        activeBackend = BackendId.Accessibility,
        runtimeBackendReadiness = mapOf(
          BackendId.Lsposed to Readiness.NeedsSetup(SetupStep.InstallFramework),
          BackendId.Shizuku to Readiness.NeedsSetup(SetupStep.GrantShizukuPermission),
        ),
      ),
    )

    // 锁定 Shizuku 从 NeedsSetup 恢复时触发同步。
    assertTrue(
      needsSessionBackendSync(
        lock = BackendLock.Shizuku,
        probedBackends = readyBackends,
        activeBackend = null,
        runtimeBackendReadiness = mapOf(
          BackendId.Shizuku to Readiness.NeedsSetup(SetupStep.GrantShizukuPermission),
        ),
      ),
    )

    // 若运行态已是 Unavailable（如绑定超时退避），交由 retryRateLimited 处理，不重复同步。
    assertFalse(
      needsSessionBackendSync(
        lock = BackendLock.Shizuku,
        probedBackends = readyBackends,
        activeBackend = null,
        runtimeBackendReadiness = mapOf(
          BackendId.Shizuku to Readiness.Unavailable("bind user service timed out"),
        ),
      ),
    )

    // Auto 模式：LSPosed 已变为 NeedsSetup(Reboot)，Shizuku 探针 Ready 但运行态仍未刷新时触发同步。
    assertTrue(
      needsSessionBackendSync(
        lock = BackendLock.Auto,
        probedBackends = mapOf(
          BackendId.Lsposed to Readiness.NeedsSetup(SetupStep.Reboot),
          BackendId.Shizuku to Readiness.Ready,
          BackendId.Accessibility to Readiness.NeedsSetup(SetupStep.EnableAccessibilityService),
        ),
        activeBackend = null,
        runtimeBackendReadiness = mapOf(
          BackendId.Lsposed to Readiness.NeedsSetup(SetupStep.Reboot),
          BackendId.Shizuku to Readiness.NeedsSetup(SetupStep.GrantShizukuPermission),
        ),
      ),
    )

    // Auto 模式：Shizuku 在运行态已被标为 Ready 但活跃后端尚未切换到 Shizuku，仍需触发同步切换。
    assertTrue(
      needsSessionBackendSync(
        lock = BackendLock.Auto,
        probedBackends = readyBackends,
        activeBackend = null,
        runtimeBackendReadiness = mapOf(
          BackendId.Lsposed to Readiness.NeedsSetup(SetupStep.Reboot),
          BackendId.Shizuku to Readiness.Ready,
        ),
      ),
    )

    // 已经在运行目标后端时无需同步。
    assertFalse(
      needsSessionBackendSync(
        lock = BackendLock.Auto,
        probedBackends = readyBackends,
        activeBackend = BackendId.Shizuku,
        runtimeBackendReadiness = mapOf(BackendId.Shizuku to Readiness.Ready),
      ),
    )
  }
}
