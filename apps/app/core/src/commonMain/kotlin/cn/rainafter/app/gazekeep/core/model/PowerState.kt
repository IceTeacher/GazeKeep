package cn.rainafter.app.gazekeep.core.model

/** 是否接入外部电源；Unknown 严禁视作已接电。 */
enum class PowerConnectionState {
  Connected,
  Disconnected,
  Unknown,
}

/** 电池充放电活动态，与是否接电分离（例如 80% 充电保护停充为 Connected + PausedOrFull）。 */
enum class BatteryChargeActivity {
  Charging,
  PausedOrFull,
  Discharging,
  Unknown,
}

data class PowerSnapshot(
  val batteryPercent: Int? = null,
  val connection: PowerConnectionState = PowerConnectionState.Unknown,
  val chargeActivity: BatteryChargeActivity = BatteryChargeActivity.Unknown,
  val powerSaveMode: Boolean? = null,
) {
  val isConnected: Boolean
    get() = connection == PowerConnectionState.Connected

  val legacyIsCharging: Boolean?
    get() = connection.toLegacyBoolean()
}

fun PowerConnectionState.toLegacyBoolean(): Boolean? = when (this) {
  PowerConnectionState.Connected -> true
  PowerConnectionState.Disconnected -> false
  PowerConnectionState.Unknown -> null
}

fun Boolean?.toPowerConnectionState(): PowerConnectionState = when (this) {
  true -> PowerConnectionState.Connected
  false -> PowerConnectionState.Disconnected
  null -> PowerConnectionState.Unknown
}

/**
 * 唯一低电量保护判定：仅当确认已接电（Connected）时免于低电量拦截；
 * Disconnected 与 Unknown 在电量有效且 <= 阈值时统一拦截，确保策略层与诊断页一致。
 */
fun isLowBatteryProtected(lowBatteryThreshold: Int, batteryPercent: Int?, connection: PowerConnectionState): Boolean =
  lowBatteryThreshold > 0 &&
    connection != PowerConnectionState.Connected &&
    batteryPercent != null &&
    batteryPercent <= lowBatteryThreshold
