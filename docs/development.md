# 开发、测试与发布规范

本文定义 GazeKeep 的本地开发环境、代码与提交规范、测试分层与必守不变量、CI 流水线及正式版发布门禁。

## 环境与常用命令

- **工具链真源**：JDK 21（Android 编译目标 JVM 11）、Android SDK（compile/targetSdk 37，minSdk 26）、Node >= 22.22 与根 `package.json` 锁定的 pnpm。Gradle 与 Kotlin/AGP/ktlint 版本唯一真源为 `apps/app/gradle/libs.versions.toml` 与 wrapper。
- **首次初始化**：
  ```bash
  pnpm install --frozen-lockfile
  pnpm tools:setup
  pnpm hooks:install
  pnpm verify:hooks
  ```
- **全仓与工程级门禁**：
  ```bash
  pnpm verify:pr                           # 发 PR 前本地一站式门禁（仓库检查 + 严格 PR 卫生 + 受影响单测）
  pnpm verify                              # 仓库工具门禁（复用 Turbo 缓存）+ Android 综合门禁（单次 Gradle 调用）
  pnpm --filter @gazekeep/app test:changed # 本地增量宿主单测（按 git 改动依赖闭包执行，跳过 lint 与编译）
  pnpm --filter @gazekeep/app verify       # Android 构建、lint、全部主机单测/UI 测试与 e2e 编译
  pnpm --filter web build                  # 完整构建官网（含 KMP Wasm/JS 展示包与隐私文案校验）
  pnpm --filter web test:unit              # 官网 Node 单元测试
  pnpm --filter web test:browser:docker    # 官网容器内真实 Chromium 交互与截图基线校验
  pnpm verify:docs                         # 全仓 Markdown 链接/锚点与双语 Changelog 结构检查
  pnpm verify:agent-assets                 # 核心 AGENTS.md 与 Skills（.agents ↔ .claude）同步检查
  pnpm verify:architecture                 # Android 十模块依赖方向、包名目录与越界 import 检查
  pnpm verify:lsposed-repo                 # LSPosed 模块仓库元数据与隐私真源一致性检查
  pnpm verify:apk --apk <APK> --abi <ABI>  # APK 静态门禁（权限、Xposed 登记、R8 保留、ABI 压缩）
  ```
  _注意：不要并发启动多个修改同一 Android 输出目录的 Gradle 任务。_

## 提交与代码格式

- **提交信息格式**：`type(scope): emoji 中文描述`（唯一配置：`scripts/repo-tools/config/commitlint.config.ts`）。
  - `type`：`feat` / `fix` / `docs` / `style` / `refactor` / `perf` / `test` / `chore`
  - `scope`：Android 模块名（冒号改连字符，如 `core`、`engine`、`shared`、`android`、`backend-shizuku`、`xposed`）或 `docs`、`dev-workflow`、`ci-cd`、`release`、`deps`、`web`。
  - 描述推荐采用「动词 + 名词 + 效果/目的」结构（如 `feat(android): ✨ 新增系统快捷设置磁贴以支持一键启停`）。
  - **禁止 Squash 历史污染**：标题严禁带 `(#123)` PR 编号后缀，正文严禁保留 GitHub 自动生成的 `* type(scope): ...` 原始子提交碎片列表（由 `commitlint.config.ts` 强制拦截，仓库 Squash 合并默认配置为 `PR_TITLE` + 空正文）。
- **代码格式与静态检查**：UTF-8、LF、2 空格缩进、行宽 120。Kotlin 由 `ktlint` 按 `.editorconfig` 检查；TS/JS/Astro/CSS/HTML/MD/JSON/YAML 由根配置 `.oxfmtrc.json`（`oxfmt`）与 `.oxlintrc.json`（`oxlint`，警告即阻断）检查；XML 只验语法不格式化。仓库脚本使用 Node 原生类型剥离直接运行 `.ts`（只用可擦除语法，相对导入带 `.ts` 后缀）。Lefthook `pre-commit` 仅检查暂存文件。

## 分支模型、PR 拆分与发布工作流

为避免按整个版本号攒出巨型 PR 导致审查稀释、多轮串行返工与历史碎片化，仓库采用「`dev` 切片持续集成 → 独立封版 → `dev → main` 晋升发布 → `hotfix` 分轨维护」四阶段工作流：

### 分支职责与合入策略

| 分支类型                                                                    | 职责边界                                               | 目标分支与合入策略                                                                                                                                             |
| --------------------------------------------------------------------------- | ------------------------------------------------------ | -------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| **`main`**                                                                  | 生产真源（线上官网生产态与最新可发版基线）             | 仅接受 `dev → main` 发布 PR（**必须 Merge Commit**，保持与 `dev` 同树以复用 `ci-changes.ts` 缓存）、`hotfix/*` 与独立官网/文档直出 PR                          |
| **`dev`**                                                                   | 下版本持续集成轨道（自动触发 `web-preview` 预览）      | 接收各个功能与修复切片 PR；**开发期内不升版本号、不写正式 `CHANGELOG`**                                                                                        |
| **主题切片** `feat/*`、`fix/*`、`refactor/*`、`perf/*`、`docs/*`、`chore/*` | 单个可独立验证的工作包（WP）或独立问题                 | 合入 `dev`；**一律使用 Squash and Merge**（干净标题 + 空正文，每小 PR 严格 +1 条线性提交，严禁以 Merge Commit 合入 `dev`，避免合入 `main` 时叠出两层嵌套气泡） |
| **封版筹备** `release/vX.Y.Z`                                               | 版本全部 WP 合入 `dev` 且实机验收就绪后的收口 PR       | 合入 `dev`；仅更新 `versionCode`/`versionName`、双语 `CHANGELOG` 与 [实测基线](plans/todo.md)                                                                  |
| **热修复** `hotfix/vX.Y.Z-*`                                                | 线上正式版出现紧急 P0/P1 且 `dev` 已有下版本未完成代码 | 从 `main`（或对应发布 tag）拉出，PR 合入 `main` 发补丁版后，立即回合或 cherry-pick 至 `dev`                                                                    |

### PR 拆分准则与自动卫生检查

1. **按垂直工作包（WP）切片，不按版本打包**：版本规划阶段即按依赖顺序划定独立 PR，底层可靠性修复、大型 UI 视觉迭代、仓库工具/Skill 沉淀与封版升号必须拆分为独立 PR。
2. **体量与混杂守卫**：`pipeline.yml` 的 `repo` 阶段会在每个 `pull_request` 上运行 [check-pr-hygiene.ts](../scripts/repo-tools/scripts/check-pr-hygiene.ts)（软告警，输出至 Actions Summary 与 `::warning::`，不阻断紧急合并），对以下四类高风险信号给出提示：
   - **功能与升号混杂**：同 PR 修改 `versionCode`/`versionName` 且改动超过 5 个业务源码文件（小型热修复除外）；
   - **生产源码体量超阈值**：排除测试、文档与截图后的生产源码净改动超过 `1,200` 行或 `25` 个文件；
   - **高频自修碎片提交**：非合并提交数 ≥ 10 且存在单个源码文件被 ≥ 4 个提交反复修改；
   - **业务与仓库工具混杂**：应用/官网业务源码与 `scripts/repo-tools/` 或 Skills 规范改造混在同一 PR。
     （`dev → main` 晋升 PR 自动豁免拆分告警，仅提醒使用 Merge Commit。）

### 四阶段发布闭环

1. **切片开发（多小 PR → `dev`）**：每个 WP 独立开 PR 评审合并至 `dev`，变更摘要暂记在对应 `docs/plans/vX.Y.Z.md`，不触碰 `versionName` 与 `docs/CHANGELOG(.en).md`。
2. **封版筹备（`release/vX.Y.Z` → `dev`）**：确认版本范围稳定后单开极小封版 PR，统一升级 `apps/app/android/build.gradle.kts` 版本号、补全双语更新日志与 `docs/plans/todo.md`，跑通全仓门禁。
3. **正式发布（`dev → main` 单层气泡 + `vX.Y.Z` tag + 自动 fast-forward 合拢 `dev`）**：以 **Merge Commit** 合入 `main`（形成清晰区分每次发布的唯一 1 层气泡，并自动命中同树复用部署官网生产）；`sync-dev.yml` 随即以 `fast-forward` 将 `dev` 对齐到 `main` 合拢气泡（绝不在 `dev` 上生成二次合并提交，确保下次发布绝不出现两层嵌套气泡）；待 `main` 流水线绿灯后在 `main` 推送 `vX.Y.Z` tag 触发 `release.yml` 签发四架构 APK 并发布 GitHub Pre-release。
4. **转正与维护**：真机覆盖安装验收通过后将 Pre-release 转为正式版，自动触发 `lsposed-repo.yml` 同步至模块仓库；线上紧急问题走 `hotfix/* → main → dev` 闭环。

## 测试策略与十二条必守不变量

### 风险驱动验证原则

| 改动类型                         | 验证策略与停止条件                                                                     |
| -------------------------------- | -------------------------------------------------------------------------------------- |
| **文档、纯格式或无行为配置**     | 运行 `verify:docs`、`verify:agent-assets`、格式检查与 `git diff --check`；不跑应用构建 |
| **纯规则、状态机、解析、协议**   | **先写最小失败测试（Red-Green）**，确认旧实现失败后再修改代码，跑通受影响模块单测即停  |
| **UI 页面、视觉、滚动或截图**    | 定义用户可见场景，运行 `:shared:testAndroidHostTest` 或 `web test:browser:docker`      |
| **相机、传感器、ROM 或特权后端** | 主机单测隔离协作逻辑 + 实机套件 `test:device` 及下方实机矩阵；缺设备条件如实记录未执行 |

### 十二条必守不变量（Invariants）

任何纯逻辑或协议改动必须由自动化测试覆盖以下 12 条不变量，评审绝不允许放宽断言：

1. **`Unknown` 不产生 `Extend`**（看不清、暗光、多脸、异常一律放行熄屏）。
2. **采帧期间真实触摸取消采集且不 `Extend`**。
3. **达到单次保亮上限（`MaxHold`）下一轮必 `Yield`**，且实机补证必须熄屏一次。
4. **`ScreenOff` 立即释放后端并停止采帧**，直到下一次 `ScreenOn`。
5. **多张人脸（`MultipleFaces`）绝不判为 `Looking`**。
6. **后端切换期间取消旧会话且不 `Extend`**。
7. **LSPosed 过期 `seq` 返回 `STALE` 且绝不调用系统 `userActivity`**。
8. **前摄占用安全避让，且诊断探针零开摄**：相机被占用或状态不可确认时仅跳过，诊断页可用性探针只监听 `CameraManager.AvailabilityCallback`，绝不打开相机或触发隐私绿点。
9. **最小权限与零原图/零敏感标识外泄**：全仓保持零联网、零存储、零忽略电池优化权限，日志与崩溃上下文绝不包含原图、人脸坐标/欧拉角/概率、序列号或 `dumpsys` 转储；诊断页仅读取受限运行态，不导出或外泄敏感内容。
10. **手动锁定绝不静默切换后端**：`BackendLock` 为固定后端时不可用只报告阻塞与引导，绝不回退到其他后端。
11. **重连与异常恢复期间零误写**：`Shizuku` / `LSPosed` 在退避重连期间处于未就绪态，绝不产生 `userActivity`、`Extend` 或无效开摄。
12. **诚实归因原则**：安全避让（如省电/低电/未入白名单/暗光/口袋/倒扣/多脸/Touch 取消/`MaxHold`）绝不在 UI 中标记为系统故障，系统错误也绝不伪装成“未注视屏幕”。

## 测试分层与入口

| 层次         | 覆盖范围                                         | 框架与目录                                                                       | 执行命令                                                                 |
| ------------ | ------------------------------------------------ | -------------------------------------------------------------------------------- | ------------------------------------------------------------------------ |
| **Kotlin**   | `core`/`shared` 纯规则与各模块隔离协作           | `kotlin.test`、JUnit4、Robolectric；`commonTest`、`src/test`                     | `pnpm --filter @gazekeep/app test`                                       |
| **App UI**   | `miuix` 页面交互与 12 张 Roborazzi 截图基线      | Robolectric 4.17 原生图形、Compose UI、Roborazzi；`shared/src/androidHostTest`   | `pnpm --filter @gazekeep/app exec ./gradlew :shared:testAndroidHostTest` |
| **Web 单测** | 官网纯逻辑与构建脚本（目录镜像 `src`/`scripts`） | Vitest `unit` project；`apps/web/tests/{src,scripts,architecture}/`              | `pnpm --filter web test:unit`                                            |
| **Web 视觉** | 真实无头 Chromium 交互、滚动吸附与排版截图       | Vitest `browser` project + 官方锁定 Playwright 镜像；`apps/web/tests/scenarios/` | `pnpm --filter web test:browser:docker`（重录加 `--update`）             |
| **工具单测** | 文档、Hook、架构、APK 与 LSPosed 同步脚本        | `node:test` + 临时目录隔离 fixture；`scripts/repo-tools/tests/`                  | `pnpm test:tools`                                                        |
| **实机套件** | 独立进程 `com.android.test` 跨权限/强停/超时     | `androidx.test`、UiAutomator；`apps/app/e2e`                                     | `pnpm --filter @gazekeep/app test:device`（需先核对设备授权）            |

- **App 截图基线重录**：有意修改 UI 外观时运行 `./gradlew :shared:testAndroidHostTest -Pgazekeep.recordScreenshots=true` 并逐张核对 `apps/app/shared/src/androidHostTest/screenshots/`。
- **分类器/阈值改动硬指标**：正常光正视 10 次至少 9 次 `Looking`、转头 90° 十次均非 `Looking`、标准模式闭眼非 `Looking`，并覆盖眼镜、暗光、多脸与相机抢占。

## 实机完整验收矩阵

主机测试、fake 与构建通过不代表硬件兼容或实际熄屏；实机验收须记录代码/APK 标识、设备/ROM/Android、后端版本、系统超时与结果：

| 验收场景                              | 预期可观察结果                                                       |
| ------------------------------------- | -------------------------------------------------------------------- |
| 白名单内正视超过超时 / 转头离开       | 正视连续周期延后且不先降亮；转头或离开在本轮或下一轮按系统原超时熄屏 |
| 黑名单范围：名单内 / 名单外应用       | 名单内门控跳过（`Blacklisted`）不开相机；名单外正常检测              |
| 闭眼 >2 秒（标准模式）/ 多人 / 极暗   | 标准模式闭眼 `Away`；多人与极暗均为 `Unknown` 不保亮，连续暗光后退避 |
| 口袋、倒扣、省电模式、未充电低电量    | 门控跳过（`Pocket`/`FaceDown`/`PowerSaveMode`/`LowBattery`），熄屏   |
| 系统相机/扫码抢占、通话、视频自身保亮 | 立即让出摄像头不崩溃；通话与视频自身保亮期间不抢占系统逻辑           |
| 连续注视达到单次保亮上限（`MaxHold`） | 强制释放（尤其核对无障碍 `Hold` 窗口摘除）并真实熄屏一次             |
| 划掉任务、省电杀服务、撤销相机权限    | 发出限频异常通知或首页明确提示原因，释放资源并按原超时熄屏           |
| 无障碍关闭、后端切换或掉线            | 无 overlay 残留，切换期不 `Extend`，状态准确降级                     |
| Shizuku 重连与临时超时退路恢复        | `setprop debug.gazekeep.deny_user_activity 1` 下熄屏/关闭/重启均写回 |
| LSPosed API 102 / Legacy / 隐私指示器 | 管理器识别、重启桥接、旧 `seq` 拒绝；开启绿点过滤仅隐藏自身相机提示  |
| 页面导航、字体 1.3x、明暗、旋转、自检 | 布局无截断，自检离页/后台立即释放相机，冷启动配置回读一致            |

## 持续集成（CI/CD）与发布门禁

### 流水线拓扑（`.github/workflows/`）

1. **`pipeline.yml`**（PR、`dev`/`main` 推送，固定 `ubuntu-24.04`）：
   - `changes`（`ci-changes.ts`）：零外部依赖快速分析受影响范围，按 [android-modules.ts](../scripts/repo-tools/scripts/android-modules.ts) 模块依赖反向闭包生成精确 `app_tasks`，拆分官网静态/KMP/浏览器触发标记，并检测同一 Git tree 是否已由成功的 `push` 运行验证（`verified=true` 时跳过门禁构建；`main` 仍构建官网供生产发布）。
   - **五路并行门禁**（均仅依赖 `changes`）：
     - `repo`：并行执行 Hook、文档、Agent 资产、架构、LSPosed 元数据、`repo-tools` 单测（含 Turborepo 与 `ktlint` 缓存）、并行 `format:check` 及提交区间 `commitlint` + `git diff --check`。
     - `app`：仅执行受影响模块的 Gradle 构建、lint 与并行宿主测试，不拉起 JS/Wasm 工具链；改动 `:core` 或 KMP 构建配置时，将 JS/Wasm 编译校验（`:core:compileKotlinJs` 与 `:core:compileKotlinWasmJs`）直接并入同一次 Gradle 调用并发执行。
     - `web-quality`：启用 Turborepo 缓存并行执行官网 `lint`、`check` 与 `test:unit`，不依赖 JDK/Gradle。
     - `web-browser`：在锁定 Playwright Docker 容器中独立与上游构建并行运行全部浏览器与截图基线测试，不依赖 KMP 产物。
     - `web-build`：按输入哈希精确恢复 `public/kmp-showcase` 缓存；命中时跳过 JDK/Gradle/Kotlin-JS 直接由 Turborepo 缓存增量构建 `dist` 并上传 `web-dist`（仅 `dev`/`main` 推送写入共享缓存）。
   - `web-preview` / `web-production`：待以上全部门禁通过后下载 `web-dist`，经 `package:edgeone` 隔离环境变量打包后通过 `edgeone makers deploy` 直传（含最多 3 次重试）并执行 `check-web-deploy.ts` 线上冒烟。
2. **`release.yml`**（仅 `v*.*.*` tag 触发）：
   - `gate`：无安装直跑校验 `tag == v<versionName>`、提交位于 `main`、`docs/CHANGELOG.md` 与 `docs/CHANGELOG.en.md` 包含该版本非空章节，并等待 `main` 上同一提交的 `pipeline.yml` 成功。
   - `release-apk`：在受保护的 `release` 环境中注入正式签名密钥库（RSA 4096 `CN=GazeKeep`，SHA-256 指纹 `bbf8c24ed81ccf9856f290598a328e6046eff3a31c934423b4f51fe47514d94f`），构建 R8 压缩的四架构 Release APK（`arm64-v8a`、`armeabi-v7a`、`x86_64`、`universal`），并发执行各包原生 ZIP 解析 `verify:apk` 与 `apksigner` 指纹校验，先中文后英文提取 `docs/CHANGELOG.md` 与 `docs/CHANGELOG.en.md` 对应版本章节并追加双语「`## 安装包 / Packages`」说明与校验表，仅上传四个 APK 发布为 GitHub Pre-release（校验摘要由 GitHub 资产原生 SHA-256 与正文表格提供，不另附 `.apk.sha256` 文件）。
3. **`lsposed-repo.yml`**（GitHub Release 转为正式版 `released` 或手动指定正式版 tag 触发）：
   - 仅下载四个 APK，重新核对 GitHub 资产原生 SHA-256 摘要、Release 正文校验表与签名指纹，将 `apps/app/distribution/lsposed/{SCOPE,SOURCE_URL,SUMMARY}` 与由根 `README.md` 转换绝对链接生成的 `README.md` 推送至 `Xposed-Modules-Repo/cn.rainafter.app.gazekeep`，并以 `<versionCode>-<versionName>` 创建模块 Release（显式 `--draft=false` 触发官方 bot 索引）。
4. **`sync-dev.yml`**（`main` 推送触发）：
   - 仅以 `git merge --ff-only origin/main` 将 `dev` 快速前移对齐到 `main`，立即合拢 `dev → main` 的单层发布气泡且不在 `dev` 上制造二次 Merge Commit（若 `dev` 已有并发领先提交，明确报错提示本地 `git rebase origin/main` 保持单线）。

### 发布说明与 R8 打包规范

- **双语更新日志真源**：统一维护在 [docs/CHANGELOG.md](CHANGELOG.md) 与 [docs/CHANGELOG.en.md](CHANGELOG.en.md)，同时作为 GitHub Release 正文与官网 `/[lang]/changelog/` 的数据源。每个版本以 `# v<版本>` 一级标题起始，中文版依次包含 `## 更新日志` 与 `## 启用步骤`，英文版依次包含 `## Changelog` 与 `## Setup`；由 `verify:docs` 强制校验。
- **APK 静态与 R8 边界**：Release 启用 R8 full mode、资源压缩与原生库压缩（`useLegacyPackaging`）。应用 ProGuard 规则必须保留：ML Kit Registrar 无参构造器、`ModernHookFacade` 具名 `BeforeHooker`/`AfterHooker` 及其 `intercept(Chain)` 签名、`LegacyEntry`/`ModernEntry`/`ShellService` 反射入口，以及详细日志输出的引擎状态/门控/效果短类名。`hidden-api-stubs` 仅允许 `compileOnly`，严禁进入最终 DEX。
