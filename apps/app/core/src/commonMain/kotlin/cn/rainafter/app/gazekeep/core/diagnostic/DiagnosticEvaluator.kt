package cn.rainafter.app.gazekeep.core.diagnostic

import cn.rainafter.app.gazekeep.core.backend.BackendRecoveryRecord
import cn.rainafter.app.gazekeep.core.backend.BackendRecoveryState
import cn.rainafter.app.gazekeep.core.engine.DecisionRecord
import cn.rainafter.app.gazekeep.core.model.AppFilterMode
import cn.rainafter.app.gazekeep.core.model.BackendId
import cn.rainafter.app.gazekeep.core.model.BackendLock
import cn.rainafter.app.gazekeep.core.model.GazeConfig
import cn.rainafter.app.gazekeep.core.model.PowerConnectionState
import cn.rainafter.app.gazekeep.core.model.Readiness
import cn.rainafter.app.gazekeep.core.model.SetupStep
import cn.rainafter.app.gazekeep.core.model.isLowBatteryProtected
import cn.rainafter.app.gazekeep.core.policy.SkipReason

enum class DiagnosticCheckId {
  ServiceToggle,
  ServiceProcess,
  CameraPermission,
  SelfTest,
  CameraAvailability,
  ActiveBackend,
  LsposedBackend,
  ShizukuBackend,
  AccessibilityBackend,
  AppScope,
  PowerState,
  ProtectionGates,
  LastDecision,
}

enum class ScopeHitStatus {
  NoRecord,
  InScope,
  NotWhitelisted,
  Blacklisted,
  ForegroundUnknown,
}

data class DiagnosticCheckItem(val id: DiagnosticCheckId, val nature: DiagnosticNature, val reason: DiagnosticReason)

data class DiagnosticInput(
  val config: GazeConfig,
  val cameraGranted: Boolean,
  val selfTestPassed: Boolean,
  val serviceRunning: Boolean,
  val unexpectedStopDetected: Boolean = false,
  val activeBackend: BackendId? = null,
  val backends: Map<BackendId, Readiness> = emptyMap(),
  val recoveryStates: Map<BackendId, BackendRecoveryState> = emptyMap(),
  val cameraAvailability: CameraAvailabilityStatus = CameraAvailabilityStatus.Unknown,
  val batteryPercent: Int? = null,
  val powerConnection: PowerConnectionState = PowerConnectionState.Unknown,
  val powerSaveMode: Boolean? = null,
  val lastRecord: DecisionRecord? = null,
  val lastRecovery: BackendRecoveryRecord? = null,
)

data class DiagnosticReport(
  val primary: DiagnosticEntry,
  val primaryAction: DiagnosticAction,
  val checks: List<DiagnosticCheckItem>,
  val lastDecisionEntry: DiagnosticEntry?,
  val scopeIssueEmptyWhitelist: Boolean,
  val lastForegroundScopeStatus: ScopeHitStatus,
)

object DiagnosticEvaluator {
  private val PRIORITY_BACKENDS = listOf(BackendId.Lsposed, BackendId.Shizuku, BackendId.Accessibility)

  fun evaluate(input: DiagnosticInput): DiagnosticReport {
    val scopeIssueEmptyWhitelist =
      input.config.appFilterMode == AppFilterMode.Whitelist && input.config.whitelistPackages.isEmpty()
    val lastDecisionEntry = input.lastRecord?.let(DiagnosticMapper::fromRecord)
    val lastScopeStatus = resolveScopeHitStatus(input.config, input.lastRecord)
    val backendIssue = evaluateBackendIssue(input)

    val (primary, primaryAction) = when {
      !input.cameraGranted ->
        DiagnosticCatalog.byReason(DiagnosticReason.ErrorPermissionDenied) to DiagnosticAction.OpenAppDetails

      !input.selfTestPassed ->
        DiagnosticCatalog.byReason(DiagnosticReason.RuntimeSelfTestPending) to DiagnosticAction.OpenSelfTest

      !input.config.enabled ->
        DiagnosticCatalog.byReason(DiagnosticReason.RuntimeServiceDisabled) to DiagnosticAction.None

      !input.serviceRunning || input.unexpectedStopDetected ->
        DiagnosticCatalog.byReason(DiagnosticReason.RuntimeServiceKilled) to
          DiagnosticAction.OpenRomBackgroundPolicy

      backendIssue != null -> backendIssue

      scopeIssueEmptyWhitelist ->
        DiagnosticCatalog.byReason(DiagnosticReason.GateNotWhitelisted) to DiagnosticAction.OpenAppsScope

      input.cameraAvailability == CameraAvailabilityStatus.Busy ->
        DiagnosticCatalog.byReason(DiagnosticReason.GateCameraBusy) to DiagnosticAction.None

      input.config.pauseOnPowerSave && input.powerSaveMode == true ->
        DiagnosticCatalog.byReason(DiagnosticReason.GatePowerSaveMode) to DiagnosticAction.OpenSystemSettings

      isLowBatteryBlocked(input) ->
        DiagnosticCatalog.byReason(DiagnosticReason.GateLowBattery) to DiagnosticAction.OpenSystemSettings

      lastDecisionEntry != null -> lastDecisionEntry to lastDecisionEntry.action

      else -> DiagnosticCatalog.byReason(DiagnosticReason.NormalExtended) to DiagnosticAction.None
    }

    val checks = buildChecks(input, backendIssue, scopeIssueEmptyWhitelist, lastDecisionEntry)
    return DiagnosticReport(
      primary = primary,
      primaryAction = primaryAction,
      checks = checks,
      lastDecisionEntry = lastDecisionEntry,
      scopeIssueEmptyWhitelist = scopeIssueEmptyWhitelist,
      lastForegroundScopeStatus = lastScopeStatus,
    )
  }

  private fun isLowBatteryBlocked(input: DiagnosticInput): Boolean = isLowBatteryProtected(
    lowBatteryThreshold = input.config.lowBatteryThreshold,
    batteryPercent = input.batteryPercent,
    connection = input.powerConnection,
  )

  private fun resolveScopeHitStatus(config: GazeConfig, record: DecisionRecord?): ScopeHitStatus {
    if (record == null) return ScopeHitStatus.NoRecord
    return when (record.skipReason) {
      SkipReason.NotWhitelisted -> ScopeHitStatus.NotWhitelisted

      SkipReason.Blacklisted -> ScopeHitStatus.Blacklisted

      SkipReason.ForegroundUnknown -> ScopeHitStatus.ForegroundUnknown

      else -> {
        val pkg = record.foregroundPackage
        when (config.appFilterMode) {
          AppFilterMode.All -> ScopeHitStatus.InScope

          AppFilterMode.Whitelist -> when {
            pkg == null -> ScopeHitStatus.ForegroundUnknown
            pkg in config.whitelistPackages -> ScopeHitStatus.InScope
            else -> ScopeHitStatus.NotWhitelisted
          }

          AppFilterMode.Blacklist -> when {
            pkg == null -> ScopeHitStatus.ForegroundUnknown
            pkg in config.blacklistPackages -> ScopeHitStatus.Blacklisted
            else -> ScopeHitStatus.InScope
          }
        }
      }
    }
  }

  private fun isRecoveryClear(recovery: BackendRecoveryState?): Boolean =
    recovery == null || recovery is BackendRecoveryState.Idle || recovery is BackendRecoveryState.Recovered

  private fun evaluateBackendIssue(input: DiagnosticInput): Pair<DiagnosticEntry, DiagnosticAction>? {
    if (input.config.backendLock == BackendLock.Auto) {
      val active = input.activeBackend
      if (active != null && input.backends[active] == Readiness.Ready &&
        isRecoveryClear(input.recoveryStates[active])
      ) {
        return null
      }
      if (!input.serviceRunning && input.backends.values.any { it == Readiness.Ready }) {
        return null
      }
      val anyReconnecting = PRIORITY_BACKENDS.firstOrNull { id ->
        input.recoveryStates[id] is BackendRecoveryState.Reconnecting ||
          (input.backends[id] as? Readiness.Unavailable)?.cause?.contains("restoring", ignoreCase = true) == true
      }
      if (anyReconnecting != null) {
        val entry = DiagnosticMapper.fromBackendState(
          input.backends[anyReconnecting],
          input.recoveryStates[anyReconnecting],
        )
        return entry to actionForBackend(input.backends[anyReconnecting], input.recoveryStates[anyReconnecting], entry)
      }
      val anyRateLimited = PRIORITY_BACKENDS.firstOrNull { id ->
        input.recoveryStates[id] is BackendRecoveryState.RateLimited
      }
      if (anyRateLimited != null) {
        val entry = DiagnosticMapper.fromBackendState(
          input.backends[anyRateLimited],
          input.recoveryStates[anyRateLimited],
        )
        return entry to actionForBackend(input.backends[anyRateLimited], input.recoveryStates[anyRateLimited], entry)
      }
      if (active != null) {
        val activeRecovery = input.recoveryStates[active]
        val entry = DiagnosticMapper.fromBackendState(input.backends[active], activeRecovery)
        return entry to actionForBackend(input.backends[active], activeRecovery, entry)
      }
      val anyUnavailable = PRIORITY_BACKENDS.firstOrNull { id ->
        input.backends[id] is Readiness.Unavailable
      }
      if (anyUnavailable != null && input.backends.values.none { it == Readiness.Ready }) {
        val entry = DiagnosticMapper.fromBackendState(
          input.backends[anyUnavailable],
          input.recoveryStates[anyUnavailable],
        )
        return entry to actionForBackend(input.backends[anyUnavailable], input.recoveryStates[anyUnavailable], entry)
      }
      if (input.serviceRunning || input.backends.isEmpty() || input.backends.values.none { it == Readiness.Ready }) {
        return DiagnosticCatalog.byReason(DiagnosticReason.BackendUnavailable) to
          DiagnosticAction.OpenBackendSettings
      }
      return null
    }

    val lockedId = when (input.config.backendLock) {
      BackendLock.Lsposed -> BackendId.Lsposed
      BackendLock.Shizuku -> BackendId.Shizuku
      BackendLock.Accessibility -> BackendId.Accessibility
      BackendLock.Auto -> return null
    }
    val readiness = input.backends[lockedId]
    val recovery = input.recoveryStates[lockedId]
    val recoveryClear = isRecoveryClear(recovery)
    val connectedIfRunning = !input.serviceRunning || input.activeBackend == lockedId
    if (readiness == Readiness.Ready && recoveryClear && connectedIfRunning) {
      return null
    }
    if (readiness == Readiness.Ready && recoveryClear) {
      return DiagnosticCatalog.byReason(DiagnosticReason.BackendUnavailable) to
        DiagnosticAction.OpenBackendSettings
    }
    val entry = DiagnosticMapper.fromBackendState(readiness, recovery)
    return entry to actionForBackend(readiness, recovery, entry)
  }

  private fun actionForBackend(
    readiness: Readiness?,
    recovery: BackendRecoveryState?,
    fallback: DiagnosticEntry,
  ): DiagnosticAction {
    if (readiness is Readiness.Unavailable && readiness.cause.contains("timed out", ignoreCase = true)) {
      return DiagnosticAction.OpenShizuku
    }
    val step = when {
      readiness is Readiness.NeedsSetup -> readiness.step
      recovery is BackendRecoveryState.Unrecoverable -> recovery.step
      else -> null
    }
    return when (step) {
      SetupStep.StartShizuku -> DiagnosticAction.OpenShizuku

      SetupStep.EnableAccessibilityService -> DiagnosticAction.OpenAccessibilitySettings

      SetupStep.GrantShizukuPermission,
      SetupStep.InstallFramework,
      SetupStep.EnableModuleScope,
      SetupStep.Reboot,
      -> DiagnosticAction.OpenBackendSettings

      null -> fallback.action
    }
  }

  private fun backendCheckItem(
    checkId: DiagnosticCheckId,
    readiness: Readiness?,
    recovery: BackendRecoveryState?,
  ): DiagnosticCheckItem {
    val recoveryClear = isRecoveryClear(recovery)
    if (readiness == Readiness.Ready && recoveryClear) {
      return DiagnosticCheckItem(checkId, DiagnosticNature.Success, DiagnosticReason.NormalExtended)
    }
    val entry = DiagnosticMapper.fromBackendState(readiness, recovery)
    return DiagnosticCheckItem(checkId, entry.nature, entry.reason)
  }

  private fun buildChecks(
    input: DiagnosticInput,
    backendIssue: Pair<DiagnosticEntry, DiagnosticAction>?,
    scopeIssueEmptyWhitelist: Boolean,
    lastDecisionEntry: DiagnosticEntry?,
  ): List<DiagnosticCheckItem> {
    val toggleItem = if (input.config.enabled) {
      DiagnosticCheckItem(DiagnosticCheckId.ServiceToggle, DiagnosticNature.Success, DiagnosticReason.NormalExtended)
    } else {
      DiagnosticCheckItem(
        DiagnosticCheckId.ServiceToggle,
        DiagnosticNature.ActionableBlock,
        DiagnosticReason.RuntimeServiceDisabled,
      )
    }
    val processItem = when {
      !input.config.enabled -> DiagnosticCheckItem(
        DiagnosticCheckId.ServiceProcess,
        DiagnosticNature.ActionableBlock,
        DiagnosticReason.RuntimeServiceDisabled,
      )

      input.serviceRunning && !input.unexpectedStopDetected -> DiagnosticCheckItem(
        DiagnosticCheckId.ServiceProcess,
        DiagnosticNature.Success,
        DiagnosticReason.NormalExtended,
      )

      else -> DiagnosticCheckItem(
        DiagnosticCheckId.ServiceProcess,
        DiagnosticNature.SystemFault,
        DiagnosticReason.RuntimeServiceKilled,
      )
    }
    val permissionItem = if (input.cameraGranted) {
      DiagnosticCheckItem(DiagnosticCheckId.CameraPermission, DiagnosticNature.Success, DiagnosticReason.NormalExtended)
    } else {
      DiagnosticCheckItem(
        DiagnosticCheckId.CameraPermission,
        DiagnosticNature.ActionableBlock,
        DiagnosticReason.ErrorPermissionDenied,
      )
    }
    val selfTestItem = if (input.selfTestPassed) {
      DiagnosticCheckItem(DiagnosticCheckId.SelfTest, DiagnosticNature.Success, DiagnosticReason.NormalExtended)
    } else {
      DiagnosticCheckItem(
        DiagnosticCheckId.SelfTest,
        DiagnosticNature.ActionableBlock,
        DiagnosticReason.RuntimeSelfTestPending,
      )
    }
    val cameraItem = when (input.cameraAvailability) {
      CameraAvailabilityStatus.Available -> DiagnosticCheckItem(
        DiagnosticCheckId.CameraAvailability,
        DiagnosticNature.Success,
        DiagnosticReason.NormalExtended,
      )

      CameraAvailabilityStatus.Busy -> DiagnosticCheckItem(
        DiagnosticCheckId.CameraAvailability,
        DiagnosticNature.ActionableBlock,
        DiagnosticReason.GateCameraBusy,
      )

      CameraAvailabilityStatus.Unknown -> DiagnosticCheckItem(
        DiagnosticCheckId.CameraAvailability,
        DiagnosticNature.SafeYield,
        DiagnosticReason.GateCameraBusy,
      )
    }
    val activeBackendItem = if (backendIssue == null) {
      DiagnosticCheckItem(DiagnosticCheckId.ActiveBackend, DiagnosticNature.Success, DiagnosticReason.NormalExtended)
    } else {
      DiagnosticCheckItem(DiagnosticCheckId.ActiveBackend, backendIssue.first.nature, backendIssue.first.reason)
    }
    val scopeItem = if (scopeIssueEmptyWhitelist) {
      DiagnosticCheckItem(
        DiagnosticCheckId.AppScope,
        DiagnosticNature.ActionableBlock,
        DiagnosticReason.GateNotWhitelisted,
      )
    } else {
      DiagnosticCheckItem(DiagnosticCheckId.AppScope, DiagnosticNature.Success, DiagnosticReason.NormalExtended)
    }
    val powerItem = when {
      input.config.pauseOnPowerSave && input.powerSaveMode == true ->
        DiagnosticCheckItem(
          DiagnosticCheckId.PowerState,
          DiagnosticNature.SafeYield,
          DiagnosticReason.GatePowerSaveMode,
        )

      isLowBatteryBlocked(input) ->
        DiagnosticCheckItem(DiagnosticCheckId.PowerState, DiagnosticNature.SafeYield, DiagnosticReason.GateLowBattery)

      else ->
        DiagnosticCheckItem(DiagnosticCheckId.PowerState, DiagnosticNature.Success, DiagnosticReason.NormalExtended)
    }
    val gatesItem =
      DiagnosticCheckItem(DiagnosticCheckId.ProtectionGates, DiagnosticNature.Success, DiagnosticReason.NormalExtended)
    val lastDecisionItem = if (lastDecisionEntry != null) {
      DiagnosticCheckItem(DiagnosticCheckId.LastDecision, lastDecisionEntry.nature, lastDecisionEntry.reason)
    } else {
      DiagnosticCheckItem(DiagnosticCheckId.LastDecision, DiagnosticNature.SafeYield, DiagnosticReason.NormalExtended)
    }
    return listOf(
      toggleItem,
      processItem,
      permissionItem,
      selfTestItem,
      cameraItem,
      activeBackendItem,
      backendCheckItem(
        DiagnosticCheckId.LsposedBackend,
        input.backends[BackendId.Lsposed],
        input.recoveryStates[BackendId.Lsposed],
      ),
      backendCheckItem(
        DiagnosticCheckId.ShizukuBackend,
        input.backends[BackendId.Shizuku],
        input.recoveryStates[BackendId.Shizuku],
      ),
      backendCheckItem(
        DiagnosticCheckId.AccessibilityBackend,
        input.backends[BackendId.Accessibility],
        input.recoveryStates[BackendId.Accessibility],
      ),
      scopeItem,
      powerItem,
      gatesItem,
      lastDecisionItem,
    )
  }
}
