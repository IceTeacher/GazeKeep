package cn.rainafter.app.gazekeep.ui.text

import androidx.compose.runtime.Composable
import cn.rainafter.app.gazekeep.core.backend.BackendRecoveryOutcome
import cn.rainafter.app.gazekeep.core.backend.BackendRecoveryState
import cn.rainafter.app.gazekeep.core.diagnostic.CameraAvailabilityStatus
import cn.rainafter.app.gazekeep.core.diagnostic.DiagnosticAction
import cn.rainafter.app.gazekeep.core.diagnostic.DiagnosticCheckId
import cn.rainafter.app.gazekeep.core.diagnostic.DiagnosticNature
import cn.rainafter.app.gazekeep.core.diagnostic.DiagnosticReason
import cn.rainafter.app.gazekeep.core.diagnostic.ScopeHitStatus
import gazekeep.shared.generated.resources.Res
import gazekeep.shared.generated.resources.diag_action_open_accessibility
import gazekeep.shared.generated.resources.diag_action_open_app_details
import gazekeep.shared.generated.resources.diag_action_open_apps
import gazekeep.shared.generated.resources.diag_action_open_backend
import gazekeep.shared.generated.resources.diag_action_open_rom_policy
import gazekeep.shared.generated.resources.diag_action_open_selftest
import gazekeep.shared.generated.resources.diag_action_open_shizuku
import gazekeep.shared.generated.resources.diag_action_open_system_settings
import gazekeep.shared.generated.resources.diag_camera_available
import gazekeep.shared.generated.resources.diag_camera_busy
import gazekeep.shared.generated.resources.diag_camera_unknown
import gazekeep.shared.generated.resources.diag_check_accessibility_backend
import gazekeep.shared.generated.resources.diag_check_active_backend
import gazekeep.shared.generated.resources.diag_check_app_scope
import gazekeep.shared.generated.resources.diag_check_camera_availability
import gazekeep.shared.generated.resources.diag_check_camera_permission
import gazekeep.shared.generated.resources.diag_check_last_decision
import gazekeep.shared.generated.resources.diag_check_lsposed_backend
import gazekeep.shared.generated.resources.diag_check_power_state
import gazekeep.shared.generated.resources.diag_check_protection_gates
import gazekeep.shared.generated.resources.diag_check_self_test
import gazekeep.shared.generated.resources.diag_check_service_process
import gazekeep.shared.generated.resources.diag_check_service_toggle
import gazekeep.shared.generated.resources.diag_check_shizuku_backend
import gazekeep.shared.generated.resources.diag_nature_actionable_block
import gazekeep.shared.generated.resources.diag_nature_safe_yield
import gazekeep.shared.generated.resources.diag_nature_success
import gazekeep.shared.generated.resources.diag_nature_system_fault
import gazekeep.shared.generated.resources.diag_reason_attention_eyes_closed_suggestion
import gazekeep.shared.generated.resources.diag_reason_attention_eyes_closed_summary
import gazekeep.shared.generated.resources.diag_reason_attention_eyes_closed_title
import gazekeep.shared.generated.resources.diag_reason_attention_face_too_small_suggestion
import gazekeep.shared.generated.resources.diag_reason_attention_face_too_small_summary
import gazekeep.shared.generated.resources.diag_reason_attention_face_too_small_title
import gazekeep.shared.generated.resources.diag_reason_attention_head_turned_suggestion
import gazekeep.shared.generated.resources.diag_reason_attention_head_turned_summary
import gazekeep.shared.generated.resources.diag_reason_attention_head_turned_title
import gazekeep.shared.generated.resources.diag_reason_attention_multiple_faces_suggestion
import gazekeep.shared.generated.resources.diag_reason_attention_multiple_faces_summary
import gazekeep.shared.generated.resources.diag_reason_attention_multiple_faces_title
import gazekeep.shared.generated.resources.diag_reason_attention_no_face_suggestion
import gazekeep.shared.generated.resources.diag_reason_attention_no_face_summary
import gazekeep.shared.generated.resources.diag_reason_attention_no_face_title
import gazekeep.shared.generated.resources.diag_reason_attention_too_dark_suggestion
import gazekeep.shared.generated.resources.diag_reason_attention_too_dark_summary
import gazekeep.shared.generated.resources.diag_reason_attention_too_dark_title
import gazekeep.shared.generated.resources.diag_reason_backend_bind_timeout_suggestion
import gazekeep.shared.generated.resources.diag_reason_backend_bind_timeout_summary
import gazekeep.shared.generated.resources.diag_reason_backend_bind_timeout_title
import gazekeep.shared.generated.resources.diag_reason_backend_failed_suggestion
import gazekeep.shared.generated.resources.diag_reason_backend_failed_summary
import gazekeep.shared.generated.resources.diag_reason_backend_failed_title
import gazekeep.shared.generated.resources.diag_reason_backend_restarting_suggestion
import gazekeep.shared.generated.resources.diag_reason_backend_restarting_summary
import gazekeep.shared.generated.resources.diag_reason_backend_restarting_title
import gazekeep.shared.generated.resources.diag_reason_backend_unavailable_suggestion
import gazekeep.shared.generated.resources.diag_reason_backend_unavailable_summary
import gazekeep.shared.generated.resources.diag_reason_backend_unavailable_title
import gazekeep.shared.generated.resources.diag_reason_error_camera_disabled_suggestion
import gazekeep.shared.generated.resources.diag_reason_error_camera_disabled_summary
import gazekeep.shared.generated.resources.diag_reason_error_camera_disabled_title
import gazekeep.shared.generated.resources.diag_reason_error_capture_suggestion
import gazekeep.shared.generated.resources.diag_reason_error_capture_summary
import gazekeep.shared.generated.resources.diag_reason_error_capture_title
import gazekeep.shared.generated.resources.diag_reason_error_classifier_suggestion
import gazekeep.shared.generated.resources.diag_reason_error_classifier_summary
import gazekeep.shared.generated.resources.diag_reason_error_classifier_title
import gazekeep.shared.generated.resources.diag_reason_error_permission_denied_suggestion
import gazekeep.shared.generated.resources.diag_reason_error_permission_denied_summary
import gazekeep.shared.generated.resources.diag_reason_error_permission_denied_title
import gazekeep.shared.generated.resources.diag_reason_error_unknown_suggestion
import gazekeep.shared.generated.resources.diag_reason_error_unknown_summary
import gazekeep.shared.generated.resources.diag_reason_error_unknown_title
import gazekeep.shared.generated.resources.diag_reason_gate_blacklisted_suggestion
import gazekeep.shared.generated.resources.diag_reason_gate_blacklisted_summary
import gazekeep.shared.generated.resources.diag_reason_gate_blacklisted_title
import gazekeep.shared.generated.resources.diag_reason_gate_camera_app_suggestion
import gazekeep.shared.generated.resources.diag_reason_gate_camera_app_summary
import gazekeep.shared.generated.resources.diag_reason_gate_camera_app_title
import gazekeep.shared.generated.resources.diag_reason_gate_camera_busy_suggestion
import gazekeep.shared.generated.resources.diag_reason_gate_camera_busy_summary
import gazekeep.shared.generated.resources.diag_reason_gate_camera_busy_title
import gazekeep.shared.generated.resources.diag_reason_gate_dark_repeated_suggestion
import gazekeep.shared.generated.resources.diag_reason_gate_dark_repeated_summary
import gazekeep.shared.generated.resources.diag_reason_gate_dark_repeated_title
import gazekeep.shared.generated.resources.diag_reason_gate_face_down_suggestion
import gazekeep.shared.generated.resources.diag_reason_gate_face_down_summary
import gazekeep.shared.generated.resources.diag_reason_gate_face_down_title
import gazekeep.shared.generated.resources.diag_reason_gate_foreground_unknown_suggestion
import gazekeep.shared.generated.resources.diag_reason_gate_foreground_unknown_summary
import gazekeep.shared.generated.resources.diag_reason_gate_foreground_unknown_title
import gazekeep.shared.generated.resources.diag_reason_gate_in_call_suggestion
import gazekeep.shared.generated.resources.diag_reason_gate_in_call_summary
import gazekeep.shared.generated.resources.diag_reason_gate_in_call_title
import gazekeep.shared.generated.resources.diag_reason_gate_locked_suggestion
import gazekeep.shared.generated.resources.diag_reason_gate_locked_summary
import gazekeep.shared.generated.resources.diag_reason_gate_locked_title
import gazekeep.shared.generated.resources.diag_reason_gate_low_battery_suggestion
import gazekeep.shared.generated.resources.diag_reason_gate_low_battery_summary
import gazekeep.shared.generated.resources.diag_reason_gate_low_battery_title
import gazekeep.shared.generated.resources.diag_reason_gate_not_whitelisted_suggestion
import gazekeep.shared.generated.resources.diag_reason_gate_not_whitelisted_summary
import gazekeep.shared.generated.resources.diag_reason_gate_not_whitelisted_title
import gazekeep.shared.generated.resources.diag_reason_gate_pocket_suggestion
import gazekeep.shared.generated.resources.diag_reason_gate_pocket_summary
import gazekeep.shared.generated.resources.diag_reason_gate_pocket_title
import gazekeep.shared.generated.resources.diag_reason_gate_power_save_suggestion
import gazekeep.shared.generated.resources.diag_reason_gate_power_save_summary
import gazekeep.shared.generated.resources.diag_reason_gate_power_save_title
import gazekeep.shared.generated.resources.diag_reason_gate_screen_off_suggestion
import gazekeep.shared.generated.resources.diag_reason_gate_screen_off_summary
import gazekeep.shared.generated.resources.diag_reason_gate_screen_off_title
import gazekeep.shared.generated.resources.diag_reason_normal_extended_suggestion
import gazekeep.shared.generated.resources.diag_reason_normal_extended_summary
import gazekeep.shared.generated.resources.diag_reason_normal_extended_title
import gazekeep.shared.generated.resources.diag_reason_runtime_cancelled_suggestion
import gazekeep.shared.generated.resources.diag_reason_runtime_cancelled_summary
import gazekeep.shared.generated.resources.diag_reason_runtime_cancelled_title
import gazekeep.shared.generated.resources.diag_reason_runtime_max_hold_suggestion
import gazekeep.shared.generated.resources.diag_reason_runtime_max_hold_summary
import gazekeep.shared.generated.resources.diag_reason_runtime_max_hold_title
import gazekeep.shared.generated.resources.diag_reason_runtime_self_test_pending_suggestion
import gazekeep.shared.generated.resources.diag_reason_runtime_self_test_pending_summary
import gazekeep.shared.generated.resources.diag_reason_runtime_self_test_pending_title
import gazekeep.shared.generated.resources.diag_reason_runtime_service_disabled_suggestion
import gazekeep.shared.generated.resources.diag_reason_runtime_service_disabled_summary
import gazekeep.shared.generated.resources.diag_reason_runtime_service_disabled_title
import gazekeep.shared.generated.resources.diag_reason_runtime_service_killed_suggestion
import gazekeep.shared.generated.resources.diag_reason_runtime_service_killed_summary
import gazekeep.shared.generated.resources.diag_reason_runtime_service_killed_title
import gazekeep.shared.generated.resources.diag_reason_runtime_stale_extend_suggestion
import gazekeep.shared.generated.resources.diag_reason_runtime_stale_extend_summary
import gazekeep.shared.generated.resources.diag_reason_runtime_stale_extend_title
import gazekeep.shared.generated.resources.diag_reason_runtime_too_late_suggestion
import gazekeep.shared.generated.resources.diag_reason_runtime_too_late_summary
import gazekeep.shared.generated.resources.diag_reason_runtime_too_late_title
import gazekeep.shared.generated.resources.diag_recovery_idle
import gazekeep.shared.generated.resources.diag_recovery_outcome_failed
import gazekeep.shared.generated.resources.diag_recovery_outcome_rate_limited
import gazekeep.shared.generated.resources.diag_recovery_outcome_recovered
import gazekeep.shared.generated.resources.diag_recovery_outcome_unrecoverable
import gazekeep.shared.generated.resources.diag_recovery_rate_limited
import gazekeep.shared.generated.resources.diag_recovery_reconnecting
import gazekeep.shared.generated.resources.diag_recovery_recovered
import gazekeep.shared.generated.resources.diag_recovery_unrecoverable
import gazekeep.shared.generated.resources.diag_scope_blacklisted
import gazekeep.shared.generated.resources.diag_scope_foreground_unknown
import gazekeep.shared.generated.resources.diag_scope_in_scope
import gazekeep.shared.generated.resources.diag_scope_no_record
import gazekeep.shared.generated.resources.diag_scope_not_whitelisted
import gazekeep.shared.generated.resources.m2_accessibility_unavailable
import gazekeep.shared.generated.resources.m2_shizuku_needs_permission
import gazekeep.shared.generated.resources.m2_shizuku_needs_start
import gazekeep.shared.generated.resources.m3_lsposed_install_framework
import gazekeep.shared.generated.resources.m3_lsposed_reboot
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource

internal data class DiagnosticTextResources(
  val title: StringResource,
  val summary: StringResource,
  val suggestion: StringResource,
)

internal fun diagnosticText(reason: DiagnosticReason): DiagnosticTextResources = when (reason) {
  DiagnosticReason.NormalExtended -> DiagnosticTextResources(
    Res.string.diag_reason_normal_extended_title,
    Res.string.diag_reason_normal_extended_summary,
    Res.string.diag_reason_normal_extended_suggestion,
  )

  DiagnosticReason.GateScreenOff -> DiagnosticTextResources(
    Res.string.diag_reason_gate_screen_off_title,
    Res.string.diag_reason_gate_screen_off_summary,
    Res.string.diag_reason_gate_screen_off_suggestion,
  )

  DiagnosticReason.GateLocked -> DiagnosticTextResources(
    Res.string.diag_reason_gate_locked_title,
    Res.string.diag_reason_gate_locked_summary,
    Res.string.diag_reason_gate_locked_suggestion,
  )

  DiagnosticReason.GatePowerSaveMode -> DiagnosticTextResources(
    Res.string.diag_reason_gate_power_save_title,
    Res.string.diag_reason_gate_power_save_summary,
    Res.string.diag_reason_gate_power_save_suggestion,
  )

  DiagnosticReason.GateLowBattery -> DiagnosticTextResources(
    Res.string.diag_reason_gate_low_battery_title,
    Res.string.diag_reason_gate_low_battery_summary,
    Res.string.diag_reason_gate_low_battery_suggestion,
  )

  DiagnosticReason.GateNotWhitelisted -> DiagnosticTextResources(
    Res.string.diag_reason_gate_not_whitelisted_title,
    Res.string.diag_reason_gate_not_whitelisted_summary,
    Res.string.diag_reason_gate_not_whitelisted_suggestion,
  )

  DiagnosticReason.GateBlacklisted -> DiagnosticTextResources(
    Res.string.diag_reason_gate_blacklisted_title,
    Res.string.diag_reason_gate_blacklisted_summary,
    Res.string.diag_reason_gate_blacklisted_suggestion,
  )

  DiagnosticReason.GateForegroundUnknown -> DiagnosticTextResources(
    Res.string.diag_reason_gate_foreground_unknown_title,
    Res.string.diag_reason_gate_foreground_unknown_summary,
    Res.string.diag_reason_gate_foreground_unknown_suggestion,
  )

  DiagnosticReason.GateInCall -> DiagnosticTextResources(
    Res.string.diag_reason_gate_in_call_title,
    Res.string.diag_reason_gate_in_call_summary,
    Res.string.diag_reason_gate_in_call_suggestion,
  )

  DiagnosticReason.GateCameraSensitiveApp -> DiagnosticTextResources(
    Res.string.diag_reason_gate_camera_app_title,
    Res.string.diag_reason_gate_camera_app_summary,
    Res.string.diag_reason_gate_camera_app_suggestion,
  )

  DiagnosticReason.GateCameraBusy -> DiagnosticTextResources(
    Res.string.diag_reason_gate_camera_busy_title,
    Res.string.diag_reason_gate_camera_busy_summary,
    Res.string.diag_reason_gate_camera_busy_suggestion,
  )

  DiagnosticReason.GatePocket -> DiagnosticTextResources(
    Res.string.diag_reason_gate_pocket_title,
    Res.string.diag_reason_gate_pocket_summary,
    Res.string.diag_reason_gate_pocket_suggestion,
  )

  DiagnosticReason.GateFaceDown -> DiagnosticTextResources(
    Res.string.diag_reason_gate_face_down_title,
    Res.string.diag_reason_gate_face_down_summary,
    Res.string.diag_reason_gate_face_down_suggestion,
  )

  DiagnosticReason.GateTooDarkRepeatedly -> DiagnosticTextResources(
    Res.string.diag_reason_gate_dark_repeated_title,
    Res.string.diag_reason_gate_dark_repeated_summary,
    Res.string.diag_reason_gate_dark_repeated_suggestion,
  )

  DiagnosticReason.AttentionTooDark -> DiagnosticTextResources(
    Res.string.diag_reason_attention_too_dark_title,
    Res.string.diag_reason_attention_too_dark_summary,
    Res.string.diag_reason_attention_too_dark_suggestion,
  )

  DiagnosticReason.AttentionNoFace -> DiagnosticTextResources(
    Res.string.diag_reason_attention_no_face_title,
    Res.string.diag_reason_attention_no_face_summary,
    Res.string.diag_reason_attention_no_face_suggestion,
  )

  DiagnosticReason.AttentionMultipleFaces -> DiagnosticTextResources(
    Res.string.diag_reason_attention_multiple_faces_title,
    Res.string.diag_reason_attention_multiple_faces_summary,
    Res.string.diag_reason_attention_multiple_faces_suggestion,
  )

  DiagnosticReason.AttentionFaceTooSmall -> DiagnosticTextResources(
    Res.string.diag_reason_attention_face_too_small_title,
    Res.string.diag_reason_attention_face_too_small_summary,
    Res.string.diag_reason_attention_face_too_small_suggestion,
  )

  DiagnosticReason.AttentionHeadTurned -> DiagnosticTextResources(
    Res.string.diag_reason_attention_head_turned_title,
    Res.string.diag_reason_attention_head_turned_summary,
    Res.string.diag_reason_attention_head_turned_suggestion,
  )

  DiagnosticReason.AttentionEyesClosed -> DiagnosticTextResources(
    Res.string.diag_reason_attention_eyes_closed_title,
    Res.string.diag_reason_attention_eyes_closed_summary,
    Res.string.diag_reason_attention_eyes_closed_suggestion,
  )

  DiagnosticReason.RuntimeMaxHold -> DiagnosticTextResources(
    Res.string.diag_reason_runtime_max_hold_title,
    Res.string.diag_reason_runtime_max_hold_summary,
    Res.string.diag_reason_runtime_max_hold_suggestion,
  )

  DiagnosticReason.RuntimeTooLate -> DiagnosticTextResources(
    Res.string.diag_reason_runtime_too_late_title,
    Res.string.diag_reason_runtime_too_late_summary,
    Res.string.diag_reason_runtime_too_late_suggestion,
  )

  DiagnosticReason.RuntimeCancelled -> DiagnosticTextResources(
    Res.string.diag_reason_runtime_cancelled_title,
    Res.string.diag_reason_runtime_cancelled_summary,
    Res.string.diag_reason_runtime_cancelled_suggestion,
  )

  DiagnosticReason.RuntimeStaleExtend -> DiagnosticTextResources(
    Res.string.diag_reason_runtime_stale_extend_title,
    Res.string.diag_reason_runtime_stale_extend_summary,
    Res.string.diag_reason_runtime_stale_extend_suggestion,
  )

  DiagnosticReason.RuntimeSelfTestPending -> DiagnosticTextResources(
    Res.string.diag_reason_runtime_self_test_pending_title,
    Res.string.diag_reason_runtime_self_test_pending_summary,
    Res.string.diag_reason_runtime_self_test_pending_suggestion,
  )

  DiagnosticReason.RuntimeServiceDisabled -> DiagnosticTextResources(
    Res.string.diag_reason_runtime_service_disabled_title,
    Res.string.diag_reason_runtime_service_disabled_summary,
    Res.string.diag_reason_runtime_service_disabled_suggestion,
  )

  DiagnosticReason.RuntimeServiceKilled -> DiagnosticTextResources(
    Res.string.diag_reason_runtime_service_killed_title,
    Res.string.diag_reason_runtime_service_killed_summary,
    Res.string.diag_reason_runtime_service_killed_suggestion,
  )

  DiagnosticReason.ErrorPermissionDenied -> DiagnosticTextResources(
    Res.string.diag_reason_error_permission_denied_title,
    Res.string.diag_reason_error_permission_denied_summary,
    Res.string.diag_reason_error_permission_denied_suggestion,
  )

  DiagnosticReason.ErrorCameraDisabled -> DiagnosticTextResources(
    Res.string.diag_reason_error_camera_disabled_title,
    Res.string.diag_reason_error_camera_disabled_summary,
    Res.string.diag_reason_error_camera_disabled_suggestion,
  )

  DiagnosticReason.ErrorClassifierError -> DiagnosticTextResources(
    Res.string.diag_reason_error_classifier_title,
    Res.string.diag_reason_error_classifier_summary,
    Res.string.diag_reason_error_classifier_suggestion,
  )

  DiagnosticReason.ErrorCaptureError -> DiagnosticTextResources(
    Res.string.diag_reason_error_capture_title,
    Res.string.diag_reason_error_capture_summary,
    Res.string.diag_reason_error_capture_suggestion,
  )

  DiagnosticReason.BackendUnavailable -> DiagnosticTextResources(
    Res.string.diag_reason_backend_unavailable_title,
    Res.string.diag_reason_backend_unavailable_summary,
    Res.string.diag_reason_backend_unavailable_suggestion,
  )

  DiagnosticReason.BackendRestarting -> DiagnosticTextResources(
    Res.string.diag_reason_backend_restarting_title,
    Res.string.diag_reason_backend_restarting_summary,
    Res.string.diag_reason_backend_restarting_suggestion,
  )

  DiagnosticReason.BackendBindTimeout -> DiagnosticTextResources(
    Res.string.diag_reason_backend_bind_timeout_title,
    Res.string.diag_reason_backend_bind_timeout_summary,
    Res.string.diag_reason_backend_bind_timeout_suggestion,
  )

  DiagnosticReason.BackendFailed -> DiagnosticTextResources(
    Res.string.diag_reason_backend_failed_title,
    Res.string.diag_reason_backend_failed_summary,
    Res.string.diag_reason_backend_failed_suggestion,
  )

  DiagnosticReason.ErrorUnknown -> DiagnosticTextResources(
    Res.string.diag_reason_error_unknown_title,
    Res.string.diag_reason_error_unknown_summary,
    Res.string.diag_reason_error_unknown_suggestion,
  )
}

internal fun diagnosticNatureLabel(nature: DiagnosticNature): StringResource = when (nature) {
  DiagnosticNature.Success -> Res.string.diag_nature_success
  DiagnosticNature.SafeYield -> Res.string.diag_nature_safe_yield
  DiagnosticNature.ActionableBlock -> Res.string.diag_nature_actionable_block
  DiagnosticNature.SystemFault -> Res.string.diag_nature_system_fault
}

internal fun diagnosticActionLabel(action: DiagnosticAction): StringResource? = when (action) {
  DiagnosticAction.None -> null
  DiagnosticAction.OpenSelfTest -> Res.string.diag_action_open_selftest
  DiagnosticAction.OpenBackendSettings -> Res.string.diag_action_open_backend
  DiagnosticAction.OpenAppsScope -> Res.string.diag_action_open_apps
  DiagnosticAction.OpenSystemSettings -> Res.string.diag_action_open_system_settings
  DiagnosticAction.OpenAppDetails -> Res.string.diag_action_open_app_details
  DiagnosticAction.OpenRomBackgroundPolicy -> Res.string.diag_action_open_rom_policy
  DiagnosticAction.OpenShizuku -> Res.string.diag_action_open_shizuku
  DiagnosticAction.OpenAccessibilitySettings -> Res.string.diag_action_open_accessibility
}

internal fun diagnosticCheckLabel(id: DiagnosticCheckId): StringResource = when (id) {
  DiagnosticCheckId.ServiceToggle -> Res.string.diag_check_service_toggle
  DiagnosticCheckId.ServiceProcess -> Res.string.diag_check_service_process
  DiagnosticCheckId.CameraPermission -> Res.string.diag_check_camera_permission
  DiagnosticCheckId.SelfTest -> Res.string.diag_check_self_test
  DiagnosticCheckId.CameraAvailability -> Res.string.diag_check_camera_availability
  DiagnosticCheckId.ActiveBackend -> Res.string.diag_check_active_backend
  DiagnosticCheckId.LsposedBackend -> Res.string.diag_check_lsposed_backend
  DiagnosticCheckId.ShizukuBackend -> Res.string.diag_check_shizuku_backend
  DiagnosticCheckId.AccessibilityBackend -> Res.string.diag_check_accessibility_backend
  DiagnosticCheckId.AppScope -> Res.string.diag_check_app_scope
  DiagnosticCheckId.PowerState -> Res.string.diag_check_power_state
  DiagnosticCheckId.ProtectionGates -> Res.string.diag_check_protection_gates
  DiagnosticCheckId.LastDecision -> Res.string.diag_check_last_decision
}

internal fun cameraAvailabilityLabel(status: CameraAvailabilityStatus): StringResource = when (status) {
  CameraAvailabilityStatus.Available -> Res.string.diag_camera_available
  CameraAvailabilityStatus.Busy -> Res.string.diag_camera_busy
  CameraAvailabilityStatus.Unknown -> Res.string.diag_camera_unknown
}

internal fun scopeHitStatusLabel(status: ScopeHitStatus): StringResource = when (status) {
  ScopeHitStatus.NoRecord -> Res.string.diag_scope_no_record
  ScopeHitStatus.InScope -> Res.string.diag_scope_in_scope
  ScopeHitStatus.NotWhitelisted -> Res.string.diag_scope_not_whitelisted
  ScopeHitStatus.Blacklisted -> Res.string.diag_scope_blacklisted
  ScopeHitStatus.ForegroundUnknown -> Res.string.diag_scope_foreground_unknown
}

internal fun recoveryOutcomeLabel(outcome: BackendRecoveryOutcome): StringResource = when (outcome) {
  BackendRecoveryOutcome.Recovered -> Res.string.diag_recovery_outcome_recovered
  BackendRecoveryOutcome.Failed -> Res.string.diag_recovery_outcome_failed
  BackendRecoveryOutcome.RateLimited -> Res.string.diag_recovery_outcome_rate_limited
  BackendRecoveryOutcome.Unrecoverable -> Res.string.diag_recovery_outcome_unrecoverable
}

@Composable
internal fun recoveryStateText(state: BackendRecoveryState?): String = when (state) {
  null, BackendRecoveryState.Idle -> stringResource(Res.string.diag_recovery_idle)

  is BackendRecoveryState.Reconnecting ->
    stringResource(Res.string.diag_recovery_reconnecting, state.attempt, state.reason)

  is BackendRecoveryState.Recovered ->
    stringResource(Res.string.diag_recovery_recovered, state.attempts)

  is BackendRecoveryState.RateLimited ->
    stringResource(Res.string.diag_recovery_rate_limited, state.failedAttempts, state.reason)

  is BackendRecoveryState.Unrecoverable -> {
    val stepText = stringResource(
      when (state.step) {
        cn.rainafter.app.gazekeep.core.model.SetupStep.StartShizuku -> Res.string.m2_shizuku_needs_start

        cn.rainafter.app.gazekeep.core.model.SetupStep.GrantShizukuPermission -> Res.string.m2_shizuku_needs_permission

        cn.rainafter.app.gazekeep.core.model.SetupStep.EnableAccessibilityService ->
          Res.string.m2_accessibility_unavailable

        cn.rainafter.app.gazekeep.core.model.SetupStep.InstallFramework -> Res.string.m3_lsposed_install_framework

        cn.rainafter.app.gazekeep.core.model.SetupStep.Reboot -> Res.string.m3_lsposed_reboot

        cn.rainafter.app.gazekeep.core.model.SetupStep.EnableModuleScope -> Res.string.m3_lsposed_install_framework
      },
    )
    stringResource(Res.string.diag_recovery_unrecoverable, stepText)
  }
}
