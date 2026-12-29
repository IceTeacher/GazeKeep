import type { SiteContent } from "./content";
export const en = {
  locale: "en",
  title: "GazeKeep - Keep the light while you look",
  description:
    "Offline gaze-based screen keeping for Android. Samples briefly near timeout, extends sleep while you look, and rests normally whenever uncertain.",
  ogImageAlt: "GazeKeep hero: Keep the light while you look, alongside a phone running the live GazeKeep interface",
  nav: ["How it works", "Backends", "Privacy", "FAQ"],
  download: "Download APK",
  source: "View source",
  theme: { label: "Change theme", system: "System", light: "Light", dark: "Dark" },
  menu: "Navigation menu",
  hero: {
    title: ["Keep the light", "while you look."],
    subtitle:
      "On-device gaze detection for Android.\nSamples the front camera briefly near timeout, entirely offline with no internet permission.",
    facts: ["On-device inference", "No internet permission", "0.6–0.9 s brief check"],
    explore: "See how it works",
  },
  story: {
    title: "Only when\nthe screen fades.",
    intro: "Idle until the display is about to dim. One short check, then the camera closes.",
    steps: [
      {
        title: "Just before dim, one brief glance.",
        text: "Near screen timeout, GazeKeep verifies proximity, ambient light and orientation first, then captures 1–3 front-camera frames and closes the camera immediately.",
        route: "home",
        state: "sampling",
        effect: "camera-pulse",
      },
      {
        title: "Still facing the page, light stays.",
        text: "A confirmed single forward gaze extends the system timeout once. Long articles, manuals and recipes stay readable without another tap.",
        route: "privacy",
        state: "gaze_detected",
        effect: "screen-glow",
      },
      {
        title: "When unclear, let it rest.",
        text: "Dark rooms, turned heads, multiple faces or a busy camera all defer to Android's normal timeout. Sleep is always the safe default.",
        route: "privacy",
        state: "dim_fallback",
        effect: "screen-dim",
      },
    ],
  },
  backends: {
    title: "Three backends.\nOne quiet habit.",
    intro:
      "Automatic mode picks the highest ready tier across LSPosed, Shizuku and Accessibility, with disconnect alerts and recovery.",
    items: [
      {
        id: "lsposed",
        name: "LSPosed",
        tag: "System framework",
        text: "Hooks system screen-timeout timing directly for exact foreground matching and timeout extension.",
        requirement: "Requires Root, LSPosed and System Framework scope",
      },
      {
        id: "shizuku",
        name: "Shizuku",
        tag: "No root",
        text: "Connects through authorized Shizuku services for precise control via wireless debugging.",
        requirement: "Requires running Shizuku with permission granted",
      },
      {
        id: "accessibility",
        name: "Accessibility",
        tag: "Standard Android",
        text: "Enables directly in system Accessibility settings without root or ADB tools.",
        requirement: "Requires enabling the accessibility service",
      },
    ],
  },
  whitelist: {
    title: "Awake only\nwhere you read.",
    text: "Starts in Whitelist only with an empty list so nothing runs uninvited. Choose readers, browsers and docs, or switch to Blacklist to skip video and navigation apps.",
    scopeLabel: "App scope mode",
    modes: [
      {
        id: "whitelist",
        label: "Whitelist only",
        summary: "Keep awake only inside selected reading and document apps",
      },
      { id: "blacklist", label: "Blacklist", summary: "Keep awake globally while skipping video and navigation apps" },
    ],
    notes: [
      "Camera apps are automatically bypassed in every mode",
      "Unknown foreground packages always let the screen sleep",
      "Whitelist and blacklist persist separately without overwriting",
    ],
  },
  settings: {
    title: "Tuned to\nyour pace.",
    text: "Adjust lead time, sensitivity, maximum hold and indicator suppression anytime, backed by charging, orientation and battery safeguards.",
    items: [
      { id: "lead", label: "Detection lead time", detail: "Window before dimming: 5 s, 8 s or custom" },
      { id: "sensitivity", label: "Sensitivity", detail: "Standard needs eyes open; Relaxed fits reflective glasses" },
      {
        id: "max_hold",
        label: "Maximum keep-awake time",
        detail: "Sleeps once after 30 min by default, customizable or unlimited",
      },
      {
        id: "hide_indicator",
        label: "Hide camera privacy indicator",
        detail: "Experimental; suppresses the green dot for GazeKeep via LSPosed only",
      },
    ],
    extras: [
      {
        label: "Charging exemption",
        detail: "Optionally bypass the hold cap while plugged in and restore it on unplug",
      },
      {
        label: "Face-down & power gates",
        detail: "Skips checks when face-down, in Battery Saver or below 15% battery",
      },
      {
        label: "Single-frame fast path",
        detail: "Shortens lead time and finishes in one frame after consecutive gazes",
      },
      { label: "Offline backup & tile", detail: "Export and restore lists locally, plus a Quick Settings tile" },
    ],
    values: { seconds: "{n} s", minutes: "{n} min", standard: "Standard", loose: "Relaxed", on: "On", off: "Off" },
  },
  diagnostics: {
    title: "Every decision,\nexplained.",
    text: "Built-in diagnostics gather the last verdict or skip reason, camera availability, backend readiness and battery gates on a single screen.",
    items: [
      {
        label: "Last verdict & skip reason",
        detail: "Shows whether timeout extended or skipped due to scope, light or battery",
      },
      {
        label: "Camera & sensor readiness",
        detail: "Confirms front-camera permission, availability and posture gates",
      },
      {
        label: "Backend health & guidance",
        detail: "Verifies active tier readiness and links directly to restricted settings",
      },
      {
        label: "24-hour local logs",
        detail: "Off by default; records enums and latency only, purged after 24 h or toggle off",
      },
    ],
  },
  privacy: {
    title: "Keep the moment.\nNever the frame.",
    text: "All inference runs locally on-device and network permissions are stripped at build time. Three commitments live in the app, the code and CI checks.",
    labels: ["Brief checks", "Frames stay in memory", "Sleep when uncertain"],
    permission: "Inspect AndroidManifest.xml network permission removal",
  },
  start: {
    title: "Ready for your next read.",
    steps: [
      {
        title: "Install the release APK",
        text: "Download your ABI build from GitHub Releases; official packages share one signature for in-place upgrades.",
      },
      {
        title: "Connect and self-test",
        text: "Prepare LSPosed, Shizuku or Accessibility, allow camera access, and finish the two-step gaze check.",
      },
      {
        title: "Pick apps and switch on",
        text: "Select reading apps in your scope, adjust protection limits or add the Quick Settings tile, then enable GazeKeep.",
      },
    ],
  },
  faq: {
    title: "A few things to know.",
    backendLabels: {
      tier: "Integration tier",
      requirements: "Prerequisites",
      strengths: "Strengths",
      limitations: "Limitations",
    },
    items: [
      {
        question: "Is the camera always on? Does it drain battery, and can I hide the green dot?",
        answer:
          'No. GazeKeep stays idle until near dim or screen timeout. Only after non-camera checks pass (screen unlocked, app in scope, not on a call, camera free) does it briefly read proximity, light and accelerometer sensors (~1 s), then open the front camera for 1–3 frames (~0.6–0.9 s total) and close it immediately.\n\nAfter two consecutive "Looking" checks, GazeKeep shortens the lead time and samples fewer frames. "Pause on Battery Saver" and "Low battery threshold" (15% or below while unplugged) are also enabled by default.\n\nThe green camera dot in the status bar on Android 12+ is a system privacy indicator confirming the camera only opens at that moment. If you use the LSPosed backend, you can enable the experimental "Hide camera privacy indicator" option in Settings to suppress the dot for GazeKeep alone.',
      },
      {
        question: "What if detection is inconsistent with glasses, backlighting or low light?",
        answer:
          'Standard sensitivity requires both facing forward and eyes open. If reflective lenses or frames make eye-open detection unreliable, go to Settings → Sensitivity and switch to "Relaxed: facing forward", then re-run Settings → Camera self-test in your usual lighting.\n\nTo avoid keeping the screen on blindly or waking the camera repeatedly in the dark, very dark frames let the screen sleep. After two consecutive dark checks in very low ambient light, GazeKeep pauses opening the camera until lighting improves.',
      },
      {
        question: "How do I choose between LSPosed, Shizuku and Accessibility?",
        compareBackends: true,
        answer:
          "Auto mode uses the first ready backend in this order: LSPosed, Shizuku, then Accessibility. If a manually selected backend disconnects, the app alerts you and keeps your selection. Use LSPosed or Shizuku if you need exact foreground app matching.",
      },
      {
        question: "Why is the Accessibility toggle grayed out on Android 13 or later?",
        answer:
          'Starting with Android 13, Android restricts Accessibility access for sideloaded APKs by default.\n\nIn GazeKeep, open Settings → Backend and tap "Open app info (Restricted settings)" (or open GazeKeep in System Settings → Apps), tap the top-right "⋮" menu, select "Allow restricted settings", then return to Accessibility settings to turn it on.',
      },
      {
        question:
          "How do I keep it running in the background? Why does it stop on Xiaomi / HyperOS after using the Camera app?",
        answer:
          '• Xiaomi / HyperOS (Important): The default "Battery saver" policy freezes GazeKeep in the background once you open the system Camera app and never unfreezes it—ignoring battery optimization alone is not enough. Open GazeKeep → Settings → Background activity and set it to "No restrictions". Changing this force-stops the app, so reopen GazeKeep once afterward.\n• Other ROMs: Lock GazeKeep in Recents and allow auto-start / unrestricted background activity. On Android 13+, grant notification permission so disconnect alerts can reach you.\n• Quick toggle: Add the "GazeKeep" Quick Settings tile to pause or resume anytime (on Android 14+, resuming from the tile briefly brings the app forward to satisfy foreground camera rules).',
      },
      {
        question: "GazeKeep is enabled, so why does the screen still sleep in some apps?",
        answer:
          'Check in this order:\n1. Check the Home status card and Diagnostics: They show the exact "Last check" or "Last skip" reason (not whitelisted, Battery Saver active, low battery, too dark, etc.).\n2. Check App scope & list: Fresh installs default to "All apps" (camera apps are always skipped). If you upgraded with an existing setup or switched to "Whitelist only" / "Blacklist", verify your app list—preinstalled system apps are hidden by default; tap "More options → Show system apps" in the App list if needed.\n3. Check power gates: "Pause on Battery Saver" and "Low battery threshold" (15% or below while unplugged) are enabled by default.\n4. Tune lead time & max hold: If your device dims quickly or wakes the camera slowly, increase "Detection lead time" above 8 s. Reaching "Maximum keep-awake time" (30 min by default) intentionally lets the screen sleep once until you touch it.\n5. Inspect Detailed logs: Enable Settings → Detailed logs and reproduce once to see the exact per-round reason (kept for 24 h, cleared immediately when turned off).',
      },
      {
        question: "Which APK from GitHub Releases should I download, and will upgrading keep my settings?",
        answer:
          "• arm64-v8a (Recommended): Most modern Android phones and tablets.\n• armeabi-v7a: Older 32-bit Android devices.\n• x86_64: Android emulators on PC.\n• universal: All-ABI package if you are unsure of your device architecture.\n\nAll official release APKs share the same signature and version code, so you can install over an existing release to upgrade without losing settings or app lists. If switching from a differently signed or Debug build, uninstall first. LSPosed users must reboot after updating the APK.",
      },
    ],
  },
  footer: {
    title: "Stay with what\nyou are reading.",
    text: "Open-source on-device gaze keeping for Android, released under MIT.",
    docs: "User guide",
    license: "License",
    openSource: "On-device offline · MIT License",
    navTitle: "Explore",
    linksTitle: "Resources",
  },
  changelog: {
    nav: "Changelog",
    title: "Changelog - GazeKeep",
    description: "Explore GazeKeep releases, new features, improvements, bug fixes, and setup steps.",
    heading: "Changelog",
    intro: "Track new capabilities, power optimizations, bug fixes, and setup notes across GazeKeep releases.",
    backHome: "Back to home",
    githubReleases: "GitHub Releases",
    releaseTagLabel: "View this release on GitHub",
    latestBadge: "Latest",
    setupTitle: "Setup steps & tuning tips",
    emptyNotice: "No release notes found yet.",
  },
  roadmap: {
    heading: "Roadmap",
    title: "Roadmap - GazeKeep",
    description: "See what GazeKeep has shipped, what we plan to work on, and which Android devices have been tested.",
    intro: "GazeKeep releases and upcoming physical-device validation for Android.",
    pageNav: "Roadmap sections",
    releasedTitle: "Released",
    plannedTitle: "Up next",
    plannedIntro:
      "The next round focuses on testing more devices and browsers. Progress depends on available hardware.",
    releaseNotes: "Read the {version} release notes",
    historyTitle: "Earlier milestones",
    allReleases: "View all release notes",
    featured: {
      title: "One-tap diagnostics",
      text: "See why the last check ran or was skipped, which backends are ready, and what you can do next. Auto mode also handles backend reconnection more reliably.",
      screenshotAlt: "GazeKeep Diagnostics showing that the last gaze check kept the screen awake.",
    },
    planned: [
      {
        title: "Test more Android ROMs",
        text: "Test background behavior, gaze detection, and screen timeout on physical devices running ColorOS, OriginOS, One UI, and stock AOSP.",
      },
      {
        title: "Verify upgrades and long sessions",
        text: "Test signed APK upgrades and 32-bit devices, then check long reading sessions without ADB, both while charging and after unplugging.",
      },
      {
        title: "Check LSPosed update notices",
        text: "Verify module search, version details, and update notices in the LSPosed Manager app.",
      },
      {
        title: "Test the website across devices",
        text: "Check the site on Safari and physical iOS devices, including demo loading and scrolling at 120 Hz and on slow connections.",
      },
    ],
    historyAlt: { settings: "Keep-awake settings and the charging exception", apps: "The included apps screen" },
    history: [
      {
        version: "v1.1.8",
        title: "Reading while charging",
        text: "Optionally bypass the keep-awake limit while charging, with the limit restored on unplug. Face-down pause is now configurable.",
      },
      {
        version: "v1.1.7",
        title: "Local backups and faster checks",
        text: "Back up settings and app lists offline. After repeated confirmed gaze, a single frame can finish the next check early.",
      },
    ],
  },
  compatibility: {
    feedbackCta: "Submit device report / issue",
    feedbackNote:
      "Check Settings → Diagnostics in the app and share your device, ROM version, and backend on GitHub Issues.",
    backendGuide: "How to choose a backend",
    legendTitle: "Status definitions",
    devicesTitle: "Device testing",
    devicesSubtitle: "Filter by verification tier or backend to inspect confirmed hardware and platform boundaries.",
    filterStatusLabel: "Filter by status",
    filterBackendLabel: "Filter by backend",
    filterAll: "All",
    emptyFilterResult: "No compatibility entries match the active filters. Select All to view the full matrix.",
    visibleCountTemplate: "Showing {n} of {total} entries",
    tableHeaders: {
      rom: "ROM / OS",
      android: "Android",
      version: "Tested build",
      backend: "Backend",
      testedAt: "Tested at",
    },
    romGuidesTitle: "OEM background policy guide",
    romGuidesSubtitle: "Most unexpected background kills stem from OEM camera or battery freezer policies.",
    limitationsTitle: "Known limitations & unsupported platforms",
    limitationsSubtitle: "Explicit hardware, sensor, and framework boundaries surfaced alongside Diagnostics.",
    limitationWorkaroundLabel: "Workaround",
  },
  demo: "Real miuix interface · Demo data",
  loading: "Preparing the live interface",
  error: "The live interface could not load. You can keep exploring the page.",
  retry: "Try again",
  status: {
    idle: "Ready",
    sampling: "Near timeout · Brief check",
    gaze_detected: "Looking · Sleep delayed",
    dim_fallback: "Uncertain · Normal sleep",
    backend_lsposed: "LSPosed · Demo ready",
    backend_shizuku: "Shizuku · Demo ready",
    backend_accessibility: "Accessibility · Demo ready",
    scope_whitelist: "Whitelist only · Demo",
    scope_blacklist: "Blacklist · Demo",
    diagnostics_ready: "Diagnostics · Live view",
  },
  hint: {
    touch: "Tap to use · hold, then swipe to scroll",
    mouse: "Click to use · drag to scroll",
  },
  tour: "Stays on while you look",
  ui: {
    skip: "Skip to content",
    tagline: "Keep the light while you look.",
    switchLanguage: "切换至中文",
    languageShort: "中文",
    languageName: "中文",
  },
} satisfies SiteContent;
