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

/** 运行诊断中心交互与零开摄探针端到端校验（不变量 8、12）。 */
@RunWith(AndroidJUnit4::class)
class DiagnosticsTest {
  private val session = DeviceSession()

  @Before fun setUp() = session.useChineseUi()

  @After fun tearDown() = session.close()

  private fun cameraAppOps(): String = session.shell("appops get $PACKAGE CAMERA")

  private fun parseAllowAgeMs(appOps: String): Long? {
    val line = appOps.lineSequence().firstOrNull { it.contains("CAMERA: allow") && it.contains("time=+") }
      ?: return null
    val match = Regex("""time=\+(?:(\d+)d)?(?:(\d+)h)?(?:(\d+)m)?(?:(\d+)s)?(?:(\d+)ms)?""").find(line)
      ?: return null
    val days = match.groupValues[1].toLongOrNull() ?: 0L
    val hours = match.groupValues[2].toLongOrNull() ?: 0L
    val minutes = match.groupValues[3].toLongOrNull() ?: 0L
    val seconds = match.groupValues[4].toLongOrNull() ?: 0L
    val millis = match.groupValues[5].toLongOrNull() ?: 0L
    return ((((days * 24 + hours) * 60 + minutes) * 60) + seconds) * 1_000L + millis
  }

  @Test
  fun diagnosticsEntryAndRecheckNeverOpenCamera() {
    val beforeOps = cameraAppOps()
    val beforeAgeMs = parseAllowAgeMs(beforeOps)

    session.launch()
    session.tap(session.label("home_diagnostics_entry"))
    assertNotNull(session.find(session.label("diag_title")))
    session.tap(session.label("diag_action_recheck"))
    session.device.waitForIdle()

    session.scrollToText(session.label("diag_section_environment"))
    session.scrollToText(session.label("diag_section_checks"))
    session.scrollToText(session.label("diag_section_backends"))
    session.scrollToText(session.label("diag_section_last_decision"))

    val afterOps = cameraAppOps()
    assertTrue(!afterOps.contains("running"), "诊断探测期间不应存在运行中的相机权限记录：$afterOps")
    val afterAgeMs = parseAllowAgeMs(afterOps)
    if (beforeAgeMs == null) {
      assertTrue(afterAgeMs == null, "诊断前无相机使用记录，探测后不应新增：$afterOps")
    } else {
      assertNotNull(afterAgeMs, "无法解析诊断后的相机使用时间：$afterOps")
      assertTrue(afterAgeMs >= beforeAgeMs, "诊断探测不应重新打开相机：before=$beforeOps after=$afterOps")
    }
  }

  @Test
  fun powerSaveModeUpdatesEnvironmentAndDoesNotClassifyAsFault() {
    session.rememberSetting("global", "low_power")
    session.shell("settings put global low_power 1")
    assumeTrue("无法通过 shell 开启系统省电模式", session.shell("settings get global low_power") == "1")

    session.launch()
    session.tap(session.label("home_diagnostics_entry"))
    assertNotNull(session.find(session.label("diag_title")))
    session.scrollToText(session.label("diag_power_save_on"))

    if (session.device.findObject(By.text(session.label("diag_reason_gate_power_save_title"))) != null) {
      assertNotNull(session.find(session.label("diag_nature_safe_yield")))
      assertTrue(
        session.device.findObject(By.text(session.label("diag_nature_system_fault"))) == null,
        "省电模式安全避让不得归类为系统故障",
      )
    }
  }
}
