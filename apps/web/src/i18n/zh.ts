import type { SiteContent } from "./content";
export const zh = {
  locale: "zh",
  title: "GazeKeep - 注视保亮",
  description: "面向 Android 的端侧离线注视保亮工具。临近熄屏短时采样，注视时延后熄屏，看不清时正常熄屏。",
  ogImageAlt: "GazeKeep 官网首屏：目光所及，屏幕常明，右侧为实时运行 GazeKeep 界面的手机",
  nav: ["工作方式", "运行后端", "隐私", "常见问题"],
  download: "下载 APK",
  source: "查看源码",
  theme: { label: "切换主题", system: "跟随系统", light: "浅色", dark: "深色" },
  menu: "导航菜单",
  hero: {
    title: ["目光所及，", "屏幕常明。"],
    subtitle: "为 Android 补全端侧注视保亮。\n只在临近熄屏时短时采样前摄，全程离线，不申请网络权限。",
    facts: ["端侧离线推理", "零网络权限", "0.6–0.9 秒短时采样"],
    explore: "了解工作原理",
  },
  story: {
    title: "只在将暗时，\n与你对视。",
    intro: "平时静默待机，临近降亮才唤醒前摄确认一眼；读完即停，不做持续录像。",
    steps: [
      {
        title: "将暗未暗，瞥见一眼。",
        text: "临近系统降亮且门控通过后，先校验接近、光照与倒扣状态，再短暂开启前摄采样 1–3 帧，拿到结论立刻关闭。",
        route: "home",
        state: "sampling",
        effect: "camera-pulse",
      },
      {
        title: "目光尚在，光便停留。",
        text: "确认单人正视屏幕后顺延一次系统超时。读长文、翻技术文档、看菜谱下厨，不必一次次伸手点亮。",
        route: "privacy",
        state: "gaze_detected",
        effect: "screen-glow",
      },
      {
        title: "看不清时，体面熄屏。",
        text: "暗光、侧脸、多人入镜或相机被占用时，一律放行系统按原超时熄屏。宁可熄屏，也绝不误亮。",
        route: "privacy",
        state: "dim_fallback",
        effect: "screen-dim",
      },
    ],
  },
  backends: {
    title: "三种接入，\n顺应你的系统。",
    intro: "同一套端侧引擎，按设备权限自动择优接入 LSPosed、Shizuku 或无障碍，并在断线时给出提醒与恢复。",
    items: [
      {
        id: "lsposed",
        name: "LSPosed",
        tag: "系统框架",
        text: "直接挂接系统电源管理与熄屏时序，前台识别与延后控制最精确。",
        requirement: "需 Root、LSPosed 与系统框架作用域",
      },
      {
        id: "shizuku",
        name: "Shizuku",
        tag: "免 Root",
        text: "通过 Shizuku 授权服务获取前台与超时控制，适合已开启无线调试的设备。",
        requirement: "需启动 Shizuku 并授予 GazeKeep 权限",
      },
      {
        id: "accessibility",
        name: "无障碍",
        tag: "零门槛",
        text: "在系统无障碍设置中直接启用，无需 Root 与调试环境即可体验注视保亮。",
        requirement: "需手动开启无障碍服务",
      },
    ],
  },
  whitelist: {
    title: "亮在何处，\n由你划界。",
    text: "安装后默认「仅白名单应用」且名单为空，只对你勾选的阅读器、浏览器与文档生效；也可切换「排除黑名单应用」，跳过视频与导航类应用。",
    scopeLabel: "生效范围模式切换",
    modes: [
      { id: "whitelist", label: "仅白名单应用", summary: "仅在勾选的阅读与文档类应用中保亮，默认名单为空" },
      { id: "blacklist", label: "排除黑名单应用", summary: "全局启用保亮，自动跳过黑名单中的视频与导航应用" },
    ],
    notes: ["相机类应用在任何模式下均自动避让", "无法确认前台应用时默认放行熄屏", "黑白名单分开保存，切换不互相覆盖"],
  },
  settings: {
    title: "节律与能耗，\n尽在掌握。",
    text: "提前量、灵敏度、单次最长保亮与隐私点豁免皆可按习惯微调；配合电量、充电与姿态门控，兼顾长时阅读与省电边界。",
    items: [
      { id: "lead", label: "检测提前量", detail: "降亮前预留采样窗口，支持 5 秒、8 秒或自定义" },
      { id: "sensitivity", label: "识别灵敏度", detail: "标准需正脸睁眼，宽松仅需正脸以适配反光眼镜" },
      { id: "max_hold", label: "单次最长保亮", detail: "默认 30 分钟后强制熄屏一次，支持自定义或无限制" },
      { id: "hide_indicator", label: "隐藏相机隐私指示器", detail: "实验性选项，仅 LSPosed 后端对 GazeKeep 自身生效" },
    ],
    extras: [
      { label: "充电阅读豁免", detail: "插电期间可暂不计入单次保亮上限，拔线后即时恢复计时" },
      { label: "倒扣与低电门控", detail: "屏幕朝下、省电模式或低于 15% 电量时自动跳过检测" },
      { label: "连续注视快判", detail: "连续确认注视后缩短提前量，单帧即可提前结束检测" },
      { label: "离线备份与磁贴", detail: "支持本地导入导出配置名单，并附带控制中心快捷磁贴" },
    ],
    values: { seconds: "{n} 秒", minutes: "{n} 分钟", standard: "标准", loose: "宽松", on: "开启", off: "关闭" },
  },
  diagnostics: {
    title: "每一次亮与暗，\n都有迹可循。",
    text: "内置一键运行诊断，把最近一次判定与跳过原因、前摄占用、后端就绪度与电量门控汇总到同一屏，出现异常即可对照定位。",
    items: [
      { label: "最近判定与跳过原因", detail: "直观呈现是延后熄屏，还是因名单、暗光或门控而放行" },
      { label: "前摄与传感器可用性", detail: "核验前摄授权、可用状态与防误触姿态门控是否就绪" },
      { label: "三后端状态与恢复", detail: "检查当前就绪链路与受限设置引导，异常时给出下一步建议" },
      { label: "24 小时脱敏本地日志", detail: "默认关闭；开启后仅记枚举与耗时，关闭或超 24 小时即清除" },
    ],
  },
  privacy: {
    title: "目光留下，\n画面不留。",
    text: "所有推理都在设备本地完成，构建期强制剥离网络权限。三条隐私承诺同时写入应用界面、开源仓库与构建门禁。",
    labels: ["按需短暂采样", "画面仅在内存", "看不清就熄屏"],
    permission: "查看 AndroidManifest.xml 网络权限剥离声明",
  },
  start: {
    title: "从下一次阅读开始。",
    steps: [
      { title: "安装正式版 APK", text: "从 GitHub Releases 获取对应架构安装包，各架构同签名支持直接覆盖升级。" },
      {
        title: "接通后端并自检",
        text: "准备 LSPosed、Shizuku 或无障碍任一后端，授予相机权限并完成正视与转头两步自检。",
      },
      { title: "划定范围后启用", text: "勾选需要保亮的阅读应用，按需设定保亮上限或添加快捷磁贴，打开首页开关即可。" },
    ],
  },
  faq: {
    title: "你可能还想知道。",
    backendLabels: {
      tier: "原理层级",
      requirements: "前置条件",
      strengths: "主要优势",
      limitations: "已知限制",
    },
    items: [
      {
        question: "会一直开着摄像头吗？耗电高吗？右上角的绿点能关掉吗？",
        answer:
          "不会常驻开启。平时只靠后端监听熄屏倒计时，临近降亮或熄屏且门控（亮屏、未锁屏、在生效范围、非通话与相机未占用）全部通过后，才会用约 1 秒读取接近/光照/加速度传感器，确认未放入口袋或倒扣再短暂唤醒前摄采样 1～3 帧（实测整轮约 0.6～0.9 秒），拿到结论立即关闭。\n\n连续两次确认注视后，后续会自动缩短提前量并减少采样帧数；「省电模式暂停」与「低电量暂停阈值」（默认低于 15% 且未充电）也会默认帮你省电。\n\nAndroid 12 及以上在采样瞬间状态栏右上角会出现系统相机隐私指示器（绿点），这是系统安全机制，说明只在那一刻调用了相机。如果你已在使用 LSPosed 后端，可在「设置 → 隐藏相机隐私指示器」（实验性）中仅针对 GazeKeep 自身隐藏绿点，不影响其他应用。",
      },
      {
        question: "戴眼镜、逆光或光线很暗时识别不准怎么办？",
        answer:
          "「标准」灵敏度同时要求正脸与双眼睁开；如果你佩戴反光较强的眼镜、镜框遮挡或睁眼判定不稳，请进入「设置 → 灵敏度」切换为「宽松：有正脸即可」，并到「设置 → 相机自检」在常用光线下重新通过两步测试。\n\n为了避免暗处瞎亮屏或反复唤醒相机，画面平均亮度过低时会直接放行熄屏；当连续两次因环境过暗未看清且环境光极低时，GazeKeep 会暂停打开相机，直到环境变亮后再自动恢复。",
      },
      {
        question: "LSPosed、Shizuku 和无障碍三种后端怎么选？各自有什么限制？",
        compareBackends: true,
        answer:
          "自动模式按 LSPosed → Shizuku → 无障碍的顺序使用首个就绪后端。手动选定后端后，如果它失效，应用会通知你并保留当前选择。需要严格匹配前台应用时，选择 LSPosed 或 Shizuku。",
      },
      {
        question: "Android 13 及以上开启「无障碍」时开关是灰色的怎么办？",
        answer:
          "Android 13 起，系统会默认限制非应用商店安装的 APK 开启无障碍服务。\n\n请在 GazeKeep「设置 → 当前后端」页点击「打开应用信息（受限设置）」（或到系统「设置 → 应用管理」找到 GazeKeep），点击右上角「⋮」菜单选择「允许受限制的设置」，再返回系统无障碍设置即可正常开启。",
      },
      {
        question: "后台怎么设置才不会被杀？小米 / HyperOS 用过系统相机后就失效怎么办？",
        answer:
          "• 小米 / HyperOS（重要）：系统默认的「智能」省电策略会在你打开一次系统相机后冻结后台的 GazeKeep，且退出相机后不会解冻——仅设置“忽略电池优化”无法解决。请进入 GazeKeep「设置 → 后台运行」，把省电策略改为「无限制」；修改时系统会强制停止一次应用，改完重新打开一次 GazeKeep 即可恢复。\n• 其他机型：在多任务界面锁定 GazeKeep，并在系统设置里允许自启动与无限制后台运行；Android 13 及以上建议授予通知权限，后端掉线或权限被收回时才能及时收到提醒。\n• 快捷暂停与恢复：可在下拉控制中心添加「注视保亮」快捷磁贴一键启停（Android 14 及以上从磁贴恢复时，为满足系统前台相机权限要求会短暂拉起应用）。",
      },
      {
        question: "明明打开了总开关，为什么有些应用里还是会熄屏？怎么排查？",
        answer:
          "请按以下顺序定位原因：\n1. 先看首页状态卡与「状态诊断」：首页和「状态诊断」会直接显示「最近检测」或「最近跳过」的具体原因（如不在白名单、省电模式已开启、电量低于阈值、环境过暗等）。\n2. 核对生效范围与名单：全新安装默认是「全部应用」（相机类应用在任何模式下都会自动避让）；若此前升级保留或切换了「仅白名单应用」/「排除黑名单应用」，请检查应用名单。应用列表默认隐藏预装系统应用，如需勾选系统阅读器或浏览器，请在列表右上角点击「更多选项 → 显示系统应用」。\n3. 检查省电门控：默认开启了「省电模式暂停」与「低电量暂停阈值（低于 15% 且未充电）」，可在「设置」中按需调整。\n4. 检查提前量与保亮上限：如果手机降亮阶段很短或前摄启动较慢，建议将「检测提前量」从 8 秒适当调大（如 10～15 秒）；连续保亮达到「单次最长保亮」（默认 30 分钟）后也会按设计强制熄屏一次，触摸屏幕后自动重置。\n5. 查看本地日志：若仍不确定，开启「设置 → 详细日志」后再现一次，即可查看每轮判定与跳过原因（仅保留最近 24 小时，关闭后立即清除）。",
      },
      {
        question: "GitHub Releases 里有好几个 APK，应该下载哪一个？升级会丢失设置吗？",
        answer:
          "• arm64-v8a（推荐）：绝大多数现代 Android 手机与平板。\n• armeabi-v7a：早期老旧 32 位 Android 设备。\n• x86_64：PC Android 模拟器。\n• universal：全架构通用包，不确定设备架构时选它。\n\n正式版各架构包共用同一签名与版本号，直接安装即可覆盖升级并保留全部设置和黑白名单。如果你此前安装过本地构建的 Debug 包或不同签名版本，需先卸载再安装正式版；使用 LSPosed 后端时，升级 APK 后请记得重启系统使新钩子生效。",
      },
    ],
  },
  footer: {
    title: "把注意力，\n还给眼前。",
    text: "开源的 Android 端侧注视保亮工具，MIT 协议发布。",
    docs: "使用文档",
    license: "开源协议",
    openSource: "端侧离线 · MIT 开源协议",
    navTitle: "页面导航",
    linksTitle: "项目与版本",
  },
  changelog: {
    nav: "更新日志",
    title: "更新日志 - GazeKeep",
    description: "查看 GazeKeep 各版本功能新增、体验优化、问题修复与启用步骤。",
    heading: "更新日志",
    intro: "记录 GazeKeep 每次迭代的功能新增、性能调优、问题修复与启用指南。",
    backHome: "返回首页",
    githubReleases: "前往 GitHub Releases",
    releaseTagLabel: "在 GitHub 查看此版本",
    latestBadge: "最新",
    setupTitle: "查看启用步骤与参数建议",
    emptyNotice: "当前暂无可展示的更新日志。",
  },
  roadmap: {
    heading: "路线图",
    title: "路线图 - GazeKeep",
    description: "查看 GazeKeep 已发布的功能、接下来的开发与验证计划，以及 Android 机型实测记录。",
    intro: "GazeKeep 已发布的注视保亮功能与后续真机验证计划。",
    pageNav: "路线图章节",
    releasedTitle: "已发布",
    plannedTitle: "下一步",
    plannedIntro: "近期工作集中在真机覆盖与跨端验证，进度随设备和测试条件更新。",
    releaseNotes: "查看 {version} 更新日志",
    historyTitle: "过往里程碑",
    allReleases: "查看全部更新日志",
    featured: {
      title: "一键运行诊断",
      text: "查看最近检测、跳过原因和后端状态，按诊断建议排查。自动模式也改进了后端断线恢复。",
      screenshotAlt: "GazeKeep 运行诊断界面，显示最近一次注视检测已延长亮屏。",
    },
    planned: [
      {
        title: "扩展跨 ROM 真机验证",
        text: "补测 ColorOS、OriginOS、One UI 和原生 AOSP，核对后台运行、注视保亮和实际熄屏。",
      },
      {
        title: "覆盖升级与长时阅读",
        text: "验证正式签名包覆盖安装和 32 位真机运行，以及断开 ADB 后的长时阅读、充电与拔线场景。",
      },
      {
        title: "核验 LSPosed 更新提示",
        text: "在管理器客户端实测模块检索、版本详情和新版本提示。",
      },
      {
        title: "官网跨端体验",
        text: "在 Safari 和 iOS 真机上验证交互，补测 120 Hz 和弱网下的演示加载与滚动表现。",
      },
    ],
    historyAlt: { settings: "注视保亮设置和充电豁免选项", apps: "白名单应用选择界面" },
    history: [
      {
        version: "v1.1.8",
        title: "充电阅读与倒扣暂停",
        text: "可在充电时豁免单次最长保亮限制，拔线后恢复保护。屏幕朝下暂停检测可按需关闭。",
      },
      {
        version: "v1.1.7",
        title: "配置备份与单帧快判",
        text: "支持离线备份设置和应用名单。连续确认注视后可用单帧提前完成检测。",
      },
    ],
  },
  compatibility: {
    feedbackCta: "提交实测报告 / 反馈问题",
    feedbackNote:
      "欢迎在应用「运行诊断」核对状态后附带机型、ROM 版本与所用后端前往 GitHub 反馈，审核通过后补充至实测矩阵。",
    backendGuide: "三大保亮后端怎么选",
    legendTitle: "五级验证状态说明",
    devicesTitle: "机型与 ROM 实测",
    devicesSubtitle: "按状态或连接方式筛选，核对当前 Android 版本与各定制 ROM 的验证进展。",
    filterStatusLabel: "按验证状态筛选",
    filterBackendLabel: "按保亮后端筛选",
    filterAll: "全部",
    emptyFilterResult: "当前筛选条件下暂无匹配条目，可切换回「全部」查看完整列表。",
    visibleCountTemplate: "当前显示 {n} / {total} 条记录",
    tableHeaders: {
      rom: "系统 / ROM",
      android: "Android 版本",
      version: "实测版本",
      backend: "测试后端",
      testedAt: "测试日期",
    },
    romGuidesTitle: "分 ROM 后台保活与策略引导",
    romGuidesSubtitle: "多数中断源自系统切相机或息屏时冻结后台进程；请按对应 ROM 放行后台。",
    limitationsTitle: "已知限制与不支持清单",
    limitationsSubtitle: "明确系统框架与硬件物理边界，并在应用「运行诊断」中提供可定位结论。",
    limitationWorkaroundLabel: "应对与建议",
  },
  demo: "真实 miuix 界面 · 演示数据",
  loading: "正在准备实时界面",
  error: "实时界面加载失败，页面内容仍可浏览。",
  retry: "重新加载",
  status: {
    idle: "准备就绪",
    sampling: "临近熄屏 · 短时采样",
    gaze_detected: "注视了屏幕 · 延后熄屏",
    dim_fallback: "这次没看清 · 正常熄屏",
    backend_lsposed: "LSPosed · 演示已就绪",
    backend_shizuku: "Shizuku · 演示已就绪",
    backend_accessibility: "无障碍 · 演示已就绪",
    scope_whitelist: "仅白名单应用 · 演示中",
    scope_blacklist: "排除黑名单应用 · 演示中",
    diagnostics_ready: "运行诊断 · 实况界面",
  },
  hint: {
    touch: "轻点可操作 · 长按片刻后上下滑动可滚动",
    mouse: "点击可操作 · 按住鼠标上下拖动可滚动",
  },
  tour: "注视不熄屏",
  ui: {
    skip: "跳至正文",
    tagline: "目光所及，屏幕常明。",
    switchLanguage: "Switch to English",
    languageShort: "EN",
    languageName: "English",
  },
} satisfies SiteContent;
