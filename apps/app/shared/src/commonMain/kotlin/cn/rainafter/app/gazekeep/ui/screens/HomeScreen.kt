package cn.rainafter.app.gazekeep.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import cn.rainafter.app.gazekeep.core.backend.BackendRecoveryState
import cn.rainafter.app.gazekeep.core.engine.AbortReason
import cn.rainafter.app.gazekeep.core.engine.DecisionReason
import cn.rainafter.app.gazekeep.core.engine.LastOutcome
import cn.rainafter.app.gazekeep.core.model.Attention
import cn.rainafter.app.gazekeep.core.model.BackendId
import cn.rainafter.app.gazekeep.core.model.BackendLock
import cn.rainafter.app.gazekeep.core.model.FrameVerdict
import cn.rainafter.app.gazekeep.core.model.Readiness
import cn.rainafter.app.gazekeep.core.policy.SkipReason
import cn.rainafter.app.gazekeep.ui.components.AppScaffold
import cn.rainafter.app.gazekeep.ui.components.NoticeCard
import cn.rainafter.app.gazekeep.ui.components.StatusBannerBadge
import cn.rainafter.app.gazekeep.ui.components.StatusBannerGlyph
import cn.rainafter.app.gazekeep.ui.components.StatusChip
import cn.rainafter.app.gazekeep.ui.contract.ControllerState
import cn.rainafter.app.gazekeep.ui.contract.GazeKeepController
import cn.rainafter.app.gazekeep.ui.contract.PlatformActions
import cn.rainafter.app.gazekeep.ui.contract.UiNotice
import cn.rainafter.app.gazekeep.ui.navigation.SettingsScreen
import cn.rainafter.app.gazekeep.ui.showcase.ShowcaseKeys
import cn.rainafter.app.gazekeep.ui.showcase.ShowcaseScrollTarget
import cn.rainafter.app.gazekeep.ui.text.ProjectLinks
import cn.rainafter.app.gazekeep.ui.text.backendLabel
import cn.rainafter.app.gazekeep.ui.text.backendName
import gazekeep.shared.generated.resources.Res
import gazekeep.shared.generated.resources.about_feedback
import gazekeep.shared.generated.resources.app_title
import gazekeep.shared.generated.resources.home_chip_camera
import gazekeep.shared.generated.resources.home_chip_granted
import gazekeep.shared.generated.resources.home_chip_missing
import gazekeep.shared.generated.resources.home_chip_not_ready
import gazekeep.shared.generated.resources.home_chip_passed
import gazekeep.shared.generated.resources.home_chip_pending
import gazekeep.shared.generated.resources.home_chip_ready
import gazekeep.shared.generated.resources.home_chip_selftest
import gazekeep.shared.generated.resources.home_decision_looking
import gazekeep.shared.generated.resources.home_decision_not_looking
import gazekeep.shared.generated.resources.home_decision_pending
import gazekeep.shared.generated.resources.home_diagnostics_entry
import gazekeep.shared.generated.resources.home_diagnostics_summary_issue
import gazekeep.shared.generated.resources.home_diagnostics_summary_ok
import gazekeep.shared.generated.resources.home_info_android_version
import gazekeep.shared.generated.resources.home_info_app_version
import gazekeep.shared.generated.resources.home_info_backend_status
import gazekeep.shared.generated.resources.home_info_camera_selftest
import gazekeep.shared.generated.resources.home_info_device_model
import gazekeep.shared.generated.resources.home_info_fingerprint
import gazekeep.shared.generated.resources.home_outcome_aborted_camera
import gazekeep.shared.generated.resources.home_outcome_aborted_other
import gazekeep.shared.generated.resources.home_outcome_extend_skipped
import gazekeep.shared.generated.resources.home_outcome_max_hold
import gazekeep.shared.generated.resources.home_outcome_too_dark
import gazekeep.shared.generated.resources.home_outcome_too_late
import gazekeep.shared.generated.resources.home_privacy_card_summary
import gazekeep.shared.generated.resources.home_privacy_card_title
import gazekeep.shared.generated.resources.home_skip_blacklisted
import gazekeep.shared.generated.resources.home_skip_camera_app
import gazekeep.shared.generated.resources.home_skip_camera_busy
import gazekeep.shared.generated.resources.home_skip_dark_repeated
import gazekeep.shared.generated.resources.home_skip_face_down
import gazekeep.shared.generated.resources.home_skip_foreground_unknown
import gazekeep.shared.generated.resources.home_skip_in_call
import gazekeep.shared.generated.resources.home_skip_locked
import gazekeep.shared.generated.resources.home_skip_low_battery
import gazekeep.shared.generated.resources.home_skip_not_whitelisted
import gazekeep.shared.generated.resources.home_skip_pocket
import gazekeep.shared.generated.resources.home_skip_power_save
import gazekeep.shared.generated.resources.home_skip_screen_off
import gazekeep.shared.generated.resources.home_status_decision
import gazekeep.shared.generated.resources.home_status_skip
import gazekeep.shared.generated.resources.home_status_stopped
import gazekeep.shared.generated.resources.home_status_tap_to_start
import gazekeep.shared.generated.resources.home_status_waiting
import gazekeep.shared.generated.resources.home_status_waiting_camera
import gazekeep.shared.generated.resources.home_status_waiting_camera_hint
import gazekeep.shared.generated.resources.home_status_waiting_hint
import gazekeep.shared.generated.resources.home_status_working
import gazekeep.shared.generated.resources.m0_result_unknown
import gazekeep.shared.generated.resources.settings_loading
import gazekeep.shared.generated.resources.settings_off
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.CardDefaults
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.extended.Info
import top.yukonga.miuix.kmp.icon.extended.Scan
import top.yukonga.miuix.kmp.preference.ArrowPreference
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.utils.PressFeedbackType

private enum class HomeRunStatus { Working, Waiting, Stopped }

@Composable
internal fun HomeScreen(
  state: ControllerState,
  scope: CoroutineScope,
  controller: GazeKeepController,
  actions: PlatformActions,
  onNavigate: (SettingsScreen) -> Unit,
  bottomBar: @Composable () -> Unit = {},
  statusSubtitleOverride: String? = null,
  prioritizeDiagnostics: Boolean = false,
) {
  AppScaffold(
    title = stringResource(Res.string.app_title),
    onBack = null,
    bottomBar = bottomBar,
  ) { padding, scrollBehavior ->
    val scroll = rememberScrollState()
    ShowcaseScrollTarget(ShowcaseKeys.HOME, scroll, scrollBehavior)
    Column(
      modifier = Modifier
        .fillMaxSize()
        .nestedScroll(scrollBehavior.nestedScrollConnection)
        .verticalScroll(scroll)
        .padding(padding)
        .padding(horizontal = 16.dp, vertical = 12.dp),
      verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
      if (!state.loaded) {
        Card(modifier = Modifier.fillMaxWidth()) {
          BasicComponent(title = stringResource(Res.string.settings_loading))
        }
      } else {
        state.notice?.let { notice ->
          NoticeCard(
            notice = notice,
            onClick = when (notice) {
              UiNotice.NeedsCamera, UiNotice.NeedsSelfTest -> {
                { onNavigate(SettingsScreen.SelfTest) }
              }

              UiNotice.NeedsBackend -> {
                { onNavigate(SettingsScreen.Backend) }
              }

              UiNotice.EmptyScope -> {
                { onNavigate(SettingsScreen.Apps) }
              }

              UiNotice.SaveFailed -> if (actions.supportsDiagnostics()) {
                { onNavigate(SettingsScreen.Diagnostics) }
              } else {
                null
              }
            },
          )
        }

        StatusBannerCard(
          state = state,
          statusSubtitleOverride = statusSubtitleOverride,
          onToggle = {
            scope.launch {
              val target = !state.config.enabled
              controller.setEnabled(target)
              if (target &&
                controller.state.value.notice in listOf(UiNotice.NeedsCamera, UiNotice.NeedsSelfTest)
              ) {
                onNavigate(SettingsScreen.SelfTest)
              }
            }
          },
        )

        if (!prioritizeDiagnostics) SystemInfoCard(state = state)

        if (actions.supportsDiagnostics()) {
          DiagnosticsEntryCard(
            state = state,
            onClick = { onNavigate(SettingsScreen.Diagnostics) },
          )
        }

        if (prioritizeDiagnostics) SystemInfoCard(state = state)

        Card(modifier = Modifier.fillMaxWidth()) {
          BasicComponent(
            title = stringResource(Res.string.home_privacy_card_title),
            summary = stringResource(Res.string.home_privacy_card_summary),
            endActions = {
              Icon(
                imageVector = MiuixIcons.Info,
                contentDescription = null,
                tint = MiuixTheme.colorScheme.onSurface,
                modifier = Modifier.size(22.dp),
              )
            },
            onClick = { onNavigate(SettingsScreen.Privacy) },
          )
        }

        Card(modifier = Modifier.fillMaxWidth()) {
          ArrowPreference(
            title = stringResource(Res.string.about_feedback),
            onClick = { actions.openUrl(ProjectLinks.FEEDBACK) },
          )
        }

        Spacer(Modifier.height(16.dp))
      }
    }
  }
}

@Composable
private fun StatusBannerCard(state: ControllerState, statusSubtitleOverride: String?, onToggle: () -> Unit) {
  val status = when {
    !state.config.enabled -> HomeRunStatus.Stopped

    // 服务进程存活不代表引擎连着后端；掉线或撤权时引擎处于 Disabled，activeBackend 为空。
    state.serviceRunning && state.activeBackend != null -> HomeRunStatus.Working

    else -> HomeRunStatus.Waiting
  }
  val isDark = MiuixTheme.colorScheme.surface.luminance() < 0.5f

  val containerColor = when (status) {
    HomeRunStatus.Working -> if (isDark) Color(0xFF193623) else Color(0xFFDFF6E4)
    HomeRunStatus.Waiting -> if (isDark) Color(0xFF3B2B11) else Color(0xFFFFF3D6)
    HomeRunStatus.Stopped -> MiuixTheme.colorScheme.surfaceContainerHigh
  }
  val titleColor = when (status) {
    HomeRunStatus.Working -> if (isDark) Color(0xFFE6FAEB) else Color(0xFF102A17)
    HomeRunStatus.Waiting -> if (isDark) Color(0xFFFFEFD2) else Color(0xFF332100)
    HomeRunStatus.Stopped -> MiuixTheme.colorScheme.onSurface
  }
  val subtitleColor = titleColor.copy(alpha = 0.78f)
  val badgeColor = when (status) {
    HomeRunStatus.Working -> if (isDark) Color(0xFF32D74B) else Color(0xFF34C759)
    HomeRunStatus.Waiting -> if (isDark) Color(0xFFFF9F0A) else Color(0xFFFF9500)
    HomeRunStatus.Stopped -> MiuixTheme.colorScheme.onSurfaceVariantActions.copy(alpha = 0.35f)
  }

  val waitingForCamera = status == HomeRunStatus.Waiting && !state.cameraGranted
  val statusTitle = when (status) {
    HomeRunStatus.Working -> stringResource(Res.string.home_status_working)

    HomeRunStatus.Waiting -> stringResource(
      if (waitingForCamera) Res.string.home_status_waiting_camera else Res.string.home_status_waiting,
    )

    HomeRunStatus.Stopped -> stringResource(Res.string.home_status_stopped)
  }
  val statusSubtitle = when (status) {
    HomeRunStatus.Working -> {
      val decisionLabel = when (state.lastDecision) {
        Attention.Looking -> stringResource(Res.string.home_decision_looking)
        Attention.Away -> stringResource(Res.string.home_decision_not_looking)
        Attention.Unknown -> stringResource(Res.string.m0_result_unknown)
        null -> stringResource(Res.string.home_decision_pending)
      }
      statusSubtitleOverride
        ?: state.lastOutcome?.let { outcomeSubtitle(it) }
        ?: stringResource(Res.string.home_status_decision, decisionLabel)
    }

    HomeRunStatus.Waiting -> stringResource(
      if (waitingForCamera) Res.string.home_status_waiting_camera_hint else Res.string.home_status_waiting_hint,
    )

    HomeRunStatus.Stopped -> stringResource(Res.string.home_status_tap_to_start)
  }
  val bottomTag = when (status) {
    HomeRunStatus.Working, HomeRunStatus.Waiting -> backendLabel(state.activeBackend, state.config.backendLock)
    HomeRunStatus.Stopped -> stringResource(Res.string.settings_off)
  }

  Card(
    modifier = Modifier.fillMaxWidth(),
    insideMargin = PaddingValues(0.dp),
    colors = CardDefaults.defaultColors(
      color = containerColor,
      contentColor = titleColor,
    ),
    pressFeedbackType = PressFeedbackType.Sink,
    showIndication = true,
    onClick = onToggle,
  ) {
    Box(modifier = Modifier.fillMaxWidth()) {
      Column(
        modifier = Modifier
          .fillMaxWidth()
          .padding(horizontal = 20.dp, vertical = 18.dp)
          .padding(end = 76.dp),
      ) {
        Text(
          text = statusTitle,
          style = MiuixTheme.textStyles.title3,
          fontWeight = FontWeight.Bold,
          color = titleColor,
        )
        Spacer(Modifier.height(4.dp))
        Text(
          text = statusSubtitle,
          style = MiuixTheme.textStyles.body2,
          color = subtitleColor,
        )
        Spacer(Modifier.height(18.dp))
        Text(
          text = bottomTag,
          style = MiuixTheme.textStyles.body1,
          fontWeight = FontWeight.Medium,
          color = titleColor,
        )
      }

      StatusBannerBadge(
        glyph = when (status) {
          HomeRunStatus.Working -> StatusBannerGlyph.Check
          HomeRunStatus.Waiting -> StatusBannerGlyph.Exclamation
          HomeRunStatus.Stopped -> StatusBannerGlyph.Cross
        },
        color = badgeColor,
        modifier = Modifier.align(Alignment.BottomEnd),
      )
    }
  }
}

@Composable
private fun SystemInfoCard(state: ControllerState) {
  Card(modifier = Modifier.fillMaxWidth()) {
    BasicComponent(
      title = stringResource(Res.string.home_info_app_version),
      summary = state.systemInfo.appVersion,
    )
    BasicComponent(
      title = stringResource(Res.string.home_info_backend_status),
      bottomAction = {
        FlowRow(
          horizontalArrangement = Arrangement.spacedBy(8.dp),
          verticalArrangement = Arrangement.spacedBy(6.dp),
          modifier = Modifier.fillMaxWidth(),
        ) {
          listOf(BackendId.Lsposed, BackendId.Shizuku, BackendId.Accessibility).forEach { id ->
            val recovery = state.recoveryStates[id]
            val recoveryClear =
              recovery == null || recovery is BackendRecoveryState.Idle || recovery is BackendRecoveryState.Recovered
            val isReady = state.backends[id] == Readiness.Ready && recoveryClear
            StatusChip(
              label = backendName(id),
              statusText = if (isReady) {
                stringResource(Res.string.home_chip_ready)
              } else {
                stringResource(Res.string.home_chip_not_ready)
              },
              isPositive = isReady,
            )
          }
        }
      },
    )
    BasicComponent(
      title = stringResource(Res.string.home_info_camera_selftest),
      bottomAction = {
        FlowRow(
          horizontalArrangement = Arrangement.spacedBy(8.dp),
          verticalArrangement = Arrangement.spacedBy(6.dp),
          modifier = Modifier.fillMaxWidth(),
        ) {
          StatusChip(
            label = stringResource(Res.string.home_chip_camera),
            statusText = if (state.cameraGranted) {
              stringResource(Res.string.home_chip_granted)
            } else {
              stringResource(Res.string.home_chip_missing)
            },
            isPositive = state.cameraGranted,
          )
          StatusChip(
            label = stringResource(Res.string.home_chip_selftest),
            statusText = if (state.selfTestPassed) {
              stringResource(Res.string.home_chip_passed)
            } else {
              stringResource(Res.string.home_chip_pending)
            },
            isPositive = state.selfTestPassed,
          )
        }
      },
    )
    BasicComponent(
      title = stringResource(Res.string.home_info_android_version),
      summary = state.systemInfo.androidVersion,
    )
    BasicComponent(
      title = stringResource(Res.string.home_info_device_model),
      summary = state.systemInfo.deviceModel,
    )
    BasicComponent(
      title = stringResource(Res.string.home_info_fingerprint),
      summary = state.systemInfo.systemFingerprint,
    )
  }
}

@Composable
private fun outcomeSubtitle(outcome: LastOutcome): String? = when (outcome.reason) {
  DecisionReason.GateSkipped -> {
    val reasonRes = when (outcome.skipReason) {
      SkipReason.ScreenOff -> Res.string.home_skip_screen_off
      SkipReason.Locked -> Res.string.home_skip_locked
      SkipReason.PowerSaveMode -> Res.string.home_skip_power_save
      SkipReason.LowBattery -> Res.string.home_skip_low_battery
      SkipReason.NotWhitelisted -> Res.string.home_skip_not_whitelisted
      SkipReason.Blacklisted -> Res.string.home_skip_blacklisted
      SkipReason.ForegroundUnknown -> Res.string.home_skip_foreground_unknown
      SkipReason.InCall -> Res.string.home_skip_in_call
      SkipReason.CameraSensitiveApp -> Res.string.home_skip_camera_app
      SkipReason.CameraBusy -> Res.string.home_skip_camera_busy
      SkipReason.Pocket -> Res.string.home_skip_pocket
      SkipReason.FaceDown -> Res.string.home_skip_face_down
      SkipReason.TooDarkRepeatedly -> Res.string.home_skip_dark_repeated
      null -> null
    }
    reasonRes?.let { stringResource(Res.string.home_status_skip, stringResource(it)) }
  }

  DecisionReason.MaxHold -> stringResource(Res.string.home_outcome_max_hold)

  DecisionReason.TooLate -> stringResource(Res.string.home_outcome_too_late)

  DecisionReason.StaleExtend,
  DecisionReason.FailedExtend,
  -> stringResource(Res.string.home_outcome_extend_skipped)

  DecisionReason.Aborted -> when (outcome.abortReason) {
    AbortReason.CameraInUse,
    AbortReason.CameraDisabled,
    -> stringResource(Res.string.home_outcome_aborted_camera)

    AbortReason.Deadline -> stringResource(Res.string.home_outcome_too_late)

    AbortReason.Cancelled,
    AbortReason.PermissionLost,
    AbortReason.Error,
    null,
    -> stringResource(Res.string.home_outcome_aborted_other)
  }

  DecisionReason.NotLooking,
  DecisionReason.Unknown,
  -> if (outcome.frameReason == FrameVerdict.Reason.TooDark) {
    stringResource(Res.string.home_outcome_too_dark)
  } else {
    null
  }

  DecisionReason.Extended -> null
}

@Composable
private fun DiagnosticsEntryCard(state: ControllerState, onClick: () -> Unit) {
  val hasIssue = hasDiagnosticsIssue(state)
  Card(modifier = Modifier.fillMaxWidth()) {
    BasicComponent(
      title = stringResource(Res.string.home_diagnostics_entry),
      summary = stringResource(
        if (hasIssue) {
          Res.string.home_diagnostics_summary_issue
        } else {
          Res.string.home_diagnostics_summary_ok
        },
      ),
      endActions = {
        Icon(
          imageVector = MiuixIcons.Scan,
          contentDescription = null,
          tint = MiuixTheme.colorScheme.onSurface,
          modifier = Modifier.size(22.dp),
        )
      },
      onClick = onClick,
    )
  }
}

private fun hasDiagnosticsIssue(state: ControllerState): Boolean {
  if (!state.cameraGranted || !state.selfTestPassed || state.unexpectedStopDetected) return true
  if (state.config.enabled && (!state.serviceRunning || state.activeBackend == null)) return true
  val lockedBackendId = when (state.config.backendLock) {
    BackendLock.Auto -> null
    BackendLock.Lsposed -> BackendId.Lsposed
    BackendLock.Shizuku -> BackendId.Shizuku
    BackendLock.Accessibility -> BackendId.Accessibility
  }
  if (lockedBackendId != null) {
    val recovery = state.recoveryStates[lockedBackendId]
    return state.backends[lockedBackendId] != Readiness.Ready ||
      (recovery != null && recovery !is BackendRecoveryState.Idle && recovery !is BackendRecoveryState.Recovered)
  }
  val hasReadyOrActive =
    (state.activeBackend != null && state.backends[state.activeBackend] == Readiness.Ready) ||
      (!state.config.enabled && state.backends.values.any { it == Readiness.Ready })
  if (hasReadyOrActive) return false
  return state.recoveryStates.values.any {
    it !is BackendRecoveryState.Idle && it !is BackendRecoveryState.Recovered
  }
}
