import type { Locale } from "../../i18n/content";

export type CompatibilityStatus = "verified" | "partial" | "theoretical" | "known-limitation" | "unsupported";

export interface LocalizedText {
  zh: string;
  en: string;
}

export interface CompatibilityStatusMeta {
  id: CompatibilityStatus;
  label: LocalizedText;
  description: LocalizedText;
}

export interface DeviceCompatibilityRecord {
  id: string;
  deviceModel: string | LocalizedText;
  rom: string | LocalizedText;
  androidVersion: string | LocalizedText;
  gazeKeepVersion: string | LocalizedText;
  backend: string;
  testedAt: string | LocalizedText;
  status: CompatibilityStatus;
  summary: LocalizedText;
  notes?: LocalizedText;
}

export interface BackendCompatibilityItem {
  id: "lsposed" | "shizuku" | "accessibility";
  name: LocalizedText;
  tier: LocalizedText;
  requirements: LocalizedText;
  strengths: LocalizedText;
  limitations: LocalizedText;
}

export interface RomBackgroundGuide {
  id: string;
  family: LocalizedText;
  status: CompatibilityStatus;
  navigationMode: LocalizedText;
  steps: LocalizedText;
}

export interface KnownLimitationItem {
  id: string;
  status: Extract<CompatibilityStatus, "known-limitation" | "unsupported">;
  title: LocalizedText;
  detail: LocalizedText;
  workaround: LocalizedText;
}

export const COMPATIBILITY_STATUS_META: readonly CompatibilityStatusMeta[] = [
  {
    id: "verified",
    label: { zh: "已验证", en: "Verified" },
    description: {
      zh: "已在对应真机上完整实测通过核心保亮、熄屏兜底、门控与配置持久化流程。",
      en: "End-to-end keep-awake, timeout sleep fallback, gates, and settings persistence verified on physical hardware.",
    },
  },
  {
    id: "partial",
    label: { zh: "部分验证", en: "Partial" },
    description: {
      zh: "已完成模拟器自动化、局部后端或特定场景实测，仍缺少完整真机硬件或长时续航验证。",
      en: "Verified in emulator automation, specific backends, or targeted flows, pending full physical hardware coverage.",
    },
  },
  {
    id: "theoretical",
    label: { zh: "理论支持", en: "Theoretical" },
    description: {
      zh: "满足 Android 8.0+ 与公开 API 前提，但尚未取得对应真机实测记录，欢迎附带机型、ROM 与后端信息提交反馈。",
      en: "Meets Android 8.0+ and public API prerequisites, awaiting physical-device verification reports.",
    },
  },
  {
    id: "known-limitation",
    label: { zh: "已知限制", en: "Known Limitation" },
    description: {
      zh: "受 ROM 省电机制、硬件传感器或 Android 系统边界约束，存在明确的行为限制或需额外配置。",
      en: "Subject to explicit ROM power-policy, hardware sensor, or Android framework constraints.",
    },
  },
  {
    id: "unsupported",
    label: { zh: "不支持", en: "Unsupported" },
    description: {
      zh: "低于最低运行要求或框架版本不兼容，不在支持范围内。",
      en: "Below minimum platform or framework requirements and unsupported.",
    },
  },
] as const;

const pendingAndroidVersion = { zh: "Android 8.0+ (待实机确认)", en: "Android 8.0+ (pending device testing)" };
const pendingBuild = { zh: "待实机验证", en: "Pending device testing" };
const pendingTestDate = { zh: "待实机测试", en: "Pending" };

export const COMPATIBILITY_DEVICES: readonly DeviceCompatibilityRecord[] = [
  {
    id: "xiaomi-12-pro-dimensity-hyperos2",
    deviceModel: "Xiaomi 12 Pro Dimensity (2207122MC)",
    rom: "HyperOS 2 (OS2.0.6.0.ULGCNXM)",
    androidVersion: "Android 14 (API 34)",
    gazeKeepVersion: "v1.1.8",
    backend: "LSPosed 2.2.1 (API 102) / Shizuku / Accessibility",
    testedAt: "2026-11-28",
    status: "verified",
    summary: {
      zh: "LSPosed、Shizuku 与无障碍三后端全闭环实测通过；稳态单帧快判约 454 ms，MaxHold、充电豁免与倒扣开关均已实证。",
      en: "All three backends verified end-to-end; ~454 ms steady-state single-frame fast path, MaxHold sleep, charging exemption, and face-down toggle confirmed.",
    },
    notes: {
      zh: "需将省电策略设为「无限制」以防打开系统相机后被 HyperOS 智能省电冻结；Elliptic 超声波接近传感器需 1000 ms 窗口。",
      en: "Requires MIUI battery saver set to Unrestricted to avoid camera-freeze; Elliptic ultrasonic proximity sensor needs the 1000 ms sensor window.",
    },
  },
  {
    id: "pixel-8-api35-emulator",
    deviceModel: "Pixel_8_API_35 (Android Emulator, x86_64)",
    rom: "AOSP Android 15 (API 35)",
    androidVersion: "Android 15 (API 35)",
    gazeKeepVersion: "v1.1.8",
    backend: "Accessibility / Shizuku",
    testedAt: "2026-11-28",
    status: "partial",
    summary: {
      zh: "自动化 UiAutomator E2E（5/5）与 Android 15 DocumentsUI SAF 备份往返通过；模拟器无真实前摄注视与耗电实测。",
      en: "Automated UiAutomator E2E (5/5) and Android 15 DocumentsUI SAF backup round-trip passed; emulator lacks physical gaze and power validation.",
    },
  },
  {
    id: "coloros-oplus",
    deviceModel: { zh: "OPPO / OnePlus / realme 设备", en: "OPPO / OnePlus / realme devices" },
    rom: "ColorOS",
    androidVersion: pendingAndroidVersion,
    gazeKeepVersion: pendingBuild,
    backend: "Auto / Shizuku / Accessibility / LSPosed",
    testedAt: pendingTestDate,
    status: "theoretical",
    summary: {
      zh: "理论上支持全部三种后端与「应用信息」后台策略引导，尚无真机实测样本。",
      en: "Theoretically supports all three backends and App Info background policy guidance; awaiting real-device reports.",
    },
  },
  {
    id: "originos-vivo",
    deviceModel: { zh: "vivo / iQOO 设备", en: "vivo / iQOO devices" },
    rom: "OriginOS",
    androidVersion: pendingAndroidVersion,
    gazeKeepVersion: pendingBuild,
    backend: "Auto / Shizuku / Accessibility / LSPosed",
    testedAt: pendingTestDate,
    status: "theoretical",
    summary: {
      zh: "理论上支持三种后端，需在系统电池设置允许后台高耗电；尚无真机实测样本。",
      en: "Theoretically supported with high background power usage allowed; awaiting real-device reports.",
    },
  },
  {
    id: "oneui-samsung",
    deviceModel: { zh: "Samsung Galaxy 设备", en: "Samsung Galaxy devices" },
    rom: "One UI",
    androidVersion: pendingAndroidVersion,
    gazeKeepVersion: pendingBuild,
    backend: "Auto / Shizuku / Accessibility / LSPosed",
    testedAt: pendingTestDate,
    status: "theoretical",
    summary: {
      zh: "理论上支持三种后端，需将应用电池设为「不受限制」；尚无真机实测样本。",
      en: "Theoretically supported with battery set to Unrestricted; awaiting real-device reports.",
    },
  },
  {
    id: "harmony-magicos",
    deviceModel: { zh: "Huawei / Honor 设备", en: "Huawei / Honor devices" },
    rom: "HarmonyOS / MagicOS",
    androidVersion: pendingAndroidVersion,
    gazeKeepVersion: pendingBuild,
    backend: "Shizuku / Accessibility",
    testedAt: pendingTestDate,
    status: "theoretical",
    summary: {
      zh: "理论上支持 Shizuku 与无障碍后端，需将应用启动管理改为手动并允许后台活动；尚无真机实测样本。",
      en: "Theoretically supports Shizuku and Accessibility with manual app launch management; awaiting real-device reports.",
    },
  },
  {
    id: "aosp-lineage-pixel",
    deviceModel: { zh: "Pixel / AOSP / LineageOS 真机", en: "Pixel / AOSP / LineageOS devices" },
    rom: "AOSP / LineageOS",
    androidVersion: pendingAndroidVersion,
    gazeKeepVersion: pendingBuild,
    backend: "Auto / Shizuku / Accessibility / LSPosed",
    testedAt: pendingTestDate,
    status: "theoretical",
    summary: {
      zh: "理论支持；其中 Android 15 模拟器已完成 UI 与 SAF 自动化测试，真机相机与长时熄屏仍待实测。",
      en: "Theoretically supported; Android 15 emulator passed UI/SAF automation, awaiting physical camera and sleep validation.",
    },
  },
  {
    id: "legacy-32bit-armeabi-v7a",
    deviceModel: { zh: "32 位老旧设备（armeabi-v7a）", en: "Legacy 32-bit devices (armeabi-v7a)" },
    rom: { zh: "多厂商旧版 ROM", en: "Legacy OEM ROMs" },
    androidVersion: "Android 8.0+",
    gazeKeepVersion: pendingBuild,
    backend: "Accessibility / Shizuku",
    testedAt: pendingTestDate,
    status: "theoretical",
    summary: {
      zh: "提供独立 armeabi-v7a 与 universal 安装包，目前缺少 32 位真机硬件验证。",
      en: "Dedicated armeabi-v7a and universal APKs are built, pending verification on 32-bit physical hardware.",
    },
  },
  {
    id: "unsupported-legacy-platform",
    deviceModel: { zh: "Android 7.1 及以下 / LSPosed API 100", en: "Android 7.1 and earlier / LSPosed API 100" },
    rom: { zh: "API < 26 或旧版 Xposed API 100", en: "API < 26 or legacy Xposed API 100" },
    androidVersion: "Android <= 7.1 (API <= 25)",
    gazeKeepVersion: { zh: "不支持", en: "Unsupported" },
    backend: "N/A",
    testedAt: { zh: "规格限制", en: "Platform requirement" },
    status: "unsupported",
    summary: {
      zh: "应用最低系统版本为 Android 8.0 (API 26)；LSPosed 现代入口要求 API 102（旧入口支持 API 93，不支持 API 100）。",
      en: "Requires Android 8.0 (API 26) or newer; modern LSPosed entry requires API 102 (legacy supports API 93; API 100 is unsupported).",
    },
  },
];

export const BACKEND_COMPATIBILITY: readonly BackendCompatibilityItem[] = [
  {
    id: "lsposed",
    name: { zh: "LSPosed（推荐 · 已 Root 设备）", en: "LSPosed (Recommended · Rooted)" },
    tier: { zh: "系统框架级联动", en: "System framework integration" },
    requirements: {
      zh: "Root 环境 + LSPosed（API >= 102 或旧版 API >= 93，不支持 API 100），勾选「系统框架」作用域并重启。",
      en: "Root + LSPosed (API >= 102 or legacy >= 93; API 100 unsupported), System Framework scope enabled, and reboot.",
    },
    strengths: {
      zh: "直接监听系统降亮与熄屏调度，时序最准、后台几乎零轮询功耗，并支持实验性隐藏自身相机状态栏绿点。",
      en: "Hooks system dim/off scheduling directly for accurate timing, near-zero polling overhead, and optional own camera-dot hiding.",
    },
    limitations: {
      zh: "更新 APK 或变更作用域后必须重启系统；若系统框架签名不匹配候选钩子，将安全跳过安装并提示不可用。",
      en: "Requires reboot after APK updates or scope changes; safely refuses to install hooks if ROM signatures mismatch.",
    },
  },
  {
    id: "shizuku",
    name: { zh: "Shizuku（推荐 · 免 Root 设备）", en: "Shizuku (Recommended · Non-Root)" },
    tier: { zh: "Shell / ADB 授权桥接", en: "Shell / ADB bridge" },
    requirements: {
      zh: "通过无线调试或电脑 ADB 启动 Shizuku，并在 GazeKeep 中授予 Shizuku 权限。",
      en: "Start Shizuku via Wireless Debugging or ADB and grant GazeKeep permission.",
    },
    strengths: {
      zh: "无需解锁 Bootloader；通过 `dumpsys power` 与前台活动解析实现可靠识别，支持无权限的临时超时退路与断电恢复保护。",
      en: "No bootloader unlock needed; accurate foreground activity resolution and protected temporary-timeout fallback with boot restore.",
    },
    limitations: {
      zh: "设备重启后需重新启动 Shizuku 服务；部分厂商隐藏了 `userActivity` 权限时会自动切换为临时超时退路写回模式。",
      en: "Shizuku must be restarted after reboot; falls back to guarded screen_off_timeout writes if shell userActivity is denied.",
    },
  },
  {
    id: "accessibility",
    name: { zh: "无障碍服务（零门槛 · 开箱即用）", en: "Accessibility (Zero Barrier)" },
    tier: { zh: "系统无障碍窗口持有", en: "Accessibility Hold window" },
    requirements: {
      zh: "在系统「设置 → 无障碍」启用 GazeKeep；Android 13+ 侧载包需先在「应用信息」右上角允许受限制的设置。",
      en: "Enable GazeKeep in Accessibility settings; on Android 13+, first allow restricted settings from App Info.",
    },
    strengths: {
      zh: '无需 Root 或 ADB，适合备用机、平板或长辈设备；固定声明 `canRetrieveWindowContent="false"`，不读取任何屏幕内容。',
      en: 'No root or ADB required; declares canRetrieveWindowContent="false" so screen content is never readable.',
    },
    limitations: {
      zh: "通过挂载不可见窗口保亮（无替代时在 MaxHold 必须摘除并熄屏）；受包可见性限制，无桌面入口的全屏系统页沿用上一应用包名。",
      en: "Holds screen awake via an invisible window (force-removed at MaxHold); non-launcher full-screen pages inherit the previous app package.",
    },
  },
];

export const ROM_BACKGROUND_GUIDES: readonly RomBackgroundGuide[] = [
  {
    id: "xiaomi-hyperos",
    family: { zh: "Xiaomi / Redmi / POCO / HyperOS / MIUI", en: "Xiaomi / Redmi / POCO / HyperOS / MIUI" },
    status: "verified",
    navigationMode: { zh: "设置页直达省电策略", en: "Direct battery saver shortcut" },
    steps: {
      zh: "在「设置 → 后台运行」直达 MIUI 省电策略并改为「无限制」（修改时系统会强制停止应用一次，改完重开即可）。已实测确认「忽略电池优化」无法防止相机使用后被冻结。",
      en: "Open Settings → Background operation and set Battery saver to Unrestricted (changing this force-stops the app once; reopen afterward). Ignoring battery optimization alone is insufficient on HyperOS.",
    },
  },
  {
    id: "coloros",
    family: { zh: "OPPO / OnePlus / realme（ColorOS）", en: "OPPO / OnePlus / realme (ColorOS)" },
    status: "theoretical",
    navigationMode: { zh: "引导至系统「应用信息」", en: "Guided via system App Info" },
    steps: {
      zh: "点击「设置 → 后台运行」打开系统应用信息 → 耗电管理，开启「允许后台行为」与「允许自启动」，并在多任务界面加锁。",
      en: "Tap Settings → Background operation to open App Info → Battery usage, enable Allow background activity and Auto-launch, and lock in Recents.",
    },
  },
  {
    id: "originos",
    family: { zh: "vivo / iQOO（OriginOS）", en: "vivo / iQOO (OriginOS)" },
    status: "theoretical",
    navigationMode: { zh: "引导至系统「应用信息」", en: "Guided via system App Info" },
    steps: {
      zh: "打开系统应用信息 → 电池 / 耗电管理，选择「允许后台高耗电」，并在后台任务栏加锁。",
      en: "Open App Info → Battery usage, allow high background power consumption, and lock GazeKeep in Recents.",
    },
  },
  {
    id: "oneui",
    family: { zh: "Samsung（One UI）", en: "Samsung (One UI)" },
    status: "theoretical",
    navigationMode: { zh: "引导至系统「应用信息」", en: "Guided via system App Info" },
    steps: {
      zh: "打开系统应用信息 → 电池，设置为「不受限制」，避免系统将 GazeKeep 纳入深度休眠列表。",
      en: "Open App Info → Battery and select Unrestricted so One UI does not put GazeKeep into deep sleep.",
    },
  },
  {
    id: "harmony-magicos",
    family: { zh: "Huawei / Honor（HarmonyOS / MagicOS）", en: "Huawei / Honor (HarmonyOS / MagicOS)" },
    status: "theoretical",
    navigationMode: { zh: "引导至系统「应用信息」", en: "Guided via system App Info" },
    steps: {
      zh: "在应用启动管理中关闭自动管理，改为手动并同时开启「允许自启动」与「允许后台活动」。",
      en: "Switch App launch from automatic to manual and enable both Auto-launch and Run in background.",
    },
  },
];

export const KNOWN_LIMITATIONS: readonly KnownLimitationItem[] = [
  {
    id: "xiaomi-camera-freeze",
    status: "known-limitation",
    title: {
      zh: "小米 / HyperOS 打开系统相机后后台被冻结",
      en: "HyperOS freezes background service after using system Camera",
    },
    detail: {
      zh: "HyperOS 默认「智能」省电会在打开系统相机时冻结后台进程，且退出相机后不会主动解冻，普通「忽略电池优化」对此无效。",
      en: "HyperOS Smart battery mode freezes background apps when the system Camera opens and does not unfreeze them afterward; standard battery optimization exemptions do not help.",
    },
    workaround: {
      zh: "必须将省电策略设为「无限制」；若仍被杀，进入「运行诊断」可一键识别异常停止并跳转后台策略页。",
      en: "Set MIUI battery saver to Unrestricted; Diagnostics highlights unexpected stops and links directly to the policy page.",
    },
  },
  {
    id: "a11y-foreground-inheritance",
    status: "known-limitation",
    title: {
      zh: "无障碍后端在无桌面入口全屏页的包名继承",
      en: "Accessibility foreground inheritance on non-launcher pages",
    },
    detail: {
      zh: "为杜绝 `QUERY_ALL_PACKAGES` 权限并防止悬浮窗劫持黑名单，无障碍后端仅接收能解析为启动器 Activity 的窗口事件；从桌面应用跳转到系统设置二级全屏页时可能沿用上一包名。",
      en: "To avoid QUERY_ALL_PACKAGES and overlay spoofing, Accessibility only accepts launcher-resolvable Activity events; non-launcher system subpages may keep the previous app's package name.",
    },
    workaround: {
      zh: "对全屏子页面范围准确性要求极高时，建议改用 LSPosed 或 Shizuku 后端。",
      en: "Use LSPosed or Shizuku if strict package isolation across non-launcher subpages is required.",
    },
  },
  {
    id: "elliptic-proximity-latency",
    status: "known-limitation",
    title: { zh: "Elliptic 超声波接近传感器首报延迟", en: "Elliptic ultrasonic proximity sensor initial latency" },
    detail: {
      zh: "部分机型（如 Xiaomi 12 Pro）的超声波接近传感器注册后约 0.56 秒才首次上报，过短的传感器窗口会导致接近状态缺失。",
      en: "Ultrasonic proximity sensors on devices like Xiaomi 12 Pro take ~0.56 s for the first event after registration.",
    },
    workaround: {
      zh: "GazeKeep 已在架构层锁定 1000 ms 按需短窗，读齐即关，兼顾准确性与零常驻功耗。",
      en: "GazeKeep uses a fixed 1000 ms on-demand sensor window and unregisters immediately once readings arrive.",
    },
  },
  {
    id: "android13-restricted-settings",
    status: "known-limitation",
    title: {
      zh: "Android 13+ 侧载安装无障碍开关置灰",
      en: "Accessibility toggle restricted for sideloaded APKs (Android 13+)",
    },
    detail: {
      zh: "Android 13 起系统默认限制非应用商店安装的 APK 直接启用无障碍服务。",
      en: "Android 13+ restricts enabling Accessibility services for sideloaded APKs by default.",
    },
    workaround: {
      zh: "在应用「运行诊断」或「当前后端」点击打开系统应用信息 → 右上角菜单允许受限制的设置即可。",
      en: "Use the App Info shortcut in Diagnostics or Backend settings and select Allow restricted settings in the top-right menu.",
    },
  },
  {
    id: "xposed-api100",
    status: "unsupported",
    title: {
      zh: "不支持 LSPosed / EdXposed API 100 与 Android 7.x",
      en: "LSPosed API 100 and Android 7.x or earlier are unsupported",
    },
    detail: {
      zh: "唯一 APK 同时提供现代 API 102 与旧版 API 93 双入口，未内置 API 100 适配，且最低系统版本为 Android 8.0 (API 26)。",
      en: "The APK ships API 102 modern and API 93 legacy entries without API 100 support, and requires Android 8.0 (API 26)+.",
    },
    workaround: {
      zh: "旧版设备请使用 Android 8.0+ 与 Shizuku / 无障碍后端，或升级至支持 API 102 的 LSPosed 框架。",
      en: "Use Shizuku or Accessibility on Android 8.0+, or upgrade to an LSPosed framework supporting API 102.",
    },
  },
];

export function statusMeta(status: CompatibilityStatus): CompatibilityStatusMeta {
  return COMPATIBILITY_STATUS_META.find((item) => item.id === status) ?? COMPATIBILITY_STATUS_META[2];
}

export function pickText(text: string | LocalizedText, locale: Locale): string {
  return typeof text === "string" ? text : text[locale];
}
