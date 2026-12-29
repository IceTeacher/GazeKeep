package cn.rainafter.app.gazekeep.ui.screens

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import cn.rainafter.app.gazekeep.core.backend.BackendRecoveryState
import cn.rainafter.app.gazekeep.core.model.AppFilterMode
import cn.rainafter.app.gazekeep.core.model.BackendId
import cn.rainafter.app.gazekeep.core.model.BackendLock
import cn.rainafter.app.gazekeep.core.model.Readiness
import cn.rainafter.app.gazekeep.core.model.SetupStep
import cn.rainafter.app.gazekeep.core.policy.AutoCameraPhase
import cn.rainafter.app.gazekeep.core.policy.CameraBlockReason
import cn.rainafter.app.gazekeep.core.policy.CameraHintReason
import cn.rainafter.app.gazekeep.core.policy.LiveVerifyInterruptReason
import cn.rainafter.app.gazekeep.core.policy.LiveVerifyMachine
import cn.rainafter.app.gazekeep.core.policy.LiveVerifyStatus
import cn.rainafter.app.gazekeep.ui.components.BackendRequiredHero
import cn.rainafter.app.gazekeep.ui.components.GuidedCameraPreviewHero
import cn.rainafter.app.gazekeep.ui.components.HeroTone
import cn.rainafter.app.gazekeep.ui.components.LiveVerifyHero
import cn.rainafter.app.gazekeep.ui.components.PrepareViewfinderHero
import cn.rainafter.app.gazekeep.ui.components.SummaryCompleteHero
import cn.rainafter.app.gazekeep.ui.components.WizardFootnoteBlock
import cn.rainafter.app.gazekeep.ui.components.wizardToneColor
import cn.rainafter.app.gazekeep.ui.contract.ControllerState
import cn.rainafter.app.gazekeep.ui.contract.GazeKeepController
import cn.rainafter.app.gazekeep.ui.contract.PlatformActions
import cn.rainafter.app.gazekeep.ui.contract.SelfTestState
import cn.rainafter.app.gazekeep.ui.contract.SelfTestStep
import cn.rainafter.app.gazekeep.ui.text.backendName
import cn.rainafter.app.gazekeep.ui.text.readinessLabel
import gazekeep.shared.generated.resources.Res
import gazekeep.shared.generated.resources.m0_capturing
import gazekeep.shared.generated.resources.m2_accessibility_open_settings
import gazekeep.shared.generated.resources.m2_shizuku_request_permission
import gazekeep.shared.generated.resources.privacy_line_1
import gazekeep.shared.generated.resources.privacy_line_2
import gazekeep.shared.generated.resources.privacy_line_3
import gazekeep.shared.generated.resources.self_test_finish
import gazekeep.shared.generated.resources.self_test_select_apps
import gazekeep.shared.generated.resources.settings_back
import gazekeep.shared.generated.resources.settings_backend
import gazekeep.shared.generated.resources.settings_loading
import gazekeep.shared.generated.resources.settings_open_shizuku
import gazekeep.shared.generated.resources.wizard_action_close
import gazekeep.shared.generated.resources.wizard_action_continue
import gazekeep.shared.generated.resources.wizard_action_later
import gazekeep.shared.generated.resources.wizard_action_next
import gazekeep.shared.generated.resources.wizard_action_start_setup
import gazekeep.shared.generated.resources.wizard_camera_block_disabled_summary
import gazekeep.shared.generated.resources.wizard_camera_block_disabled_title
import gazekeep.shared.generated.resources.wizard_camera_block_in_use_summary
import gazekeep.shared.generated.resources.wizard_camera_block_in_use_title
import gazekeep.shared.generated.resources.wizard_camera_block_permission_summary
import gazekeep.shared.generated.resources.wizard_camera_block_permission_title
import gazekeep.shared.generated.resources.wizard_camera_block_save_summary
import gazekeep.shared.generated.resources.wizard_camera_block_save_title
import gazekeep.shared.generated.resources.wizard_camera_block_unavailable_summary
import gazekeep.shared.generated.resources.wizard_camera_block_unavailable_title
import gazekeep.shared.generated.resources.wizard_camera_buffer_summary
import gazekeep.shared.generated.resources.wizard_camera_buffer_title
import gazekeep.shared.generated.resources.wizard_camera_checking_away_summary
import gazekeep.shared.generated.resources.wizard_camera_checking_away_title
import gazekeep.shared.generated.resources.wizard_camera_checking_looking_summary
import gazekeep.shared.generated.resources.wizard_camera_checking_looking_title
import gazekeep.shared.generated.resources.wizard_camera_exhausted_away_title
import gazekeep.shared.generated.resources.wizard_camera_exhausted_looking_title
import gazekeep.shared.generated.resources.wizard_camera_hint_adjust_pose
import gazekeep.shared.generated.resources.wizard_camera_hint_eyes_closed
import gazekeep.shared.generated.resources.wizard_camera_hint_face_too_small
import gazekeep.shared.generated.resources.wizard_camera_hint_multiple_faces
import gazekeep.shared.generated.resources.wizard_camera_hint_still_looking
import gazekeep.shared.generated.resources.wizard_camera_hint_too_dark
import gazekeep.shared.generated.resources.wizard_camera_idle_summary
import gazekeep.shared.generated.resources.wizard_camera_idle_title
import gazekeep.shared.generated.resources.wizard_camera_passed_summary
import gazekeep.shared.generated.resources.wizard_camera_passed_title
import gazekeep.shared.generated.resources.wizard_camera_perm_action
import gazekeep.shared.generated.resources.wizard_camera_perm_note
import gazekeep.shared.generated.resources.wizard_camera_perm_summary
import gazekeep.shared.generated.resources.wizard_camera_perm_title
import gazekeep.shared.generated.resources.wizard_camera_preview_live_note
import gazekeep.shared.generated.resources.wizard_camera_readiness_stale
import gazekeep.shared.generated.resources.wizard_camera_recheck
import gazekeep.shared.generated.resources.wizard_camera_retry_step
import gazekeep.shared.generated.resources.wizard_camera_start
import gazekeep.shared.generated.resources.wizard_camera_stop
import gazekeep.shared.generated.resources.wizard_prepare_privacy_link
import gazekeep.shared.generated.resources.wizard_prepare_privacy_note
import gazekeep.shared.generated.resources.wizard_prepare_summary
import gazekeep.shared.generated.resources.wizard_prepare_title
import gazekeep.shared.generated.resources.wizard_privacy_dialog_ack
import gazekeep.shared.generated.resources.wizard_privacy_dialog_title
import gazekeep.shared.generated.resources.wizard_step_label
import gazekeep.shared.generated.resources.wizard_summary_camera_label
import gazekeep.shared.generated.resources.wizard_summary_camera_passed
import gazekeep.shared.generated.resources.wizard_summary_camera_pending
import gazekeep.shared.generated.resources.wizard_summary_disabled
import gazekeep.shared.generated.resources.wizard_summary_enabled
import gazekeep.shared.generated.resources.wizard_summary_scope_all
import gazekeep.shared.generated.resources.wizard_summary_scope_blacklist
import gazekeep.shared.generated.resources.wizard_summary_scope_label
import gazekeep.shared.generated.resources.wizard_summary_scope_whitelist
import gazekeep.shared.generated.resources.wizard_summary_subtitle
import gazekeep.shared.generated.resources.wizard_summary_title
import gazekeep.shared.generated.resources.wizard_summary_try_real_app
import gazekeep.shared.generated.resources.wizard_summary_verify_confirmed
import gazekeep.shared.generated.resources.wizard_summary_verify_extended
import gazekeep.shared.generated.resources.wizard_summary_verify_label
import gazekeep.shared.generated.resources.wizard_summary_verify_unverified
import gazekeep.shared.generated.resources.wizard_verify_backend_skip
import gazekeep.shared.generated.resources.wizard_verify_backend_summary
import gazekeep.shared.generated.resources.wizard_verify_backend_title
import gazekeep.shared.generated.resources.wizard_verify_confirmed_summary
import gazekeep.shared.generated.resources.wizard_verify_confirmed_title
import gazekeep.shared.generated.resources.wizard_verify_enable_and_verify
import gazekeep.shared.generated.resources.wizard_verify_enable_later
import gazekeep.shared.generated.resources.wizard_verify_extended_summary
import gazekeep.shared.generated.resources.wizard_verify_extended_title
import gazekeep.shared.generated.resources.wizard_verify_idle_summary
import gazekeep.shared.generated.resources.wizard_verify_idle_title
import gazekeep.shared.generated.resources.wizard_verify_interrupted_backend
import gazekeep.shared.generated.resources.wizard_verify_interrupted_disabled
import gazekeep.shared.generated.resources.wizard_verify_interrupted_left
import gazekeep.shared.generated.resources.wizard_verify_interrupted_screen_off
import gazekeep.shared.generated.resources.wizard_verify_interrupted_title
import gazekeep.shared.generated.resources.wizard_verify_interrupted_touch
import gazekeep.shared.generated.resources.wizard_verify_later
import gazekeep.shared.generated.resources.wizard_verify_long_timeout_never_title
import gazekeep.shared.generated.resources.wizard_verify_long_timeout_title
import gazekeep.shared.generated.resources.wizard_verify_manage_apps
import gazekeep.shared.generated.resources.wizard_verify_not_in_scope_blacklist_summary
import gazekeep.shared.generated.resources.wizard_verify_not_in_scope_summary
import gazekeep.shared.generated.resources.wizard_verify_not_in_scope_title
import gazekeep.shared.generated.resources.wizard_verify_open_display_settings
import gazekeep.shared.generated.resources.wizard_verify_retry
import gazekeep.shared.generated.resources.wizard_verify_start
import gazekeep.shared.generated.resources.wizard_verify_timeout_hours
import gazekeep.shared.generated.resources.wizard_verify_timeout_min_sec
import gazekeep.shared.generated.resources.wizard_verify_timeout_minutes
import gazekeep.shared.generated.resources.wizard_verify_timeout_seconds
import gazekeep.shared.generated.resources.wizard_verify_timeout_summary
import gazekeep.shared.generated.resources.wizard_verify_timeout_title
import gazekeep.shared.generated.resources.wizard_verify_waiting_backend_summary
import gazekeep.shared.generated.resources.wizard_verify_waiting_summary
import gazekeep.shared.generated.resources.wizard_verify_waiting_title
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.basic.Button
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.extended.Back
import top.yukonga.miuix.kmp.icon.extended.Close
import top.yukonga.miuix.kmp.overlay.OverlayDialog
import top.yukonga.miuix.kmp.theme.MiuixTheme

internal enum class SetupWizardStage(val stepIndex: Int) {
  Prepare(1),
  CameraCheck(2),
  LiveVerify(3),
  Summary(4),
}

/**
 * 全屏统一设置向导（01 欢迎准备 → 02 相机检测 → 03 亮屏实测 → 04 设置完成）。
 * 对标 Apple Face ID / HyperOS 系统引导留白节奏与 GazeKeep 原生 Miuix 语言：
 * 固定顶栏 — 顶部标题 — 居中单层主视觉 — 底部安静脚注或原生键值卡 — 底部唯一主按钮与纯文字次操作。
 */
@Composable
internal fun SelfTestScreen(
  state: ControllerState,
  test: SelfTestState,
  scope: CoroutineScope,
  controller: GazeKeepController,
  actions: PlatformActions,
  onBack: () -> Unit,
  onComplete: () -> Unit,
  onSelectApps: () -> Unit = {},
  onOpenBackendSettings: () -> Unit = {},
) {
  if (!state.loaded) {
    Scaffold(
      modifier = Modifier.fillMaxSize(),
      containerColor = MiuixTheme.colorScheme.surface,
    ) {
      Box(
        modifier = Modifier
          .fillMaxSize()
          .statusBarsPadding()
          .navigationBarsPadding(),
        contentAlignment = Alignment.Center,
      ) {
        Text(
          text = stringResource(Res.string.settings_loading),
          style = MiuixTheme.textStyles.body2,
          color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
        )
      }
    }
    return
  }

  val initialStage = when {
    state.selfTestPassed && state.cameraGranted -> SetupWizardStage.LiveVerify
    test.running || test.lookingPassed || test.phase != AutoCameraPhase.Idle -> SetupWizardStage.CameraCheck
    else -> SetupWizardStage.Prepare
  }
  var stage by rememberSaveable { mutableStateOf(initialStage) }
  var recheckingCamera by rememberSaveable { mutableStateOf(!state.cameraGranted) }
  val reducedMotion = remember(actions) { actions.isReducedMotionEnabled() }

  // 相机权限缺失时强制要求重新完成本次检测，且绝不在无权限期间解除重检标记，避免竞态沿用历史 selfTestPassed 跳过检测。
  LaunchedEffect(state.cameraGranted, test.phase, stage) {
    if (!state.cameraGranted) {
      recheckingCamera = true
      if (stage == SetupWizardStage.LiveVerify) {
        controller.cancelLiveVerification()
        stage = SetupWizardStage.CameraCheck
      }
      if (test.phase == AutoCameraPhase.Passed || test.step == SelfTestStep.Complete) {
        controller.beginSelfTest(forceReset = true)
      }
    } else if (test.phase == AutoCameraPhase.Passed) {
      recheckingCamera = false
    }
  }

  // 主动点击重新检测时以当次会话态为准，避免被持久化 selfTestPassed 锁死在「已通过」画面。
  val cameraPassed = if (recheckingCamera) {
    test.phase == AutoCameraPhase.Passed || test.step == SelfTestStep.Complete
  } else {
    state.selfTestPassed || test.phase == AutoCameraPhase.Passed || test.step == SelfTestStep.Complete
  }
  val summaryCameraPassed = state.cameraGranted && cameraPassed
  LaunchedEffect(stage) {
    if (stage != SetupWizardStage.LiveVerify && state.liveVerify.isRunning) {
      controller.cancelLiveVerification()
    }
  }

  val handleStepBack = {
    when (stage) {
      SetupWizardStage.CameraCheck -> {
        controller.cancelSelfTest()
        stage = SetupWizardStage.Prepare
      }

      SetupWizardStage.LiveVerify -> {
        controller.cancelLiveVerification()
        stage = SetupWizardStage.CameraCheck
      }

      else -> onBack()
    }
  }
  actions.HandleBack(enabled = stage == SetupWizardStage.CameraCheck || stage == SetupWizardStage.LiveVerify) {
    handleStepBack()
  }

  Scaffold(
    modifier = Modifier.fillMaxSize(),
    containerColor = MiuixTheme.colorScheme.surface,
  ) {
    Column(
      modifier = Modifier
        .fillMaxSize()
        .statusBarsPadding()
        .navigationBarsPadding(),
    ) {
      WizardTopBar(
        stage = stage,
        showBack = stage != SetupWizardStage.Prepare && stage != SetupWizardStage.Summary,
        onBack = handleStepBack,
        onClose = {
          controller.cancelSelfTest()
          controller.cancelLiveVerification()
          onBack()
        },
      )

      when (stage) {
        SetupWizardStage.Prepare -> PrepareStage(
          reducedMotion = reducedMotion,
          onStart = { stage = SetupWizardStage.CameraCheck },
          onLater = {
            controller.cancelSelfTest()
            onBack()
          },
        )

        SetupWizardStage.CameraCheck -> CameraCheckStage(
          state = state,
          test = test,
          cameraPassed = cameraPassed,
          reducedMotion = reducedMotion,
          scope = scope,
          controller = controller,
          actions = actions,
          onRecheck = {
            recheckingCamera = true
            scope.launch {
              controller.beginSelfTest(forceReset = true)
              controller.captureSelfTest()
            }
          },
          onNext = { stage = SetupWizardStage.LiveVerify },
          onLater = {
            controller.cancelSelfTest()
            onBack()
          },
        )

        SetupWizardStage.LiveVerify -> LiveVerifyStage(
          state = state,
          reducedMotion = reducedMotion,
          scope = scope,
          controller = controller,
          actions = actions,
          onContinueSummary = { stage = SetupWizardStage.Summary },
          onSelectApps = onSelectApps,
          onOpenBackendSettings = onOpenBackendSettings,
        )

        SetupWizardStage.Summary -> SummaryStage(
          state = state,
          cameraPassed = summaryCameraPassed,
          reducedMotion = reducedMotion,
          onDone = {
            controller.cancelLiveVerification()
            onComplete()
          },
          onSelectApps = onSelectApps,
          onTryRealApp = {
            controller.cancelLiveVerification()
            actions.openHomeLauncher()
          },
        )
      }
    }
  }
}

/**
 * 引导页三段弹性骨架（顶标题 — 居中主视觉 — 底脚注/概览卡）：
 * 正常竖屏下主视觉自动落在黄金居中位置；横屏或 130% 大字号下自动无缝退化为可滚动布局，不挤压不裁切。
 */
@Composable
private fun WizardStageScaffold(
  header: @Composable () -> Unit,
  hero: @Composable () -> Unit,
  bottomContent: (@Composable () -> Unit)? = null,
  footer: @Composable () -> Unit,
) {
  Column(modifier = Modifier.fillMaxSize()) {
    BoxWithConstraints(
      modifier = Modifier
        .weight(1f)
        .fillMaxWidth(),
    ) {
      Column(
        modifier = Modifier
          .fillMaxWidth()
          .verticalScroll(rememberScrollState())
          .heightIn(min = maxHeight)
          .padding(top = 20.dp, bottom = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.SpaceBetween,
      ) {
        header()
        Box(
          modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 24.dp),
          contentAlignment = Alignment.Center,
        ) {
          hero()
        }
        if (bottomContent != null) {
          bottomContent()
        } else {
          Spacer(Modifier.height(1.dp))
        }
      }
    }
    footer()
  }
}

@Composable
private fun WizardTopBar(stage: SetupWizardStage, showBack: Boolean, onBack: () -> Unit, onClose: () -> Unit) {
  val stepAnnouncement = stringResource(Res.string.wizard_step_label, stage.stepIndex)
  Row(
    modifier = Modifier
      .fillMaxWidth()
      .padding(horizontal = 12.dp, vertical = 8.dp),
    verticalAlignment = Alignment.CenterVertically,
    horizontalArrangement = Arrangement.SpaceBetween,
  ) {
    Box(modifier = Modifier.size(44.dp), contentAlignment = Alignment.Center) {
      if (showBack) {
        IconButton(onClick = onBack) {
          Icon(
            imageVector = MiuixIcons.Back,
            contentDescription = stringResource(Res.string.settings_back),
            tint = MiuixTheme.colorScheme.onSurface,
          )
        }
      }
    }

    Row(
      modifier = Modifier
        .semantics { contentDescription = stepAnnouncement }
        .padding(horizontal = 8.dp),
      horizontalArrangement = Arrangement.spacedBy(6.dp),
      verticalAlignment = Alignment.CenterVertically,
    ) {
      for (index in 1..4) {
        val current = index == stage.stepIndex
        val passed = index < stage.stepIndex
        Box(
          modifier = Modifier
            .size(width = if (current) 24.dp else 10.dp, height = 3.5.dp)
            .clip(RoundedCornerShape(2.dp))
            .background(
              when {
                current -> MiuixTheme.colorScheme.primary
                passed -> MiuixTheme.colorScheme.primary.copy(alpha = 0.42f)
                else -> MiuixTheme.colorScheme.onSurfaceVariantSummary.copy(alpha = 0.22f)
              },
            ),
        )
      }
    }

    Box(modifier = Modifier.size(44.dp), contentAlignment = Alignment.Center) {
      IconButton(onClick = onClose) {
        Icon(
          imageVector = MiuixIcons.Close,
          contentDescription = stringResource(Res.string.wizard_action_close),
          tint = MiuixTheme.colorScheme.onSurface,
        )
      }
    }
  }
}

@Composable
private fun WizardHeaderBlock(title: String, subtitle: String, announcePolite: Boolean = false) {
  Column(
    modifier = Modifier
      .fillMaxWidth()
      .padding(horizontal = 28.dp)
      .then(
        if (announcePolite) {
          Modifier.semantics { liveRegion = LiveRegionMode.Polite }
        } else {
          Modifier
        },
      ),
    horizontalAlignment = Alignment.CenterHorizontally,
  ) {
    Text(
      text = title,
      style = MiuixTheme.textStyles.title2,
      fontWeight = FontWeight.Bold,
      color = MiuixTheme.colorScheme.onSurface,
      textAlign = TextAlign.Center,
    )
    Spacer(Modifier.height(10.dp))
    Text(
      text = subtitle,
      style = MiuixTheme.textStyles.body2,
      color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
      textAlign = TextAlign.Center,
      modifier = Modifier.widthIn(max = 310.dp),
    )
  }
}

@Composable
private fun PrepareStage(reducedMotion: Boolean, onStart: () -> Unit, onLater: () -> Unit) {
  var showPrivacyDialog by rememberSaveable { mutableStateOf(false) }

  WizardStageScaffold(
    header = {
      WizardHeaderBlock(
        title = stringResource(Res.string.wizard_prepare_title),
        subtitle = stringResource(Res.string.wizard_prepare_summary),
      )
    },
    hero = {
      PrepareViewfinderHero(reducedMotion = reducedMotion)
    },
    bottomContent = {
      WizardFootnoteBlock(
        text = stringResource(Res.string.wizard_prepare_privacy_note),
        actionLabel = stringResource(Res.string.wizard_prepare_privacy_link),
        onAction = { showPrivacyDialog = true },
      )
    },
    footer = {
      WizardFooter(
        primaryLabel = stringResource(Res.string.wizard_action_start_setup),
        onPrimary = onStart,
        secondaryLabel = stringResource(Res.string.wizard_action_later),
        onSecondary = onLater,
      )
    },
  )

  OverlayDialog(
    show = showPrivacyDialog,
    title = stringResource(Res.string.wizard_privacy_dialog_title),
    onDismissRequest = { showPrivacyDialog = false },
  ) {
    Column(
      modifier = Modifier.fillMaxWidth(),
      verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
      listOf(
        Res.string.privacy_line_1,
        Res.string.privacy_line_2,
        Res.string.privacy_line_3,
      ).forEach { lineRes ->
        Text(
          text = stringResource(lineRes),
          style = MiuixTheme.textStyles.body2,
          color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
        )
      }
      Spacer(Modifier.height(8.dp))
      Button(
        onClick = { showPrivacyDialog = false },
        colors = ButtonDefaults.buttonColorsPrimary(),
        modifier = Modifier.fillMaxWidth(),
      ) {
        Text(stringResource(Res.string.wizard_privacy_dialog_ack))
      }
    }
  }
}

@Composable
private fun CameraCheckStage(
  state: ControllerState,
  test: SelfTestState,
  cameraPassed: Boolean,
  reducedMotion: Boolean,
  scope: CoroutineScope,
  controller: GazeKeepController,
  actions: PlatformActions,
  onRecheck: () -> Unit,
  onNext: () -> Unit,
  onLater: () -> Unit,
) {
  if (!state.cameraGranted) {
    WizardStageScaffold(
      header = {
        WizardHeaderBlock(
          title = stringResource(Res.string.wizard_camera_perm_title),
          subtitle = stringResource(Res.string.wizard_camera_perm_summary),
        )
      },
      hero = {
        PrepareViewfinderHero(reducedMotion = reducedMotion, permissionLocked = true)
      },
      bottomContent = {
        WizardFootnoteBlock(text = stringResource(Res.string.wizard_camera_perm_note))
      },
      footer = {
        WizardFooter(
          primaryLabel = stringResource(Res.string.wizard_camera_perm_action),
          onPrimary = actions::requestCameraPermission,
          secondaryLabel = stringResource(Res.string.wizard_action_later),
          onSecondary = onLater,
        )
      },
    )
    return
  }

  val effectivePhase = if (cameraPassed) AutoCameraPhase.Passed else test.phase
  val lookingDone = cameraPassed || test.lookingPassed || test.step != SelfTestStep.Looking
  val awayDone = cameraPassed || test.awayPassed || test.step == SelfTestStep.Complete
  val readinessBlocked = !state.readinessFresh && state.refreshFailed

  val (title, subtitle) = when (effectivePhase) {
    AutoCameraPhase.Idle -> Pair(
      stringResource(Res.string.wizard_camera_idle_title),
      if (readinessBlocked) {
        stringResource(Res.string.wizard_camera_readiness_stale)
      } else {
        stringResource(Res.string.wizard_camera_idle_summary)
      },
    )

    AutoCameraPhase.CheckingLooking -> Pair(
      stringResource(Res.string.wizard_camera_checking_looking_title),
      cameraHintText(test.hint) ?: stringResource(Res.string.wizard_camera_checking_looking_summary),
    )

    AutoCameraPhase.TransitionBuffer -> Pair(
      stringResource(Res.string.wizard_camera_buffer_title),
      stringResource(Res.string.wizard_camera_buffer_summary),
    )

    AutoCameraPhase.CheckingAway -> Pair(
      stringResource(Res.string.wizard_camera_checking_away_title),
      cameraHintText(test.hint) ?: stringResource(Res.string.wizard_camera_checking_away_summary),
    )

    AutoCameraPhase.Passed -> Pair(
      stringResource(Res.string.wizard_camera_passed_title),
      stringResource(Res.string.wizard_camera_passed_summary),
    )

    AutoCameraPhase.Exhausted -> Pair(
      stringResource(
        if (lookingDone) {
          Res.string.wizard_camera_exhausted_away_title
        } else {
          Res.string.wizard_camera_exhausted_looking_title
        },
      ),
      cameraHintText(test.hint) ?: stringResource(Res.string.wizard_camera_hint_adjust_pose),
    )

    AutoCameraPhase.Blocked -> when (test.blockReason) {
      CameraBlockReason.PermissionDenied -> Pair(
        stringResource(Res.string.wizard_camera_block_permission_title),
        stringResource(Res.string.wizard_camera_block_permission_summary),
      )

      CameraBlockReason.CameraInUse -> Pair(
        stringResource(Res.string.wizard_camera_block_in_use_title),
        stringResource(Res.string.wizard_camera_block_in_use_summary),
      )

      CameraBlockReason.CameraDisabled -> Pair(
        stringResource(Res.string.wizard_camera_block_disabled_title),
        stringResource(Res.string.wizard_camera_block_disabled_summary),
      )

      CameraBlockReason.SaveFailed -> Pair(
        stringResource(Res.string.wizard_camera_block_save_title),
        stringResource(Res.string.wizard_camera_block_save_summary),
      )

      CameraBlockReason.CameraUnavailable, null -> Pair(
        stringResource(Res.string.wizard_camera_block_unavailable_title),
        stringResource(Res.string.wizard_camera_block_unavailable_summary),
      )
    }
  }

  val showLivePreview = test.running && effectivePhase in setOf(
    AutoCameraPhase.CheckingLooking,
    AutoCameraPhase.TransitionBuffer,
    AutoCameraPhase.CheckingAway,
  )
  // 实时检测到转头通过后，相机立刻释放卸载预览；同步派生 completingPassRing 消除第 0 帧闪现通过页与读屏双播报。
  var sawLivePreview by remember { mutableStateOf(showLivePreview) }
  var passRingHoldCompleted by remember { mutableStateOf(false) }
  if (showLivePreview) {
    sawLivePreview = true
    passRingHoldCompleted = false
  } else if (effectivePhase != AutoCameraPhase.Passed) {
    sawLivePreview = false
    passRingHoldCompleted = false
  }
  val completingPassRing = !reducedMotion &&
    sawLivePreview &&
    !showLivePreview &&
    effectivePhase == AutoCameraPhase.Passed &&
    !passRingHoldCompleted
  LaunchedEffect(completingPassRing) {
    if (completingPassRing) {
      delay(PASS_RING_COMPLETE_HOLD_MS)
      passRingHoldCompleted = true
      sawLivePreview = false
    }
  }

  val displayPassedScreen = effectivePhase == AutoCameraPhase.Passed && !completingPassRing
  val (displayTitle, displaySubtitle) = if (completingPassRing) {
    Pair(
      stringResource(Res.string.wizard_camera_checking_away_title),
      stringResource(Res.string.wizard_camera_checking_away_summary),
    )
  } else {
    title to subtitle
  }

  WizardStageScaffold(
    header = {
      AnimatedContent(
        targetState = displayTitle to displaySubtitle,
        transitionSpec = {
          if (reducedMotion) EnterTransition.None togetherWith ExitTransition.None else fadeIn() togetherWith fadeOut()
        },
        label = "cameraStepHeader",
      ) { (currentTitle, currentSubtitle) ->
        WizardHeaderBlock(
          title = currentTitle,
          subtitle = currentSubtitle,
          announcePolite = effectivePhase == AutoCameraPhase.TransitionBuffer ||
            displayPassedScreen ||
            effectivePhase == AutoCameraPhase.Exhausted ||
            effectivePhase == AutoCameraPhase.Blocked,
        )
      }
    },
    hero = {
      GuidedCameraPreviewHero(
        phase = effectivePhase,
        lookingPassed = lookingDone,
        awayPassed = awayDone,
        showLivePreview = showLivePreview,
        completingRing = completingPassRing,
        reducedMotion = reducedMotion,
        liveNote = stringResource(Res.string.wizard_camera_preview_live_note),
        previewContent = { previewModifier -> actions.SelfTestPreview(previewModifier) },
      )
    },
    footer = {
      when {
        displayPassedScreen -> WizardFooter(
          primaryLabel = stringResource(Res.string.wizard_action_next),
          onPrimary = onNext,
          secondaryLabel = stringResource(Res.string.wizard_camera_recheck),
          onSecondary = onRecheck,
        )

        test.running || completingPassRing -> WizardFooter(
          primaryLabel = stringResource(Res.string.m0_capturing),
          primaryEnabled = false,
          onPrimary = {},
          secondaryLabel = if (completingPassRing) null else stringResource(Res.string.wizard_camera_stop),
          onSecondary = controller::cancelSelfTest,
          reserveSecondarySlot = completingPassRing,
        )

        effectivePhase == AutoCameraPhase.Blocked && test.blockReason == CameraBlockReason.PermissionDenied ->
          WizardFooter(
            primaryLabel = stringResource(Res.string.wizard_camera_perm_action),
            onPrimary = actions::requestCameraPermission,
            secondaryLabel = stringResource(Res.string.wizard_action_later),
            onSecondary = onLater,
          )

        effectivePhase == AutoCameraPhase.Exhausted || effectivePhase == AutoCameraPhase.Blocked -> WizardFooter(
          primaryLabel = stringResource(
            if (lookingDone) Res.string.wizard_camera_retry_step else Res.string.wizard_camera_recheck,
          ),
          primaryEnabled = !readinessBlocked,
          onPrimary = { scope.launch { controller.captureSelfTest() } },
          secondaryLabel = stringResource(Res.string.wizard_action_later),
          onSecondary = onLater,
        )

        else -> WizardFooter(
          primaryLabel = stringResource(Res.string.wizard_camera_start),
          primaryEnabled = !readinessBlocked,
          onPrimary = { scope.launch { controller.captureSelfTest() } },
          secondaryLabel = stringResource(Res.string.wizard_action_later),
          onSecondary = onLater,
        )
      }
    },
  )
}

@Composable
private fun LiveVerifyStage(
  state: ControllerState,
  reducedMotion: Boolean,
  scope: CoroutineScope,
  controller: GazeKeepController,
  actions: PlatformActions,
  onContinueSummary: () -> Unit,
  onSelectApps: () -> Unit,
  onOpenBackendSettings: () -> Unit,
) {
  val requiredBackend = resolveSingleRequiredBackendStep(state)
  if (requiredBackend != null) {
    val (backendId, step) = requiredBackend
    val actionLabel = when (step) {
      SetupStep.EnableAccessibilityService -> stringResource(Res.string.m2_accessibility_open_settings)
      SetupStep.StartShizuku -> stringResource(Res.string.settings_open_shizuku)
      SetupStep.GrantShizukuPermission -> stringResource(Res.string.m2_shizuku_request_permission)
      else -> stringResource(Res.string.settings_backend)
    }
    WizardStageScaffold(
      header = {
        WizardHeaderBlock(
          title = stringResource(Res.string.wizard_verify_backend_title),
          subtitle = stringResource(Res.string.wizard_verify_backend_summary),
        )
      },
      hero = {
        BackendRequiredHero(reducedMotion = reducedMotion)
      },
      bottomContent = {
        Card(
          modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp),
        ) {
          BasicComponent(
            title = backendName(backendId),
            summary = readinessLabel(effectiveBackendReadiness(state, backendId)),
          )
        }
      },
      footer = {
        WizardFooter(
          primaryLabel = actionLabel,
          onPrimary = {
            when (step) {
              SetupStep.EnableAccessibilityService -> actions.openAccessibilitySettings()
              SetupStep.StartShizuku -> actions.openShizukuApp()
              SetupStep.GrantShizukuPermission -> actions.requestShizukuPermission()
              else -> onOpenBackendSettings()
            }
          },
          secondaryLabel = stringResource(Res.string.wizard_verify_backend_skip),
          onSecondary = onContinueSummary,
        )
      },
    )
    return
  }

  val verify = state.liveVerify
  val inScope = LiveVerifyMachine.isSelfPackageInScope(state.config, state.selfPackageName)
  val systemTimeoutMs = verify.systemScreenOffTimeoutMs
  val isLongTimeout = verify.isLongSystemTimeout
  val readinessBlocked = !state.readinessFresh && state.refreshFailed
  val isBlacklistMode = state.config.appFilterMode == AppFilterMode.Blacklist
  val notInScopeSummary = stringResource(
    if (isBlacklistMode) {
      Res.string.wizard_verify_not_in_scope_blacklist_summary
    } else {
      Res.string.wizard_verify_not_in_scope_summary
    },
  )
  val notInScopeAction = stringResource(
    if (isBlacklistMode) Res.string.wizard_verify_manage_apps else Res.string.self_test_select_apps,
  )

  if (!inScope || verify.status == LiveVerifyStatus.NotInScope) {
    WizardStageScaffold(
      header = {
        WizardHeaderBlock(
          title = stringResource(Res.string.wizard_verify_not_in_scope_title),
          subtitle = notInScopeSummary,
        )
      },
      hero = {
        LiveVerifyHero(status = LiveVerifyStatus.NotInScope, reducedMotion = reducedMotion)
      },
      footer = {
        WizardFooter(
          primaryLabel = stringResource(Res.string.wizard_action_continue),
          onPrimary = onContinueSummary,
          secondaryLabel = notInScopeAction,
          onSecondary = onSelectApps,
        )
      },
    )
    return
  }

  val (title, subtitle) = when (verify.status) {
    LiveVerifyStatus.Idle -> Pair(
      stringResource(Res.string.wizard_verify_idle_title),
      stringResource(Res.string.wizard_verify_idle_summary),
    )

    LiveVerifyStatus.WaitingBackend -> Pair(
      stringResource(Res.string.wizard_verify_waiting_title),
      stringResource(Res.string.wizard_verify_waiting_backend_summary),
    )

    LiveVerifyStatus.WaitingReceipt -> Pair(
      stringResource(Res.string.wizard_verify_waiting_title),
      stringResource(Res.string.wizard_verify_waiting_summary),
    )

    LiveVerifyStatus.ExtendedReceipt -> Pair(
      stringResource(Res.string.wizard_verify_extended_title),
      stringResource(Res.string.wizard_verify_extended_summary),
    )

    LiveVerifyStatus.ConfirmedDelayedOff -> Pair(
      stringResource(Res.string.wizard_verify_confirmed_title),
      stringResource(Res.string.wizard_verify_confirmed_summary),
    )

    LiveVerifyStatus.Interrupted -> Pair(
      stringResource(Res.string.wizard_verify_interrupted_title),
      when (verify.interruptReason) {
        LiveVerifyInterruptReason.UserTouched -> stringResource(Res.string.wizard_verify_interrupted_touch)
        LiveVerifyInterruptReason.LeftScreen -> stringResource(Res.string.wizard_verify_interrupted_left)
        LiveVerifyInterruptReason.ScreenOff -> stringResource(Res.string.wizard_verify_interrupted_screen_off)
        LiveVerifyInterruptReason.BackendChanged -> stringResource(Res.string.wizard_verify_interrupted_backend)
        LiveVerifyInterruptReason.Disabled, null -> stringResource(Res.string.wizard_verify_interrupted_disabled)
      },
    )

    LiveVerifyStatus.TimedOut -> Pair(
      stringResource(Res.string.wizard_verify_timeout_title),
      stringResource(Res.string.wizard_verify_timeout_summary),
    )

    LiveVerifyStatus.NotInScope -> Pair(
      stringResource(Res.string.wizard_verify_not_in_scope_title),
      stringResource(Res.string.wizard_verify_not_in_scope_summary),
    )
  }

  WizardStageScaffold(
    header = {
      WizardHeaderBlock(
        title = title,
        subtitle = subtitle,
        announcePolite = verify.status in setOf(
          LiveVerifyStatus.ExtendedReceipt,
          LiveVerifyStatus.ConfirmedDelayedOff,
          LiveVerifyStatus.Interrupted,
          LiveVerifyStatus.TimedOut,
        ),
      )
    },
    hero = {
      LiveVerifyHero(status = verify.status, reducedMotion = reducedMotion)
    },
    bottomContent = when {
      readinessBlocked && !verify.isRunning -> {
        {
          WizardFootnoteBlock(text = stringResource(Res.string.wizard_camera_readiness_stale))
        }
      }

      isLongTimeout && systemTimeoutMs != null && verify.status == LiveVerifyStatus.Idle -> {
        {
          WizardFootnoteBlock(
            text = formatLongSystemTimeoutTitle(systemTimeoutMs),
            actionLabel = stringResource(Res.string.wizard_verify_open_display_settings),
            onAction = actions::openDisplaySettings,
          )
        }
      }

      else -> null
    },
    footer = {
      when (verify.status) {
        LiveVerifyStatus.Idle -> {
          val enabled = state.config.enabled
          if (isLongTimeout && !enabled) {
            WizardFooter(
              primaryLabel = stringResource(Res.string.wizard_verify_enable_later),
              primaryEnabled = !readinessBlocked,
              onPrimary = {
                scope.launch {
                  controller.setEnabled(true)
                  onContinueSummary()
                }
              },
              secondaryLabel = stringResource(Res.string.wizard_verify_enable_and_verify),
              onSecondary = {
                if (!readinessBlocked) scope.launch { controller.startLiveVerification() }
              },
            )
          } else {
            WizardFooter(
              primaryLabel = stringResource(
                if (enabled) Res.string.wizard_verify_start else Res.string.wizard_verify_enable_and_verify,
              ),
              primaryEnabled = !readinessBlocked,
              onPrimary = { scope.launch { controller.startLiveVerification() } },
              secondaryLabel = stringResource(
                if (enabled) Res.string.wizard_verify_later else Res.string.wizard_verify_enable_later,
              ),
              onSecondary = {
                scope.launch {
                  if (!enabled && !readinessBlocked) controller.setEnabled(true)
                  onContinueSummary()
                }
              },
            )
          }
        }

        LiveVerifyStatus.WaitingBackend,
        LiveVerifyStatus.WaitingReceipt,
        -> WizardFooter(
          primaryLabel = null,
          onPrimary = {},
          secondaryLabel = stringResource(Res.string.wizard_verify_later),
          onSecondary = {
            controller.cancelLiveVerification()
            onContinueSummary()
          },
        )

        LiveVerifyStatus.ExtendedReceipt -> WizardFooter(
          primaryLabel = stringResource(Res.string.wizard_action_continue),
          onPrimary = onContinueSummary,
          secondaryLabel = stringResource(Res.string.wizard_verify_retry),
          onSecondary = { scope.launch { controller.startLiveVerification() } },
        )

        LiveVerifyStatus.ConfirmedDelayedOff -> WizardFooter(
          primaryLabel = stringResource(Res.string.wizard_action_continue),
          onPrimary = onContinueSummary,
          secondaryLabel = null,
          onSecondary = {},
        )

        LiveVerifyStatus.Interrupted,
        LiveVerifyStatus.TimedOut,
        -> WizardFooter(
          primaryLabel = stringResource(Res.string.wizard_verify_retry),
          onPrimary = { scope.launch { controller.startLiveVerification() } },
          secondaryLabel = stringResource(Res.string.wizard_verify_later),
          onSecondary = {
            controller.cancelLiveVerification()
            onContinueSummary()
          },
        )

        LiveVerifyStatus.NotInScope -> WizardFooter(
          primaryLabel = stringResource(Res.string.wizard_action_continue),
          onPrimary = onContinueSummary,
          secondaryLabel = notInScopeAction,
          onSecondary = onSelectApps,
        )
      }
    },
  )
}

@Composable
private fun SummaryStage(
  state: ControllerState,
  cameraPassed: Boolean,
  reducedMotion: Boolean,
  onDone: () -> Unit,
  onSelectApps: () -> Unit,
  onTryRealApp: () -> Unit,
) {
  val verifyPassed = state.liveVerify.status == LiveVerifyStatus.ConfirmedDelayedOff ||
    state.liveVerify.status == LiveVerifyStatus.ExtendedReceipt
  val verifySummary = when (state.liveVerify.status) {
    LiveVerifyStatus.ConfirmedDelayedOff -> stringResource(Res.string.wizard_summary_verify_confirmed)
    LiveVerifyStatus.ExtendedReceipt -> stringResource(Res.string.wizard_summary_verify_extended)
    else -> stringResource(Res.string.wizard_summary_verify_unverified)
  }
  val scopeText = when (state.config.appFilterMode) {
    AppFilterMode.All -> stringResource(Res.string.wizard_summary_scope_all)

    AppFilterMode.Whitelist -> stringResource(
      Res.string.wizard_summary_scope_whitelist,
      state.config.whitelistPackages.size,
    )

    AppFilterMode.Blacklist -> stringResource(
      Res.string.wizard_summary_scope_blacklist,
      state.config.blacklistPackages.size,
    )
  }
  val enabledText = stringResource(
    if (state.config.enabled) Res.string.wizard_summary_enabled else Res.string.wizard_summary_disabled,
  )
  val needsWhitelistSetup =
    state.config.appFilterMode == AppFilterMode.Whitelist && state.config.whitelistPackages.isEmpty()

  val okColor = wizardToneColor(HeroTone.Success)
  val mutedColor = MiuixTheme.colorScheme.onSurfaceVariantSummary

  WizardStageScaffold(
    header = {
      WizardHeaderBlock(
        title = stringResource(Res.string.wizard_summary_title),
        subtitle = stringResource(Res.string.wizard_summary_subtitle),
      )
    },
    hero = {
      SummaryCompleteHero(reducedMotion = reducedMotion)
    },
    bottomContent = {
      // 直接复用原生 Miuix Card + BasicComponent 纯文字键值行，与主页和状态诊断保持完全一致的视觉语言。
      Card(
        modifier = Modifier
          .fillMaxWidth()
          .padding(horizontal = 20.dp),
      ) {
        BasicComponent(
          title = stringResource(Res.string.wizard_summary_camera_label),
          endActions = {
            Text(
              text = stringResource(
                if (cameraPassed) Res.string.wizard_summary_camera_passed else Res.string.wizard_summary_camera_pending,
              ),
              style = MiuixTheme.textStyles.body2,
              fontWeight = FontWeight.Medium,
              color = if (cameraPassed) okColor else mutedColor,
            )
          },
        )
        BasicComponent(
          title = stringResource(Res.string.wizard_summary_verify_label),
          endActions = {
            Text(
              text = verifySummary,
              style = MiuixTheme.textStyles.body2,
              fontWeight = FontWeight.Medium,
              color = if (verifyPassed) okColor else mutedColor,
            )
          },
        )
        BasicComponent(
          title = stringResource(Res.string.wizard_summary_scope_label),
          endActions = {
            Text(
              text = "$scopeText · $enabledText",
              style = MiuixTheme.textStyles.body2,
              fontWeight = FontWeight.Medium,
              color = if (state.config.enabled && !needsWhitelistSetup) okColor else mutedColor,
            )
          },
        )
      }
    },
    footer = {
      WizardFooter(
        primaryLabel = stringResource(Res.string.self_test_finish),
        onPrimary = onDone,
        secondaryLabel = stringResource(
          if (needsWhitelistSetup) Res.string.self_test_select_apps else Res.string.wizard_summary_try_real_app,
        ),
        onSecondary = if (needsWhitelistSetup) onSelectApps else onTryRealApp,
      )
    },
  )
}

/** 底部固定操作坞：最多 1 个实心主按钮 + 1 个克制纯文字次操作，建立清晰视觉主次。 */
@Composable
private fun WizardFooter(
  primaryLabel: String?,
  onPrimary: () -> Unit,
  secondaryLabel: String?,
  onSecondary: () -> Unit,
  primaryEnabled: Boolean = true,
  reserveSecondarySlot: Boolean = false,
) {
  Column(
    modifier = Modifier
      .fillMaxWidth()
      .padding(horizontal = 24.dp, vertical = 14.dp),
    horizontalAlignment = Alignment.CenterHorizontally,
    verticalArrangement = Arrangement.spacedBy(6.dp),
  ) {
    if (primaryLabel != null) {
      Button(
        onClick = onPrimary,
        enabled = primaryEnabled,
        colors = if (primaryEnabled) {
          ButtonDefaults.buttonColorsPrimary()
        } else {
          ButtonDefaults.buttonColors()
        },
        modifier = Modifier.fillMaxWidth(),
      ) {
        Text(primaryLabel)
      }
    }
    if (secondaryLabel != null) {
      Box(
        modifier = Modifier
          .fillMaxWidth()
          .clip(RoundedCornerShape(12.dp))
          .clickable(role = Role.Button, onClick = onSecondary)
          .padding(vertical = 11.dp),
        contentAlignment = Alignment.Center,
      ) {
        Text(
          text = secondaryLabel,
          style = MiuixTheme.textStyles.body1,
          fontWeight = FontWeight.Medium,
          color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
        )
      }
    } else if (reserveSecondarySlot) {
      Box(
        modifier = Modifier
          .fillMaxWidth()
          .padding(vertical = 11.dp)
          .clearAndSetSemantics {},
        contentAlignment = Alignment.Center,
      ) {
        Text(
          text = " ",
          style = MiuixTheme.textStyles.body1,
          fontWeight = FontWeight.Medium,
          color = Color.Transparent,
        )
      }
    }
  }
}

@Composable
private fun cameraHintText(hint: CameraHintReason?): String? = when (hint) {
  CameraHintReason.TooDark -> stringResource(Res.string.wizard_camera_hint_too_dark)
  CameraHintReason.MultipleFaces -> stringResource(Res.string.wizard_camera_hint_multiple_faces)
  CameraHintReason.FaceTooSmall -> stringResource(Res.string.wizard_camera_hint_face_too_small)
  CameraHintReason.EyesClosed -> stringResource(Res.string.wizard_camera_hint_eyes_closed)
  CameraHintReason.StillLooking -> stringResource(Res.string.wizard_camera_hint_still_looking)
  CameraHintReason.AdjustPose -> stringResource(Res.string.wizard_camera_hint_adjust_pose)
  null -> null
}

private fun effectiveBackendReadiness(state: ControllerState, id: BackendId): Readiness? {
  val probed = state.backends[id]
  val recovery = state.recoveryStates[id]
  return if (probed == Readiness.Ready && recovery is BackendRecoveryState.Unrecoverable) {
    Readiness.NeedsSetup(recovery.step)
  } else {
    probed
  }
}

private fun resolveSingleRequiredBackendStep(state: ControllerState): Pair<BackendId, SetupStep>? {
  if (state.backends.isEmpty()) return null
  val lockedId = when (state.config.backendLock) {
    BackendLock.Auto -> null
    BackendLock.Lsposed -> BackendId.Lsposed
    BackendLock.Shizuku -> BackendId.Shizuku
    BackendLock.Accessibility -> BackendId.Accessibility
  }
  if (lockedId != null) {
    val readiness = effectiveBackendReadiness(state, lockedId)
    if (readiness == Readiness.Ready || state.activeBackend == lockedId) return null
    val step = (readiness as? Readiness.NeedsSetup)?.step ?: defaultStepFor(lockedId)
    return lockedId to step
  }
  if (state.activeBackend != null ||
    state.backends.keys.any { effectiveBackendReadiness(state, it) == Readiness.Ready }
  ) {
    return null
  }
  val shizuku = effectiveBackendReadiness(state, BackendId.Shizuku)
  if (shizuku is Readiness.NeedsSetup && shizuku.step == SetupStep.GrantShizukuPermission) {
    return BackendId.Shizuku to SetupStep.GrantShizukuPermission
  }
  return BackendId.Accessibility to SetupStep.EnableAccessibilityService
}

private fun defaultStepFor(id: BackendId): SetupStep = when (id) {
  BackendId.Lsposed -> SetupStep.InstallFramework
  BackendId.Shizuku -> SetupStep.StartShizuku
  BackendId.Accessibility -> SetupStep.EnableAccessibilityService
}

private const val NEVER_TIMEOUT_THRESHOLD_MS = 86_400_000L
private const val PASS_RING_COMPLETE_HOLD_MS = 500L

@Composable
private fun formatLongSystemTimeoutTitle(timeoutMs: Long): String {
  if (timeoutMs >= NEVER_TIMEOUT_THRESHOLD_MS) {
    return stringResource(Res.string.wizard_verify_long_timeout_never_title)
  }
  val totalSeconds = (timeoutMs / 1_000L).coerceAtLeast(1L)
  val durationText = when {
    totalSeconds >= 3_600L && totalSeconds % 3_600L == 0L ->
      stringResource(Res.string.wizard_verify_timeout_hours, (totalSeconds / 3_600L).toInt())

    totalSeconds >= 60L && totalSeconds % 60L == 0L ->
      stringResource(Res.string.wizard_verify_timeout_minutes, (totalSeconds / 60L).toInt())

    totalSeconds >= 60L -> stringResource(
      Res.string.wizard_verify_timeout_min_sec,
      (totalSeconds / 60L).toInt(),
      (totalSeconds % 60L).toInt(),
    )

    else -> stringResource(Res.string.wizard_verify_timeout_seconds, totalSeconds.toInt())
  }
  return stringResource(Res.string.wizard_verify_long_timeout_title, durationText)
}
