package cn.rainafter.app.gazekeep.engine.gate

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.os.PowerManager
import cn.rainafter.app.gazekeep.core.model.BatteryChargeActivity
import cn.rainafter.app.gazekeep.core.model.PowerConnectionState
import cn.rainafter.app.gazekeep.core.model.PowerSnapshot

/**
 * 全局唯一的 Android 电源与电池解析入口，供引擎门控、后台会话、控制器与诊断页共用。
 */
object AndroidPowerStateReader {
  fun read(context: Context): PowerSnapshot {
    val batteryIntent = runCatching {
      context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
    }.getOrNull()
    val powerSaveMode = runCatching {
      context.getSystemService(PowerManager::class.java)?.isPowerSaveMode
    }.getOrNull()
    return parseIntent(batteryIntent, powerSaveMode)
  }

  fun parseIntent(intent: Intent?, powerSaveMode: Boolean? = null): PowerSnapshot {
    if (intent == null) {
      return PowerSnapshot(
        batteryPercent = null,
        connection = PowerConnectionState.Unknown,
        chargeActivity = BatteryChargeActivity.Unknown,
        powerSaveMode = powerSaveMode,
      )
    }
    val level = runCatching { intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) }.getOrNull() ?: -1
    val scale = runCatching { intent.getIntExtra(BatteryManager.EXTRA_SCALE, -1) }.getOrNull() ?: -1
    val hasPlugged = runCatching { intent.hasExtra(BatteryManager.EXTRA_PLUGGED) }.getOrNull() == true
    val plugged = if (hasPlugged) {
      runCatching { intent.getIntExtra(BatteryManager.EXTRA_PLUGGED, -1) }.getOrNull() ?: -1
    } else {
      -1
    }
    val status = runCatching { intent.getIntExtra(BatteryManager.EXTRA_STATUS, -1) }.getOrNull() ?: -1
    return parseValues(
      level = level,
      scale = scale,
      plugged = plugged,
      status = status,
      powerSaveMode = powerSaveMode,
    )
  }

  fun parseValues(level: Int, scale: Int, plugged: Int, status: Int, powerSaveMode: Boolean? = null): PowerSnapshot {
    val percent = if (level >= 0 && scale > 0) ((level * 100) / scale).coerceIn(0, 100) else null
    val (connection, activity) = when {
      // 显式接电（AC / USB / 无线 / Dock）：含 80% 充电保护停充与满电保持。
      plugged > 0 -> {
        val act = when (status) {
          BatteryManager.BATTERY_STATUS_CHARGING -> BatteryChargeActivity.Charging

          BatteryManager.BATTERY_STATUS_FULL,
          BatteryManager.BATTERY_STATUS_NOT_CHARGING,
          -> BatteryChargeActivity.PausedOrFull

          else -> BatteryChargeActivity.Unknown
        }
        PowerConnectionState.Connected to act
      }

      // 显式未接电（plugged == 0）：严禁把满电拔线残留 BATTERY_STATUS_FULL 判为已接电。
      plugged == 0 -> when (status) {
        BatteryManager.BATTERY_STATUS_FULL ->
          PowerConnectionState.Disconnected to BatteryChargeActivity.Discharging

        BatteryManager.BATTERY_STATUS_CHARGING ->
          PowerConnectionState.Connected to BatteryChargeActivity.Charging

        BatteryManager.BATTERY_STATUS_DISCHARGING,
        BatteryManager.BATTERY_STATUS_NOT_CHARGING,
        -> PowerConnectionState.Disconnected to BatteryChargeActivity.Discharging

        else -> PowerConnectionState.Unknown to BatteryChargeActivity.Unknown
      }

      // EXTRA_PLUGGED 缺失：严禁凭 FULL 猜已接电，缺失信息保守归 Unknown。
      else -> when (status) {
        BatteryManager.BATTERY_STATUS_CHARGING ->
          PowerConnectionState.Connected to BatteryChargeActivity.Charging

        BatteryManager.BATTERY_STATUS_DISCHARGING,
        BatteryManager.BATTERY_STATUS_NOT_CHARGING,
        -> PowerConnectionState.Disconnected to BatteryChargeActivity.Discharging

        else -> PowerConnectionState.Unknown to BatteryChargeActivity.Unknown
      }
    }
    return PowerSnapshot(
      batteryPercent = percent,
      connection = connection,
      chargeActivity = activity,
      powerSaveMode = powerSaveMode,
    )
  }
}
