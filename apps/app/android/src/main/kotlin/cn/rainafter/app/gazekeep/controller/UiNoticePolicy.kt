package cn.rainafter.app.gazekeep.controller

import cn.rainafter.app.gazekeep.core.model.AppFilterMode
import cn.rainafter.app.gazekeep.core.model.BackendId
import cn.rainafter.app.gazekeep.core.model.BackendLock
import cn.rainafter.app.gazekeep.core.model.GazeConfig
import cn.rainafter.app.gazekeep.core.model.Readiness
import cn.rainafter.app.gazekeep.ui.contract.UiNotice

private val BACKEND_PRIORITY = listOf(BackendId.Lsposed, BackendId.Shizuku, BackendId.Accessibility)

internal fun isSelectedBackendMissing(
  backendLock: BackendLock,
  backends: Map<BackendId, Readiness>,
  activeBackend: BackendId?,
): Boolean {
  if (backends.isEmpty()) return false
  return when (backendLock) {
    BackendLock.Auto -> activeBackend == null && backends.values.none { it == Readiness.Ready }

    BackendLock.Lsposed -> activeBackend != BackendId.Lsposed && backends[BackendId.Lsposed] != Readiness.Ready

    BackendLock.Shizuku -> activeBackend != BackendId.Shizuku && backends[BackendId.Shizuku] != Readiness.Ready

    BackendLock.Accessibility ->
      activeBackend != BackendId.Accessibility && backends[BackendId.Accessibility] != Readiness.Ready
  }
}

internal fun resolveUiNotice(
  loaded: Boolean,
  readinessLoaded: Boolean,
  saveFailed: Boolean,
  cameraGranted: Boolean,
  selfTestPassed: Boolean,
  config: GazeConfig,
  backends: Map<BackendId, Readiness>,
  activeBackend: BackendId?,
  readinessFresh: Boolean = true,
  refreshFailed: Boolean = false,
): UiNotice? {
  if (saveFailed) return UiNotice.SaveFailed
  if (!loaded) return null
  if (!readinessFresh && refreshFailed) return UiNotice.RefreshDegraded
  if (!readinessLoaded) return null
  if (!cameraGranted) return UiNotice.NeedsCamera
  if (!selfTestPassed) return UiNotice.NeedsSelfTest
  if (config.enabled) {
    if (isSelectedBackendMissing(config.backendLock, backends, activeBackend)) return UiNotice.NeedsBackend
    if (config.appFilterMode == AppFilterMode.Whitelist && config.whitelistPackages.isEmpty()) {
      return UiNotice.EmptyScope
    }
  }
  return null
}

internal fun needsSessionBackendSync(
  lock: BackendLock,
  probedBackends: Map<BackendId, Readiness>,
  activeBackend: BackendId?,
  runtimeBackendReadiness: Map<BackendId, Readiness>,
): Boolean {
  val allowed = when (lock) {
    BackendLock.Auto -> BACKEND_PRIORITY
    BackendLock.Lsposed -> listOf(BackendId.Lsposed)
    BackendLock.Shizuku -> listOf(BackendId.Shizuku)
    BackendLock.Accessibility -> listOf(BackendId.Accessibility)
  }
  val desired = allowed.firstOrNull { probedBackends[it] == Readiness.Ready } ?: return false
  if (desired != activeBackend && runtimeBackendReadiness[desired] !is Readiness.Unavailable) {
    return true
  }
  return allowed.any { id ->
    probedBackends[id] == Readiness.Ready && runtimeBackendReadiness[id] is Readiness.NeedsSetup
  }
}
