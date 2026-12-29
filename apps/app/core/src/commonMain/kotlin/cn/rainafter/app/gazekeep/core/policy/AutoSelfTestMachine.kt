package cn.rainafter.app.gazekeep.core.policy

import cn.rainafter.app.gazekeep.core.engine.AbortReason
import cn.rainafter.app.gazekeep.core.model.Attention
import cn.rainafter.app.gazekeep.core.model.FrameVerdict

/** 自动双段相机检测阶段。 */
enum class AutoCameraPhase {
  Idle,
  CheckingLooking,
  TransitionBuffer,
  CheckingAway,
  Passed,
  Blocked,
  Exhausted,
}

/** 明确阻塞原因：出现时第 1 窗即刻停止，不消耗后续重试预算。 */
enum class CameraBlockReason {
  PermissionDenied,
  CameraInUse,
  CameraDisabled,
  CameraUnavailable,
  SaveFailed,
}

/** 未命中时的简短可行动提示；无法确认原因时只提示调整姿势，不猜测。 */
enum class CameraHintReason {
  TooDark,
  MultipleFaces,
  FaceTooSmall,
  EyesClosed,
  StillLooking,
  AdjustPose,
}

/** 单次检测窗口输入（纯值类型，便于核心层无平台依赖单测）。 */
data class CameraWindowSample(
  val completed: Boolean,
  val attention: Attention,
  val frames: List<FrameVerdict> = emptyList(),
  val abortReason: AbortReason? = null,
)

data class AutoSelfTestSnapshot(
  val phase: AutoCameraPhase = AutoCameraPhase.Idle,
  val lookingPassed: Boolean = false,
  val awayPassed: Boolean = false,
  val running: Boolean = false,
  val windowAttempt: Int = 0,
  val hint: CameraHintReason? = null,
  val blockReason: CameraBlockReason? = null,
  val lastAttention: Attention? = null,
  val consecutiveHintReason: CameraHintReason? = null,
  val consecutiveHintCount: Int = 0,
) {
  val complete: Boolean
    get() = lookingPassed && awayPassed && phase == AutoCameraPhase.Passed
}

/**
 * 统一向导自动双段相机检测纯状态机（ADR-1 & ADR-2）：
 * - 授权绝不自动开始，仅在用户主动触发 [start] 后运行；
 * - 第 1 段识别到 [Attention.Looking] 自动进入姿势切换缓冲，不要求再点按钮；
 * - 第 2 段沿用生产规则（HeadTurned/NoFace/FaceTooSmall/EyesClosed 均投票为 Away），
 *   TooDark/MultipleFaces/ClassifierError 与任何 Aborted 绝不视作移开；
 * - 明确阻塞（权限撤销、相机占用、禁用）第 1 窗即停；
 * - 第 2 段耗尽预算时保留本次已通过的第 1 段供「重试这一步」。
 */
object AutoSelfTestMachine {
  const val WINDOW_TIMEOUT_MS: Long = 1_600L
  const val MAX_WINDOWS_PER_STAGE: Int = 3
  const val STAGE_BUDGET_MS: Long = 8_000L
  const val CONTINUOUS_STAGE_BUDGET_MS: Long = 12_000L
  const val TRANSITION_BUFFER_MS: Long = 1_600L
  const val WINDOW_RETRY_GAP_MS: Long = 350L

  fun start(current: AutoSelfTestSnapshot): AutoSelfTestSnapshot {
    if (current.complete) return current
    val nextPhase = if (current.lookingPassed) {
      AutoCameraPhase.CheckingAway
    } else {
      AutoCameraPhase.CheckingLooking
    }
    return current.copy(
      phase = nextPhase,
      running = true,
      windowAttempt = 0,
      hint = null,
      blockReason = null,
      lastAttention = null,
      consecutiveHintReason = null,
      consecutiveHintCount = 0,
    )
  }

  fun enterAwayAfterBuffer(current: AutoSelfTestSnapshot): AutoSelfTestSnapshot {
    if (current.phase != AutoCameraPhase.TransitionBuffer || !current.lookingPassed) return current
    return current.copy(
      phase = AutoCameraPhase.CheckingAway,
      running = true,
      windowAttempt = 0,
      hint = null,
      blockReason = null,
      consecutiveHintReason = null,
      consecutiveHintCount = 0,
    )
  }

  fun markBlocked(current: AutoSelfTestSnapshot, reason: CameraBlockReason): AutoSelfTestSnapshot = current.copy(
    phase = AutoCameraPhase.Blocked,
    running = false,
    blockReason = reason,
    hint = null,
  )

  fun markSaveFailed(current: AutoSelfTestSnapshot): AutoSelfTestSnapshot = current.copy(
    phase = AutoCameraPhase.Blocked,
    awayPassed = false,
    running = false,
    blockReason = CameraBlockReason.SaveFailed,
  )

  fun markAlreadyPassed(): AutoSelfTestSnapshot = AutoSelfTestSnapshot(
    phase = AutoCameraPhase.Passed,
    lookingPassed = true,
    awayPassed = true,
    running = false,
  )

  fun cancel(current: AutoSelfTestSnapshot, resetUnfinished: Boolean): AutoSelfTestSnapshot {
    if (current.complete) return current.copy(running = false)
    if (resetUnfinished) return AutoSelfTestSnapshot()
    return current.copy(
      phase = AutoCameraPhase.Idle,
      running = false,
      windowAttempt = 0,
      hint = null,
      blockReason = null,
      consecutiveHintReason = null,
      consecutiveHintCount = 0,
    )
  }

  fun onWindowSample(
    current: AutoSelfTestSnapshot,
    sample: CameraWindowSample,
    stageElapsedMs: Long,
    maxWindows: Int = MAX_WINDOWS_PER_STAGE,
    stageBudgetMs: Long = STAGE_BUDGET_MS,
  ): AutoSelfTestSnapshot {
    if (!current.running) return current
    val explicitBlock = mapAbortToBlock(sample.abortReason)
    if (explicitBlock != null) {
      return markBlocked(current.copy(lastAttention = Attention.Unknown), explicitBlock)
    }
    val frameReasons = sample.frames.filterIsInstance<FrameVerdict.NotLooking>().map { it.reason }
    if (sample.attention == Attention.Unknown &&
      FrameVerdict.Reason.ClassifierError in frameReasons &&
      FrameVerdict.Reason.TooDark !in frameReasons &&
      FrameVerdict.Reason.MultipleFaces !in frameReasons
    ) {
      return markBlocked(current.copy(lastAttention = Attention.Unknown), CameraBlockReason.CameraUnavailable)
    }

    return when (current.phase) {
      AutoCameraPhase.CheckingLooking -> handleLookingWindow(current, sample, stageElapsedMs, maxWindows, stageBudgetMs)
      AutoCameraPhase.CheckingAway -> handleAwayWindow(current, sample, stageElapsedMs, maxWindows, stageBudgetMs)
      else -> current
    }
  }

  private fun handleLookingWindow(
    current: AutoSelfTestSnapshot,
    sample: CameraWindowSample,
    stageElapsedMs: Long,
    maxWindows: Int,
    stageBudgetMs: Long,
  ): AutoSelfTestSnapshot {
    if (sample.completed && sample.attention == Attention.Looking) {
      return current.copy(
        phase = AutoCameraPhase.TransitionBuffer,
        lookingPassed = true,
        running = true,
        windowAttempt = 0,
        hint = null,
        blockReason = null,
        lastAttention = Attention.Looking,
        consecutiveHintReason = null,
        consecutiveHintCount = 0,
      )
    }
    val reason = resolveMissHint(isAwayStage = false, sample = sample)
    return recordMiss(current, sample, reason, stageElapsedMs, maxWindows, stageBudgetMs)
  }

  private fun handleAwayWindow(
    current: AutoSelfTestSnapshot,
    sample: CameraWindowSample,
    stageElapsedMs: Long,
    maxWindows: Int,
    stageBudgetMs: Long,
  ): AutoSelfTestSnapshot {
    // ADR-1：仅完整采样且生产投票明确返回 Away 才通过第 2 段；Unknown/TooDark/MultipleFaces/Aborted 绝不通过。
    if (sample.completed && sample.attention == Attention.Away) {
      return current.copy(
        phase = AutoCameraPhase.Passed,
        lookingPassed = true,
        awayPassed = true,
        running = false,
        hint = null,
        blockReason = null,
        lastAttention = Attention.Away,
        consecutiveHintReason = null,
        consecutiveHintCount = 0,
      )
    }
    val reason = resolveMissHint(isAwayStage = true, sample = sample)
    return recordMiss(current, sample, reason, stageElapsedMs, maxWindows, stageBudgetMs)
  }

  private fun recordMiss(
    current: AutoSelfTestSnapshot,
    sample: CameraWindowSample,
    missReason: CameraHintReason,
    stageElapsedMs: Long,
    maxWindows: Int,
    stageBudgetMs: Long,
  ): AutoSelfTestSnapshot {
    val nextAttempt = current.windowAttempt + 1
    val nextCount = if (current.consecutiveHintReason == missReason) current.consecutiveHintCount + 1 else 1
    val nextHint = when {
      nextCount >= 2 -> missReason
      sample.completed && current.consecutiveHintReason != null && current.consecutiveHintReason != missReason -> null
      else -> current.hint
    }
    val exhausted = nextAttempt >= maxWindows || stageElapsedMs >= stageBudgetMs
    return current.copy(
      phase = if (exhausted) AutoCameraPhase.Exhausted else current.phase,
      running = !exhausted,
      windowAttempt = nextAttempt,
      hint = if (exhausted) nextHint ?: missReason else nextHint,
      lastAttention = sample.attention,
      consecutiveHintReason = missReason,
      consecutiveHintCount = nextCount,
    )
  }

  private fun resolveMissHint(isAwayStage: Boolean, sample: CameraWindowSample): CameraHintReason {
    if (isAwayStage && sample.completed && sample.attention == Attention.Looking) {
      return CameraHintReason.StillLooking
    }
    val frameReasons = sample.frames.filterIsInstance<FrameVerdict.NotLooking>().map { it.reason }
    if (FrameVerdict.Reason.TooDark in frameReasons) return CameraHintReason.TooDark
    if (FrameVerdict.Reason.MultipleFaces in frameReasons) return CameraHintReason.MultipleFaces
    if (!isAwayStage && FrameVerdict.Reason.FaceTooSmall in frameReasons) return CameraHintReason.FaceTooSmall
    if (!isAwayStage && FrameVerdict.Reason.EyesClosed in frameReasons) return CameraHintReason.EyesClosed
    return CameraHintReason.AdjustPose
  }

  private fun mapAbortToBlock(abortReason: AbortReason?): CameraBlockReason? = when (abortReason) {
    AbortReason.PermissionLost -> CameraBlockReason.PermissionDenied
    AbortReason.CameraInUse -> CameraBlockReason.CameraInUse
    AbortReason.CameraDisabled -> CameraBlockReason.CameraDisabled
    AbortReason.Error -> CameraBlockReason.CameraUnavailable
    else -> null
  }
}
