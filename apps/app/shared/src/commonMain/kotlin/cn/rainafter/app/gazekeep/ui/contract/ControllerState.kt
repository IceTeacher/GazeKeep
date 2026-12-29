package cn.rainafter.app.gazekeep.ui.contract

import cn.rainafter.app.gazekeep.core.backend.BackendRecoveryRecord
import cn.rainafter.app.gazekeep.core.backend.BackendRecoveryState
import cn.rainafter.app.gazekeep.core.diagnostic.CameraAvailabilityStatus
import cn.rainafter.app.gazekeep.core.engine.DecisionRecord
import cn.rainafter.app.gazekeep.core.engine.LastOutcome
import cn.rainafter.app.gazekeep.core.model.Attention
import cn.rainafter.app.gazekeep.core.model.BackendId
import cn.rainafter.app.gazekeep.core.model.BatteryChargeActivity
import cn.rainafter.app.gazekeep.core.model.GazeConfig
import cn.rainafter.app.gazekeep.core.model.PowerConnectionState
import cn.rainafter.app.gazekeep.core.model.Readiness
import cn.rainafter.app.gazekeep.core.model.toLegacyBoolean
import cn.rainafter.app.gazekeep.core.policy.AutoCameraPhase
import cn.rainafter.app.gazekeep.core.policy.CameraBlockReason
import cn.rainafter.app.gazekeep.core.policy.CameraHintReason
import cn.rainafter.app.gazekeep.core.policy.LiveVerifyState

enum class AppListLoadState { NotLoaded, Loading, Loaded, Failed }

enum class UiNotice { NeedsCamera, NeedsSelfTest, NeedsBackend, EmptyScope, SaveFailed, RefreshDegraded }
enum class ConfigBackupFeedback {
  Exported,
  ExportTooLarge,
  ExportFailed,
  Imported,
  ImportInvalid,
  ImportTooLarge,
  ImportFailed,
}
data class ConfigBackupNotice(val feedback: ConfigBackupFeedback, val token: Long)
enum class SelfTestStep { Looking, Away, Complete }
enum class LogLevel(val badge: String, val priority: Int) {
  Verbose("V", 2),
  Debug("D", 3),
  Info("I", 4),
  Warning("W", 5),
  Error("E", 6),
  Fatal("F", 7),
}

data class LogEntry(
  val id: String,
  val timestampMs: Long,
  val level: LogLevel,
  val tag: String,
  val source: String,
  val target: String,
  val message: String,
)

data class SelfTestState(
  val step: SelfTestStep = SelfTestStep.Looking,
  val phase: AutoCameraPhase = AutoCameraPhase.Idle,
  val lookingPassed: Boolean = false,
  val awayPassed: Boolean = false,
  val running: Boolean = false,
  val windowAttempt: Int = 0,
  val hint: CameraHintReason? = null,
  val blockReason: CameraBlockReason? = null,
  val attention: Attention? = null,
  val lastStepFailed: Boolean = false,
)

/** 启动器可见应用；[isSystem] 只用于应用列表默认隐藏，不影响生效范围。 */
data class AppEntry(val packageName: String, val label: String, val isSystem: Boolean = false)
data class SystemInfo(
  val appVersion: String = "v1.0.0",
  val androidVersion: String = "-",
  val deviceModel: String = "-",
  val systemFingerprint: String = "-",
)
data class DiagnosticsSnapshot(
  val cameraAvailability: CameraAvailabilityStatus = CameraAvailabilityStatus.Unknown,
  val batteryPercent: Int? = null,
  val powerConnection: PowerConnectionState = PowerConnectionState.Unknown,
  val chargeActivity: BatteryChargeActivity = BatteryChargeActivity.Unknown,
  val powerSaveMode: Boolean? = null,
) {
  val isCharging: Boolean?
    get() = powerConnection.toLegacyBoolean()
}

data class ControllerState(
  val loaded: Boolean = false,
  val readinessFresh: Boolean = true,
  val refreshFailed: Boolean = false,
  val config: GazeConfig = GazeConfig(),
  val selfTestPassed: Boolean = false,
  val cameraGranted: Boolean = false,
  val backends: Map<BackendId, Readiness> = emptyMap(),
  val hideCameraIndicatorReady: Boolean = false,
  val activeBackend: BackendId? = null,
  val serviceRunning: Boolean = false,
  val lastDecision: Attention? = null,
  val lastOutcome: LastOutcome? = null,
  val lastRecord: DecisionRecord? = null,
  val lastRecovery: BackendRecoveryRecord? = null,
  val recoveryStates: Map<BackendId, BackendRecoveryState> = emptyMap(),
  val unexpectedStopDetected: Boolean = false,
  val diagnostics: DiagnosticsSnapshot = DiagnosticsSnapshot(),
  val liveVerify: LiveVerifyState = LiveVerifyState(),
  val selfPackageName: String = "cn.rainafter.app.gazekeep",
  val notice: UiNotice? = null,
  val backupNotice: ConfigBackupNotice? = null,
  val apps: List<AppEntry> = emptyList(),
  val appsLoadState: AppListLoadState = AppListLoadState.NotLoaded,
  val logs: List<LogEntry> = emptyList(),
  val systemInfo: SystemInfo = SystemInfo(),
  val thirdPartyNotices: String = "",
)
