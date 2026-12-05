package cn.rainafter.app.gazekeep.core.diagnostic

enum class DiagnosticCategory {
  Normal,
  Gate,
  Attention,
  Environment,
  Backend,
  Runtime,
  Error,
}

enum class DiagnosticNature {
  Success,
  SafeYield,
  ActionableBlock,
  SystemFault,
}

enum class DiagnosticAction {
  None,
  OpenSelfTest,
  OpenBackendSettings,
  OpenAppsScope,
  OpenSystemSettings,
  OpenAppDetails,
  OpenRomBackgroundPolicy,
  OpenShizuku,
  OpenAccessibilitySettings,
}

enum class CameraAvailabilityStatus {
  Available,
  Busy,
  Unknown,
}

enum class DiagnosticReason {
  NormalExtended,
  GateScreenOff,
  GateLocked,
  GatePowerSaveMode,
  GateLowBattery,
  GateNotWhitelisted,
  GateBlacklisted,
  GateForegroundUnknown,
  GateInCall,
  GateCameraSensitiveApp,
  GateCameraBusy,
  GatePocket,
  GateFaceDown,
  GateTooDarkRepeatedly,
  AttentionTooDark,
  AttentionNoFace,
  AttentionMultipleFaces,
  AttentionFaceTooSmall,
  AttentionHeadTurned,
  AttentionEyesClosed,
  RuntimeMaxHold,
  RuntimeTooLate,
  RuntimeCancelled,
  RuntimeStaleExtend,
  RuntimeSelfTestPending,
  RuntimeServiceDisabled,
  RuntimeServiceKilled,
  ErrorPermissionDenied,
  ErrorCameraDisabled,
  ErrorClassifierError,
  ErrorCaptureError,
  BackendUnavailable,
  BackendRestarting,
  BackendBindTimeout,
  BackendFailed,
  ErrorUnknown,
}

data class DiagnosticEntry(
  val reason: DiagnosticReason,
  val category: DiagnosticCategory,
  val nature: DiagnosticNature,
  val action: DiagnosticAction,
  val allowImmediateRetry: Boolean = false,
  val recordable: Boolean = true,
) {
  val isSafeYield: Boolean get() = nature == DiagnosticNature.SafeYield
  val isFault: Boolean get() = nature == DiagnosticNature.SystemFault
}

object DiagnosticCatalog {
  val all: List<DiagnosticEntry> = listOf(
    DiagnosticEntry(
      reason = DiagnosticReason.NormalExtended,
      category = DiagnosticCategory.Normal,
      nature = DiagnosticNature.Success,
      action = DiagnosticAction.None,
    ),
    DiagnosticEntry(
      reason = DiagnosticReason.GateScreenOff,
      category = DiagnosticCategory.Gate,
      nature = DiagnosticNature.SafeYield,
      action = DiagnosticAction.None,
    ),
    DiagnosticEntry(
      reason = DiagnosticReason.GateLocked,
      category = DiagnosticCategory.Gate,
      nature = DiagnosticNature.SafeYield,
      action = DiagnosticAction.None,
    ),
    DiagnosticEntry(
      reason = DiagnosticReason.GatePowerSaveMode,
      category = DiagnosticCategory.Gate,
      nature = DiagnosticNature.SafeYield,
      action = DiagnosticAction.OpenSystemSettings,
    ),
    DiagnosticEntry(
      reason = DiagnosticReason.GateLowBattery,
      category = DiagnosticCategory.Gate,
      nature = DiagnosticNature.SafeYield,
      action = DiagnosticAction.OpenSystemSettings,
    ),
    DiagnosticEntry(
      reason = DiagnosticReason.GateNotWhitelisted,
      category = DiagnosticCategory.Gate,
      nature = DiagnosticNature.ActionableBlock,
      action = DiagnosticAction.OpenAppsScope,
    ),
    DiagnosticEntry(
      reason = DiagnosticReason.GateBlacklisted,
      category = DiagnosticCategory.Gate,
      nature = DiagnosticNature.SafeYield,
      action = DiagnosticAction.OpenAppsScope,
    ),
    DiagnosticEntry(
      reason = DiagnosticReason.GateForegroundUnknown,
      category = DiagnosticCategory.Gate,
      nature = DiagnosticNature.SafeYield,
      action = DiagnosticAction.OpenBackendSettings,
    ),
    DiagnosticEntry(
      reason = DiagnosticReason.GateInCall,
      category = DiagnosticCategory.Gate,
      nature = DiagnosticNature.SafeYield,
      action = DiagnosticAction.None,
    ),
    DiagnosticEntry(
      reason = DiagnosticReason.GateCameraSensitiveApp,
      category = DiagnosticCategory.Gate,
      nature = DiagnosticNature.SafeYield,
      action = DiagnosticAction.None,
    ),
    DiagnosticEntry(
      reason = DiagnosticReason.GateCameraBusy,
      category = DiagnosticCategory.Environment,
      nature = DiagnosticNature.ActionableBlock,
      action = DiagnosticAction.None,
      allowImmediateRetry = true,
    ),
    DiagnosticEntry(
      reason = DiagnosticReason.GatePocket,
      category = DiagnosticCategory.Environment,
      nature = DiagnosticNature.SafeYield,
      action = DiagnosticAction.None,
    ),
    DiagnosticEntry(
      reason = DiagnosticReason.GateFaceDown,
      category = DiagnosticCategory.Environment,
      nature = DiagnosticNature.SafeYield,
      action = DiagnosticAction.None,
    ),
    DiagnosticEntry(
      reason = DiagnosticReason.GateTooDarkRepeatedly,
      category = DiagnosticCategory.Environment,
      nature = DiagnosticNature.SafeYield,
      action = DiagnosticAction.None,
    ),
    DiagnosticEntry(
      reason = DiagnosticReason.AttentionTooDark,
      category = DiagnosticCategory.Environment,
      nature = DiagnosticNature.SafeYield,
      action = DiagnosticAction.None,
    ),
    DiagnosticEntry(
      reason = DiagnosticReason.AttentionNoFace,
      category = DiagnosticCategory.Attention,
      nature = DiagnosticNature.SafeYield,
      action = DiagnosticAction.None,
    ),
    DiagnosticEntry(
      reason = DiagnosticReason.AttentionMultipleFaces,
      category = DiagnosticCategory.Attention,
      nature = DiagnosticNature.SafeYield,
      action = DiagnosticAction.None,
    ),
    DiagnosticEntry(
      reason = DiagnosticReason.AttentionFaceTooSmall,
      category = DiagnosticCategory.Attention,
      nature = DiagnosticNature.SafeYield,
      action = DiagnosticAction.None,
    ),
    DiagnosticEntry(
      reason = DiagnosticReason.AttentionHeadTurned,
      category = DiagnosticCategory.Attention,
      nature = DiagnosticNature.SafeYield,
      action = DiagnosticAction.None,
    ),
    DiagnosticEntry(
      reason = DiagnosticReason.AttentionEyesClosed,
      category = DiagnosticCategory.Attention,
      nature = DiagnosticNature.SafeYield,
      action = DiagnosticAction.None,
    ),
    DiagnosticEntry(
      reason = DiagnosticReason.RuntimeMaxHold,
      category = DiagnosticCategory.Runtime,
      nature = DiagnosticNature.SafeYield,
      action = DiagnosticAction.None,
    ),
    DiagnosticEntry(
      reason = DiagnosticReason.RuntimeTooLate,
      category = DiagnosticCategory.Runtime,
      nature = DiagnosticNature.SafeYield,
      action = DiagnosticAction.OpenSystemSettings,
    ),
    DiagnosticEntry(
      reason = DiagnosticReason.RuntimeCancelled,
      category = DiagnosticCategory.Runtime,
      nature = DiagnosticNature.SafeYield,
      action = DiagnosticAction.None,
    ),
    DiagnosticEntry(
      reason = DiagnosticReason.RuntimeStaleExtend,
      category = DiagnosticCategory.Runtime,
      nature = DiagnosticNature.SafeYield,
      action = DiagnosticAction.None,
    ),
    DiagnosticEntry(
      reason = DiagnosticReason.RuntimeSelfTestPending,
      category = DiagnosticCategory.Runtime,
      nature = DiagnosticNature.ActionableBlock,
      action = DiagnosticAction.OpenSelfTest,
      recordable = false,
    ),
    DiagnosticEntry(
      reason = DiagnosticReason.RuntimeServiceDisabled,
      category = DiagnosticCategory.Runtime,
      nature = DiagnosticNature.ActionableBlock,
      action = DiagnosticAction.None,
      recordable = false,
    ),
    DiagnosticEntry(
      reason = DiagnosticReason.RuntimeServiceKilled,
      category = DiagnosticCategory.Runtime,
      nature = DiagnosticNature.SystemFault,
      action = DiagnosticAction.OpenRomBackgroundPolicy,
      allowImmediateRetry = true,
      recordable = false,
    ),
    DiagnosticEntry(
      reason = DiagnosticReason.ErrorPermissionDenied,
      category = DiagnosticCategory.Error,
      nature = DiagnosticNature.ActionableBlock,
      action = DiagnosticAction.OpenAppDetails,
    ),
    DiagnosticEntry(
      reason = DiagnosticReason.ErrorCameraDisabled,
      category = DiagnosticCategory.Error,
      nature = DiagnosticNature.SystemFault,
      action = DiagnosticAction.None,
    ),
    DiagnosticEntry(
      reason = DiagnosticReason.ErrorClassifierError,
      category = DiagnosticCategory.Error,
      nature = DiagnosticNature.SystemFault,
      action = DiagnosticAction.None,
      allowImmediateRetry = true,
    ),
    DiagnosticEntry(
      reason = DiagnosticReason.ErrorCaptureError,
      category = DiagnosticCategory.Error,
      nature = DiagnosticNature.SystemFault,
      action = DiagnosticAction.None,
      allowImmediateRetry = true,
    ),
    DiagnosticEntry(
      reason = DiagnosticReason.BackendUnavailable,
      category = DiagnosticCategory.Backend,
      nature = DiagnosticNature.ActionableBlock,
      action = DiagnosticAction.OpenBackendSettings,
      allowImmediateRetry = true,
      recordable = false,
    ),
    DiagnosticEntry(
      reason = DiagnosticReason.BackendRestarting,
      category = DiagnosticCategory.Backend,
      nature = DiagnosticNature.SystemFault,
      action = DiagnosticAction.OpenBackendSettings,
      allowImmediateRetry = true,
      recordable = false,
    ),
    DiagnosticEntry(
      reason = DiagnosticReason.BackendBindTimeout,
      category = DiagnosticCategory.Backend,
      nature = DiagnosticNature.SystemFault,
      action = DiagnosticAction.OpenShizuku,
      allowImmediateRetry = true,
      recordable = false,
    ),
    DiagnosticEntry(
      reason = DiagnosticReason.BackendFailed,
      category = DiagnosticCategory.Backend,
      nature = DiagnosticNature.SystemFault,
      action = DiagnosticAction.OpenBackendSettings,
      allowImmediateRetry = true,
    ),
    DiagnosticEntry(
      reason = DiagnosticReason.ErrorUnknown,
      category = DiagnosticCategory.Error,
      nature = DiagnosticNature.SystemFault,
      action = DiagnosticAction.None,
    ),
  )

  private val byReasonMap: Map<DiagnosticReason, DiagnosticEntry> = all.associateBy { it.reason }

  fun byReason(reason: DiagnosticReason): DiagnosticEntry =
    byReasonMap[reason] ?: error("Missing DiagnosticEntry for $reason")
}
