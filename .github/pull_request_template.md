## 变更类型

- [ ] 功能切片 / 缺陷修复（目标分支：`dev`；默认 Squash and Merge，不含版本号升号与 `CHANGELOG`）
- [ ] 封版筹备 `release/vX.Y.Z`（目标分支：`dev`；仅含 `versionCode`/`versionName`、双语 `CHANGELOG` 与实测基线）
- [ ] 发布晋升 `dev -> main`（必须使用 **Merge Commit**，保持与 `dev` 同树以复用 CI 缓存）
- [ ] 线上紧急热修复 `hotfix/vX.Y.Z-*`（目标分支：`main`，合并后立即回合 `dev`）
- [ ] 仓库工具 / 规范 / 独立官网文档（目标分支：`dev` 或 `main`）

## 改动摘要

-

## 自证验证清单

- [ ] 已运行与本次风险范围匹配的自动化门禁（写明具体命令与结果）：
  -
- [ ] 本 PR 内部针对前序提交的自修与微调已折叠，或将在合入 `dev` 时通过 Squash and Merge 收敛
- [ ] 未执行项与外部限制已如实标注（主机测试与构建不替代真机验收）：
  -

## 合并影响与回滚说明

-
