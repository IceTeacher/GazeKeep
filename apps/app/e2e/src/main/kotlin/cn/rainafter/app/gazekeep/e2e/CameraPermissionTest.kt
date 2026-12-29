package cn.rainafter.app.gazekeep.e2e

import android.Manifest
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.uiautomator.By
import androidx.test.uiautomator.Until
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** 撤销相机权限后自检只提供授权入口，权限状态不被应用绕过。 */
@RunWith(AndroidJUnit4::class)
class CameraPermissionTest {
  private val session = DeviceSession()

  @Before fun setUp() = session.useChineseUi()

  @After fun tearDown() = session.close()

  /** 仅解析当前用户（排除小米双开 XSpace User 999 等副用户段）的相机权限状态。 */
  private fun granted(): Boolean {
    val currentUser = session.shell("am get-current-user").trim().ifBlank { "0" }
    val userHeader = "User $currentUser:"
    var inTargetUser = false
    for (line in session.shell("dumpsys package $PACKAGE").lineSequence()) {
      val trimmed = line.trim()
      if (trimmed.startsWith("User ") && trimmed.contains(":")) {
        inTargetUser = trimmed.startsWith(userHeader)
        continue
      }
      if (inTargetUser && trimmed.contains("${Manifest.permission.CAMERA}: granted=")) {
        return trimmed.contains("${Manifest.permission.CAMERA}: granted=true")
      }
    }
    return false
  }

  @Test
  fun revokedCameraKeepsSelfTestBehindPermissionRequest() {
    val wasGranted = granted()
    session.onCleanup {
      if (wasGranted) session.shell("pm grant --user current $PACKAGE ${Manifest.permission.CAMERA}")
    }
    session.shell("pm revoke --user current $PACKAGE ${Manifest.permission.CAMERA}")
    // 撤权会异步结束被测进程；先同步强停，避免刚启动的界面又被这次查杀关掉。
    session.forceStop()

    session.launch()
    session.openSettingsTab()
    session.tap(session.label("settings_self_test"))
    session.tap(session.label("wizard_action_start_setup"))
    assertNotNull(session.find(session.label("wizard_camera_perm_action")))
    assertTrue(session.device.findObject(By.text(session.label("wizard_camera_start"))) == null)

    // 拒绝系统授权框后仍停留在授权入口；先等待权限弹窗覆盖当前包后再按返回，避免动画期间误关向导页。
    session.tap(session.label("wizard_camera_perm_action"))
    val dialogShown = session.device.wait(Until.gone(session.appText("wizard_camera_perm_action")), 3_000L)
    if (dialogShown) {
      session.device.pressBack()
      session.device.waitForIdle()
    }
    assertTrue(!granted(), "拒绝后相机权限不应被授予")
    assertNotNull(session.find(session.label("wizard_camera_perm_action")))
  }
}
