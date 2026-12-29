package cn.rainafter.app.gazekeep.ui.testing

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import cn.rainafter.app.gazekeep.core.model.ConfigExportResult
import cn.rainafter.app.gazekeep.core.policy.RomBackgroundPolicy
import cn.rainafter.app.gazekeep.ui.contract.AppLanguage
import cn.rainafter.app.gazekeep.ui.contract.ConfigReadResult
import cn.rainafter.app.gazekeep.ui.contract.ConfigTransferResult
import cn.rainafter.app.gazekeep.ui.contract.GazeKeepController
import cn.rainafter.app.gazekeep.ui.contract.PlatformActions
import kotlinx.coroutines.runBlocking

/** 平台能力的测试实现：返回键走真实 BackHandler，自检预览与应用图标用无内容的占位块，截图不含相机画面。 */
class FakePlatformActions(
  language: AppLanguage? = AppLanguage.System,
  romBackgroundPolicy: RomBackgroundPolicy? = null,
  private var showSystemApps: Boolean = false,
  private val configBackupSupported: Boolean = true,
  private val controller: GazeKeepController? = null,
  private val diagnosticsSupported: Boolean = true,
) : PlatformActions {
  val calls = mutableListOf<String>()
  private var language by mutableStateOf(language)
  var romBackgroundPolicy by mutableStateOf(romBackgroundPolicy)
  var previewMounted = false
    private set

  override fun requestCameraPermission() {
    calls += "requestCameraPermission"
  }

  override fun requestNotificationPermission() {
    calls += "requestNotificationPermission"
  }

  override fun openAccessibilitySettings() {
    calls += "openAccessibilitySettings"
  }

  override fun openAppDetailsSettings() {
    calls += "openAppDetailsSettings"
  }

  override fun requestShizukuPermission() {
    calls += "requestShizukuPermission"
  }

  override fun openShizukuApp() {
    calls += "openShizukuApp"
  }

  override fun openUrl(url: String) {
    calls += "openUrl:$url"
  }

  var copiedText: String? = null

  override fun copyToClipboard(text: String) {
    calls += "copyToClipboard"
    copiedText = text
  }

  override fun shareLogs(text: String) {
    calls += "shareLogs"
  }

  /** 最近一次导出的正文，用于核对导出取最新日志而不是页面定格的列表。 */
  var exportedText: String? = null

  override fun exportLogs(text: String) {
    calls += "exportLogs"
    exportedText = text
  }

  /** 最近一次导出的配置 JSON，供设置页备份测试核对内容。 */
  var exportedConfigJson: String? = null
  var nextConfigExportResult: ConfigTransferResult = ConfigTransferResult.Saved
  var nextConfigImportResult: ConfigReadResult = ConfigReadResult.Cancelled

  override fun supportsConfigBackup(): Boolean = configBackupSupported

  override fun exportConfig() {
    calls += "exportConfig"
    val target = controller ?: return
    when (val encoded = runBlocking { target.exportConfigJson() }) {
      is ConfigExportResult.PackageListTooLarge -> {
        exportedConfigJson = null
        target.reportConfigExportResult(ConfigTransferResult.TooLarge)
      }

      is ConfigExportResult.Success -> {
        if (nextConfigExportResult == ConfigTransferResult.Saved) {
          exportedConfigJson = encoded.json
        }
        target.reportConfigExportResult(nextConfigExportResult)
      }
    }
  }

  override fun importConfig() {
    calls += "importConfig"
    val target = controller ?: return
    runBlocking { target.importConfigContent(nextConfigImportResult) }
  }

  override fun appLanguage(): AppLanguage? = language

  override fun romBackgroundPolicy(): RomBackgroundPolicy? = romBackgroundPolicy

  override fun openRomBackgroundPolicy() {
    calls += "openRomBackgroundPolicy"
  }

  override fun supportsDiagnostics(): Boolean = diagnosticsSupported

  override fun openSystemPowerSettings() {
    calls += "openSystemPowerSettings"
  }

  override fun openDisplaySettings() {
    calls += "openDisplaySettings"
  }

  override fun openHomeLauncher() {
    calls += "openHomeLauncher"
  }

  var reducedMotion: Boolean = false

  override fun isReducedMotionEnabled(): Boolean = reducedMotion

  override fun setAppLanguage(language: AppLanguage) {
    calls += "setAppLanguage:$language"
    this.language = language
  }

  override fun showSystemApps(): Boolean = showSystemApps

  override fun setShowSystemApps(show: Boolean) {
    calls += "setShowSystemApps:$show"
    showSystemApps = show
  }

  // 固定 UTC 格式，截图不随运行机器时区变化。
  override fun formatLogTimestamp(epochMillis: Long): String =
    java.time.format.DateTimeFormatter.ofPattern("MM-dd HH:mm:ss")
      .withZone(java.time.ZoneOffset.UTC)
      .format(java.time.Instant.ofEpochMilli(epochMillis))

  @Composable override fun HandleBack(enabled: Boolean, onBack: () -> Unit) {
    BackHandler(enabled, onBack)
  }

  @Composable override fun SelfTestPreview(modifier: Modifier) {
    DisposableEffect(Unit) {
      previewMounted = true
      onDispose { previewMounted = false }
    }
    Box(modifier.background(Color(0xFF2B3A42)).testTag(SELF_TEST_PREVIEW))
  }

  @Composable override fun AppIcon(packageName: String, modifier: Modifier) {
    Box(modifier.background(Color(0xFF80E8CA)))
  }

  companion object {
    const val SELF_TEST_PREVIEW = "self-test-preview"
  }
}
