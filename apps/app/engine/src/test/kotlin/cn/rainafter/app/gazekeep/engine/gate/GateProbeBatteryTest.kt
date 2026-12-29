package cn.rainafter.app.gazekeep.engine.gate

import android.os.BatteryManager
import cn.rainafter.app.gazekeep.core.model.BatteryChargeActivity
import cn.rainafter.app.gazekeep.core.model.PowerConnectionState
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class GateProbeBatteryTest {
  @Test
  fun parseBatteryValuesCoversConnectedPausedFullUnpluggedAndUnknownMatrix() {
    val acCharging = AndroidPowerStateReader.parseValues(
      level = 50,
      scale = 100,
      plugged = BatteryManager.BATTERY_PLUGGED_AC,
      status = BatteryManager.BATTERY_STATUS_CHARGING,
    )
    assertEquals(50, acCharging.batteryPercent)
    assertEquals(PowerConnectionState.Connected, acCharging.connection)
    assertEquals(BatteryChargeActivity.Charging, acCharging.chargeActivity)
    assertTrue(acCharging.isConnected)

    val usbFull = AndroidPowerStateReader.parseValues(
      level = 100,
      scale = 100,
      plugged = BatteryManager.BATTERY_PLUGGED_USB,
      status = BatteryManager.BATTERY_STATUS_FULL,
    )
    assertEquals(100, usbFull.batteryPercent)
    assertEquals(PowerConnectionState.Connected, usbFull.connection)
    assertEquals(BatteryChargeActivity.PausedOrFull, usbFull.chargeActivity)
    assertTrue(usbFull.isConnected)

    // 80% 充电保护停充但仍插电源时 plugged != 0，须识别为已接电（暂停充电或已满）。
    val pluggedLimitPaused = AndroidPowerStateReader.parseValues(
      level = 80,
      scale = 100,
      plugged = BatteryManager.BATTERY_PLUGGED_WIRELESS,
      status = BatteryManager.BATTERY_STATUS_NOT_CHARGING,
    )
    assertEquals(80, pluggedLimitPaused.batteryPercent)
    assertEquals(PowerConnectionState.Connected, pluggedLimitPaused.connection)
    assertEquals(BatteryChargeActivity.PausedOrFull, pluggedLimitPaused.chargeActivity)
    assertTrue(pluggedLimitPaused.isConnected)

    // 100% 拔线瞬间若系统仍残留 BATTERY_STATUS_FULL 但 plugged == 0，严格判未接电。
    val unpluggedResidualFull = AndroidPowerStateReader.parseValues(
      level = 100,
      scale = 100,
      plugged = 0,
      status = BatteryManager.BATTERY_STATUS_FULL,
    )
    assertEquals(100, unpluggedResidualFull.batteryPercent)
    assertEquals(PowerConnectionState.Disconnected, unpluggedResidualFull.connection)
    assertEquals(BatteryChargeActivity.Discharging, unpluggedResidualFull.chargeActivity)
    assertFalse(unpluggedResidualFull.isConnected)

    val discharging = AndroidPowerStateReader.parseValues(
      level = 42,
      scale = 100,
      plugged = 0,
      status = BatteryManager.BATTERY_STATUS_DISCHARGING,
    )
    assertEquals(42, discharging.batteryPercent)
    assertEquals(PowerConnectionState.Disconnected, discharging.connection)
    assertEquals(BatteryChargeActivity.Discharging, discharging.chargeActivity)
    assertFalse(discharging.isConnected)

    val statusChargingOnly = AndroidPowerStateReader.parseValues(
      level = 65,
      scale = 100,
      plugged = 0,
      status = BatteryManager.BATTERY_STATUS_CHARGING,
    )
    assertEquals(PowerConnectionState.Connected, statusChargingOnly.connection)
    assertEquals(BatteryChargeActivity.Charging, statusChargingOnly.chargeActivity)

    val unknownPluggedZero = AndroidPowerStateReader.parseValues(
      level = -1,
      scale = 0,
      plugged = 0,
      status = BatteryManager.BATTERY_STATUS_UNKNOWN,
    )
    assertNull(unknownPluggedZero.batteryPercent)
    assertEquals(PowerConnectionState.Unknown, unknownPluggedZero.connection)
    assertEquals(BatteryChargeActivity.Unknown, unknownPluggedZero.chargeActivity)
    assertFalse(unknownPluggedZero.isConnected)

    // 缺失 EXTRA_PLUGGED（plugged = -1）且 status = FULL：严禁凭 FULL 误判已接电。
    val missingPluggedFull = AndroidPowerStateReader.parseValues(
      level = 100,
      scale = 100,
      plugged = -1,
      status = BatteryManager.BATTERY_STATUS_FULL,
    )
    assertEquals(PowerConnectionState.Unknown, missingPluggedFull.connection)
    assertFalse(missingPluggedFull.isConnected)

    // intent 为 null 时返回完整 Unknown 三态，不折叠为 false。
    val nullIntent = AndroidPowerStateReader.parseIntent(null, powerSaveMode = true)
    assertNull(nullIntent.batteryPercent)
    assertEquals(PowerConnectionState.Unknown, nullIntent.connection)
    assertEquals(BatteryChargeActivity.Unknown, nullIntent.chargeActivity)
    assertEquals(true, nullIntent.powerSaveMode)
  }
}
