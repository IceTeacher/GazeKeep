package cn.rainafter.app.gazekeep.engine.config

import android.content.Context
import androidx.datastore.core.DataMigration
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import cn.rainafter.app.gazekeep.core.model.AppFilterMode
import cn.rainafter.app.gazekeep.core.model.BackendLock

internal class LegacyMigration(private val context: Context) : DataMigration<Preferences> {
  override suspend fun shouldMigrate(currentData: Preferences) = currentData[ConfigStore.MIGRATED] != true
  override suspend fun migrate(currentData: Preferences): Preferences {
    val legacy = context.getSharedPreferences("gazekeep_config", Context.MODE_PRIVATE)
    val hasLegacyData = runCatching { legacy.all.isNotEmpty() }.getOrDefault(false)
    val legacyBackend = if (hasLegacyData) legacy.getString("backend_lock", BackendLock.Auto.name) else null
    return migrateLegacy(
      currentData = currentData,
      backend = legacyBackend,
      hasLegacySharedPrefs = hasLegacyData,
    )
  }
  override suspend fun cleanUp() = Unit
}

internal fun migrateLegacy(
  currentData: Preferences,
  backend: String? = null,
  hasLegacySharedPrefs: Boolean = backend != null,
): Preferences {
  val isFreshInstall = currentData.asMap().isEmpty() && !hasLegacySharedPrefs
  return currentData.toMutablePreferences().apply {
    if (isFreshInstall) {
      // 全新安装默认「全部应用」且总开关保持关闭，减少首次配置阻力。
      this[booleanPreferencesKey("enabled")] = false
      this[stringPreferencesKey("backend_lock")] = BackendLock.Auto.name
      this[ConfigStore.APP_FILTER_MODE] = AppFilterMode.All.name
      this[ConfigStore.MIGRATED] = true
      return@apply
    }
    if (this[booleanPreferencesKey("enabled")] == null) {
      this[booleanPreferencesKey("enabled")] = false
    }
    if (this[stringPreferencesKey("backend_lock")] == null) {
      this[stringPreferencesKey("backend_lock")] =
        runCatching { BackendLock.valueOf(backend.orEmpty()) }.getOrDefault(BackendLock.Auto).name
    }
    // 存量升级（含旧 SharedPreferences 或空白名单用户）严禁自动扩大为全部应用。
    val hasExistingScope = this[ConfigStore.APP_FILTER_MODE] != null ||
      this[booleanPreferencesKey("whitelist_enabled")] != null
    if (!hasExistingScope) {
      this[ConfigStore.APP_FILTER_MODE] = AppFilterMode.Whitelist.name
    }
    this[ConfigStore.MIGRATED] = true
  }
}
