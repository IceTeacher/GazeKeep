package cn.rainafter.app.gazekeep.engine.config

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.mutablePreferencesOf
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import cn.rainafter.app.gazekeep.core.model.AppFilterMode
import cn.rainafter.app.gazekeep.core.model.BackendLock
import cn.rainafter.app.gazekeep.core.model.ConfigBackupCodec
import cn.rainafter.app.gazekeep.core.model.ConfigExportResult
import cn.rainafter.app.gazekeep.core.model.ConfigImportResult
import cn.rainafter.app.gazekeep.core.model.GazeConfig
import cn.rainafter.app.gazekeep.core.model.Sensitivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ConfigStoreTest {
  @Test fun defaultConfigurationIsClosedAndWhitelisted() = runBlocking {
    val directory = Files.createTempDirectory("gazekeep-config-test").toFile()
    val job = SupervisorJob()
    val store =
      ConfigStore(
        PreferenceDataStoreFactory.create(scope = CoroutineScope(job + Dispatchers.IO)) {
          directory.resolve("settings.preferences_pb")
        },
      )
    try {
      val initial = store.settings.first()
      assertFalse(initial.config.enabled)
      assertFalse(initial.config.hideCameraIndicator)
      assertEquals(AppFilterMode.Whitelist, initial.config.appFilterMode)
      assertTrue(initial.config.whitelistPackages.isEmpty())
      assertTrue(initial.config.blacklistPackages.isEmpty())
      assertTrue(initial.config.pauseOnPowerSave)
      assertEquals(15, initial.config.lowBatteryThreshold)
      assertFalse(initial.config.unlimitedHoldWhileCharging)
      assertTrue(initial.config.faceDownGateEnabled)
      assertNull(initial.selfTestPassedAt)
    } finally {
      job.cancelAndJoin()
      directory.deleteRecursively()
    }
  }

  @Test fun settingsAndSelfTestSurviveReopeningTheFile(): Unit = runBlocking {
    val directory = Files.createTempDirectory("gazekeep-config-test").toFile()
    val file = directory.resolve("settings.preferences_pb")
    val firstJob = SupervisorJob()
    val first =
      ConfigStore(PreferenceDataStoreFactory.create(scope = CoroutineScope(firstJob + Dispatchers.IO)) { file })
    val expected = GazeConfig(
      backendLock = BackendLock.Lsposed,
      leadMillis = 5_000L,
      sensitivity = Sensitivity.Loose,
      appFilterMode = AppFilterMode.Blacklist,
      whitelistPackages = setOf("example.reader"),
      blacklistPackages = setOf("example.video"),
      maxHoldMinutes = 10,
      pauseOnPowerSave = false,
      lowBatteryThreshold = 20,
      debugLogEnabled = true,
      hideCameraIndicator = true,
      unlimitedHoldWhileCharging = true,
      faceDownGateEnabled = false,
    )
    first.update { expected }
    first.completeSelfTest()
    val saved = first.settings.first()
    firstJob.cancelAndJoin()
    val secondJob = SupervisorJob()
    try {
      val reopened =
        ConfigStore(
          PreferenceDataStoreFactory.create(scope = CoroutineScope(secondJob + Dispatchers.IO)) {
            file
          },
        )
      assertEquals(expected, reopened.settings.first().config)
      assertEquals(saved.selfTestPassedAt, reopened.settings.first().selfTestPassedAt)
      assertNotNull(saved.selfTestPassedAt)
    } finally {
      secondJob.cancelAndJoin()
      directory.deleteRecursively()
    }
  }

  @Test fun rejectedAndConcurrentChangesDoNotLoseStoredSettings() = runBlocking {
    val directory = Files.createTempDirectory("gazekeep-config-test").toFile()
    val job = SupervisorJob()
    val store =
      ConfigStore(
        PreferenceDataStoreFactory.create(scope = CoroutineScope(job + Dispatchers.IO)) {
          directory.resolve("settings.preferences_pb")
        },
      )
    try {
      coroutineScope {
        launch { store.update { it.copy(leadMillis = 5_000L) } }
        launch { store.update { it.copy(maxHoldMinutes = 10) } }
      }
      val saved = store.settings.first()
      assertEquals(5_000L, saved.config.leadMillis)
      assertEquals(10, saved.config.maxHoldMinutes)
      assertFailsWith<IllegalArgumentException> { store.update { it.copy(leadMillis = 60_001L) } }
      assertFailsWith<IllegalArgumentException> { store.update { it.copy(leadMillis = 5_500L) } }
      assertFailsWith<IllegalArgumentException> { store.update { it.copy(maxHoldMinutes = 1_441) } }
      assertEquals(saved, store.settings.first())

      store.update { it.copy(leadMillis = 0L, maxHoldMinutes = 0) }
      assertEquals(0L, store.settings.first().config.leadMillis)
      assertEquals(0, store.settings.first().config.maxHoldMinutes)

      store.update { it.copy(leadMillis = 12_000L, maxHoldMinutes = 45) }
      assertEquals(12_000L, store.settings.first().config.leadMillis)
      assertEquals(45, store.settings.first().config.maxHoldMinutes)
    } finally {
      job.cancelAndJoin()
      directory.deleteRecursively()
    }
  }

  @Test fun legacyWhitelistSettingMapsToFilterModeAndKeepsPackages() = runBlocking {
    val cases = mapOf(true to AppFilterMode.Whitelist, false to AppFilterMode.All, null to AppFilterMode.Whitelist)
    for ((legacy, expected) in cases) {
      val directory = Files.createTempDirectory("gazekeep-config-test").toFile()
      val job = SupervisorJob()
      val dataStore = PreferenceDataStoreFactory.create(scope = CoroutineScope(job + Dispatchers.IO)) {
        directory.resolve("settings.preferences_pb")
      }
      try {
        dataStore.edit { values ->
          legacy?.let { values[LEGACY_WHITELIST] = it }
          values[PACKAGES] = setOf("example.reader", "example.news")
        }
        val config = ConfigStore(dataStore).settings.first().config
        assertEquals(expected, config.appFilterMode, "whitelist_enabled=$legacy")
        assertEquals(setOf("example.reader", "example.news"), config.whitelistPackages)
        assertTrue(config.blacklistPackages.isEmpty())
      } finally {
        job.cancelAndJoin()
        directory.deleteRecursively()
      }
    }
  }

  @Test fun writingFilterModeDropsLegacyKeyAndKeepsListsSeparate() = runBlocking {
    val directory = Files.createTempDirectory("gazekeep-config-test").toFile()
    val job = SupervisorJob()
    val dataStore = PreferenceDataStoreFactory.create(scope = CoroutineScope(job + Dispatchers.IO)) {
      directory.resolve("settings.preferences_pb")
    }
    try {
      dataStore.edit { it[LEGACY_WHITELIST] = false }
      val store = ConfigStore(dataStore)
      store.update { it.copy(appFilterMode = AppFilterMode.Whitelist, whitelistPackages = setOf("example.reader")) }
      store.update { it.copy(appFilterMode = AppFilterMode.Blacklist, blacklistPackages = setOf("example.video")) }
      val values = dataStore.data.first()
      // 降级回旧版时读不到旧键，回到默认的白名单开启，不会扩大生效范围。
      assertNull(values[LEGACY_WHITELIST])
      assertEquals(AppFilterMode.Blacklist.name, values[FILTER_MODE])
      val config = store.settings.first().config
      assertEquals(setOf("example.reader"), config.whitelistPackages)
      assertEquals(setOf("example.video"), config.blacklistPackages)
    } finally {
      job.cancelAndJoin()
      directory.deleteRecursively()
    }
  }

  @Test fun invalidFilterModeFallsBackToWhitelist() = runBlocking {
    val directory = Files.createTempDirectory("gazekeep-config-test").toFile()
    val job = SupervisorJob()
    val dataStore = PreferenceDataStoreFactory.create(scope = CoroutineScope(job + Dispatchers.IO)) {
      directory.resolve("settings.preferences_pb")
    }
    try {
      dataStore.edit { it[FILTER_MODE] = "Everything" }
      assertEquals(AppFilterMode.Whitelist, ConfigStore(dataStore).settings.first().config.appFilterMode)
    } finally {
      job.cancelAndJoin()
      directory.deleteRecursively()
    }
  }

  @Test fun legacyKeyWrittenAfterDowngradeOverridesStaleFilterMode() = runBlocking {
    val directory = Files.createTempDirectory("gazekeep-config-test").toFile()
    val job = SupervisorJob()
    val dataStore = PreferenceDataStoreFactory.create(scope = CoroutineScope(job + Dispatchers.IO)) {
      directory.resolve("settings.preferences_pb")
    }
    try {
      // 降级后旧版改过开关会重新写入旧键，但不会删除新键；重新升级时以用户在旧版的最后选择为准。
      dataStore.edit {
        it[FILTER_MODE] = AppFilterMode.Blacklist.name
        it[LEGACY_WHITELIST] = false
      }
      assertEquals(AppFilterMode.All, ConfigStore(dataStore).settings.first().config.appFilterMode)
      dataStore.edit { it[LEGACY_WHITELIST] = true }
      assertEquals(AppFilterMode.Whitelist, ConfigStore(dataStore).settings.first().config.appFilterMode)
    } finally {
      job.cancelAndJoin()
      directory.deleteRecursively()
    }
  }

  @Test fun migrationDistinguishesFreshInstallFromExistingAndLegacyUsers() {
    // 1. 全新安装（DataStore 全空且无旧 SharedPreferences）：默认全部应用、总开关关闭。
    val fresh = migrateLegacy(emptyPreferences(), backend = null, hasLegacySharedPrefs = false)
    assertEquals(false, fresh[booleanPreferencesKey("enabled")])
    assertEquals(BackendLock.Auto.name, fresh[stringPreferencesKey("backend_lock")])
    assertEquals(AppFilterMode.All.name, fresh[FILTER_MODE])
    assertEquals(true, fresh[ConfigStore.MIGRATED])

    // 2. 从旧 SharedPreferences 迁移：保留原后端，范围保守落 Whitelist，不扩大范围。
    val fromLegacySp = migrateLegacy(emptyPreferences(), backend = "Shizuku", hasLegacySharedPrefs = true)
    assertEquals(false, fromLegacySp[booleanPreferencesKey("enabled")])
    assertEquals(BackendLock.Shizuku.name, fromLegacySp[stringPreferencesKey("backend_lock")])
    assertEquals(AppFilterMode.Whitelist.name, fromLegacySp[FILTER_MODE])
    assertEquals(true, fromLegacySp[ConfigStore.MIGRATED])
    assertEquals(
      BackendLock.Auto.name,
      migrateLegacy(emptyPreferences(), backend = "Unknown", hasLegacySharedPrefs = true)[
        stringPreferencesKey("backend_lock"),
      ],
    )

    // 3. 存量空白名单用户（已有任意 DataStore 键但未标 MIGRATED）：绝不改写为 All。
    val existingEmptyWhitelist = mutablePreferencesOf(
      longPreferencesKey("self_test_passed_at") to 123_456L,
      PACKAGES to emptySet<String>(),
    )
    val migratedExisting = migrateLegacy(existingEmptyWhitelist, backend = null, hasLegacySharedPrefs = false)
    assertEquals(AppFilterMode.Whitelist.name, migratedExisting[FILTER_MODE])
    assertEquals(emptySet<String>(), migratedExisting[PACKAGES])

    // 4. 已有 LEGACY_WHITELIST 键时保持原键，由 decodeFilterMode 还原。
    val existingLegacyKey = mutablePreferencesOf(LEGACY_WHITELIST to true)
    val migratedLegacyKey = migrateLegacy(existingLegacyKey, backend = null, hasLegacySharedPrefs = false)
    assertEquals(true, migratedLegacyKey[LEGACY_WHITELIST])
    assertNull(migratedLegacyKey[FILTER_MODE])
  }

  @Test fun maxCapacityBackupRoundTripPreservesFilterModeAndEmptyWhitelist() = runBlocking {
    val directory = Files.createTempDirectory("gazekeep-config-backup-test").toFile()
    val job = SupervisorJob()
    val store = ConfigStore(
      PreferenceDataStoreFactory.create(scope = CoroutineScope(job + Dispatchers.IO)) {
        directory.resolve("settings.preferences_pb")
      },
    )
    try {
      val maxPackages = (1..ConfigBackupCodec.MAX_PACKAGE_LIST_SIZE)
        .map { "com.example.pkg$it" }
        .toSet()
      val original = GazeConfig(
        enabled = false,
        appFilterMode = AppFilterMode.Blacklist,
        whitelistPackages = emptySet(),
        blacklistPackages = maxPackages,
      )
      store.update { original }
      val exported = ConfigBackupCodec.encode(store.settings.first().config)
      assertTrue(exported is ConfigExportResult.Success)
      val decoded = ConfigBackupCodec.decode(exported.json, GazeConfig(appFilterMode = AppFilterMode.All))
      assertTrue(decoded is ConfigImportResult.Success)
      store.importConfig(decoded.config)
      val restored = store.settings.first().config
      assertEquals(AppFilterMode.Blacklist, restored.appFilterMode)
      assertTrue(restored.whitelistPackages.isEmpty())
      assertEquals(maxPackages, restored.blacklistPackages)
    } finally {
      job.cancelAndJoin()
      directory.deleteRecursively()
    }
  }

  @Test fun powerSaveAndLowBatteryValidationAndFallback() = runBlocking {
    val directory = Files.createTempDirectory("gazekeep-config-test").toFile()
    val job = SupervisorJob()
    val dataStore = PreferenceDataStoreFactory.create(scope = CoroutineScope(job + Dispatchers.IO)) {
      directory.resolve("settings.preferences_pb")
    }
    try {
      val store = ConfigStore(dataStore)
      for (level in listOf(0, 10, 15, 20)) {
        store.update { it.copy(lowBatteryThreshold = level) }
        assertEquals(level, store.settings.first().config.lowBatteryThreshold)
      }
      assertFailsWith<IllegalArgumentException> { store.update { it.copy(lowBatteryThreshold = 12) } }
      assertFailsWith<IllegalArgumentException> { store.update { it.copy(lowBatteryThreshold = -1) } }
      assertEquals(20, store.settings.first().config.lowBatteryThreshold)

      dataStore.edit { it[LOW_BATTERY_THRESHOLD] = 99 }
      assertEquals(15, store.settings.first().config.lowBatteryThreshold)
    } finally {
      job.cancelAndJoin()
      directory.deleteRecursively()
    }
  }

  @Test fun importConfigPreservesSelfTestAndEnforcesEnableGate() = runBlocking {
    val directory = Files.createTempDirectory("gazekeep-config-test").toFile()
    val job = SupervisorJob()
    val store = ConfigStore(
      PreferenceDataStoreFactory.create(scope = CoroutineScope(job + Dispatchers.IO)) {
        directory.resolve("settings.preferences_pb")
      },
    )
    try {
      val imported = GazeConfig(
        enabled = true,
        backendLock = BackendLock.Shizuku,
        leadMillis = 5_000L,
        sensitivity = Sensitivity.Loose,
        appFilterMode = AppFilterMode.Blacklist,
        whitelistPackages = setOf("com.example.reader"),
        blacklistPackages = setOf("com.example.video"),
        maxHoldMinutes = 60,
        pauseOnPowerSave = false,
        lowBatteryThreshold = 10,
        debugLogEnabled = true,
        hideCameraIndicator = true,
        unlimitedHoldWhileCharging = true,
        faceDownGateEnabled = false,
      )

      // 未通过自检的设备绝不能因导入而变为 enabled = true。
      val beforeSelfTest = store.importConfig(imported)
      assertNull(beforeSelfTest.selfTestPassedAt)
      assertFalse(beforeSelfTest.config.enabled)
      assertEquals(imported.copy(enabled = false), store.settings.first().config)

      // 已自检但当前未开启服务：导入仍保持关闭且保留 selfTestPassedAt。
      store.completeSelfTest()
      val passedAt = assertNotNull(store.settings.first().selfTestPassedAt)
      val afterSelfTestClosed = store.importConfig(imported.copy(leadMillis = 10_000L))
      assertEquals(passedAt, afterSelfTestClosed.selfTestPassedAt)
      assertFalse(afterSelfTestClosed.config.enabled)
      assertEquals(10_000L, store.settings.first().config.leadMillis)

      // 已自检且当前已开启服务：导入保留开启状态与 selfTestPassedAt。
      store.update { it.copy(enabled = true) }
      val afterSelfTestOpen = store.importConfig(imported.copy(enabled = false, maxHoldMinutes = 15))
      assertEquals(passedAt, afterSelfTestOpen.selfTestPassedAt)
      assertTrue(afterSelfTestOpen.config.enabled)
      assertEquals(15, store.settings.first().config.maxHoldMinutes)
      assertTrue(store.settings.first().config.enabled)
    } finally {
      job.cancelAndJoin()
      directory.deleteRecursively()
    }
  }

  private companion object {
    val LEGACY_WHITELIST = booleanPreferencesKey("whitelist_enabled")
    val FILTER_MODE = stringPreferencesKey("app_filter_mode")
    val PACKAGES = stringSetPreferencesKey("packages")
    val LOW_BATTERY_THRESHOLD = intPreferencesKey("low_battery_threshold")
  }
}
