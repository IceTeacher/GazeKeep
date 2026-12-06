package cn.rainafter.app.gazekeep.controller

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.database.ContentObserver
import android.os.BatteryManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.provider.Settings
import android.view.accessibility.AccessibilityManager
import androidx.camera.core.Preview
import cn.rainafter.app.gazekeep.applist.LaunchableAppsRepository
import cn.rainafter.app.gazekeep.backend.a11y.GazeA11yService
import cn.rainafter.app.gazekeep.core.backend.BackendRecoveryState
import cn.rainafter.app.gazekeep.core.diagnostic.CameraAvailabilityStatus
import cn.rainafter.app.gazekeep.core.model.AppFilterMode
import cn.rainafter.app.gazekeep.core.model.BackendId
import cn.rainafter.app.gazekeep.core.model.BackendLock
import cn.rainafter.app.gazekeep.core.model.ConfigBackupCodec
import cn.rainafter.app.gazekeep.core.model.ConfigExportResult
import cn.rainafter.app.gazekeep.core.model.ConfigImportResult
import cn.rainafter.app.gazekeep.core.model.GazeConfig
import cn.rainafter.app.gazekeep.core.model.Readiness
import cn.rainafter.app.gazekeep.core.policy.EnableRequirement
import cn.rainafter.app.gazekeep.core.policy.enableRequirement
import cn.rainafter.app.gazekeep.core.policy.shouldSyncHideCameraIndicator
import cn.rainafter.app.gazekeep.engine.camera.CaptureOwnershipCoordinator
import cn.rainafter.app.gazekeep.engine.config.ConfigStore
import cn.rainafter.app.gazekeep.engine.config.StoredSettings
import cn.rainafter.app.gazekeep.engine.gate.CameraAvailabilityProbe
import cn.rainafter.app.gazekeep.notification.DecisionLogs
import cn.rainafter.app.gazekeep.runtime.RuntimeStatusStore
import cn.rainafter.app.gazekeep.runtime.ServiceActivation
import cn.rainafter.app.gazekeep.selftest.SelfTestCoordinator
import cn.rainafter.app.gazekeep.service.GazeQuickTileService
import cn.rainafter.app.gazekeep.ui.contract.ConfigBackupFeedback
import cn.rainafter.app.gazekeep.ui.contract.ConfigBackupNotice
import cn.rainafter.app.gazekeep.ui.contract.ConfigReadResult
import cn.rainafter.app.gazekeep.ui.contract.ConfigTransferResult
import cn.rainafter.app.gazekeep.ui.contract.ControllerState
import cn.rainafter.app.gazekeep.ui.contract.DiagnosticsSnapshot
import cn.rainafter.app.gazekeep.ui.contract.GazeKeepController
import cn.rainafter.app.gazekeep.ui.contract.UiNotice
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import rikka.shizuku.Shizuku
import java.util.concurrent.atomic.AtomicLong

internal data class PowerStateSnapshot(
  val batteryPercent: Int? = null,
  val isCharging: Boolean? = null,
  val powerSaveMode: Boolean? = null,
)

class AndroidGazeKeepController internal constructor(
  context: Context,
  private val store: ConfigStore,
  ownership: CaptureOwnershipCoordinator,
  private val readinessReader: suspend () -> BackendReadinessSnapshot,
  private val reconfigureAction: () -> Unit,
  private val stopAction: () -> Unit,
  private val cameraAvailabilityProbe: suspend () -> CameraAvailabilityStatus,
  private val powerStateReader: () -> PowerStateSnapshot,
  private val retryRateLimitedBackends: () -> Boolean,
  private val uptimeClock: () -> Long,
  private val attachSystemListeners: Boolean,
  private val syncIndicator: suspend (Boolean) -> Unit,
  private val selfTestFactory: (CoroutineScope, CaptureOwnershipCoordinator) -> SelfTestCoordinator,
) : GazeKeepController,
  AutoCloseable {
  constructor(
    context: Context,
    store: ConfigStore,
    ownership: CaptureOwnershipCoordinator,
  ) : this(
    context = context,
    store = store,
    ownership = ownership,
    readinessReader = { BackendReadinessProbe(context.applicationContext).read() },
    reconfigureAction = { ServiceActivation.reconfigure(context.applicationContext) },
    stopAction = { ServiceActivation.stop(context.applicationContext) },
    cameraAvailabilityProbe = { CameraAvailabilityProbe(context.applicationContext).probe() },
    powerStateReader = { readPowerStateSnapshot(context.applicationContext) },
    retryRateLimitedBackends = { RuntimeStatusStore.retryRateLimitedBackends() },
    uptimeClock = { SystemClock.uptimeMillis() },
    attachSystemListeners = true,
    syncIndicator = { enabled -> BackendReadinessProbe(context.applicationContext).syncHideCameraIndicator(enabled) },
    selfTestFactory = { s, own -> SelfTestCoordinator(context.applicationContext, s, store, own) },
  )

  private val context = context.applicationContext
  private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
  private val indicatorSyncMutex = Mutex()
  private var indicatorSyncJob: Job? = null
  private val mutableState = MutableStateFlow(ControllerState(systemInfo = readSystemInfo(this.context)))
  override val state = mutableState.asStateFlow()
  private var lastSelfHealUptime: Long? = null
  private var lastRecoveryRetryUptime: Long? = null

  @Volatile private var lastCameraGranted: Boolean? = null
  private val selfTestCoordinator = selfTestFactory(scope, ownership)
  override val selfTest = selfTestCoordinator.state
  private val decisionLogs = DecisionLogs.get(this.context)
  private val appsRepository = LaunchableAppsRepository(context, scope) { loadState, apps ->
    mutableState.update { it.copy(apps = apps, appsLoadState = loadState) }
  }
  private val permissionListener = Shizuku.OnRequestPermissionResultListener { _, _ -> refresh() }
  private val binderReceived = Shizuku.OnBinderReceivedListener { refresh() }
  private val binderDead = Shizuku.OnBinderDeadListener { refresh() }
  private val accessibilityManager = this.context.getSystemService(AccessibilityManager::class.java)
  private val accessibilityStateListener = AccessibilityManager.AccessibilityStateChangeListener { refresh() }
  private val accessibilityServicesListener = if (Build.VERSION.SDK_INT >= 33) {
    AccessibilityManager.AccessibilityServicesStateChangeListener { refresh() }
  } else {
    null
  }
  private val accessibilitySettingsObserver = object : ContentObserver(Handler(Looper.getMainLooper())) {
    override fun onChange(selfChange: Boolean) {
      refresh()
    }
  }

  init {
    if (attachSystemListeners) {
      Shizuku.addRequestPermissionResultListener(permissionListener)
      Shizuku.addBinderReceivedListenerSticky(binderReceived)
      Shizuku.addBinderDeadListener(binderDead)
      accessibilityManager?.addAccessibilityStateChangeListener(accessibilityStateListener)
      if (Build.VERSION.SDK_INT >= 33 && accessibilityServicesListener != null) {
        accessibilityManager?.addAccessibilityServicesStateChangeListener(accessibilityServicesListener)
      }
      runCatching {
        val resolver = this.context.contentResolver
        Settings.Secure.getUriFor(Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES)?.let { uri ->
          resolver.registerContentObserver(uri, false, accessibilitySettingsObserver)
        }
        Settings.Secure.getUriFor(Settings.Secure.ACCESSIBILITY_ENABLED)?.let { uri ->
          resolver.registerContentObserver(uri, false, accessibilitySettingsObserver)
        }
      }
    }
    scope.launch(Dispatchers.IO) {
      val notices = runCatching {
        this@AndroidGazeKeepController.context.assets.open("THIRD_PARTY_NOTICES.txt")
          .bufferedReader()
          .use { it.readText() }
      }.getOrDefault("")
      mutableState.update { it.copy(thirdPartyNotices = notices) }
    }
    scope.launch {
      try {
        store.settings.collect { settings ->
          val firstLoad = !state.value.loaded
          mutableState.update {
            val clearNotice = it.notice == UiNotice.SaveFailed ||
              (
                it.notice == UiNotice.EmptyScope &&
                  !(
                    settings.config.enabled &&
                      settings.config.appFilterMode == AppFilterMode.Whitelist &&
                      settings.config.whitelistPackages.isEmpty()
                    )
                )
            it.copy(
              loaded = true,
              config = settings.config,
              selfTestPassed =
              settings.selfTestPassedAt != null,
              notice = if (clearNotice) null else it.notice,
            )
          }
          syncIndicatorState()
          if (firstLoad && settings.config.enabled && settings.selfTestPassedAt != null &&
            !RuntimeStatusStore.status.value.running
          ) {
            lastSelfHealUptime = uptimeClock()
            reconfigureEngine()
          }
        }
      } catch (error: CancellationException) {
        throw error
      } catch (_: Exception) {
        mutableState.update { it.copy(loaded = true, config = GazeConfig(), notice = UiNotice.SaveFailed) }
        stopEngine()
      }
    }
    scope.launch {
      var lastShizukuReadiness: Readiness? = RuntimeStatusStore.status.value.shizukuReadiness
      RuntimeStatusStore.status.collect { runtime ->
        mutableState.update {
          it.copy(
            serviceRunning = runtime.running,
            activeBackend = runtime.backend,
            lastDecision = runtime.lastDecision,
            lastOutcome = runtime.lastOutcome,
            lastRecord = runtime.lastRecord,
            lastRecovery = runtime.lastRecovery,
            recoveryStates = runtime.recoveryStates,
            unexpectedStopDetected = runtime.unexpectedStopDetected,
            notice = if (it.notice == UiNotice.NeedsBackend && runtime.backend != null) null else it.notice,
          )
        }
        syncIndicatorState()
        GazeQuickTileService.requestRefresh(context)
        if (runtime.shizukuReadiness != lastShizukuReadiness) {
          lastShizukuReadiness = runtime.shizukuReadiness
          refresh()
        }
      }
    }
    scope.launch {
      decisionLogs.entries.collect { entries ->
        mutableState.update { it.copy(logs = entries) }
      }
    }
    scope.launch {
      if (attachSystemListeners) GazeA11yService.connected.collect { refresh() }
    }
    scope.launch {
      backupNoticeFlow.collect { notice ->
        mutableState.update { it.copy(backupNotice = notice) }
      }
    }
  }

  private fun applyReadiness(readiness: BackendReadinessSnapshot) {
    mutableState.update {
      val backendReady = readiness.backends.values.any { value -> value == Readiness.Ready }
      it.copy(
        cameraGranted = readiness.cameraGranted,
        backends = readiness.backends,
        hideCameraIndicatorReady = readiness.hideCameraIndicatorReady,
        notice = if (it.notice == UiNotice.NeedsBackend && backendReady) null else it.notice,
      )
    }
  }

  override fun refresh() {
    scope.launch {
      val readiness = readinessReader()
      applyReadiness(readiness)
      GazeQuickTileService.requestRefresh(context)
      syncIndicatorState()
      // 首次读取只记录基线，避免每次打开应用都把默认未授权当作权限恢复。
      val wasGranted = lastCameraGranted
      lastCameraGranted = readiness.cameraGranted
      val current = state.value
      val now = uptimeClock()
      var reconfigured = false
      if (wasGranted != null && current.loaded &&
        shouldResumeAfterCameraGrant(
          wasGranted,
          readiness.cameraGranted,
          current.config.enabled,
          current.selfTestPassed,
        )
      ) {
        lastSelfHealUptime = now
        reconfigured = true
        reconfigureEngine()
      }
      if (current.loaded && current.config.enabled && current.selfTestPassed && readiness.cameraGranted) {
        if (!reconfigured && (!current.serviceRunning || current.unexpectedStopDetected)) {
          val lastHeal = lastSelfHealUptime
          if (lastHeal == null || now - lastHeal >= FOREGROUND_SELF_HEAL_COOLDOWN_MS) {
            lastSelfHealUptime = now
            reconfigureEngine()
          }
        } else if (current.serviceRunning && !current.unexpectedStopDetected) {
          val hasRateLimited = current.recoveryStates.values.any { it is BackendRecoveryState.RateLimited }
          val lockedUnavailable = when (current.config.backendLock) {
            BackendLock.Lsposed -> readiness.backends[BackendId.Lsposed] is Readiness.Unavailable
            BackendLock.Shizuku -> readiness.backends[BackendId.Shizuku] is Readiness.Unavailable
            BackendLock.Accessibility -> readiness.backends[BackendId.Accessibility] is Readiness.Unavailable
            BackendLock.Auto -> readiness.backends.values.any { it is Readiness.Unavailable }
          }
          val lastRetry = lastRecoveryRetryUptime
          if ((hasRateLimited || lockedUnavailable) &&
            (lastRetry == null || now - lastRetry >= FOREGROUND_SELF_HEAL_COOLDOWN_MS)
          ) {
            lastRecoveryRetryUptime = now
            retryRateLimitedBackends()
          }
        }
      }
    }
  }

  override suspend fun runDiagnostics() {
    val readiness = readinessReader()
    applyReadiness(readiness)
    val cameraAvailability = cameraAvailabilityProbe()
    val power = powerStateReader()
    mutableState.update {
      it.copy(
        diagnostics = DiagnosticsSnapshot(
          cameraAvailability = cameraAvailability,
          batteryPercent = power.batteryPercent,
          isCharging = power.isCharging,
          powerSaveMode = power.powerSaveMode,
        ),
      )
    }
    GazeQuickTileService.requestRefresh(context)
    syncIndicatorState()
  }

  override suspend fun updateConfig(transform: (GazeConfig) -> GazeConfig) = configMutationMutex.withLock {
    try {
      store.update(transform)
      mutableState.update { it.copy(notice = null) }
      reconfigureEngine()
    } catch (error: CancellationException) {
      throw error
    } catch (_: Exception) {
      mutableState.update { it.copy(notice = UiNotice.SaveFailed) }
      stopEngine()
    }
  }

  override suspend fun exportConfigJson(): ConfigExportResult = exportConfigJson(store)

  override suspend fun importConfigContent(readResult: ConfigReadResult): Boolean = importConfigContent(
    appContext = context,
    store = store,
    readResult = readResult,
    onApplied = { saved ->
      mutableState.update {
        it.copy(
          config = saved.config,
          selfTestPassed = saved.selfTestPassedAt != null,
          notice = null,
        )
      }
      syncIndicatorState()
    },
    onSaveFailed = {
      mutableState.update { it.copy(notice = UiNotice.SaveFailed) }
    },
  )

  override fun reportConfigExportResult(result: ConfigTransferResult) {
    Companion.reportConfigExportResult(result)
  }

  override fun clearBackupNotice(token: Long) {
    backupNoticeFlow.update { if (it?.token == token) null else it }
  }

  private fun syncIndicatorState() {
    val current = state.value
    if (!current.loaded) return
    val shouldHide = shouldSyncHideCameraIndicator(
      config = current.config,
      activeBackend = current.activeBackend,
      backends = current.backends,
    ) && current.hideCameraIndicatorReady
    indicatorSyncJob?.cancel()
    indicatorSyncJob = scope.launch {
      indicatorSyncMutex.withLock {
        syncIndicator(shouldHide)
      }
    }
  }

  override suspend fun setEnabled(enabled: Boolean) {
    // 从磁贴冷启动时，配置流可能尚未完成首帧加载，先等待就绪再执行开关变更。
    state.first { it.loaded }
    if (enabled) {
      val settings = try {
        store.settings.first()
      } catch (error: CancellationException) {
        throw error
      } catch (_: Exception) {
        mutableState.update { it.copy(notice = UiNotice.SaveFailed) }
        stopEngine()
        return
      }
      if (state.value.backends.isEmpty()) {
        val readiness = readinessReader()
        applyReadiness(readiness)
        if (lastCameraGranted == null) {
          lastCameraGranted = readiness.cameraGranted
        }
      }
      when (enableRequirement(state.value.cameraGranted, settings.selfTestPassedAt != null)) {
        EnableRequirement.Camera -> {
          mutableState.update { it.copy(notice = UiNotice.NeedsCamera) }
          return
        }

        EnableRequirement.SelfTest -> {
          mutableState.update { it.copy(notice = UiNotice.NeedsSelfTest) }
          return
        }

        EnableRequirement.Ready -> Unit
      }
    } else {
      RuntimeStatusStore.clearLastDecision()
    }
    updateConfig { it.copy(enabled = enabled) }
    val current = state.value
    val config = current.config
    val backendMissing = current.backends.isNotEmpty() && current.backends.values.none { it == Readiness.Ready }
    if (enabled && backendMissing) {
      mutableState.update { it.copy(notice = UiNotice.NeedsBackend) }
    } else if (enabled && config.appFilterMode == AppFilterMode.Whitelist && config.whitelistPackages.isEmpty()) {
      mutableState.update { it.copy(notice = UiNotice.EmptyScope) }
    }
    GazeQuickTileService.requestRefresh(context)
  }

  private fun stopEngine() {
    stopAction()
  }

  private fun reconfigureEngine() = reconfigureAction()

  override suspend fun beginSelfTest() {
    selfTestCoordinator.begin()
  }

  fun setPreviewSurface(provider: Preview.SurfaceProvider?) = selfTestCoordinator.setPreviewSurface(provider)

  override suspend fun captureSelfTest() {
    if (!state.value.cameraGranted) {
      mutableState.update { it.copy(notice = UiNotice.NeedsCamera) }
      return
    }
    selfTestCoordinator.capture(state.value.config.sensitivity)
  }

  fun resumeSelfTest() = selfTestCoordinator.resume()
  fun pauseSelfTest() = selfTestCoordinator.pause()
  override fun cancelSelfTest() = selfTestCoordinator.cancel()

  override fun clearLogs() = decisionLogs.clear()
  override fun refreshLogs() = decisionLogs.refresh()

  override suspend fun loadApps() = appsRepository.load()

  override fun close() {
    appsRepository.close()
    selfTestCoordinator.close()
    if (attachSystemListeners) {
      accessibilityManager?.removeAccessibilityStateChangeListener(accessibilityStateListener)
      if (Build.VERSION.SDK_INT >= 33 && accessibilityServicesListener != null) {
        accessibilityManager?.removeAccessibilityServicesStateChangeListener(accessibilityServicesListener)
      }
      runCatching { context.contentResolver.unregisterContentObserver(accessibilitySettingsObserver) }
      Shizuku.removeRequestPermissionResultListener(permissionListener)
      Shizuku.removeBinderReceivedListener(binderReceived)
      Shizuku.removeBinderDeadListener(binderDead)
    }
    scope.cancel()
  }

  internal companion object {
    const val FOREGROUND_SELF_HEAL_COOLDOWN_MS = 5_000L

    private fun readPowerStateSnapshot(context: Context): PowerStateSnapshot {
      val batteryIntent = runCatching {
        context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
      }.getOrNull()
      val level = batteryIntent?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
      val scale = batteryIntent?.getIntExtra(BatteryManager.EXTRA_SCALE, -1) ?: -1
      val batteryPercent = if (level >= 0 && scale > 0) (level * 100) / scale else null
      val status = batteryIntent?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
      val isCharging = if (status == -1) {
        null
      } else {
        status == BatteryManager.BATTERY_STATUS_CHARGING || status == BatteryManager.BATTERY_STATUS_FULL
      }
      val powerSaveMode = runCatching {
        context.getSystemService(PowerManager::class.java)?.isPowerSaveMode
      }.getOrNull()
      return PowerStateSnapshot(
        batteryPercent = batteryPercent,
        isCharging = isCharging,
        powerSaveMode = powerSaveMode,
      )
    }

    // 进程级配置写入互斥与备份反馈：Activity 在 SAF 读写或旋转重建期间销毁时，后台传输不中断且新界面仍能展示结果。
    private val configMutationMutex = Mutex()
    val backupNoticeFlow = MutableStateFlow<ConfigBackupNotice?>(null)
    private val backupNoticeTokens = AtomicLong(0L)

    suspend fun exportConfigJson(store: ConfigStore): ConfigExportResult =
      ConfigBackupCodec.encode(store.settings.first().config)

    suspend fun importConfigContent(
      appContext: Context,
      store: ConfigStore,
      readResult: ConfigReadResult,
      onApplied: ((StoredSettings) -> Unit)? = null,
      onSaveFailed: (() -> Unit)? = null,
    ): Boolean = when (readResult) {
      ConfigReadResult.Cancelled -> false

      ConfigReadResult.TooLarge -> {
        emitBackupFeedback(ConfigBackupFeedback.ImportTooLarge)
        false
      }

      ConfigReadResult.Failed -> {
        emitBackupFeedback(ConfigBackupFeedback.ImportFailed)
        false
      }

      is ConfigReadResult.Loaded -> configMutationMutex.withLock {
        try {
          val current = store.settings.first().config
          when (val decoded = ConfigBackupCodec.decode(readResult.content, current)) {
            is ConfigImportResult.InvalidFormat -> {
              emitBackupFeedback(ConfigBackupFeedback.ImportInvalid)
              false
            }

            is ConfigImportResult.Success -> {
              val saved = store.importConfig(decoded.config)
              onApplied?.invoke(saved)
              if (saved.selfTestPassedAt != null && (saved.config.enabled || RuntimeStatusStore.status.value.running)) {
                ServiceActivation.reconfigure(appContext)
              }
              GazeQuickTileService.requestRefresh(appContext)
              emitBackupFeedback(ConfigBackupFeedback.Imported)
              true
            }
          }
        } catch (error: CancellationException) {
          throw error
        } catch (_: Exception) {
          onSaveFailed?.invoke()
          ServiceActivation.stop(appContext)
          emitBackupFeedback(ConfigBackupFeedback.ImportFailed)
          false
        }
      }
    }

    fun reportConfigExportResult(result: ConfigTransferResult) {
      when (result) {
        ConfigTransferResult.Saved -> emitBackupFeedback(ConfigBackupFeedback.Exported)
        ConfigTransferResult.TooLarge -> emitBackupFeedback(ConfigBackupFeedback.ExportTooLarge)
        ConfigTransferResult.Failed -> emitBackupFeedback(ConfigBackupFeedback.ExportFailed)
        ConfigTransferResult.Cancelled -> Unit
      }
    }

    private fun emitBackupFeedback(feedback: ConfigBackupFeedback) {
      backupNoticeFlow.value = ConfigBackupNotice(feedback, backupNoticeTokens.incrementAndGet())
    }
  }
}
