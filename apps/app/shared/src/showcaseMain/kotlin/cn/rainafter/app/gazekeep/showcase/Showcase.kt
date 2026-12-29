@file:OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)

package cn.rainafter.app.gazekeep.showcase

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.platform.Font
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.ComposeViewport
import cn.rainafter.app.gazekeep.core.diagnostic.CameraAvailabilityStatus
import cn.rainafter.app.gazekeep.core.engine.DecisionReason
import cn.rainafter.app.gazekeep.core.engine.DecisionRecord
import cn.rainafter.app.gazekeep.core.model.AppFilterMode
import cn.rainafter.app.gazekeep.core.model.Attention
import cn.rainafter.app.gazekeep.core.model.BackendId
import cn.rainafter.app.gazekeep.core.model.BackendLock
import cn.rainafter.app.gazekeep.core.model.BatteryChargeActivity
import cn.rainafter.app.gazekeep.core.model.ConfigExportResult
import cn.rainafter.app.gazekeep.core.model.FrameVerdict
import cn.rainafter.app.gazekeep.core.model.GazeConfig
import cn.rainafter.app.gazekeep.core.model.PowerConnectionState
import cn.rainafter.app.gazekeep.core.model.Readiness
import cn.rainafter.app.gazekeep.core.model.Sensitivity
import cn.rainafter.app.gazekeep.core.policy.RomBackgroundPolicy
import cn.rainafter.app.gazekeep.ui.contract.AppEntry
import cn.rainafter.app.gazekeep.ui.contract.AppLanguage
import cn.rainafter.app.gazekeep.ui.contract.AppListLoadState
import cn.rainafter.app.gazekeep.ui.contract.ConfigReadResult
import cn.rainafter.app.gazekeep.ui.contract.ConfigTransferResult
import cn.rainafter.app.gazekeep.ui.contract.ControllerState
import cn.rainafter.app.gazekeep.ui.contract.DiagnosticsSnapshot
import cn.rainafter.app.gazekeep.ui.contract.GazeKeepController
import cn.rainafter.app.gazekeep.ui.contract.PlatformActions
import cn.rainafter.app.gazekeep.ui.contract.SelfTestState
import cn.rainafter.app.gazekeep.ui.contract.SystemInfo
import cn.rainafter.app.gazekeep.ui.navigation.SettingsBackStack
import cn.rainafter.app.gazekeep.ui.navigation.SettingsNavContainer
import cn.rainafter.app.gazekeep.ui.navigation.SettingsScreen
import cn.rainafter.app.gazekeep.ui.screens.AppsScreen
import cn.rainafter.app.gazekeep.ui.screens.BackendScreen
import cn.rainafter.app.gazekeep.ui.screens.DiagnosticsScreen
import cn.rainafter.app.gazekeep.ui.screens.HomeScreen
import cn.rainafter.app.gazekeep.ui.screens.PrivacyScreen
import cn.rainafter.app.gazekeep.ui.screens.SettingsTabScreen
import cn.rainafter.app.gazekeep.ui.showcase.LocalShowcaseDriver
import cn.rainafter.app.gazekeep.ui.showcase.ShowcaseScripts
import cn.rainafter.app.gazekeep.ui.showcase.ShowcaseSettings
import gazekeep.shared.generated.resources.Res
import gazekeep.shared.generated.resources.diag_showcase_notice
import gazekeep.shared.generated.resources.m0_capturing
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import org.jetbrains.compose.resources.ExperimentalResourceApi
import org.jetbrains.compose.resources.decodeToImageBitmap
import org.jetbrains.compose.resources.getString
import org.jetbrains.compose.resources.stringResource
import top.yukonga.miuix.kmp.theme.ColorSchemeMode
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.theme.ThemeController
import top.yukonga.miuix.kmp.theme.defaultTextStyles

private val route = mutableStateOf("home")
private val requestRevision = mutableStateOf(0)
private val locale = mutableStateOf("zh")
private val dark = mutableStateOf(true)
private val demoStatus = mutableStateOf("idle")
private val demoScene = mutableStateOf("none")

// 递增即重新开始当前场景；访客操作内屏时暂停，复位后继续。
private val sceneRun = mutableStateOf(0)
private val scenePaused = mutableStateOf(false)
private val appScopeStartBlacklist = mutableStateOf(false)

/**
 * 演示应用列表只使用开源应用与 AOSP 系统应用，按标签排序与真机列表一致；
 * 图标从模拟器实际渲染结果导出，位于 composeResources/files/apps/<包名>.webp。
 */
private val DEMO_APPS = listOf(
  AppEntry("cn.rainafter.app.gazekeep", "GazeKeep"),
  AppEntry("org.lsposed.manager", "LSPosed"),
  AppEntry("com.topjohnwu.magisk", "Magisk"),
  AppEntry("moe.shizuku.privileged.api", "Shizuku"),
  AppEntry("com.android.stk", "SIM Toolkit"),
  AppEntry("org.matrix.vector.manager", "Vector"),
)

/** 官网路由到演示页面；自检需要相机，演示中不可进入。 */
private val ROUTES = mapOf(
  "home" to SettingsScreen.Home,
  "backend" to SettingsScreen.Backend,
  "settings" to SettingsScreen.Settings,
  "whitelist" to SettingsScreen.Apps,
  "privacy" to SettingsScreen.Privacy,
  "diagnostics" to SettingsScreen.Diagnostics,
)
private const val SCENE_SETTLE_MS = 250L

// 裁剪官网不可达的自检、日志、关于与许可页及其依赖。
private val SHOWCASE_UNAVAILABLE_SCREENS = setOf(
  SettingsScreen.SelfTest,
  SettingsScreen.Logs,
  SettingsScreen.About,
  SettingsScreen.Notices,
)
private val backStack = SettingsBackStack(mutableStateListOf(SettingsScreen.Home), SHOWCASE_UNAVAILABLE_SCREENS)

// 仅供官网演示，平台操作不连接 Android 或申请硬件权限；访客的操作只改内存中的演示状态。
private object DemoController : GazeKeepController {
  val baseline =
    ControllerState(
      loaded = true,
      config = GazeConfig(
        enabled = true,
        appFilterMode = AppFilterMode.Whitelist,
        whitelistPackages = setOf("cn.rainafter.app.gazekeep", "org.lsposed.manager"),
        blacklistPackages = setOf("com.android.stk"),
      ),
      selfTestPassed = true, cameraGranted = true,
      backends = BackendId.entries.associateWith { Readiness.Ready },
      activeBackend = BackendId.Lsposed, serviceRunning = true,
      // 演示 LSPosed 后端下可开启的隐藏相机隐私指示器。
      hideCameraIndicatorReady = true,
      apps = DEMO_APPS,
      appsLoadState = AppListLoadState.Loaded,
      // 应用版本为真实的当前版本；Android 版本与设备信息仍为演示值。
      systemInfo = SystemInfo(
        appVersion = "v$SHOWCASE_VERSION_NAME",
        androidVersion = "—",
        deviceModel = "GazeKeep Demo",
      ),
      diagnostics = DiagnosticsSnapshot(
        cameraAvailability = CameraAvailabilityStatus.Available,
        batteryPercent = 72,
        powerConnection = PowerConnectionState.Disconnected,
        chargeActivity = BatteryChargeActivity.Discharging,
        powerSaveMode = false,
      ),
    )
  override val state = MutableStateFlow(baseline)
  override val selfTest = MutableStateFlow(SelfTestState())
  override suspend fun updateConfig(transform: (GazeConfig) -> GazeConfig) {
    state.value =
      state.value.copy(config = transform(state.value.config))
  }
  override suspend fun exportConfigJson(): ConfigExportResult = ConfigExportResult.Success("")
  override suspend fun importConfigContent(readResult: ConfigReadResult): Boolean = false
  override fun reportConfigExportResult(result: ConfigTransferResult) {}
  override fun clearBackupNotice(token: Long) {}
  override suspend fun setEnabled(enabled: Boolean) {
    updateConfig { it.copy(enabled = enabled) }
  }
  override suspend fun beginSelfTest(forceReset: Boolean) {}
  override suspend fun captureSelfTest() {}
  override fun cancelSelfTest() {}
  override suspend fun startLiveVerification() {}
  override fun cancelLiveVerification() {}
  override fun clearLogs() {}
  override fun refreshLogs() {}
  override fun refresh() {}
  override suspend fun loadApps() {}
  override suspend fun runDiagnostics() {
    state.value = state.value.copy(
      diagnostics = DiagnosticsSnapshot(
        cameraAvailability = CameraAvailabilityStatus.Available,
        batteryPercent = 72,
        powerConnection = PowerConnectionState.Disconnected,
        chargeActivity = BatteryChargeActivity.Discharging,
        powerSaveMode = false,
      ),
    )
  }
}

private object DemoActions : PlatformActions {
  override fun requestCameraPermission() {}
  override fun requestNotificationPermission() {}
  override fun openAccessibilitySettings() {}
  override fun requestShizukuPermission() {}
  override fun openShizukuApp() {}
  override fun openUrl(url: String) {}
  override fun shareLogs(text: String) {}
  override fun exportLogs(text: String) {}
  override fun formatLogTimestamp(epochMillis: Long) = ""
  override fun supportsConfigBackup(): Boolean = false
  override fun exportConfig() {}
  override fun importConfig() {}

  // 演示语言由官网桥接控制，设置页不显示应用内语言切换。
  override fun appLanguage(): AppLanguage? = null
  override fun setAppLanguage(language: AppLanguage) {}
  override fun showSystemApps(): Boolean = false
  override fun setShowSystemApps(show: Boolean) {}
  override fun romBackgroundPolicy(): RomBackgroundPolicy? = null
  override fun openRomBackgroundPolicy() {}
  override fun supportsDiagnostics(): Boolean = true
  override fun openSystemPowerSettings() {}

  override fun openAppDetailsSettings() {}

  override fun copyToClipboard(text: String) {}

  @Composable override fun HandleBack(enabled: Boolean, onBack: () -> Unit) {}

  @Composable override fun SelfTestPreview(modifier: Modifier) {}

  // 与 Android 端一致：圆角容器底色上绘制应用图标，图标异步解码，缺失时只显示容器。
  @OptIn(ExperimentalResourceApi::class)
  @Composable
  override fun AppIcon(packageName: String, modifier: Modifier) {
    val icon by produceState<ImageBitmap?>(null, packageName) {
      value = runCatching { Res.readBytes("files/apps/$packageName.webp").decodeToImageBitmap() }.getOrNull()
    }
    Box(
      modifier
        .clip(RoundedCornerShape(8.dp))
        .background(MiuixTheme.colorScheme.surfaceContainerHigh),
    ) {
      icon?.let { Image(it, contentDescription = null, modifier = Modifier.fillMaxSize()) }
    }
  }
}

/** [active] 为 false 表示官网手机离开视口或标签页隐藏，演示停在当前一步。 */
expect fun installBridge(
  screen: (String, Int, Boolean) -> Unit,
  status: (String) -> Unit,
  scene: (String) -> Unit,
  active: (Boolean) -> Unit,
  appearance: (String, Boolean) -> Unit,
)
expect fun notifyReady()
expect fun notifyRendered(screen: String, revision: Int)

/** 以演示专用指针编号向画布派发触摸事件，坐标为画布 CSS 像素。 */
expect fun dispatchDemoPointer(type: String, x: Double, y: Double)

/** 访客经官网命中层转发的按压（非演示指针）到达画布时回调。 */
expect fun watchVisitorPointer(onPointer: () -> Unit)

/** 把正在演示的设置项、当前设置与专注范围告知官网，供机外卡片同步。 */
expect fun notifyDemo(
  focus: String,
  leadSeconds: Int,
  loose: Boolean,
  holdMinutes: Int,
  hideIndicator: Boolean,
  appScope: String,
)

private fun settingsOf(config: GazeConfig) = ShowcaseSettings(
  leadSeconds = (config.leadMillis / 1_000L).toInt(),
  loose = config.sensitivity == Sensitivity.Loose,
  holdMinutes = config.maxHoldMinutes,
  hideIndicator = config.hideCameraIndicator,
)

private val director = ShowcaseDirector(
  pointer = ::dispatchDemoPointer,
  settings = { settingsOf(DemoController.state.value.config) },
  applySettings = { target ->
    val state = DemoController.state.value
    DemoController.state.value = state.copy(
      config = state.config.copy(
        leadMillis = target.leadSeconds * 1_000L,
        sensitivity = if (target.loose) Sensitivity.Loose else Sensitivity.Standard,
        maxHoldMinutes = target.holdMinutes,
        hideCameraIndicator = target.hideIndicator,
      ),
    )
  },
  applyScope = { blacklist ->
    val state = DemoController.state.value
    DemoController.state.value = state.copy(
      config = state.config.copy(
        appFilterMode = if (blacklist) AppFilterMode.Blacklist else AppFilterMode.Whitelist,
      ),
    )
  },
)

/** 丢弃演示与访客对页面和设置的改动，回到当前段落指定的页面；[animate] 为 false 时由父页面遮罩换页。 */
private fun resetDemo(target: SettingsScreen, animate: Boolean) {
  applyStatus(demoStatus.value, DemoController.baseline)
  backStack.show(target, animate)
  director.reset()
}

/** 按演示状态覆盖后端、锁定、专注范围与最近判定；[from] 为复位时的基线。 */
private fun applyStatus(status: String, from: ControllerState = DemoController.state.value) {
  val backend = when (status) {
    "backend_shizuku" -> BackendId.Shizuku
    "backend_accessibility" -> BackendId.Accessibility
    else -> BackendId.Lsposed
  }
  val scopeMode = when (status) {
    "scope_blacklist" -> AppFilterMode.Blacklist
    "scope_whitelist" -> AppFilterMode.Whitelist
    else -> from.config.appFilterMode
  }
  val attention = when (status) {
    "gaze_detected", "diagnostics_ready" -> Attention.Looking
    "dim_fallback" -> Attention.Unknown
    else -> null
  }
  val record = attention?.let {
    val extended = it == Attention.Looking
    DecisionRecord(
      uptime = 0L,
      foregroundPackage = null,
      attention = it,
      reason = if (extended) DecisionReason.Extended else DecisionReason.Unknown,
      backend = backend,
      extended = extended,
      latencyMs = null,
      frameReason = if (extended) null else FrameVerdict.Reason.TooDark,
      attemptedCamera = true,
    )
  }
  DemoController.state.value = from.copy(
    activeBackend = backend,
    config = from.config.copy(
      backendLock = if (status.startsWith("backend_")) BackendLock.valueOf(backend.name) else BackendLock.Auto,
      appFilterMode = scopeMode,
    ),
    lastDecision = record?.attention,
    lastRecord = record,
  )
}

@OptIn(ExperimentalResourceApi::class)
fun startShowcase() {
  installBridge(
    { screen, revision, restore ->
      val target = ROUTES[screen] ?: return@installBridge
      val changed = screen != route.value
      route.value = screen
      requestRevision.value = revision
      // 复位用于访客操作后回到滚动段落：丢弃演示状态改动，并以转场回到指定页面；
      // 脚本换页时也丢弃上一段演示留下的设置改动。随后重新开始当前场景。
      if (restore || director.dirty) {
        resetDemo(target, animate = restore)
      } else {
        backStack.show(target, animate = false)
      }
      if (restore || changed) {
        scenePaused.value = false
        sceneRun.value++
      }
    },
    { status ->
      demoStatus.value = status
      if (status == "scope_blacklist") {
        appScopeStartBlacklist.value = true
      } else if (status == "scope_whitelist") {
        appScopeStartBlacklist.value = false
      }
      applyStatus(status)
      if (demoScene.value == "apps" && status.startsWith("scope_") && !scenePaused.value) {
        sceneRun.value++
      }
    },
    { scene ->
      if (scene == demoScene.value) return@installBridge
      // 同一页面内换场景（如工作流标题进入第一幕）以淡入回到页面顶部。
      if (director.dirty) ROUTES[route.value]?.let { resetDemo(it, animate = true) }
      demoScene.value = scene
      scenePaused.value = false
      sceneRun.value++
    },
    { active -> director.pause.set(active) },
    { lang, isDark ->
      locale.value = if (lang == "en") "en" else "zh"
      dark.value = isDark
    },
  )
  watchVisitorPointer { scenePaused.value = true }
  ComposeViewport("showcase") {
    director.density = LocalDensity.current.density
    director.windowHeight = LocalWindowInfo.current.containerSize.height.toFloat()
    val family by produceState<FontFamily?>(null) {
      // 字体与字符串资源表（.cvr）并行预加载，避免首帧渲染后再串行等待 .cvr 或因粗体字重回退触发外部字体拉取。
      val bytes = coroutineScope {
        val fontDeferred = async { Res.readBytes("files/showcase_cjk.otf") }
        val stringsWarmup = async { getString(Res.string.m0_capturing) }
        stringsWarmup.await()
        fontDeferred.await()
      }
      value = FontFamily(
        Font("gazekeep-showcase", bytes, FontWeight.Normal),
        Font("gazekeep-showcase", bytes, FontWeight.Medium),
        Font("gazekeep-showcase", bytes, FontWeight.SemiBold),
        Font("gazekeep-showcase", bytes, FontWeight.Bold),
      )
    }
    val font = family ?: return@ComposeViewport
    val textStyles = remember(font) {
      val base = defaultTextStyles()
      base.copy(
        main = base.main.copy(fontFamily = font),
        paragraph = base.paragraph.copy(fontFamily = font),
        body1 = base.body1.copy(fontFamily = font),
        body2 = base.body2.copy(fontFamily = font),
        button = base.button.copy(fontFamily = font),
        footnote1 = base.footnote1.copy(fontFamily = font),
        footnote2 = base.footnote2.copy(fontFamily = font),
        headline1 = base.headline1.copy(fontFamily = font),
        headline2 = base.headline2.copy(fontFamily = font),
        subtitle = base.subtitle.copy(fontFamily = font),
        title1 = base.title1.copy(fontFamily = font),
        title2 = base.title2.copy(fontFamily = font),
        title3 = base.title3.copy(fontFamily = font),
        title4 = base.title4.copy(fontFamily = font),
      )
    }
    key(locale.value) {
      MiuixTheme(
        textStyles = textStyles,
        controller = remember(dark.value) {
          ThemeController(colorSchemeMode = if (dark.value) ColorSchemeMode.Dark else ColorSchemeMode.Light)
        },
      ) {
        val state by DemoController.state.collectAsState()
        Box(Modifier.fillMaxSize()) {
          CompositionLocalProvider(LocalShowcaseDriver provides director) {
            ShowcaseNavHost(
              backStack = backStack,
              controller = DemoController,
              actions = DemoActions,
              state = state,
              homeStatusOverride = if (demoStatus.value == "sampling") {
                stringResource(Res.string.m0_capturing)
              } else {
                null
              },
            )
          }
          TapMarks(director)
        }
      }
    }
    LaunchedEffect(demoScene.value, sceneRun.value, scenePaused.value) {
      if (scenePaused.value) return@LaunchedEffect
      val scene = demoScene.value
      // 只等同页复位的淡入（220ms）结束；滚入新区段时换页在黑屏下完成。没有脚本的场景只保持页面。
      delay(SCENE_SETTLE_MS)
      while (true) {
        val steps = ShowcaseScripts.forScene(
          scene = scene,
          apps = DEMO_APPS,
          random = kotlin.random.Random,
          startBlacklist = appScopeStartBlacklist.value,
        ) ?: break
        steps.forEach { director.perform(it) }
      }
    }
    LaunchedEffect(Unit) {
      combine(director.focus, DemoController.state.map { it.config }.distinctUntilChanged()) { focus, config ->
        focus to config
      }.collect { (focus, config) ->
        val s = settingsOf(config)
        val appScope = if (config.appFilterMode == AppFilterMode.Blacklist) "blacklist" else "whitelist"
        notifyDemo(focus.orEmpty(), s.leadSeconds, s.loose, s.holdMinutes, s.hideIndicator, appScope)
      }
    }
    LaunchedEffect(route.value, requestRevision.value) {
      val screen = route.value
      val revision = requestRevision.value
      withFrameNanos {}
      withFrameNanos {}
      notifyRendered(screen, revision)
    }
    LaunchedEffect(Unit) {
      withFrameNanos {}
      notifyReady()
    }
  }
}

/** 官网展示专用导航宿主，仅链接实际演示页以便 Kotlin/Wasm 死代码消除裁剪未用界面与资源。 */
@Composable
private fun ShowcaseNavHost(
  backStack: SettingsBackStack,
  controller: GazeKeepController,
  actions: PlatformActions,
  state: ControllerState,
  homeStatusOverride: String?,
) {
  val scope = rememberCoroutineScope()
  SettingsNavContainer(backStack, controller, actions) { screen, bottomBar ->
    when (screen) {
      SettingsScreen.Home -> HomeScreen(
        state = state,
        scope = scope,
        controller = controller,
        actions = actions,
        onNavigate = backStack::navigateTo,
        bottomBar = { bottomBar(SettingsScreen.Home) },
        statusSubtitleOverride = homeStatusOverride,
      )

      SettingsScreen.Settings -> SettingsTabScreen(
        state = state,
        scope = scope,
        controller = controller,
        actions = actions,
        onNavigate = backStack::navigateTo,
        bottomBar = { bottomBar(SettingsScreen.Settings) },
      )

      SettingsScreen.Backend -> BackendScreen(
        state = state,
        scope = scope,
        controller = controller,
        actions = actions,
        onBack = backStack::navigateBack,
        onNavigateDiagnostics = { backStack.navigateTo(SettingsScreen.Diagnostics) },
      )

      SettingsScreen.Apps -> AppsScreen(
        state = state,
        scope = scope,
        controller = controller,
        actions = actions,
        onBack = backStack::navigateBack,
      )

      SettingsScreen.Privacy -> PrivacyScreen(
        onBack = backStack::navigateBack,
      )

      SettingsScreen.Diagnostics -> DiagnosticsScreen(
        state = state,
        controller = controller,
        actions = actions,
        onNavigate = backStack::navigateTo,
        onBack = backStack::navigateBack,
        sampleNotice = stringResource(Res.string.diag_showcase_notice),
      )

      else -> Unit
    }
  }
}
