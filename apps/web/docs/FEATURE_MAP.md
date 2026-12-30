# GazeKeep 官网 Feature Map（用户视角验证地图）

> 仅维护用户到达路径、前置条件与可观察终态；页面内部实现请直接阅读 `apps/web/src/`。

## 1. 基线前置与环境 doctor

- **静态与纯逻辑自检**：`pnpm --filter web lint && pnpm --filter web check && pnpm --filter web test:unit`
- **隔离浏览器回归（官方锁定 Playwright 容器）**：`pnpm --filter web test:browser:docker`
- **本地隔离预览启动**（避免占用默认 `4321` 端口）：`pnpm --filter web build:site && pnpm --filter web exec astro preview --host 127.0.0.1 --port 4329`
- **不可自动化边界**：真实移动设备 WebGPU 渲染帧率与线上 EdgeOne CDN 真实地域延迟需真机或部署后用 `node scripts/repo-tools/scripts/check-web-deploy.ts --url <URL>` 冒烟确认。

## 2. 通用驱动约定

- **视口矩阵**：桌面 `1440×900` + 移动 `390×844`；
- **语言矩阵**：`/zh/` 与 `/en/`；
- **终态轮询**：等待首屏字体、KMP Showcase 容器状态或图片 `complete` 后再断言/截图，禁用盲目 `sleep`；
- **零报错红线**：全程采集 `console.error` 与 `pageerror`，必须为 `0`。

## 3. 功能到达路径与可观察终态

| 功能域             | 用户到达路径（URL / 操作步骤）                              | 稳定选择器 / 语义特征                  | 可观察终态断言                                                 |
| :----------------- | :---------------------------------------------------------- | :------------------------------------- | :------------------------------------------------------------- |
| 根路径语言重定向   | 访问 `/`                                                    | HTTP `302` Location                    | 重定向至 `/zh/`（线上由 EdgeOne / 路由规则保证）               |
| 首页与隐私三句真源 | 打开 `/zh/` 与 `/en/`                                       | 页面主标题、隐私承诺文案、语言切换链接 | 无水平滚动溢出，隐私三句与 `docs/product.md` 真源逐字一致      |
| KMP 手机内屏展示壳 | 首页滚动至交互手机演示区域并切换标签页                      | 手机壳展示容器与内部导航按钮           | Showcase 正常挂载、点击切换状态无 JS 异常                      |
| 兼容性与路线图页   | 点击顶部导航进入 `/zh/compatibility/`、`/en/compatibility/` | 后端对比与兼容性清单区域               | 卡片布局完整、中英文切换一致、无文本裁切                       |
| 双语更新日志页     | 点击顶部导航进入 `/zh/changelog/`、`/en/changelog/`         | 版本标题列表与折叠/展开项              | 最新版本与 `docs/CHANGELOG*.md` 首节一致，双语版本集合完全对齐 |
