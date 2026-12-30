---
name: testing
description: 编写、运行或评审 GazeKeep 测试时加载；统一覆盖单元纯规则、Compose/Chromium 界面与截图、UiAutomator 实机旅程及风险边界。
---

# 测试与验收规范

涉及纯规则、状态机（`EngineReducer`）、跨进程协议、构建/仓库脚本、UI 交互与截图基线或真实设备旅程时加载。具体命令、七条必守不变量与实机矩阵见 [开发、测试与发布](../../../docs/development.md)，用户视角交互验收地图见 [App Feature Map](../../../apps/app/docs/FEATURE_MAP.md) 与 [官网 Feature Map](../../../apps/web/docs/FEATURE_MAP.md)。发 PR 前统一执行 `pnpm verify:pr`（联动静态守卫、PR 卫生严检与受影响单测）。

## 核心准则

- **风险驱动 Red-Green**：缺陷修复、纯规则、`EngineReducer`、解析、跨进程协议与稳定可自动复现的安全边界，**必须先写或调整最小失败测试并确认旧实现失败**，再修改实现。文档、纯格式、重命名与无行为配置变更不引入占位测试。
- **可控与隔离**：单元测试中时间、协程调度（`kotlinx-coroutines-test` 虚拟时间）、文件与系统服务必须可控；使用窄接口 fake 与临时目录隔离 fixture（`node:test` 不碰真实 Git 索引），不依赖真实摄像头、随机等待或用例执行顺序。
- **诚实断言**：测试公开行为与契约，不为凑覆盖率写无意义 getter 测试；失败时严禁删断言、放宽安全/截图阈值或无理由 skip。主机 fake、Robolectric、无头 Chromium 或构建成功均不能替代真实 ROM、硬件相机释放、无障碍 `Hold` 摘除或实际熄屏验收。

## 常见漏检与防呆清单

1. **跨层边界对称与满额往返**：编解码、导入导出与持久化测试禁止只拿小样本测 `encode -> decode` 而仅对 `decode` 单向喂大样本；必须用生产端允许的**最大合法容量**验证端到端无损往返，并对**上限 + 1** 断言显式返回错误契约，严禁顺着 `.take(limit)` 等静默截断实现编写有损断言。
2. **冷启动未加载瞬态（`loaded = false`）**：凡依赖「集合为空 / 默认值」做快捷分支（如空名单跳过覆盖确认）的 UI 入口，除了基于 `readyState(loaded = true)` 测稳态外，必须包含 `loaded = false` 瞬态用例，验证数据未就绪前入口禁用或阻断误判。
3. **异步生命周期四阶段与真实装配**：跨组件异步事务（如 SAF 选择器、权限回调 + IO 落盘）必须覆盖「就绪门禁 → 外部交互期间重建 → 回调返回后 IO 挂起中途 `Activity.destroy()` → 落盘后跨实例状态与通知同步」四阶段；验证生命周期存活时必须调用真实生产装配入口并用门控流/锁在 IO 中途触发销毁，禁用 `Dispatchers.Unconfined` + 假 `CoroutineScope` 抹平异步时间窗。
4. **跨工程共享真源联动**：修改版本号、`docs/CHANGELOG*.md` 或 `shared` 展示契约后，提交前必须同步运行下游消费者测试（如 `pnpm --filter web test:unit`）。
5. **冷缓存与无网隔离验证**：改动构建脚本、并行测试分叉或远端工具/SDK 解析（如 Robolectric、Turborepo、Gradle 配置缓存）后，**禁止只凭本机热缓存通过放行**；必须显式清空或重定向生成目录与外部下载目录（如删除构建前临时生成物、以空 `-Dmaven.repo.local=<空目录>` + 离线开关复跑 `Sync`/Gradle 任务），确认无隐式外网下载或同名依赖版本覆盖。
6. **并发生成物互斥与推送前缓存自审**：同一任务图中多条并行命令若读取同一生成文件（如 `privacy.generated.json`），必须由单一上游生成任务统一产出且生成脚本自身使用「内容未变跳过 + 同目录临时文件原子 `rename`」，并补并发与幂等单测；修改 `turbo.json` 后提交前需逐条核对消费者 `tsconfig`/检查器实际扫描路径，防止 `!tests/**` 排除或跨文件校验任务错误缓存引发假命中，并在推送 PR 前完整自审 `git diff`。
7. **二阶修复提交与状态字段读写闭环**：修复类提交在某状态（如 `Disabled`）新增字段写入或拦截分支后，必须核对该字段在同状态下的全部清除/迁移出口（如 `UserActivity`、`ScreenOff`、`BackendSelected`），单测禁止停在拦截态即结束，必须推进至「写入 → 重置 → 恢复活跃后首轮调度」完整闭环。
8. **生产装配时序与共享单例对齐**：跨模块/跨进程事件流与进程单例资源（如 LSPosed `attach()` → `configureOracle()` 订阅、`BackendSession` 与 `SelfTestCoordinator` 共享 `CaptureOwnershipCoordinator`），单测必须严格按生产真实顺序构造（先 `attach` 后 `collect`、在 `TX_REGISTER` 期间同步回调、后台与前台共享同一单例并在清理门控中途并发抢占），严禁倒置时序或各自新建空单例掩盖竞态。
9. **聚合探针的部分降级中间态矩阵**：多探针聚合快照（如 `BackendReadinessSnapshot`）除全成功与全失败外，必须独立覆盖「单可选能力失败」「单无关后端失败」「单核心/锁定依赖失败」三类中间态，确保非核心异常只降级自身而不阻断主链路。
10. **隐私日志零泄漏断言**：凡涉及探针、控制器或后台协程异常隔离，单测须结合 Robolectric `ShadowLog` 验证默认关闭调试日志时零无条件 `logcat` 输出；生产源码同步受 `pnpm verify:architecture` 的 `android.util.Log` 静态守卫约束。

## 三层测试边界

1. **单元测试（Kotlin / Web Node / 仓库工具）**：
   - `core` 与 `shared` 纯规则放 `commonTest`，Android 模块隔离协作放 `src/test`（`backend:lsposed` 与 `android` 使用 Robolectric 时开放 `java.base/jdk.internal.access`）。
   - `apps/web` 纯逻辑与脚本测试放 `tests/src/` 与 `tests/scripts/`（运行于 Vitest `unit` project）。
   - `scripts/repo-tools` 测试放 `tests/`（使用 Node 原生 `node:test`）。
2. **界面与视觉测试（Compose Roborazzi / Web Chromium）**：
   - **App（`:shared:testAndroidHostTest`）**：使用 Robolectric 4.17 原生图形、Compose UI 与 Roborazzi（392×851dp，xhdpi）。截图基线位于 `apps/app/shared/src/androidHostTest/screenshots/`；有意改版时加 `-Pgazekeep.recordScreenshots=true` 重录并逐张核对。自检预览使用无帧占位块，应用列表使用虚构样本。
   - **Web（`pnpm --filter web test:browser:docker`）**：使用 Vitest `browser` project 在官方锁定版本 Playwright 容器的真实 Chromium 中运行，严禁用 jsdom/happy-dom 替代；KMP 内屏用 `tests/fixtures/showcase.html` 模拟桥接，截图基线只在容器内校验或加 `--update` 重录。
3. **实机完整旅程（`e2e` UiAutomator + 人工矩阵）**：
   - `apps/app/e2e` 为独立进程 `com.android.test` 自插桩模块，只经 UiAutomator、shell 设置与可见文案驱动被测应用；运行 `pnpm --filter @gazekeep/app test:device` 前必须先核对设备操作授权，测试结束后恢复所改系统设置，前提不满足时以 assumption 跳过并按未执行报告。
   - 真人注视、闭眼、多脸、暗光、口袋、相机抢占、Shizuku 退路写回与 LSPosed 钩点按 [实机完整验收矩阵](../../../docs/development.md#实机完整验收矩阵) 执行并脱敏记录。
