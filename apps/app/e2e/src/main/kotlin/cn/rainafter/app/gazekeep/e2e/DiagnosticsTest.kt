package cn.rainafter.app.gazekeep.e2e

import android.os.PowerManager
import android.os.SystemClock
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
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

  private fun isPowerSaveModeActive(): Boolean {
    val powerManager = InstrumentationRegistry.getInstrumentation().context
      .getSystemService(PowerManager::class.java)
    return powerManager?.isPowerSaveMode == true
  }

  private fun awaitPowerSaveModeActive(timeoutMs: Long = 2_000L): Boolean {
    val deadline = SystemClock.uptimeMillis() + timeoutMs
    while (SystemClock.uptimeMillis() < deadline) {
      if (isPowerSaveModeActive()) return true
      SystemClock.sleep(100L)
    }
    return isPowerSaveModeActive()
  }

  private fun cameraAppOps(): String = session.shell("appops get --user current $PACKAGE CAMERA")

  private fun parseAllowAgeMs(appOps: String): Long? {
    val line = appOps.lineSequence().firstOrNull { it.contains("CAMERA: allow") && it.contains("time=+") }
      ?: return null
    val match = ALLOW_AGE_REGEX.find(line) ?: return null
    val days = match.groupValues[1].toLongOrNull() ?: 0L
    val hours = match.groupValues[2].toLongOrNull() ?: 0L
    val minutes = match.groupValues[3].toLongOrNull() ?: 0L
    val seconds = match.groupValues[4].toLongOrNull() ?: 0L
    val millis = match.groupValues[5].toLongOrNull() ?: 0L
    return ((((days * 24 + hours) * 60 + minutes) * 60) + seconds) * 1_000L + millis
  }

  @Test
  fun parseAllowAgeMsDistinguishesSubSecondMillisecondsFromMinutes() {
    assertTrue(parseAllowAgeMs("CAMERA: allow; time=+500ms ago; duration=+120ms") == 500L)
    assertTrue(parseAllowAgeMs("CAMERA: allow; time=+2s500ms ago; duration=+120ms") == 2_500L)
    assertTrue(parseAllowAgeMs("CAMERA: allow; time=+3m10s20ms ago; duration=+120ms") == 190_020L)
    assertTrue(parseAllowAgeMs("CAMERA: allow; time=+1h2m3s4ms ago") == 3_723_004L)
    assertTrue(parseAllowAgeMs("CAMERA: allow; time=+2d1h ago") == 176_400_000L)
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
    if (!awaitPowerSaveModeActive(800L)) {
      // AOSP / Android 15 在 USB 或交流供电状态下会抑制省电模式生效，需模拟拔电后再触发省电模式并在结束时还原。
      session.onCleanup { session.shell("dumpsys battery reset") }
      session.onCleanup { session.shell("cmd power set-mode 0") }
      session.shell("dumpsys battery unplug")
      session.shell("cmd power set-mode 1")
    }
    assumeTrue("无法通过 shell 激活系统省电模式（PowerManager.isPowerSaveMode 未生效）", awaitPowerSaveModeActive())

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

  private companion object {
    val ALLOW_AGE_REGEX = Regex("""time=\+(?:(\d+)d)?(?:(\d+)h)?(?:(\d+)m(?!s))?(?:(\d+)s)?(?:(\d+)ms)?(?=\s|$|;)""")
  }
}
