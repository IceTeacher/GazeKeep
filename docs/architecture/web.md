# 官网与 KMP Wasm 展示架构 (`apps/web`)

GazeKeep 官网采用纯静态双语构建（`/zh/`、`/en/`），将黑白灰光学视觉系统（详见根 [DESIGN.md](../../DESIGN.md)）、全局 `GemSmoke` 着色器光场、Three.js 实体手机三维交互与复用真实 `apps/app/shared` 代码编译的 Compose Multiplatform Web（`wasmJs` 优先，`js` 兜底）内屏实时演示融合在同一单页状态机中。

## 核心技术选型与单实例架构

| 架构层           | 技术方案                                                   | 关键设计取舍                                                                                                                         |
| ---------------- | ---------------------------------------------------------- | ------------------------------------------------------------------------------------------------------------------------------------ |
| **SSG 框架**     | **纯 Astro 7 + 原生 TypeScript**（严禁混用 React）         | 零前端框架水合运行时开销；WebGL2、Three.js 与 KMP Wasm 均属命令式 GPU/DOM 调度，由原生 TS 模块直接驱动                               |
| **全局背景光场** | **`@paper-design/shaders`**（`GemSmoke` WebGL2）+ CSS 降级 | 全站单实例固定画布（`#global-shader`）；首屏绚丽、工作台与子页降为低速微雾点缀、第三幕随屏幕熄灭同步暗下；后台或减少动态时暂停/隐藏  |
| **手机外壳**     | **Three.js 钛灰机身 + 单应矩阵（Homography）DOM 投影**     | 统一逻辑屏幕 `392×848`（含状态栏 `40`、应用区 `784`、导航条 `24`）推导机身 `416×872×40`；WebGL 不可用时降级 CSS                      |
| **手机内屏渲染** | **同构 DOM 主页预览 → 单实例 KMP Wasm/JS Iframe 接管**     | 首帧零等待展示与真源词条/版本号/色板一致的同构 DOM 主页，KMP 首帧 `gazekeep:rendered` 绘出后 150ms 平滑淡出接管                      |
| **样式系统**     | **Tailwind CSS v4 + 黑白灰语义令牌**                       | `tailwind.css` 统一提供黑白灰画布/表面/墨色令牌与类名排序入口；仅在前摄采样瞬间保留 6px Android 硬件隐私绿点，其余全站严格无色偏灰度 |

### KMP 自适应挂载与包体裁剪

- **网络感知错峰挂载**：`init-home.ts` 在高速或未知网络下于首帧机身绘出后经 `requestIdleCallback`（上限 700ms，或交互提前触发）挂载 KMP iframe；检测到 `Save-Data` 或 `2g`/`3g` 慢网且位于首屏顶部时，延迟至用户点击内屏、向下滚动（`scrollY > 24`）或点击演示卡片时按需挂载。
- **编译器级死代码消除（DCE）**：`shared` 的 `ShowcaseNavHost` 只链接官网可达的页面（主页、设置、后端、应用名单、隐私与运行诊断），裁除自检、日志、关于与许可页；关闭 Compose `includeSourceInformation` 与 `includeTraceMarkers`；`scripts/build-kmp.ts` 进一步过滤未引用的重复 `skiko.wasm`、source map 与无用图标，并为入口生成内容指纹 `shared.<hash>.js`。
- **运行诊断演示**：HTML 占位层遵循共享 KMP 首页的卡片顺序，诊断入口接在系统信息卡之后；首页功能工作台新增「一键运行诊断」区段，直接映射至 KMP `diagnostics` 路由（`DiagnosticsScreen`），读取内存中的演示状态和模拟设备信息，不探测浏览器所在设备。
- **Webpack 公共路径锁定**：`shared/webpack.config.d/public-path.js` 强制 `publicPath = "./"`，防止 module 脚本因 `currentScript` 为空而误取页尾第三方注入脚本的外部域名加载 `.wasm`。

## 连续滚动叙事与内屏交互桥接

### 三段式真机舞台与滚动吸附

- **原生滚动驱动**：不劫持滚轮或触摸，`story-scroll.ts` 与 `story-motion.ts` 以页面滚动进度为唯一时钟，正反方向共享同一插值映射，驱动手机三轴姿态、保留原色（`#ed9da0`）的 SVG 持机手部（前景四指/掌根分区避让主要状态卡片）、区段文案透明度、全局 `GemSmoke` 氛围与内屏演示阶段。
- **三段式节奏（告别左右横跳）**：
  1. 首屏右侧悬浮轻倾 3D 真机；
  2. 滚动进入核心原理三幕后，手机单次收拢至左侧，持机手掌托起机身演绎「采样脉冲（含 6px 隐私点）→ 注视延续 → 看不清熄屏」；
  3. 走出三幕后手部退场，手机稳态驻留**右侧固定真机工作台**，在「运行后端 → 生效范围 → 细节调校 → 运行诊断」四章中仅切换 `±3°` 轻微景深呼吸角并联动内屏页面，不再左右大幅穿梭。
- **分层 Scroll Snap**：桌面非紧凑布局在首屏、工作流标题、三幕叙事、运行后端、生效范围、设置与运行诊断区使用强制停靠（`scroll-snap-stop: always`），隐私区至页脚包裹在同一高于视口的吸附容器内实现自由连续滚动；移动端非紧凑布局仅对三幕叙事中的三个零高标记逐幕强制吸附；紧凑布局、减少动态与 `/[lang]/changelog/`、/[lang]/compatibility/` 子页关闭吸附。

### 逆单应指针转发与自动演示脚本

- **透明命中层与移动端长按分流（`screen-touch.ts`）**：
  - 全站唯一的 `#kmp-frame` 保持 `inert` 与 `pointer-events: none`；上方覆盖随机身投影变形的 `#screen-touch`（`touch-action: pan-y pinch-zoom`），使滚轮与快速竖向滑动直接交给浏览器滚动页面。
  - 机身、手部、内屏与点击命中必须共用同一投影。Linux WebKit 下实测 DOM 边界与相机投影吻合，实际绘制的倾斜内屏却越出边框，因此该平台改用正交相机，保留三轴旋转。其他平台沿用透视相机。
  - 指针坐标经投影四角逆单应矩阵换算为 `392×784` 应用坐标（直接写入合成事件的 `offsetX`/`offsetY`，规避 Android Chrome 对 iframe 内合成事件重复除以 DPR 的偏差），以触摸类型转发进 `ComposeViewport` shadow root 画布。
  - 鼠标按下即刻转发并支持拖动滚动；触屏需**按住不动满 `250ms`** 才将按压交给内屏并拦截后续 `touchmove` 滚动内屏（兼顾快速划页与 Android Firefox 约 `500ms` 长按中断触摸流的窗口，长按菜单后 600ms 无后续事件自动补发 `pointercancel`）。
- **内屏自动演示与访客复位（`ShowcaseDirector`）**：
  - 各区段映射对应演示场景（工作流标题 `tour`、第一幕 `detect`、第二幕 `privacy`、后端区 `backends`、范围区 `apps`、设置区 `settings`、诊断区 `diagnostics` 循环上下滚动浏览）。`ShowcaseDirector` 读取 `shared/ui/showcase/ShowcaseScripts.kt` 中的纯数据脚本，以独立指针编号派发合成触点并驱动顶栏嵌套滚动折叠；设置区演示与页面左侧四张刻度环卡片实时双向同步。
  - 访客点按或拖动内屏后暂停当前自动脚本；当页面再次滚动超过 `24px` 或点击外部卡片时，调用 `setScreen(route, revision, true)` 丢弃临时改动并以返回转场复位至当前段落基线。
- **原地无刷语言与主题切换**：`locale-switch.ts` 复用 `reveal-transition.ts` 的圆形揭示视图过渡，原地更新 DOM 文案、`meta`/OG、URL（`history.pushState`）、全局 Shader 主题色板与 KMP 内屏语言，保活全局 WebGL2 与 KMP iframe 实例；更新日志页直接构建期解析根目录 [docs/CHANGELOG.md](../CHANGELOG.md) 与 [docs/CHANGELOG.en.md](../CHANGELOG.en.md)。

## 构建优化、EdgeOne 部署与自建统计

- **动态分块预加载与按需着色器**：`scripts/build-performance.ts` 仅为首页注入入口脚本与 Three.js 分块的 `modulepreload`；`@paper-design/shaders` 经 `global-backdrop.ts` 首帧后异步加载并受像素预算约束。
- **EdgeOne Makers 安全打包与直传**：
  - 完整构建由 GitHub Actions 完成，`scripts/package-edgeone.ts` 调用锁定版本的 `edgeone` CLI 生成 `.edgeone/`。
  - **环境变量隔离**：`edgeone makers build` 未传 `ENV_STR` 时会将整个宿主机环境变量打入边缘函数包；脚本强制传入空 `ENV_STR` 且子进程仅保留 `PATH`/`HOME`/`TMPDIR`/`CI`，并在上传前扫描产物确保不含任何父进程环境变量值及 `.env` 文件。
  - 部署使用 API Token（`-t`）直传并内置最多 3 次整体重试，发布后由 `check-web-deploy.ts` 携带临时令牌 Cookie 冒烟校验 `/`（302 至 `/zh/`）、`/zh/`、`/en/` 与 KMP 展示目录。
- **同站代理自建统计**：仅针对官网（App 零网络承诺不变）。页面以 `async` + `fetchpriority="low"` 加载 `/stats/script.js` 与 `/stats/recorder.js`，由边缘函数 `edge-functions/stats/[[path]].ts` 剥离官网 Cookie、将 `request.eo.clientIp` 写入 `X-Forwarded-For` 后转发至自建 Umami 实例。
