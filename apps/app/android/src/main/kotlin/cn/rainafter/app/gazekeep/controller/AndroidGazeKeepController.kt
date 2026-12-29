package cn.rainafter.app.gazekeep.controller

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.database.ContentObserver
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
import cn.rainafter.app.gazekeep.core.model.BackendId
import cn.rainafter.app.gazekeep.core.model.BackendLock
import cn.rainafter.app.gazekeep.core.model.BatteryChargeActivity
import cn.rainafter.app.gazekeep.core.model.ConfigBackupCodec
import cn.rainafter.app.gazekeep.core.model.ConfigExportResult
import cn.rainafter.app.gazekeep.core.model.ConfigImportResult
import cn.rainafter.app.gazekeep.core.model.GazeConfig
import cn.rainafter.app.gazekeep.core.model.PowerConnectionState
import cn.rainafter.app.gazekeep.core.model.PowerSnapshot
import cn.rainafter.app.gazekeep.core.model.Readiness
import cn.rainafter.app.gazekeep.core.policy.EnableRequirement
import cn.rainafter.app.gazekeep.core.policy.enableRequirement
import cn.rainafter.app.gazekeep.core.policy.shouldSyncHideCameraIndicator
import cn.rainafter.app.gazekeep.engine.camera.CaptureOwnershipCoordinator
import cn.rainafter.app.gazekeep.engine.config.ConfigStore
import cn.rainafter.app.gazekeep.engine.config.StoredSettings
import cn.rainafter.app.gazekeep.engine.gate.AndroidPowerStateReader
import cn.rainafter.app.gazekeep.engine.gate.CameraAvailabilityProbe
import cn.rainafter.app.gazekeep.notification.DecisionLogs
import cn.rainafter.app.gazekeep.runtime.RuntimeStatusStore
import cn.rainafter.app.gazekeep.runtime.ServiceActivation
import cn.rainafter.app.gazekeep.selftest.LiveVerifyCoordinator
import cn.rainafter.app.gazekeep.selftest.SelfTestCoordinator
import cn.rainafter.app.gazekeep.service.GazeQuickTileService
import cn.rainafter.app.gazekeep.ui.contract.ConfigBackupFeedback
import cn.rainafter.app.gazekeep.ui.contract.ConfigBackupNotice
import cn.rainafter.app.gazekeep.ui.contract.ConfigReadResult
import cn.rainafter.app.gazekeep.ui.contract.ConfigTransferResult
import cn.rainafter.app.gazekeep.ui.contract.ControllerState
import cn.rainafter.app.gazekeep.ui.contract.DiagnosticsSnapshot
import cn.rainafter.app.gazekeep.ui.contract.GazeKeepController
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import rikka.shizuku.Shizuku
import java.util.concurrent.atomic.AtomicLong

class AndroidGazeKeepController internal constructor(
  context: Context,
  private val store: ConfigStore,
  ownership: CaptureOwnershipCoordinator,
  private val readinessReader: suspend () -> BackendReadinessSnapshot,
  private val reconfigureAction: () -> Unit,
  private val stopAction: () -> Unit,
  private val cameraAvailabilityProbe: suspend () -> CameraAvailabilityStatus,
  private val powerStateReader: () -> PowerSnapshot,
  private val retryRateLimitedBackends: () -> Boolean,
  private val uptimeClock: () -> Long,
  private val attachSystemListeners: Boolean,
  private val syncIndicator: suspend (Boolean) -> Unit,
  private val selfTestFactory: (CoroutineScope, CaptureOwnershipCoordinator) -> SelfTestCoordinator,
  private val syncSessionBackends: () -> Boolean = { RuntimeStatusStore.syncSessionBackends() },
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
    powerStateReader = { AndroidPowerStateReader.read(context.applicationContext) },
    retryRateLimitedBackends = { RuntimeStatusStore.retryRateLimitedBackends() },
    uptimeClock = { SystemClock.uptimeMillis() },
    attachSystemListeners = true,
    syncIndicator = { enabled -> BackendReadinessProbe(context.applicationContext).syncHideCameraIndicator(enabled) },
    selfTestFactory = { s, own -> SelfTestCoordinator(context.applicationContext, s, store, own) },
    syncSessionBackends = { RuntimeStatusStore.syncSessionBackends() },
  )

  private val context = context.applicationContext

  // 兜底隔离未捕获协程异常，防止主线程崩溃；遵守隐私日志约束，不绕过调试开关写入系统日志。
  private val coroutineExceptionHandler = CoroutineExceptionHandler { _, _ -> }
  private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate + coroutineExceptionHandler)
  private val indicatorSyncMutex = Mutex()
  private var indicatorSyncJob: Job? = null
  private val mutableState = MutableStateFlow(
    ControllerState(
      systemInfo = readSystemInfo(this.context),
      readinessFresh = false,
      refreshFailed = false,
      selfPackageName = this.context.packageName,
    ),
  )
  override val state = mutableState.asStateFlow()
  private var lastSelfHealUptime: Long? = null
  private var lastRecoveryRetryUptime: Long? = null
  private var readinessLoaded = false
  private var readinessFresh = false
  private var cameraPermissionFresh = false
  private var lastReadiness: BackendReadinessSnapshot? = null
  private var refreshFailed = false
  private var saveFailed = false
  private var diagnosticsInitialized = false
  private val readinessProbeVersion = AtomicLong(0L)
  private var appliedReadinessVersion = 0L
  private val selfTestLifecycleEpoch = AtomicLong(0L)
  private val liveVerifyLifecycleEpoch = AtomicLong(0L)

  @Volatile private var selfTestForeground = true
  private val refreshRequests = Channel<Unit>(Channel.CONFLATED)

  @Volatile private var lastCameraGranted: Boolean? = null
  private val selfTestCoordinator = selfTestFactory(scope, ownership)
  override val selfTest = selfTestCoordinator.state
  private val liveVerifyCoordinator = LiveVerifyCoordinator(this.context, scope)
  private val decisionLogs = DecisionLogs.get(this.context)
  private val appsRepository = LaunchableAppsRepository(context, scope) { loadState, apps ->
    updateControllerState { it.copy(apps = apps, appsLoadState = loadState) }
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
  private val powerReceiver = object : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
      handlePowerBroadcast(intent.action)
    }
  }

  internal fun handlePowerBroadcast(action: String? = null) {
    scope.launch {
      val powerResult = runProbeCatching { powerStateReader() }
      powerResult.onSuccess { rawPower ->
        val power = when (action) {
          Intent.ACTION_POWER_DISCONNECTED -> rawPower.copy(
            connection = PowerConnectionState.Disconnected,
            chargeActivity = BatteryChargeActivity.Discharging,
          )

          Intent.ACTION_POWER_CONNECTED -> if (rawPower.connection == PowerConnectionState.Connected) {
            rawPower
          } else {
            rawPower.copy(
              connection = PowerConnectionState.Connected,
              chargeActivity = BatteryChargeActivity.Charging,
            )
          }

          else -> rawPower
        }
        updateControllerState { current ->
          current.copy(
            diagnostics = current.diagnostics.copy(
              batteryPercent = power.batteryPercent,
              powerConnection = power.connection,
              chargeActivity = power.chargeActivity,
              powerSaveMode = power.powerSaveMode,
            ),
          )
        }
      }.onFailure {
        refreshFailed = true
        updateControllerState { it }
      }
    }
  }
  private val packageReceiver = object : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
      scope.launch { appsRepository.invalidateAndReloadIfLoaded() }
    }
  }
  private val screenOffReceiver = object : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
      if (intent.action == Intent.ACTION_SCREEN_OFF) {
        selfTestForeground = false
        selfTestLifecycleEpoch.incrementAndGet()
        liveVerifyLifecycleEpoch.incrementAndGet()
        selfTestCoordinator.pause()
        liveVerifyCoordinator.onScreenOff()
      }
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
      val powerFilter = IntentFilter().apply {
        addAction(Intent.ACTION_BATTERY_CHANGED)
        addAction(Intent.ACTION_POWER_CONNECTED)
        addAction(Intent.ACTION_POWER_DISCONNECTED)
        addAction(PowerManager.ACTION_POWER_SAVE_MODE_CHANGED)
      }
      val packageFilter = IntentFilter().apply {
        addAction(Intent.ACTION_PACKAGE_ADDED)
        addAction(Intent.ACTION_PACKAGE_REMOVED)
        addAction(Intent.ACTION_PACKAGE_REPLACED)
        addDataScheme("package")
      }
      val screenOffFilter = IntentFilter(Intent.ACTION_SCREEN_OFF)
      registerNotExportedReceiver(powerReceiver, powerFilter)
      registerNotExportedReceiver(packageReceiver, packageFilter)
      registerNotExportedReceiver(screenOffReceiver, screenOffFilter)
    }
    scope.launch {
      val notices = withContext(Dispatchers.IO) {
        runCatching {
          this@AndroidGazeKeepController.context.assets.open("THIRD_PARTY_NOTICES.txt")
            .bufferedReader()
            .use { it.readText() }
        }.getOrDefault("")
      }
      updateControllerState { it.copy(thirdPartyNotices = notices) }
    }
    scope.launch {
      try {
        store.settings.collect { settings ->
          val firstLoad = !state.value.loaded
          saveFailed = false
          recomputeReadinessFreshness(settings.config.backendLock)
          updateControllerState {
            it.copy(
              loaded = true,
              config = settings.config,
              selfTestPassed = settings.selfTestPassedAt != null,
            )
          }
          liveVerifyCoordinator.refreshEnvironment(settings.config)
          liveVerifyCoordinator.onRuntimeChanged(
            enabled = settings.config.enabled,
            running = state.value.serviceRunning,
            activeBackend = state.value.activeBackend,
          )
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
        saveFailed = true
        updateControllerState { it.copy(loaded = true, config = GazeConfig()) }
        stopEngine()
      }
    }
    scope.launch {
      val initialRuntime = RuntimeStatusStore.status.value
      var lastBackendReadiness: Map<BackendId, Readiness> = initialRuntime.backendReadiness
      var lastRunning: Boolean = initialRuntime.running
      var lastBackend: BackendId? = initialRuntime.backend
      var lastRecoveryStates: Map<BackendId, BackendRecoveryState> = initialRuntime.recoveryStates
      RuntimeStatusStore.status.collect { runtime ->
        updateControllerState {
          it.copy(
            serviceRunning = runtime.running,
            activeBackend = runtime.backend,
            lastDecision = runtime.lastDecision,
            lastOutcome = runtime.lastOutcome,
            lastRecord = runtime.lastRecord,
            lastRecovery = runtime.lastRecovery,
            recoveryStates = runtime.recoveryStates,
            unexpectedStopDetected = runtime.unexpectedStopDetected,
          )
        }
        liveVerifyCoordinator.onRuntimeChanged(
          enabled = state.value.config.enabled,
          running = runtime.running,
          activeBackend = runtime.backend,
        )
        syncIndicatorState()
        GazeQuickTileService.requestRefresh(context)
        if (runtime.backendReadiness != lastBackendReadiness ||
          runtime.running != lastRunning ||
          runtime.backend != lastBackend ||
          runtime.recoveryStates != lastRecoveryStates
        ) {
          lastBackendReadiness = runtime.backendReadiness
          lastRunning = runtime.running
          lastBackend = runtime.backend
          lastRecoveryStates = runtime.recoveryStates
          refresh()
        }
      }
    }
    scope.launch {
      decisionLogs.entries.collect { entries ->
        updateControllerState { it.copy(logs = entries) }
      }
    }
    scope.launch {
      if (attachSystemListeners) GazeA11yService.connected.collect { refresh() }
    }
    scope.launch {
      backupNoticeFlow.collect { notice ->
        updateControllerState { it.copy(backupNotice = notice) }
      }
    }
    scope.launch {
      liveVerifyCoordinator.state.collect { verifyState ->
        updateControllerState { it.copy(liveVerify = verifyState) }
      }
    }
    scope.launch {
      for (signal in refreshRequests) {
        runProbeCatching {
          performRefresh()
        }.onFailure {
          lastReadiness = null
          cameraPermissionFresh = false
          readinessFresh = false
          refreshFailed = true
          updateControllerState { it }
        }
      }
    }
  }

  private inline fun updateControllerState(crossinline transform: (ControllerState) -> ControllerState) {
    mutableState.update { current ->
      val updated = transform(current).copy(
        readinessFresh = readinessFresh,
        refreshFailed = refreshFailed,
      )
      updated.copy(
        notice = resolveUiNotice(
          loaded = updated.loaded,
          readinessLoaded = readinessLoaded,
          saveFailed = saveFailed,
          cameraGranted = updated.cameraGranted,
          selfTestPassed = updated.selfTestPassed,
          config = updated.config,
          backends = updated.backends,
          activeBackend = updated.activeBackend,
          readinessFresh = updated.readinessFresh,
          refreshFailed = updated.refreshFailed,
        ),
      )
    }
  }

  private fun registerNotExportedReceiver(receiver: BroadcastReceiver, filter: IntentFilter) {
    runCatching {
      if (Build.VERSION.SDK_INT >= 33) {
        context.registerReceiver(receiver, filter, Context.RECEIVER_NOT_EXPORTED)
      } else {
        @Suppress("DEPRECATION")
        context.registerReceiver(receiver, filter)
      }
    }
  }

  private suspend fun probeReadinessVersioned(): Pair<Long, Result<BackendReadinessSnapshot>> {
    val version = readinessProbeVersion.incrementAndGet()
    return version to runProbeCatching { readinessReader() }
  }

  private fun isCoreReadinessDegraded(
    readiness: BackendReadinessSnapshot,
    lock: BackendLock = state.value.config.backendLock,
  ): Boolean = !readiness.cameraPermissionChecked || readiness.isCoreBackendDegraded(lock)

  private fun recomputeReadinessFreshness(lock: BackendLock) {
    val latest = lastReadiness ?: return
    if (!isCoreReadinessDegraded(latest, lock)) {
      readinessLoaded = true
      readinessFresh = true
    } else {
      readinessFresh = false
    }
  }

  private fun applyReadinessVersioned(version: Long, readiness: BackendReadinessSnapshot): Boolean {
    if (version < appliedReadinessVersion) return false
    appliedReadinessVersion = version
    applyReadiness(readiness)
    return true
  }

  private fun markReadinessStaleIfLatest(version: Long): Boolean {
    if (version < appliedReadinessVersion) return false
    appliedReadinessVersion = version
    lastReadiness = null
    cameraPermissionFresh = false
    readinessFresh = false
    return true
  }

  private fun applyReadiness(readiness: BackendReadinessSnapshot) {
    lastReadiness = readiness
    cameraPermissionFresh = readiness.cameraPermissionChecked
    if (!isCoreReadinessDegraded(readiness)) {
      readinessLoaded = true
      readinessFresh = true
    } else {
      readinessFresh = false
    }
    updateControllerState { current ->
      val mergedBackends = buildMap {
        putAll(current.backends)
        readiness.backends.forEach { (id, status) ->
          if (id !in readiness.failedBackends || id !in current.backends) {
            put(id, status)
          }
        }
      }
      current.copy(
        cameraGranted = if (readiness.cameraPermissionChecked) readiness.cameraGranted else current.cameraGranted,
        backends = mergedBackends,
        // 独立可选的绿点能力探测失败时仅降级该能力本身，不影响核心就绪度与主保亮链路。
        hideCameraIndicatorReady = if (readiness.indicatorChecked) {
          readiness.hideCameraIndicatorReady
        } else {
          false
        },
      )
    }
  }

  override fun refresh() {
    refreshRequests.trySend(Unit)
  }

  private suspend fun performRefresh() {
    val (probeVersion, readinessResult) = probeReadinessVersioned()
    val readiness = readinessResult.getOrNull()
    val applied = if (readiness != null) {
      applyReadinessVersioned(probeVersion, readiness)
    } else {
      markReadinessStaleIfLatest(probeVersion)
    }
    val powerResult = runProbeCatching { powerStateReader() }
    val cameraResult = if (diagnosticsInitialized) {
      runProbeCatching { cameraAvailabilityProbe() }
    } else {
      null
    }
    if (applied) {
      refreshFailed =
        readiness == null || readiness.isDegraded || powerResult.isFailure || cameraResult?.isFailure == true
    } else if (powerResult.isFailure || cameraResult?.isFailure == true) {
      refreshFailed = true
    }
    val power = powerResult.getOrNull()
    val cameraAvailability = cameraResult?.getOrNull()
    updateControllerState { current ->
      current.copy(
        diagnostics = current.diagnostics.copy(
          cameraAvailability = cameraAvailability ?: current.diagnostics.cameraAvailability,
          batteryPercent = if (power != null) power.batteryPercent else current.diagnostics.batteryPercent,
          powerConnection = power?.connection ?: current.diagnostics.powerConnection,
          chargeActivity = power?.chargeActivity ?: current.diagnostics.chargeActivity,
          powerSaveMode = if (power != null) power.powerSaveMode else current.diagnostics.powerSaveMode,
        ),
      )
    }
    runProbeCatching { GazeQuickTileService.requestRefresh(context) }
    syncIndicatorState()
    if (!applied || readiness == null || !readiness.cameraPermissionChecked) return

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
    if (!isCoreReadinessDegraded(readiness, current.config.backendLock) && current.loaded && current.config.enabled &&
      current.selfTestPassed && readiness.cameraGranted
    ) {
      syncRunningSessionIfNeeded(
        readiness = readiness,
        current = current,
        now = now,
        bypassCooldown = false,
        justReconfigured = reconfigured,
      )
    }
  }

  private fun syncRunningSessionIfNeeded(
    readiness: BackendReadinessSnapshot,
    current: ControllerState,
    now: Long,
    bypassCooldown: Boolean,
    justReconfigured: Boolean = false,
  ) {
    if (!current.serviceRunning || current.unexpectedStopDetected) {
      if (!justReconfigured) {
        val lastHeal = lastSelfHealUptime
        if (bypassCooldown || lastHeal == null || now - lastHeal >= FOREGROUND_SELF_HEAL_COOLDOWN_MS) {
          lastSelfHealUptime = now
          reconfigureEngine()
        }
      }
      return
    }
    if (needsSessionBackendSync(
        lock = current.config.backendLock,
        probedBackends = readiness.backends,
        activeBackend = current.activeBackend,
        runtimeBackendReadiness = RuntimeStatusStore.status.value.backendReadiness,
      )
    ) {
      syncSessionBackends()
    }
    val hasRateLimited = current.recoveryStates.values.any { it is BackendRecoveryState.RateLimited }
    val lockedUnavailable = when (current.config.backendLock) {
      BackendLock.Lsposed -> readiness.backends[BackendId.Lsposed] is Readiness.Unavailable
      BackendLock.Shizuku -> readiness.backends[BackendId.Shizuku] is Readiness.Unavailable
      BackendLock.Accessibility -> readiness.backends[BackendId.Accessibility] is Readiness.Unavailable
      BackendLock.Auto -> readiness.backends.values.any { it is Readiness.Unavailable }
    }
    val lastRetry = lastRecoveryRetryUptime
    if ((hasRateLimited || lockedUnavailable) &&
      (bypassCooldown || lastRetry == null || now - lastRetry >= FOREGROUND_SELF_HEAL_COOLDOWN_MS)
    ) {
      lastRecoveryRetryUptime = now
      retryRateLimitedBackends()
    }
  }

  override suspend fun runDiagnostics() {
    diagnosticsInitialized = true
    val (probeVersion, readinessResult) = probeReadinessVersioned()
    val readiness = readinessResult.getOrNull()
    val applied = if (readiness != null) {
      applyReadinessVersioned(probeVersion, readiness)
    } else {
      markReadinessStaleIfLatest(probeVersion)
    }
    val cameraResult = runProbeCatching { cameraAvailabilityProbe() }
    val powerResult = runProbeCatching { powerStateReader() }
    if (applied) {
      refreshFailed = readiness == null || readiness.isDegraded || cameraResult.isFailure || powerResult.isFailure
    } else if (cameraResult.isFailure || powerResult.isFailure) {
      refreshFailed = true
    }
    val cameraAvailability = cameraResult.getOrNull()
    val power = powerResult.getOrNull()
    updateControllerState { current ->
      current.copy(
        diagnostics = DiagnosticsSnapshot(
          cameraAvailability = cameraAvailability ?: current.diagnostics.cameraAvailability,
          batteryPercent = if (power != null) power.batteryPercent else current.diagnostics.batteryPercent,
          powerConnection = power?.connection ?: current.diagnostics.powerConnection,
          chargeActivity = power?.chargeActivity ?: current.diagnostics.chargeActivity,
          powerSaveMode = if (power != null) power.powerSaveMode else current.diagnostics.powerSaveMode,
        ),
      )
    }
    val current = state.value
    if (readiness != null && !isCoreReadinessDegraded(readiness, current.config.backendLock) && current.loaded &&
      current.config.enabled && current.selfTestPassed && readiness.cameraGranted
    ) {
      syncRunningSessionIfNeeded(
        readiness = readiness,
        current = current,
        now = uptimeClock(),
        bypassCooldown = true,
      )
    }
    runProbeCatching { GazeQuickTileService.requestRefresh(context) }
    syncIndicatorState()
  }

  override suspend fun updateConfig(transform: (GazeConfig) -> GazeConfig) = configMutationMutex.withLock {
    try {
      val saved = store.update(transform)
      saveFailed = false
      recomputeReadinessFreshness(saved.config.backendLock)
      updateControllerState {
        it.copy(
          loaded = true,
          config = saved.config,
          selfTestPassed = saved.selfTestPassedAt != null,
        )
      }
      syncIndicatorState()
      reconfigureEngine()
    } catch (error: CancellationException) {
      throw error
    } catch (_: Exception) {
      saveFailed = true
      updateControllerState { it }
      stopEngine()
    }
  }

  override suspend fun exportConfigJson(): ConfigExportResult = exportConfigJson(store)

  override suspend fun importConfigContent(readResult: ConfigReadResult): Boolean = importConfigContent(
    appContext = context,
    store = store,
    readResult = readResult,
    onApplied = { saved ->
      saveFailed = false
      recomputeReadinessFreshness(saved.config.backendLock)
      updateControllerState {
        it.copy(
          config = saved.config,
          selfTestPassed = saved.selfTestPassedAt != null,
        )
      }
      syncIndicatorState()
    },
    onSaveFailed = {
      saveFailed = true
      updateControllerState { it }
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
        runProbeCatching {
          syncIndicator(shouldHide)
        }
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
        saveFailed = true
        updateControllerState { it }
        stopEngine()
        return
      }
      val needsReprobe = !readinessLoaded ||
        !readinessFresh ||
        lastReadiness?.let { isCoreReadinessDegraded(it, settings.config.backendLock) } == true
      if (needsReprobe) {
        val (probeVersion, readinessResult) = probeReadinessVersioned()
        val readiness = readinessResult.getOrNull()
        if (readiness != null) {
          val applied = applyReadinessVersioned(probeVersion, readiness)
          if (applied && readiness.cameraPermissionChecked && lastCameraGranted == null) {
            lastCameraGranted = readiness.cameraGranted
          }
          if (!applied) {
            updateControllerState { it }
            if (!state.value.readinessFresh) return
          } else if (!isCoreReadinessDegraded(readiness, settings.config.backendLock)) {
            refreshFailed = readiness.isDegraded
            updateControllerState { it }
          } else {
            refreshFailed = true
            updateControllerState { it }
            return
          }
        } else {
          if (markReadinessStaleIfLatest(probeVersion)) {
            refreshFailed = true
          }
          updateControllerState { it }
          return
        }
      }
      if (enableRequirement(state.value.cameraGranted, settings.selfTestPassedAt != null) != EnableRequirement.Ready) {
        updateControllerState { it }
        return
      }
    } else {
      RuntimeStatusStore.clearLastDecision()
    }
    updateConfig { it.copy(enabled = enabled) }
    runProbeCatching { GazeQuickTileService.requestRefresh(context) }
  }

  private fun stopEngine() {
    stopAction()
  }

  private fun reconfigureEngine() = reconfigureAction()

  override suspend fun beginSelfTest(forceReset: Boolean) {
    if (!forceReset && !state.value.loaded) {
      state.first { it.loaded }
    }
    liveVerifyCoordinator.refreshEnvironment(state.value.config)
    selfTestCoordinator.begin(
      alreadyPassed = !forceReset && state.value.selfTestPassed && state.value.cameraGranted,
    )
  }

  fun setPreviewSurface(provider: Preview.SurfaceProvider?) = selfTestCoordinator.setPreviewSurface(provider)

  fun clearPreviewSurface(expected: Preview.SurfaceProvider?) = selfTestCoordinator.clearPreviewSurface(expected)

  override suspend fun captureSelfTest() {
    val startEpoch = selfTestLifecycleEpoch.get()
    if (!selfTestForeground) return
    if (!cameraPermissionFresh || !state.value.cameraGranted) {
      val (probeVersion, readinessResult) = probeReadinessVersioned()
      val readiness = readinessResult.getOrNull()
      if (readiness != null && applyReadinessVersioned(probeVersion, readiness)) {
        if (!readiness.isDegraded) {
          refreshFailed = false
          updateControllerState { it }
        }
      } else if (readiness == null && markReadinessStaleIfLatest(probeVersion)) {
        refreshFailed = true
        updateControllerState { it }
      }
    }
    if (startEpoch != selfTestLifecycleEpoch.get() || !selfTestForeground) return
    if (!cameraPermissionFresh || !state.value.cameraGranted) {
      updateControllerState { it }
      return
    }
    selfTestCoordinator.capture(state.value.config.sensitivity)
  }

  override suspend fun startLiveVerification() {
    val startEpoch = liveVerifyLifecycleEpoch.get()
    if (!selfTestForeground) return
    state.first { it.loaded }
    if (startEpoch != liveVerifyLifecycleEpoch.get() || !selfTestForeground) return
    val current = state.value
    if (!current.config.enabled) {
      setEnabled(true)
      if (startEpoch != liveVerifyLifecycleEpoch.get() || !selfTestForeground) return
    } else if (!current.readinessFresh) {
      val (probeVersion, readinessResult) = probeReadinessVersioned()
      val readiness = readinessResult.getOrNull()
      if (readiness != null && applyReadinessVersioned(probeVersion, readiness)) {
        refreshFailed = readiness.isDegraded
        updateControllerState { it }
      } else if (readiness == null && markReadinessStaleIfLatest(probeVersion)) {
        refreshFailed = true
        updateControllerState { it }
      }
      if (startEpoch != liveVerifyLifecycleEpoch.get() || !selfTestForeground) return
    }
    val afterEnable = state.value
    if (!afterEnable.config.enabled) return
    liveVerifyCoordinator.start(
      config = afterEnable.config,
      loaded = afterEnable.loaded,
      readinessFresh = afterEnable.readinessFresh,
      selfTestPassed = afterEnable.selfTestPassed,
    )
  }

  override fun cancelLiveVerification() {
    liveVerifyLifecycleEpoch.incrementAndGet()
    liveVerifyCoordinator.resetToIdle()
  }

  fun onUserInteraction() {
    liveVerifyCoordinator.onUserTouched()
  }

  fun resumeSelfTest() {
    selfTestForeground = true
    selfTestCoordinator.resume()
    liveVerifyCoordinator.onResume()
    liveVerifyCoordinator.refreshEnvironment(state.value.config)
  }

  fun pauseSelfTest() {
    selfTestForeground = false
    selfTestLifecycleEpoch.incrementAndGet()
    liveVerifyLifecycleEpoch.incrementAndGet()
    selfTestCoordinator.pause()
    liveVerifyCoordinator.onPause()
  }

  override fun cancelSelfTest() {
    selfTestLifecycleEpoch.incrementAndGet()
    liveVerifyLifecycleEpoch.incrementAndGet()
    selfTestCoordinator.cancel()
    liveVerifyCoordinator.resetToIdle()
  }

  override fun clearLogs() = decisionLogs.clear()
  override fun refreshLogs() = decisionLogs.refresh()

  override suspend fun loadApps() = appsRepository.load()

  override fun close() {
    refreshRequests.close()
    appsRepository.close()
    selfTestCoordinator.close()
    liveVerifyCoordinator.close()
    if (attachSystemListeners) {
      accessibilityManager?.removeAccessibilityStateChangeListener(accessibilityStateListener)
      if (Build.VERSION.SDK_INT >= 33 && accessibilityServicesListener != null) {
        accessibilityManager?.removeAccessibilityServicesStateChangeListener(accessibilityServicesListener)
      }
      runCatching { context.contentResolver.unregisterContentObserver(accessibilitySettingsObserver) }
      runCatching { context.unregisterReceiver(powerReceiver) }
      runCatching { context.unregisterReceiver(packageReceiver) }
      runCatching { context.unregisterReceiver(screenOffReceiver) }
      Shizuku.removeRequestPermissionResultListener(permissionListener)
      Shizuku.removeBinderReceivedListener(binderReceived)
      Shizuku.removeBinderDeadListener(binderDead)
    }
    scope.cancel()
  }

  internal companion object {
    const val FOREGROUND_SELF_HEAL_COOLDOWN_MS = 5_000L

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
