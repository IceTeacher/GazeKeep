package cn.rainafter.app.gazekeep.ui.screens

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import cn.rainafter.app.gazekeep.core.backend.BackendRecoveryOutcome
import cn.rainafter.app.gazekeep.core.backend.BackendRecoveryState
import cn.rainafter.app.gazekeep.core.diagnostic.DiagnosticAction
import cn.rainafter.app.gazekeep.core.diagnostic.DiagnosticCheckId
import cn.rainafter.app.gazekeep.core.diagnostic.DiagnosticCheckItem
import cn.rainafter.app.gazekeep.core.diagnostic.DiagnosticEvaluator
import cn.rainafter.app.gazekeep.core.diagnostic.DiagnosticInput
import cn.rainafter.app.gazekeep.core.diagnostic.DiagnosticMapper
import cn.rainafter.app.gazekeep.core.diagnostic.DiagnosticNature
import cn.rainafter.app.gazekeep.core.diagnostic.DiagnosticReason
import cn.rainafter.app.gazekeep.core.diagnostic.DiagnosticReport
import cn.rainafter.app.gazekeep.core.diagnostic.ScopeHitStatus
import cn.rainafter.app.gazekeep.core.model.BackendId
import cn.rainafter.app.gazekeep.core.model.BackendLock
import cn.rainafter.app.gazekeep.core.model.BatteryChargeActivity
import cn.rainafter.app.gazekeep.core.model.PowerConnectionState
import cn.rainafter.app.gazekeep.core.model.Readiness
import cn.rainafter.app.gazekeep.ui.components.AppScaffold
import cn.rainafter.app.gazekeep.ui.components.SettingsGroupTitle
import cn.rainafter.app.gazekeep.ui.components.StatusBannerBadge
import cn.rainafter.app.gazekeep.ui.components.StatusBannerGlyph
import cn.rainafter.app.gazekeep.ui.components.drawStatusGlyph
import cn.rainafter.app.gazekeep.ui.contract.ControllerState
import cn.rainafter.app.gazekeep.ui.contract.GazeKeepController
import cn.rainafter.app.gazekeep.ui.contract.PlatformActions
import cn.rainafter.app.gazekeep.ui.navigation.SettingsScreen
import cn.rainafter.app.gazekeep.ui.showcase.ShowcaseKeys
import cn.rainafter.app.gazekeep.ui.showcase.ShowcaseScrollTarget
import cn.rainafter.app.gazekeep.ui.text.backendName
import cn.rainafter.app.gazekeep.ui.text.cameraAvailabilityLabel
import cn.rainafter.app.gazekeep.ui.text.diagnosticActionLabel
import cn.rainafter.app.gazekeep.ui.text.diagnosticCheckLabel
import cn.rainafter.app.gazekeep.ui.text.diagnosticNatureLabel
import cn.rainafter.app.gazekeep.ui.text.diagnosticText
import cn.rainafter.app.gazekeep.ui.text.readinessLabel
import cn.rainafter.app.gazekeep.ui.text.recoveryOutcomeLabel
import cn.rainafter.app.gazekeep.ui.text.recoveryStateText
import cn.rainafter.app.gazekeep.ui.text.scopeHitStatusLabel
import gazekeep.shared.generated.resources.Res
import gazekeep.shared.generated.resources.diag_action_recheck
import gazekeep.shared.generated.resources.diag_action_verify_gaze
import gazekeep.shared.generated.resources.diag_backend_auto_mode
import gazekeep.shared.generated.resources.diag_backend_locked_mode
import gazekeep.shared.generated.resources.diag_backend_none_active
import gazekeep.shared.generated.resources.diag_backend_unknown_readiness
import gazekeep.shared.generated.resources.diag_banner_locked_backend_suggestion
import gazekeep.shared.generated.resources.diag_banner_locked_backend_title
import gazekeep.shared.generated.resources.diag_check_active_backend
import gazekeep.shared.generated.resources.diag_check_camera_availability
import gazekeep.shared.generated.resources.diag_env_battery_title
import gazekeep.shared.generated.resources.diag_env_power_save_title
import gazekeep.shared.generated.resources.diag_env_scope_title
import gazekeep.shared.generated.resources.diag_last_decision_details_title
import gazekeep.shared.generated.resources.diag_last_decision_empty
import gazekeep.shared.generated.resources.diag_last_decision_flags
import gazekeep.shared.generated.resources.diag_last_decision_timing
import gazekeep.shared.generated.resources.diag_last_recovery_summary
import gazekeep.shared.generated.resources.diag_last_recovery_title
import gazekeep.shared.generated.resources.diag_no
import gazekeep.shared.generated.resources.diag_power_save_off
import gazekeep.shared.generated.resources.diag_power_save_on
import gazekeep.shared.generated.resources.diag_power_save_unknown
import gazekeep.shared.generated.resources.diag_refresh_degraded_summary
import gazekeep.shared.generated.resources.diag_refresh_degraded_title
import gazekeep.shared.generated.resources.diag_section_backends
import gazekeep.shared.generated.resources.diag_section_checks
import gazekeep.shared.generated.resources.diag_section_environment
import gazekeep.shared.generated.resources.diag_section_last_decision
import gazekeep.shared.generated.resources.diag_section_primary
import gazekeep.shared.generated.resources.diag_section_technical
import gazekeep.shared.generated.resources.diag_stat_battery_charging
import gazekeep.shared.generated.resources.diag_stat_battery_connected
import gazekeep.shared.generated.resources.diag_stat_battery_connection_unknown
import gazekeep.shared.generated.resources.diag_stat_battery_discharging
import gazekeep.shared.generated.resources.diag_stat_battery_paused_or_full
import gazekeep.shared.generated.resources.diag_stat_battery_unknown
import gazekeep.shared.generated.resources.diag_stat_power_connected
import gazekeep.shared.generated.resources.diag_stat_power_connected_charging
import gazekeep.shared.generated.resources.diag_stat_power_connected_paused
import gazekeep.shared.generated.resources.diag_stat_power_disconnected
import gazekeep.shared.generated.resources.diag_technical_toggle_hide
import gazekeep.shared.generated.resources.diag_technical_toggle_show
import gazekeep.shared.generated.resources.diag_title
import gazekeep.shared.generated.resources.diag_unexpected_stop_summary
import gazekeep.shared.generated.resources.diag_unexpected_stop_title
import gazekeep.shared.generated.resources.diag_yes
import gazekeep.shared.generated.resources.home_info_fingerprint
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.basic.Button
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.CardDefaults
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

@Composable
internal fun DiagnosticsScreen(
  state: ControllerState,
  controller: GazeKeepController,
  actions: PlatformActions,
  onNavigate: (SettingsScreen) -> Unit,
  onBack: () -> Unit,
  sampleNotice: String? = null,
) {
  val scope = rememberCoroutineScope()

  LaunchedEffect(Unit) {
    controller.runDiagnostics()
  }

  val report = remember(state) {
    DiagnosticEvaluator.evaluate(
      DiagnosticInput(
        config = state.config,
        cameraGranted = state.cameraGranted,
        selfTestPassed = state.selfTestPassed,
        serviceRunning = state.serviceRunning,
        unexpectedStopDetected = state.unexpectedStopDetected,
        activeBackend = state.activeBackend,
        backends = state.backends,
        recoveryStates = state.recoveryStates,
        cameraAvailability = state.diagnostics.cameraAvailability,
        batteryPercent = state.diagnostics.batteryPercent,
        powerConnection = state.diagnostics.powerConnection,
        powerSaveMode = state.diagnostics.powerSaveMode,
        lastRecord = state.lastRecord,
        lastRecovery = state.lastRecovery,
      ),
    )
  }

  fun performAction(action: DiagnosticAction) {
    when (action) {
      DiagnosticAction.None -> Unit
      DiagnosticAction.OpenSelfTest -> onNavigate(SettingsScreen.SelfTest)
      DiagnosticAction.OpenBackendSettings -> onNavigate(SettingsScreen.Backend)
      DiagnosticAction.OpenAppsScope -> onNavigate(SettingsScreen.Apps)
      DiagnosticAction.OpenSystemSettings -> actions.openSystemPowerSettings()
      DiagnosticAction.OpenAppDetails -> actions.openAppDetailsSettings()
      DiagnosticAction.OpenRomBackgroundPolicy -> actions.openRomBackgroundPolicy()
      DiagnosticAction.OpenShizuku -> actions.openShizukuApp()
      DiagnosticAction.OpenAccessibilitySettings -> actions.openAccessibilitySettings()
    }
  }

  AppScaffold(
    title = stringResource(Res.string.diag_title),
    onBack = onBack,
  ) { padding, scrollBehavior ->
    val scroll = rememberScrollState()
    ShowcaseScrollTarget(ShowcaseKeys.DIAGNOSTICS, scroll, scrollBehavior)
    Column(
      modifier = Modifier
        .fillMaxSize()
        .nestedScroll(scrollBehavior.nestedScrollConnection)
        .verticalScroll(scroll)
        .padding(padding)
        .padding(horizontal = 12.dp, vertical = 12.dp),
      verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
      sampleNotice?.let {
        Text(
          text = it,
          style = MiuixTheme.textStyles.body2,
          color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
        )
      }
      if (!state.readinessFresh || state.refreshFailed) {
        Card(
          modifier = Modifier.fillMaxWidth(),
          colors = CardDefaults.defaultColors(
            color = MiuixTheme.colorScheme.surfaceContainerHigh,
            contentColor = MiuixTheme.colorScheme.onSurfaceContainerHigh,
          ),
        ) {
          BasicComponent(
            title = stringResource(Res.string.diag_refresh_degraded_title),
            summary = stringResource(Res.string.diag_refresh_degraded_summary),
            onClick = { scope.launch { controller.runDiagnostics() } },
          )
        }
      }
      SettingsGroupTitle(stringResource(Res.string.diag_section_primary))
      DiagnosticsBannerCard(state = state, report = report)

      val primaryActionLabel = diagnosticActionLabel(report.primaryAction)?.let { stringResource(it) }
      if (primaryActionLabel != null) {
        Button(
          onClick = { performAction(report.primaryAction) },
          colors = ButtonDefaults.buttonColorsPrimary(),
          modifier = Modifier.fillMaxWidth(),
        ) {
          Text(primaryActionLabel)
        }
      }
      Button(
        onClick = { scope.launch { controller.runDiagnostics() } },
        colors = if (primaryActionLabel == null) {
          ButtonDefaults.buttonColorsPrimary()
        } else {
          ButtonDefaults.buttonColors()
        },
        modifier = Modifier.fillMaxWidth(),
      ) {
        Text(stringResource(Res.string.diag_action_recheck))
      }
      if (sampleNotice == null && report.primaryAction != DiagnosticAction.OpenSelfTest &&
        actions.supportsDiagnostics()
      ) {
        Button(
          onClick = { onNavigate(SettingsScreen.SelfTest) },
          colors = ButtonDefaults.buttonColors(),
          modifier = Modifier.fillMaxWidth(),
        ) {
          Text(stringResource(Res.string.diag_action_verify_gaze))
        }
      }

      EnvironmentCard(state = state, report = report)
      CoreChecksCard(state = state, checks = report.checks)
      BackendsCard(state = state, checks = report.checks)
      LastDecisionCard(state = state, report = report)
      TechnicalDetailsCard(state = state)

      Spacer(Modifier.height(16.dp))
    }
  }
}

private data class BannerPalette(val container: Color, val title: Color, val badge: Color)

@Composable
private fun bannerPalette(nature: DiagnosticNature): BannerPalette {
  val isDark = MiuixTheme.colorScheme.surface.luminance() < 0.5f
  return when (nature) {
    DiagnosticNature.Success -> BannerPalette(
      container = if (isDark) Color(0xFF193623) else Color(0xFFDFF6E4),
      title = if (isDark) Color(0xFFE6FAEB) else Color(0xFF102A17),
      badge = if (isDark) Color(0xFF32D74B) else Color(0xFF34C759),
    )

    DiagnosticNature.SafeYield -> BannerPalette(
      container = if (isDark) Color(0xFF182A3A) else Color(0xFFE5F1FC),
      title = if (isDark) Color(0xFFE5F2FF) else Color(0xFF102A43),
      badge = if (isDark) Color(0xFF5AC8FA) else Color(0xFF0A84FF),
    )

    DiagnosticNature.ActionableBlock -> BannerPalette(
      container = if (isDark) Color(0xFF3B2B11) else Color(0xFFFFF3D6),
      title = if (isDark) Color(0xFFFFEFD2) else Color(0xFF332100),
      badge = if (isDark) Color(0xFFFF9F0A) else Color(0xFFFF9500),
    )

    DiagnosticNature.SystemFault -> BannerPalette(
      container = if (isDark) Color(0xFF3D1A1C) else Color(0xFFFDE8E8),
      title = if (isDark) Color(0xFFFFE5E7) else Color(0xFF421013),
      badge = if (isDark) Color(0xFFFF453A) else Color(0xFFD93025),
    )
  }
}

@Composable
private fun natureAccentColor(nature: DiagnosticNature): Color {
  val isDark = MiuixTheme.colorScheme.surface.luminance() < 0.5f
  return when (nature) {
    DiagnosticNature.Success -> if (isDark) Color(0xFF4ADE80) else Color(0xFF16A34A)
    DiagnosticNature.SafeYield -> if (isDark) Color(0xFF60A5FA) else Color(0xFF2563EB)
    DiagnosticNature.ActionableBlock -> if (isDark) Color(0xFFFBBF24) else Color(0xFFD97706)
    DiagnosticNature.SystemFault -> if (isDark) Color(0xFFF87171) else Color(0xFFDC2626)
  }
}

@Composable
private fun DiagnosticsBannerCard(state: ControllerState, report: DiagnosticReport) {
  val palette = bannerPalette(report.primary.nature)
  val subtitleColor = palette.title.copy(alpha = 0.78f)
  val lockedBackend = lockedBackendId(state.config.backendLock)
  val useLockedBackendCopy =
    report.primary.reason == DiagnosticReason.BackendUnavailable && lockedBackend != null

  val headline: String
  val summary: String
  val suggestion: String
  if (useLockedBackendCopy) {
    val lockedName = backendName(lockedBackend)
    val lockedReadiness = state.backends[lockedBackend]
    headline = stringResource(Res.string.diag_banner_locked_backend_title, lockedName)
    summary = lockedReadiness?.takeUnless { it == Readiness.Ready }?.let { readinessLabel(it) }
      ?: stringResource(Res.string.diag_backend_none_active)
    suggestion = stringResource(Res.string.diag_banner_locked_backend_suggestion, lockedName)
  } else {
    val primaryText = diagnosticText(report.primary.reason)
    headline = stringResource(primaryText.title)
    summary = stringResource(primaryText.summary)
    suggestion = stringResource(primaryText.suggestion)
  }

  Card(
    modifier = Modifier.fillMaxWidth(),
    insideMargin = PaddingValues(0.dp),
    colors = CardDefaults.defaultColors(
      color = palette.container,
      contentColor = palette.title,
    ),
  ) {
    Box(modifier = Modifier.fillMaxWidth()) {
      Column(
        modifier = Modifier
          .fillMaxWidth()
          .padding(horizontal = 20.dp, vertical = 18.dp)
          .padding(end = 76.dp),
      ) {
        Text(
          text = stringResource(diagnosticNatureLabel(report.primary.nature)),
          style = MiuixTheme.textStyles.footnote1,
          fontWeight = FontWeight.Medium,
          color = subtitleColor,
        )
        Spacer(Modifier.height(4.dp))
        Text(
          text = headline,
          style = MiuixTheme.textStyles.title3,
          fontWeight = FontWeight.Bold,
          color = palette.title,
        )
        Spacer(Modifier.height(4.dp))
        Text(
          text = summary,
          style = MiuixTheme.textStyles.body2,
          color = subtitleColor,
        )
        Spacer(Modifier.height(16.dp))
        Text(
          text = suggestion,
          style = MiuixTheme.textStyles.body1,
          fontWeight = FontWeight.Medium,
          color = palette.title,
        )
      }

      StatusBannerBadge(
        glyph = report.primary.nature.toBannerGlyph(),
        color = palette.badge,
        modifier = Modifier.align(Alignment.BottomEnd),
      )
    }
  }
}

@Composable
private fun EnvironmentCard(state: ControllerState, report: DiagnosticReport) {
  val cameraCheck = report.checks.first { it.id == DiagnosticCheckId.CameraAvailability }
  val powerCheck = report.checks.first { it.id == DiagnosticCheckId.PowerState }

  val battery = state.diagnostics.batteryPercent
  val connection = state.diagnostics.powerConnection
  val activity = state.diagnostics.chargeActivity
  val batteryText = when {
    battery == null -> when (connection) {
      PowerConnectionState.Connected -> when (activity) {
        BatteryChargeActivity.Charging -> stringResource(Res.string.diag_stat_power_connected_charging)
        BatteryChargeActivity.PausedOrFull -> stringResource(Res.string.diag_stat_power_connected_paused)
        else -> stringResource(Res.string.diag_stat_power_connected)
      }

      PowerConnectionState.Disconnected -> stringResource(Res.string.diag_stat_power_disconnected)

      PowerConnectionState.Unknown -> stringResource(Res.string.diag_stat_battery_unknown)
    }

    connection == PowerConnectionState.Connected -> when (activity) {
      BatteryChargeActivity.Charging -> stringResource(Res.string.diag_stat_battery_charging, battery)
      BatteryChargeActivity.PausedOrFull -> stringResource(Res.string.diag_stat_battery_paused_or_full, battery)
      else -> stringResource(Res.string.diag_stat_battery_connected, battery)
    }

    connection == PowerConnectionState.Disconnected ->
      stringResource(Res.string.diag_stat_battery_discharging, battery)

    else -> stringResource(Res.string.diag_stat_battery_connection_unknown, battery)
  }
  val batteryColor = if (powerCheck.reason == DiagnosticReason.GateLowBattery) {
    natureAccentColor(powerCheck.nature)
  } else {
    MiuixTheme.colorScheme.onSurfaceVariantSummary
  }

  val powerSaveText = when (state.diagnostics.powerSaveMode) {
    true -> stringResource(Res.string.diag_power_save_on)
    false -> stringResource(Res.string.diag_power_save_off)
    null -> stringResource(Res.string.diag_power_save_unknown)
  }
  val powerSaveColor = if (powerCheck.reason == DiagnosticReason.GatePowerSaveMode) {
    natureAccentColor(powerCheck.nature)
  } else {
    MiuixTheme.colorScheme.onSurfaceVariantSummary
  }

  SettingsGroupTitle(stringResource(Res.string.diag_section_environment))
  Card(modifier = Modifier.fillMaxWidth()) {
    BasicComponent(
      title = stringResource(Res.string.diag_check_camera_availability),
      endActions = {
        NatureEndBadge(
          nature = cameraCheck.nature,
          label = stringResource(cameraAvailabilityLabel(state.diagnostics.cameraAvailability)),
        )
      },
    )
    BasicComponent(
      title = stringResource(Res.string.diag_env_battery_title),
      endActions = {
        EndValueText(text = batteryText, color = batteryColor)
      },
    )
    BasicComponent(
      title = stringResource(Res.string.diag_env_power_save_title),
      endActions = {
        EndValueText(text = powerSaveText, color = powerSaveColor)
      },
    )
    val scopeColor = when (report.lastForegroundScopeStatus) {
      ScopeHitStatus.InScope -> natureAccentColor(DiagnosticNature.Success)

      ScopeHitStatus.NotWhitelisted,
      ScopeHitStatus.Blacklisted,
      ScopeHitStatus.ForegroundUnknown,
      -> natureAccentColor(DiagnosticNature.ActionableBlock)

      ScopeHitStatus.NoRecord -> MiuixTheme.colorScheme.onSurfaceVariantSummary
    }
    BasicComponent(
      title = stringResource(Res.string.diag_env_scope_title),
      endActions = {
        EndValueText(
          text = stringResource(scopeHitStatusLabel(report.lastForegroundScopeStatus)),
          color = scopeColor,
        )
      },
    )
  }
}

@Composable
private fun CoreChecksCard(state: ControllerState, checks: List<DiagnosticCheckItem>) {
  val coreCheckIds = listOf(
    DiagnosticCheckId.ServiceToggle,
    DiagnosticCheckId.ServiceProcess,
    DiagnosticCheckId.CameraPermission,
    DiagnosticCheckId.SelfTest,
    DiagnosticCheckId.AppScope,
    DiagnosticCheckId.PowerState,
    DiagnosticCheckId.ProtectionGates,
  )
  val checksById = checks.associateBy { it.id }

  SettingsGroupTitle(stringResource(Res.string.diag_section_checks))
  Card(modifier = Modifier.fillMaxWidth()) {
    coreCheckIds.forEach { checkId ->
      val check = checksById[checkId] ?: return@forEach
      val summary = if (check.nature != DiagnosticNature.Success) {
        stringResource(diagnosticText(check.reason).title)
      } else {
        null
      }
      BasicComponent(
        title = stringResource(diagnosticCheckLabel(check.id)),
        summary = summary,
        endActions = {
          NatureEndBadge(nature = check.nature)
        },
      )
    }
    if (state.unexpectedStopDetected) {
      BasicComponent(
        title = stringResource(Res.string.diag_unexpected_stop_title),
        summary = stringResource(Res.string.diag_unexpected_stop_summary),
        endActions = {
          NatureEndBadge(nature = DiagnosticNature.SystemFault)
        },
      )
    }
  }
}

@Composable
private fun BackendsCard(state: ControllerState, checks: List<DiagnosticCheckItem>) {
  val checksById = checks.associateBy { it.id }
  val activeCheck = checksById.getValue(DiagnosticCheckId.ActiveBackend)
  val modeLabel = stringResource(
    if (state.config.backendLock == BackendLock.Auto) {
      Res.string.diag_backend_auto_mode
    } else {
      Res.string.diag_backend_locked_mode
    },
  )
  val lockedBackend = lockedBackendId(state.config.backendLock)
  val activeSummary = when {
    state.activeBackend != null -> "${backendName(state.activeBackend)} · $modeLabel"

    lockedBackend != null -> {
      val readinessText =
        state.backends[lockedBackend]?.takeUnless { it == Readiness.Ready }?.let { readinessLabel(it) }
          ?: stringResource(Res.string.diag_backend_none_active)
      "${backendName(lockedBackend)} · $modeLabel · $readinessText"
    }

    else -> stringResource(Res.string.diag_backend_none_active)
  }

  val channelRows = listOf(
    DiagnosticCheckId.LsposedBackend to BackendId.Lsposed,
    DiagnosticCheckId.ShizukuBackend to BackendId.Shizuku,
    DiagnosticCheckId.AccessibilityBackend to BackendId.Accessibility,
  )

  SettingsGroupTitle(stringResource(Res.string.diag_section_backends))
  Card(modifier = Modifier.fillMaxWidth()) {
    BasicComponent(
      title = stringResource(Res.string.diag_check_active_backend),
      summary = activeSummary,
      endActions = {
        NatureEndBadge(nature = activeCheck.nature)
      },
    )

    channelRows.forEach { (checkId, backendId) ->
      val check = checksById.getValue(checkId)
      val recovery = state.recoveryStates[backendId]
      val readiness = state.backends[backendId].let { probed ->
        if (probed == Readiness.Ready && recovery is BackendRecoveryState.Unrecoverable) {
          Readiness.NeedsSetup(recovery.step)
        } else {
          probed
        }
      }
      val baseReadiness = readiness?.let { readinessLabel(it) }
        ?: stringResource(Res.string.diag_backend_unknown_readiness)
      val duplicatesSetupStep =
        readiness is Readiness.NeedsSetup &&
          recovery is BackendRecoveryState.Unrecoverable &&
          readiness.step == recovery.step
      val summary = if (recovery != null && recovery !is BackendRecoveryState.Idle && !duplicatesSetupStep) {
        "$baseReadiness · ${recoveryStateText(recovery)}"
      } else {
        baseReadiness
      }
      BasicComponent(
        title = stringResource(diagnosticCheckLabel(checkId)),
        summary = summary,
        endActions = {
          NatureEndBadge(nature = check.nature)
        },
      )
    }
  }
}

@Composable
private fun LastDecisionCard(state: ControllerState, report: DiagnosticReport) {
  val record = state.lastRecord

  SettingsGroupTitle(stringResource(Res.string.diag_section_last_decision))
  Card(modifier = Modifier.fillMaxWidth()) {
    if (record == null) {
      BasicComponent(
        title = stringResource(Res.string.diag_last_decision_empty),
      )
    } else {
      val entry = report.lastDecisionEntry ?: DiagnosticMapper.fromRecord(record)
      val entryText = diagnosticText(entry.reason)

      BasicComponent(
        title = stringResource(entryText.title),
        summary = stringResource(entryText.summary),
        endActions = {
          NatureEndBadge(nature = entry.nature)
        },
      )
    }
  }
}

/** 面向排查问题的工程参数默认折叠收纳，避免向普通用户摊开毫秒耗时、回退标志与系统指纹。 */
@Composable
private fun TechnicalDetailsCard(state: ControllerState) {
  var expanded by rememberSaveable { mutableStateOf(false) }
  val record = state.lastRecord

  SettingsGroupTitle(stringResource(Res.string.diag_section_technical))
  Card(modifier = Modifier.fillMaxWidth()) {
    BasicComponent(
      title = stringResource(
        if (expanded) Res.string.diag_technical_toggle_hide else Res.string.diag_technical_toggle_show,
      ),
      endActions = {
        ExpandChevron(expanded = expanded)
      },
      onClick = { expanded = !expanded },
    )
    if (expanded) {
      if (record != null) {
        val yesText = stringResource(Res.string.diag_yes)
        val noText = stringResource(Res.string.diag_no)
        val timingText = stringResource(
          Res.string.diag_last_decision_timing,
          record.latencyMs?.let { "${it}ms" } ?: "-",
          record.cameraOpenMs?.let { "${it}ms" } ?: "-",
          record.inferenceMs?.let { "${it}ms" } ?: "-",
        )
        val flagsText = stringResource(
          Res.string.diag_last_decision_flags,
          if (record.attemptedCamera) yesText else noText,
          if (record.retriedFastFallback) yesText else noText,
          if (record.inMaxHoldLimit) yesText else noText,
        )
        BasicComponent(
          title = stringResource(Res.string.diag_last_decision_details_title),
          summary = "$timingText\n$flagsText",
          endActions = record.backend?.let { backendId ->
            {
              EndValueText(
                text = backendName(backendId),
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
              )
            }
          },
        )
      }
      state.lastRecovery?.let { rec ->
        val outcomeNature = when (rec.outcome) {
          BackendRecoveryOutcome.Recovered -> DiagnosticNature.Success
          BackendRecoveryOutcome.Failed -> DiagnosticNature.ActionableBlock
          BackendRecoveryOutcome.RateLimited, BackendRecoveryOutcome.Unrecoverable -> DiagnosticNature.SystemFault
        }
        BasicComponent(
          title = stringResource(Res.string.diag_last_recovery_title),
          summary = stringResource(
            Res.string.diag_last_recovery_summary,
            backendName(rec.backend),
            rec.attempts,
            rec.triggerReason,
          ),
          endActions = {
            NatureEndBadge(
              nature = outcomeNature,
              label = stringResource(recoveryOutcomeLabel(rec.outcome)),
            )
          },
        )
      }
      BasicComponent(
        title = stringResource(Res.string.home_info_fingerprint),
        summary = state.systemInfo.systemFingerprint,
      )
    }
  }
}

@Composable
private fun NatureEndBadge(nature: DiagnosticNature, label: String = stringResource(diagnosticNatureLabel(nature))) {
  val color = natureAccentColor(nature)
  Row(
    verticalAlignment = Alignment.CenterVertically,
    horizontalArrangement = Arrangement.spacedBy(5.dp),
  ) {
    Canvas(modifier = Modifier.size(14.dp)) {
      drawStatusGlyph(
        glyph = nature.toBannerGlyph(),
        color = color,
        strokeWidth = 1.8.dp.toPx(),
      )
    }
    Text(
      text = label,
      style = MiuixTheme.textStyles.body2,
      fontWeight = FontWeight.Medium,
      color = color,
    )
  }
}

@Composable
private fun EndValueText(text: String, color: Color) {
  Text(
    text = text,
    style = MiuixTheme.textStyles.body2,
    fontWeight = FontWeight.Medium,
    color = color,
  )
}

@Composable
private fun ExpandChevron(expanded: Boolean) {
  val color = MiuixTheme.colorScheme.onSurfaceVariantActions
  Canvas(modifier = Modifier.size(14.dp)) {
    val stroke = 1.8.dp.toPx()
    val w = size.width
    val h = size.height
    val topY = if (expanded) h * 0.64f else h * 0.36f
    val tipY = if (expanded) h * 0.36f else h * 0.64f
    val midX = w * 0.5f
    drawLine(
      color = color,
      start = androidx.compose.ui.geometry.Offset(w * 0.20f, topY),
      end = androidx.compose.ui.geometry.Offset(midX, tipY),
      strokeWidth = stroke,
      cap = androidx.compose.ui.graphics.StrokeCap.Round,
    )
    drawLine(
      color = color,
      start = androidx.compose.ui.geometry.Offset(midX, tipY),
      end = androidx.compose.ui.geometry.Offset(w * 0.80f, topY),
      strokeWidth = stroke,
      cap = androidx.compose.ui.graphics.StrokeCap.Round,
    )
  }
}

private fun DiagnosticNature.toBannerGlyph(): StatusBannerGlyph = when (this) {
  DiagnosticNature.Success -> StatusBannerGlyph.Check
  DiagnosticNature.SafeYield -> StatusBannerGlyph.Pause
  DiagnosticNature.ActionableBlock -> StatusBannerGlyph.Exclamation
  DiagnosticNature.SystemFault -> StatusBannerGlyph.Cross
}

private fun lockedBackendId(lock: BackendLock): BackendId? = when (lock) {
  BackendLock.Auto -> null
  BackendLock.Lsposed -> BackendId.Lsposed
  BackendLock.Shizuku -> BackendId.Shizuku
  BackendLock.Accessibility -> BackendId.Accessibility
}
