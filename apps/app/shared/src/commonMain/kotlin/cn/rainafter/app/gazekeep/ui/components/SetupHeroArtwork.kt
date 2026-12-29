package cn.rainafter.app.gazekeep.ui.components

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import cn.rainafter.app.gazekeep.core.policy.AutoCameraPhase
import cn.rainafter.app.gazekeep.core.policy.LiveVerifyStatus
import gazekeep.shared.generated.resources.Res
import gazekeep.shared.generated.resources.ic_ph_camera_duotone
import gazekeep.shared.generated.resources.ic_ph_check_circle_duotone
import gazekeep.shared.generated.resources.ic_ph_device_mobile_camera_duotone
import gazekeep.shared.generated.resources.ic_ph_scan_smiley_duotone
import gazekeep.shared.generated.resources.ic_ph_shield_warning_duotone
import gazekeep.shared.generated.resources.ic_ph_sliders_horizontal_duotone
import org.jetbrains.compose.resources.DrawableResource
import org.jetbrains.compose.resources.painterResource
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.extended.Back
import top.yukonga.miuix.kmp.theme.MiuixTheme
import kotlin.math.roundToInt

internal enum class HeroTone {
  Primary,
  Success,
  Warning,
  Muted,
}

@Composable
internal fun wizardToneColor(tone: HeroTone): Color {
  val isDark = MiuixTheme.colorScheme.surface.luminance() < 0.5f
  return when (tone) {
    HeroTone.Primary -> MiuixTheme.colorScheme.primary
    HeroTone.Success -> if (isDark) Color(0xFF4ADE80) else Color(0xFF16A34A)
    HeroTone.Warning -> if (isDark) Color(0xFFFBBF24) else Color(0xFFD97706)
    HeroTone.Muted -> MiuixTheme.colorScheme.onSurfaceVariantSummary
  }
}

/**
 * 单层纯净双色主视觉（Phosphor Duotone · MIT）：
 * - 零外环、零内盘、零角落方框角标，仅以无边界径向微光托起单枚大尺寸双色图标；
 * - 自动适配深浅色与系统减少动画偏好（reducedMotion = true 时保持静止）。
 */
@Composable
internal fun WizardDuotoneHero(
  icon: DrawableResource,
  tone: HeroTone = HeroTone.Primary,
  pulsing: Boolean = false,
  reducedMotion: Boolean = false,
  modifier: Modifier = Modifier,
) {
  val accent = wizardToneColor(tone)
  val isDark = MiuixTheme.colorScheme.surface.luminance() < 0.5f
  val baseGlowAlpha = if (isDark) 0.20f else 0.14f

  val pulseFactorState: State<Float> = if (!pulsing || reducedMotion) {
    rememberUpdatedState(1f)
  } else {
    val transition = rememberInfiniteTransition(label = "wizardHeroPulse")
    transition.animateFloat(
      initialValue = 0.55f,
      targetValue = 1f,
      animationSpec = infiniteRepeatable(
        animation = tween(durationMillis = 1_500, easing = FastOutSlowInEasing),
        repeatMode = RepeatMode.Reverse,
      ),
      label = "wizardHeroPulseFactor",
    )
  }

  Box(
    modifier = modifier.size(148.dp),
    contentAlignment = Alignment.Center,
  ) {
    Canvas(modifier = Modifier.fillMaxSize()) {
      val pulseFactor = pulseFactorState.value
      val radius = size.minDimension * 0.50f
      val centerGlow = accent.copy(alpha = baseGlowAlpha * pulseFactor)
      val midGlow = accent.copy(alpha = baseGlowAlpha * 0.25f * pulseFactor)
      drawCircle(
        brush = Brush.radialGradient(
          colorStops = arrayOf(
            0.0f to centerGlow,
            0.48f to midGlow,
            1.0f to Color.Transparent,
          ),
          center = center,
          radius = radius,
        ),
        radius = radius,
      )
    }

    Icon(
      painter = painterResource(icon),
      contentDescription = null,
      tint = accent,
      modifier = Modifier.size(84.dp),
    )
  }
}

@Composable
internal fun PrepareViewfinderHero(
  reducedMotion: Boolean,
  permissionLocked: Boolean = false,
  modifier: Modifier = Modifier,
) {
  WizardDuotoneHero(
    icon = if (permissionLocked) Res.drawable.ic_ph_camera_duotone else Res.drawable.ic_ph_scan_smiley_duotone,
    tone = HeroTone.Primary,
    pulsing = false,
    reducedMotion = reducedMotion,
    modifier = modifier,
  )
}

@Composable
internal fun BackendRequiredHero(reducedMotion: Boolean, modifier: Modifier = Modifier) {
  WizardDuotoneHero(
    icon = Res.drawable.ic_ph_sliders_horizontal_duotone,
    tone = HeroTone.Primary,
    reducedMotion = reducedMotion,
    modifier = modifier,
  )
}

/**
 * 人脸识别式圆形实时预览与双段进度引导组件：
 * - 仅在 [showLivePreview] 为 true（用户主动点按「开始检测」后的有界检测会话内）挂载实时相机预览；
 * - 未运行、已通过或阻塞/耗尽时绝不挂载预览，直接切换为单层纯净双色主视觉。
 */
@Composable
internal fun GuidedCameraPreviewHero(
  phase: AutoCameraPhase,
  lookingPassed: Boolean,
  awayPassed: Boolean,
  showLivePreview: Boolean,
  completingRing: Boolean = false,
  reducedMotion: Boolean,
  liveNote: String?,
  previewContent: @Composable (Modifier) -> Unit,
  modifier: Modifier = Modifier,
) {
  val showRing = showLivePreview || completingRing

  AnimatedContent(
    targetState = showRing,
    transitionSpec = {
      val transition = if (reducedMotion) {
        EnterTransition.None togetherWith ExitTransition.None
      } else {
        (
          fadeIn(tween(durationMillis = 240, easing = FastOutSlowInEasing)) +
            scaleIn(initialScale = 0.94f, animationSpec = tween(durationMillis = 240, easing = FastOutSlowInEasing))
          ) togetherWith fadeOut(tween(durationMillis = 180, easing = FastOutSlowInEasing))
      }
      transition using SizeTransform(clip = false)
    },
    contentAlignment = Alignment.Center,
    label = "guidedCameraHeroTransition",
    modifier = modifier,
  ) { ringVisible ->
    if (!ringVisible) {
      when (phase) {
        AutoCameraPhase.Passed -> WizardDuotoneHero(
          icon = Res.drawable.ic_ph_check_circle_duotone,
          tone = HeroTone.Success,
          reducedMotion = reducedMotion,
        )

        AutoCameraPhase.Blocked, AutoCameraPhase.Exhausted -> WizardDuotoneHero(
          icon = Res.drawable.ic_ph_shield_warning_duotone,
          tone = HeroTone.Warning,
          reducedMotion = reducedMotion,
        )

        else -> WizardDuotoneHero(
          icon = Res.drawable.ic_ph_scan_smiley_duotone,
          tone = HeroTone.Primary,
          reducedMotion = reducedMotion,
        )
      }
    } else {
      val primary = MiuixTheme.colorScheme.primary
      val successColor = wizardToneColor(HeroTone.Success)
      val isDark = MiuixTheme.colorScheme.surface.luminance() < 0.5f
      val track = MiuixTheme.colorScheme.onSurfaceVariantSummary.copy(alpha = 0.20f)
      val cardBg = MiuixTheme.colorScheme.surfaceContainerHigh
      val outline = MiuixTheme.colorScheme.onSurfaceVariantSummary.copy(alpha = 0.16f)

      val pulseState: State<Float> = if (reducedMotion || lookingPassed) {
        rememberUpdatedState(0.82f)
      } else {
        val transition = rememberInfiniteTransition(label = "guidedCameraPulse")
        transition.animateFloat(
          initialValue = 0.50f,
          targetValue = 0.96f,
          animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1_100, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse,
          ),
          label = "guidedArcPulse",
        )
      }

      val targetArc1 = when {
        lookingPassed -> 1f
        phase == AutoCameraPhase.CheckingLooking -> 0.56f
        else -> 0f
      }
      val targetArc2 = when {
        awayPassed -> 1f
        phase == AutoCameraPhase.TransitionBuffer -> 0.22f
        phase == AutoCameraPhase.CheckingAway -> 0.62f
        else -> 0f
      }
      val arc1ProgressState = animateFloatAsState(
        targetValue = targetArc1,
        animationSpec = tween(durationMillis = if (reducedMotion) 0 else 420, easing = FastOutSlowInEasing),
        label = "guidedArc1",
      )
      val arc2ProgressState = animateFloatAsState(
        targetValue = targetArc2,
        animationSpec = tween(durationMillis = if (reducedMotion) 0 else 420, easing = FastOutSlowInEasing),
        label = "guidedArc2",
      )

      val showTurnGuidance = lookingPassed && !awayPassed &&
        (phase == AutoCameraPhase.TransitionBuffer || phase == AutoCameraPhase.CheckingAway)

      Column(
        horizontalAlignment = Alignment.CenterHorizontally,
      ) {
        BoxWithConstraints(
          modifier = Modifier.fillMaxWidth(),
          contentAlignment = Alignment.Center,
        ) {
          val arrowOffsetX = if (maxWidth < 340.dp) 20.dp else 38.dp
          Box(
            modifier = Modifier.size(228.dp),
            contentAlignment = Alignment.Center,
          ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
              val arc1Progress = arc1ProgressState.value
              val arc2Progress = arc2ProgressState.value
              val strokeW = 7.dp.toPx()
              val inset = strokeW / 2f + 4.dp.toPx()
              val arcSize = Size(size.width - inset * 2f, size.height - inset * 2f)
              val topLeft = Offset(inset, inset)
              val arcSpan = 166f

              drawArc(
                color = track,
                startAngle = 187f,
                sweepAngle = arcSpan,
                useCenter = false,
                topLeft = topLeft,
                size = arcSize,
                style = Stroke(width = strokeW, cap = StrokeCap.Round),
              )
              if (arc1Progress > 0f) {
                val color1 = if (lookingPassed) successColor else primary.copy(alpha = pulseState.value)
                drawArc(
                  color = color1,
                  startAngle = 187f,
                  sweepAngle = arcSpan * arc1Progress,
                  useCenter = false,
                  topLeft = topLeft,
                  size = arcSize,
                  style = Stroke(width = strokeW, cap = StrokeCap.Round),
                )
              }

              drawArc(
                color = track,
                startAngle = 7f,
                sweepAngle = arcSpan,
                useCenter = false,
                topLeft = topLeft,
                size = arcSize,
                style = Stroke(width = strokeW, cap = StrokeCap.Round),
              )
              if (arc2Progress > 0f) {
                drawArc(
                  color = successColor,
                  startAngle = 7f,
                  sweepAngle = arcSpan * arc2Progress,
                  useCenter = false,
                  topLeft = topLeft,
                  size = arcSize,
                  style = Stroke(width = strokeW, cap = StrokeCap.Round),
                )
              }
            }

            val circleBorder = if (completingRing) successColor.copy(alpha = 0.24f) else outline
            Box(
              modifier = Modifier
                .size(190.dp)
                .clip(CircleShape)
                .background(cardBg)
                .border(1.dp, circleBorder, CircleShape),
              contentAlignment = Alignment.Center,
            ) {
              if (showLivePreview) {
                previewContent(Modifier.fillMaxSize())
              } else if (completingRing) {
                // 相机已立刻关闭释放；下半绿弧收尾期间仅以柔和径向微光承接，避免与通过页重复展示成功图标。
                Canvas(modifier = Modifier.fillMaxSize()) {
                  val glowAlpha = (if (isDark) 0.22f else 0.14f) * arc2ProgressState.value
                  val radius = size.minDimension * 0.50f
                  drawCircle(
                    brush = Brush.radialGradient(
                      colorStops = arrayOf(
                        0.0f to successColor.copy(alpha = glowAlpha),
                        0.55f to successColor.copy(alpha = glowAlpha * 0.30f),
                        1.0f to Color.Transparent,
                      ),
                      center = center,
                      radius = radius,
                    ),
                    radius = radius,
                  )
                }
              }
            }

            if (showTurnGuidance && showLivePreview) {
              AnimatedTurnCueArrow(
                accent = successColor,
                reducedMotion = reducedMotion,
                modifier = Modifier
                  .align(Alignment.CenterEnd)
                  .offset(x = arrowOffsetX),
              )
            }
          }
        }

        if (!liveNote.isNullOrBlank()) {
          Spacer(Modifier.height(16.dp))
          Text(
            text = liveNote,
            style = MiuixTheme.textStyles.footnote1,
            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
            textAlign = TextAlign.Center,
            modifier = Modifier
              .padding(horizontal = 24.dp)
              .widthIn(max = 280.dp),
          )
        }
      }
    }
  }
}

/**
 * 原生 Miuix 动态转头箭头：无外框、无椭圆底衬，直接使用原生 `MiuixIcons.Back`（旋转 180° 为右向箭头）向右平滑滑移并呼吸渐变；
 * 开启系统减少动画时保持清晰静态箭头。
 */
@Composable
private fun AnimatedTurnCueArrow(accent: Color, reducedMotion: Boolean, modifier: Modifier = Modifier) {
  val phaseState: State<Float> = if (reducedMotion) {
    rememberUpdatedState(0.5f)
  } else {
    val transition = rememberInfiniteTransition(label = "turnHeadCue")
    transition.animateFloat(
      initialValue = 0f,
      targetValue = 1f,
      animationSpec = infiniteRepeatable(
        animation = tween(durationMillis = 1_050, easing = FastOutSlowInEasing),
        repeatMode = RepeatMode.Restart,
      ),
      label = "turnHeadSlide",
    )
  }

  Icon(
    imageVector = MiuixIcons.Back,
    contentDescription = null,
    tint = accent,
    modifier = modifier
      .offset {
        val phase = phaseState.value
        val slideDp = if (reducedMotion) {
          2.dp
        } else {
          val progress = if (phase < 0.72f) phase / 0.72f else (1f - phase) / 0.28f
          (progress * 10f).dp
        }
        IntOffset(slideDp.toPx().roundToInt(), 0)
      }
      .size(30.dp)
      .graphicsLayer {
        rotationZ = 180f
        val phase = phaseState.value
        alpha = if (reducedMotion) {
          1f
        } else {
          0.35f + 0.65f * (1f - kotlin.math.abs(phase - 0.45f) * 1.8f).coerceIn(0f, 1f)
        }
      },
  )
}

@Composable
internal fun LiveVerifyHero(status: LiveVerifyStatus, reducedMotion: Boolean, modifier: Modifier = Modifier) {
  when (status) {
    LiveVerifyStatus.ConfirmedDelayedOff,
    LiveVerifyStatus.ExtendedReceipt,
    -> WizardDuotoneHero(
      icon = Res.drawable.ic_ph_check_circle_duotone,
      tone = HeroTone.Success,
      reducedMotion = reducedMotion,
      modifier = modifier,
    )

    LiveVerifyStatus.WaitingBackend,
    LiveVerifyStatus.WaitingReceipt,
    -> WizardDuotoneHero(
      icon = Res.drawable.ic_ph_device_mobile_camera_duotone,
      tone = HeroTone.Primary,
      pulsing = true,
      reducedMotion = reducedMotion,
      modifier = modifier,
    )

    LiveVerifyStatus.Interrupted,
    LiveVerifyStatus.TimedOut,
    -> WizardDuotoneHero(
      icon = Res.drawable.ic_ph_shield_warning_duotone,
      tone = HeroTone.Warning,
      reducedMotion = reducedMotion,
      modifier = modifier,
    )

    LiveVerifyStatus.NotInScope -> WizardDuotoneHero(
      icon = Res.drawable.ic_ph_device_mobile_camera_duotone,
      tone = HeroTone.Muted,
      reducedMotion = reducedMotion,
      modifier = modifier,
    )

    LiveVerifyStatus.Idle -> WizardDuotoneHero(
      icon = Res.drawable.ic_ph_device_mobile_camera_duotone,
      tone = HeroTone.Primary,
      reducedMotion = reducedMotion,
      modifier = modifier,
    )
  }
}

@Composable
internal fun SummaryCompleteHero(reducedMotion: Boolean, modifier: Modifier = Modifier) {
  WizardDuotoneHero(
    icon = Res.drawable.ic_ph_check_circle_duotone,
    tone = HeroTone.Success,
    reducedMotion = reducedMotion,
    modifier = modifier,
  )
}

/**
 * 对标 Apple Face ID / HyperOS 系统引导的底部安静脚注块：
 * 无卡片、无灰底药丸、无装饰图标，仅保留居中弱文字与可选行内主色操作链。
 */
@Composable
internal fun WizardFootnoteBlock(
  text: String,
  actionLabel: String? = null,
  onAction: (() -> Unit)? = null,
  modifier: Modifier = Modifier,
) {
  Column(
    modifier = modifier
      .fillMaxWidth()
      .padding(horizontal = 24.dp),
    horizontalAlignment = Alignment.CenterHorizontally,
  ) {
    Text(
      text = text,
      style = MiuixTheme.textStyles.footnote1,
      color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
      textAlign = TextAlign.Center,
      modifier = Modifier.widthIn(max = 300.dp),
    )
    if (!actionLabel.isNullOrBlank() && onAction != null) {
      Spacer(Modifier.height(4.dp))
      Text(
        text = actionLabel,
        style = MiuixTheme.textStyles.body2,
        fontWeight = FontWeight.Medium,
        color = MiuixTheme.colorScheme.primary,
        textAlign = TextAlign.Center,
        modifier = Modifier
          .clip(RoundedCornerShape(8.dp))
          .clickable(role = Role.Button, onClick = onAction)
          .padding(horizontal = 10.dp, vertical = 4.dp),
      )
    }
  }
}
