export type Locale = "zh" | "en";
export type SettingId = "lead" | "sensitivity" | "max_hold" | "hide_indicator";
export type KmpRoute = "home" | "backend" | "settings" | "whitelist" | "privacy" | "diagnostics";
export type DemoState =
  | "idle"
  | "sampling"
  | "gaze_detected"
  | "dim_fallback"
  | "backend_lsposed"
  | "backend_shizuku"
  | "backend_accessibility"
  | "scope_whitelist"
  | "scope_blacklist"
  | "diagnostics_ready";
export interface StoryStep {
  title: string;
  text: string;
  route: KmpRoute;
  state: DemoState;
  effect: "none" | "camera-pulse" | "screen-glow" | "screen-dim";
}
export interface SiteContent {
  locale: Locale;
  title: string;
  description: string;
  /** 分享卡片图片（public/og/og-<locale>.png，1200×630）的替代文本。 */
  ogImageAlt: string;
  nav: string[];
  download: string;
  source: string;
  /** 主题切换按钮：label 为可访问名称前缀，其余为三种偏好的名称。 */
  theme: { label: string; system: string; light: string; dark: string };
  menu: string;
  hero: { title: string[]; subtitle: string; facts: string[]; explore: string };
  story: { title: string; intro: string; steps: StoryStep[] };
  backends: {
    title: string;
    intro: string;
    items: {
      id: "lsposed" | "shizuku" | "accessibility";
      name: string;
      tag: string;
      text: string;
      requirement: string;
    }[];
  };
  whitelist: {
    title: string;
    text: string;
    scopeLabel: string;
    modes: { id: "whitelist" | "blacklist"; label: string; summary: string }[];
    notes: string[];
  };
  /** 设置区：机外刻度与内屏演示同步显示当前取值，并呈现其余实机保护能力。 */
  settings: {
    title: string;
    text: string;
    items: { id: SettingId; label: string; detail: string }[];
    extras: { label: string; detail: string }[];
    /** 取值文案；seconds 与 minutes 中的 {n} 替换为数值。 */
    values: { seconds: string; minutes: string; standard: string; loose: string; on: string; off: string };
  };
  /** 一键运行诊断区（v1.2.0）：联动 KMP DiagnosticsScreen 实况演示。 */
  diagnostics: {
    title: string;
    text: string;
    items: { label: string; detail: string }[];
  };
  privacy: { title: string; text: string; labels: string[]; permission: string };
  start: { title: string; steps: { title: string; text: string }[] };
  faq: {
    title: string;
    items: { question: string; answer: string; compareBackends?: true }[];
    backendLabels: Record<"tier" | "requirements" | "strengths" | "limitations", string>;
  };
  footer: {
    title: string;
    text: string;
    docs: string;
    license: string;
    openSource: string;
    navTitle: string;
    linksTitle: string;
  };
  changelog: {
    nav: string;
    title: string;
    description: string;
    heading: string;
    intro: string;
    backHome: string;
    githubReleases: string;
    releaseTagLabel: string;
    latestBadge: string;
    setupTitle: string;
    emptyNotice: string;
  };
  roadmap: {
    heading: string;
    title: string;
    description: string;
    intro: string;
    pageNav: string;
    releasedTitle: string;
    plannedTitle: string;
    plannedIntro: string;
    releaseNotes: string;
    historyTitle: string;
    allReleases: string;
    featured: { title: string; text: string; screenshotAlt: string };
    planned: { title: string; text: string }[];
    historyAlt: { settings: string; apps: string };
    history: { version: string; title: string; text: string }[];
  };
  compatibility: {
    feedbackCta: string;
    feedbackNote: string;
    backendGuide: string;
    legendTitle: string;
    devicesTitle: string;
    devicesSubtitle: string;
    filterStatusLabel: string;
    filterBackendLabel: string;
    filterAll: string;
    emptyFilterResult: string;
    visibleCountTemplate: string;
    tableHeaders: {
      rom: string;
      android: string;
      version: string;
      backend: string;
      testedAt: string;
    };
    romGuidesTitle: string;
    romGuidesSubtitle: string;
    limitationsTitle: string;
    limitationsSubtitle: string;
    limitationWorkaroundLabel: string;
  };
  demo: string;
  loading: string;
  error: string;
  retry: string;
  status: Record<DemoState, string>;
  /** 首屏替代「准备就绪」，按主要输入方式说明如何操作内屏。 */
  hint: { touch: string; mouse: string };
  /** 工作流标题处内屏自动浏览时手机下方的说明。 */
  tour: string;
  /** 页面结构里的零散短文案：无障碍标签与语言切换。 */
  ui: {
    skip: string;
    tagline: string;
    switchLanguage: string;
    languageShort: string;
    languageName: string;
  };
}
