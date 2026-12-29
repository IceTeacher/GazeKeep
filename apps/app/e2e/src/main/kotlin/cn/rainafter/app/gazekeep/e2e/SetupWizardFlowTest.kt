package cn.rainafter.app.gazekeep.e2e

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.uiautomator.By
import org.junit.After
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** 统一设置向导实机端到端验证：入页零开摄、现场实测触屏中断、系统返回键与顶栏步退一致。 */
@RunWith(AndroidJUnit4::class)
class SetupWizardFlowTest {
  private val session = DeviceSession()

  @Before fun setUp() = session.useChineseUi()

  @After fun tearDown() = session.close()

  private fun hasActiveCameraClient(): Boolean {
    val appOps = session.shell("appops get --user current $PACKAGE CAMERA")
    if (appOps.contains("running")) return true
    var inActiveSection = false
    for (line in session.shell("dumpsys media.camera").lineSequence()) {
      val trimmed = line.trim()
      if (trimmed == "Active Camera Clients:") {
        inActiveSection = true
        continue
      }
      if (inActiveSection) {
        if (trimmed.startsWith("Allowed user IDs:") || trimmed.startsWith("==")) break
        if (trimmed.contains(PACKAGE)) return true
      }
    }
    return false
  }

  @Test
  fun wizardEntryNeverOpensCameraAndBackStepsThroughStagesAndTouchInterruptsLiveVerify() {
    session.launch()
    session.openSettingsTab()
    session.tap(session.label("settings_self_test"))

    // 进入向导绝不自动打开前置相机。
    assertTrue(!hasActiveCameraClient(), "进入设置向导时绝不可自动打开相机")

    // 若当前设备已完成相机检测且存在就绪后端，验证第 3 步现场实测触屏中断与系统返回键逐级步退。
    val liveVerifyTitle = session.find(session.label("wizard_verify_idle_title"))
    assumeTrue("设备尚未完成前置相机检测或无就绪后端，跳过第 3 步向导实机旅程", liveVerifyTitle != null)

    val startButton = session.device.findObject(By.text(session.label("wizard_verify_start")))
    if (startButton != null) {
      startButton.click()
      session.device.waitForIdle()
      assertNotNull(session.find(session.label("wizard_verify_waiting_title")))

      // 触碰屏幕中央，验证实时中断为「本次实测已中断（触碰）」。
      session.device.click(session.device.displayWidth / 2, session.device.displayHeight / 3)
      session.device.waitForIdle()
      assertNotNull(session.find(session.label("wizard_verify_interrupted_title")))
      assertNotNull(session.find(session.label("wizard_verify_interrupted_touch")))
    }

    // 第 3 步按系统返回键必须步退到第 2 步（相机检测已通过），而非直接退出向导。
    session.device.pressBack()
    session.device.waitForIdle()
    assertNotNull(session.find(session.label("wizard_camera_passed_title")))

    // 第 2 步按系统返回键必须步退到第 1 步（准备页）。
    session.device.pressBack()
    session.device.waitForIdle()
    assertNotNull(session.find(session.label("wizard_action_start_setup")))

    // 第 1 步按系统返回键退出向导回到设置页，且零相机残留。
    session.device.pressBack()
    session.device.waitForIdle()
    assertNotNull(session.find(session.label("settings_self_test")))
    assertTrue(!hasActiveCameraClient(), "退出向导后绝不可残留相机连接")
  }
}
