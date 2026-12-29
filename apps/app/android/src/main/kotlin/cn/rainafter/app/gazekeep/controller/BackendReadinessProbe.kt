package cn.rainafter.app.gazekeep.controller

import android.Manifest
import android.accessibilityservice.AccessibilityServiceInfo
import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import android.provider.Settings
import android.view.accessibility.AccessibilityManager
import androidx.core.content.ContextCompat
import cn.rainafter.app.gazekeep.backend.a11y.GazeA11yService
import cn.rainafter.app.gazekeep.backend.lsposed.LsposedKeepAwakeBackend
import cn.rainafter.app.gazekeep.core.backend.BackendRecoveryState
import cn.rainafter.app.gazekeep.core.model.BackendId
import cn.rainafter.app.gazekeep.core.model.BackendLock
import cn.rainafter.app.gazekeep.core.model.Readiness
import cn.rainafter.app.gazekeep.core.model.SetupStep
import cn.rainafter.app.gazekeep.runtime.RuntimeStatus
import cn.rainafter.app.gazekeep.runtime.RuntimeStatusStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import rikka.shizuku.Shizuku

data class BackendReadinessSnapshot(
  val cameraGranted: Boolean,
  val backends: Map<BackendId, Readiness>,
  val hideCameraIndicatorReady: Boolean,
  val cameraPermissionChecked: Boolean = true,
  val indicatorChecked: Boolean = true,
  val failedBackends: Set<BackendId> = emptySet(),
) {
  /** 仅反映相机权限或核心后端探测异常；独立可选的绿点能力探测失败只降级该能力本身。 */
  val isDegraded: Boolean
    get() = !cameraPermissionChecked || failedBackends.isNotEmpty()

  fun isCoreBackendDegraded(lock: BackendLock): Boolean = when (lock) {
    BackendLock.Lsposed -> BackendId.Lsposed in failedBackends

    BackendLock.Shizuku -> BackendId.Shizuku in failedBackends

    BackendLock.Accessibility -> BackendId.Accessibility in failedBackends

    BackendLock.Auto -> failedBackends.isNotEmpty() && backends.entries.none { (id, readiness) ->
      id !in failedBackends && readiness == Readiness.Ready
    }
  }
}

/** 隔离单次探测异常：始终透传取消异常，不中断后续探测或调用循环，且不绕过调试日志开关写入系统日志。 */
internal inline fun <T> runProbeCatching(block: () -> T): Result<T> = try {
  Result.success(block())
} catch (error: CancellationException) {
  throw error
} catch (error: Exception) {
  Result.failure(error)
}

/** 设置页只探测能力，不注册单客户端的运行回调。 */
class BackendReadinessProbe internal constructor(
  private val lsposedReadinessReader: suspend () -> Readiness,
  private val indicatorReadinessReader: suspend () -> Boolean,
  private val shizukuBinderAlive: () -> Boolean,
  private val shizukuPermissionGranted: () -> Boolean,
  private val accessibilitySettingsReader: () -> String?,
  private val accessibilityManagerEnabledReader: () -> Boolean,
  private val accessibilityConnected: () -> Boolean,
  private val cameraPermissionReader: () -> Boolean,
  private val expectedAccessibilityComponent: ComponentName,
  private val runtimeStatusReader: () -> RuntimeStatus = { RuntimeStatusStore.status.value },
  private val indicatorSyncer: suspend (Boolean) -> Unit = {},
) {
  constructor(context: Context) : this(
    context = context.applicationContext,
    lsposed = LsposedKeepAwakeBackend(),
  )

  private constructor(
    context: Context,
    lsposed: LsposedKeepAwakeBackend,
  ) : this(
    lsposedReadinessReader = { withContext(Dispatchers.IO) { lsposed.checkReadiness() } },
    indicatorReadinessReader = { withContext(Dispatchers.IO) { lsposed.checkIndicatorHookReadiness() } },
    shizukuBinderAlive = { Shizuku.pingBinder() },
    shizukuPermissionGranted = { Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED },
    accessibilitySettingsReader = {
      Settings.Secure.getString(context.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES)
    },
    accessibilityManagerEnabledReader = {
      val expected = ComponentName(context, GazeA11yService::class.java)
      context.getSystemService(AccessibilityManager::class.java)
        ?.getEnabledAccessibilityServiceList(AccessibilityServiceInfo.FEEDBACK_ALL_MASK)
        ?.any { info ->
          val serviceInfo = info.resolveInfo?.serviceInfo
          serviceInfo != null &&
            serviceInfo.packageName == expected.packageName &&
            serviceInfo.name == expected.className
        } == true
    },
    accessibilityConnected = { GazeA11yService.connected.value },
    cameraPermissionReader = {
      ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
        PackageManager.PERMISSION_GRANTED
    },
    expectedAccessibilityComponent = ComponentName(context, GazeA11yService::class.java),
    indicatorSyncer = { enabled ->
      withContext(Dispatchers.IO) { lsposed.syncHideCameraIndicator(enabled) }
    },
  )

  suspend fun syncHideCameraIndicator(enabled: Boolean) {
    indicatorSyncer(enabled)
  }

  suspend fun read(): BackendReadinessSnapshot {
    val runtimeStatus = runtimeStatusReader()
    val failedBackends = mutableSetOf<BackendId>()

    val lsposedReadiness = runProbeCatching {
      resolveLsposedReadiness(
        probed = lsposedReadinessReader(),
        runtimeStatus = runtimeStatus,
      )
    }.getOrElse {
      failedBackends += BackendId.Lsposed
      Readiness.Unavailable("lsposed_query_failed")
    }

    val shizukuReadiness = runProbeCatching {
      val binderAlive = shizukuBinderAlive()
      val permissionGranted = if (binderAlive) shizukuPermissionGranted() else false
      resolveShizukuReadiness(
        binderAlive = binderAlive,
        permissionGranted = permissionGranted,
        runtimeStatus = runtimeStatus,
      )
    }.getOrElse {
      failedBackends += BackendId.Shizuku
      Readiness.Unavailable("shizuku_query_failed")
    }

    val settingsResult = runProbeCatching {
      isAccessibilityServiceListed(accessibilitySettingsReader(), expectedAccessibilityComponent)
    }
    val managerResult = runProbeCatching {
      accessibilityManagerEnabledReader()
    }
    val accessibilityReadiness = when {
      settingsResult.getOrNull() == true || managerResult.getOrNull() == true -> {
        if (accessibilityConnected()) {
          Readiness.Ready
        } else {
          Readiness.NeedsSetup(SetupStep.EnableAccessibilityService)
        }
      }

      settingsResult.isFailure && managerResult.isFailure -> {
        failedBackends += BackendId.Accessibility
        Readiness.Unavailable("accessibility_query_failed")
      }

      else -> Readiness.NeedsSetup(SetupStep.EnableAccessibilityService)
    }

    val cameraResult = runProbeCatching { cameraPermissionReader() }
    val indicatorResult = runProbeCatching { indicatorReadinessReader() }

    return BackendReadinessSnapshot(
      cameraGranted = cameraResult.getOrDefault(false),
      backends = mapOf(
        BackendId.Lsposed to lsposedReadiness,
        BackendId.Shizuku to shizukuReadiness,
        BackendId.Accessibility to accessibilityReadiness,
      ),
      hideCameraIndicatorReady = indicatorResult.getOrDefault(false),
      cameraPermissionChecked = cameraResult.isSuccess,
      indicatorChecked = indicatorResult.isSuccess,
      failedBackends = failedBackends,
    )
  }

  internal companion object {
    fun resolveLsposedReadiness(probed: Readiness, runtimeStatus: RuntimeStatus): Readiness {
      if (probed != Readiness.Ready || !runtimeStatus.running) return probed
      val runtimeReadiness = runtimeStatus.backendReadiness[BackendId.Lsposed]
      if (runtimeReadiness != null && runtimeReadiness != Readiness.Ready) {
        return runtimeReadiness
      }
      val runtimeRecovery = runtimeStatus.recoveryStates[BackendId.Lsposed]
      if (runtimeRecovery is BackendRecoveryState.Unrecoverable) {
        return Readiness.NeedsSetup(runtimeRecovery.step)
      }
      return probed
    }

    fun resolveShizukuReadiness(
      binderAlive: Boolean,
      permissionGranted: Boolean,
      runtimeStatus: RuntimeStatus,
    ): Readiness = when {
      !binderAlive -> Readiness.NeedsSetup(SetupStep.StartShizuku)

      !permissionGranted -> Readiness.NeedsSetup(SetupStep.GrantShizukuPermission)

      runtimeStatus.running && runtimeStatus.shizukuReadiness is Readiness.Unavailable ->
        runtimeStatus.shizukuReadiness

      else -> Readiness.Ready
    }

    fun isAccessibilityServiceListed(rawSetting: String?, expected: ComponentName): Boolean {
      if (rawSetting.isNullOrBlank()) return false
      return rawSetting.split(':').any { entry ->
        val trimmed = entry.trim()
        trimmed.equals(expected.flattenToString(), ignoreCase = true) ||
          ComponentName.unflattenFromString(trimmed) == expected
      }
    }
  }
}
