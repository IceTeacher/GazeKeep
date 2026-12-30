import assert from "node:assert/strict";
import { mkdirSync, mkdtempSync, rmSync, writeFileSync } from "node:fs";
import { tmpdir } from "node:os";
import { join } from "node:path";
import test from "node:test";
import { ANDROID_HOST_TEST_TASKS } from "../scripts/android-modules.ts";
import { analyzePrHygiene, inspectGitRange } from "../scripts/check-pr-hygiene.ts";
import { buildPrePrPlan, collectRangeAndLocalFiles, detectBaseRef } from "../scripts/pre-pr-gate.ts";
import { run } from "../scripts/common.ts";

test("pre-pr 门禁按改动范围规划最小充分检查步骤与精确 Android 宿主单测任务", () => {
  const docsOnly = buildPrePrPlan(["docs/index.md", "apps/app/docs/FEATURE_MAP.md"], {
    base: "origin/dev",
    skipTests: false,
  });
  assert.equal(docsOnly.runAppTests, false);
  assert.deepEqual(docsOnly.appTestTasks, []);
  assert.equal(docsOnly.runWebQuality, false);

  const engineOnly = buildPrePrPlan(["apps/app/engine/src/main/kotlin/A.kt"], { base: "dev", skipTests: false });
  assert.equal(engineOnly.runAppTests, true);
  assert.deepEqual(engineOnly.appTestTasks, [":engine:testDebugUnitTest", ":android:testDebugUnitTest"]);
  assert.equal(engineOnly.runWebQuality, false);

  const e2eOnly = buildPrePrPlan(["apps/app/e2e/src/main/kotlin/A.kt"], { base: "dev", skipTests: false });
  assert.equal(e2eOnly.runAppTests, false);
  assert.deepEqual(e2eOnly.appTestTasks, []);

  const rootConfig = buildPrePrPlan(["package.json"], { base: "dev", skipTests: false });
  assert.equal(rootConfig.runAppTests, true);
  assert.deepEqual(rootConfig.appTestTasks, [...ANDROID_HOST_TEST_TASKS]);
  assert.equal(rootConfig.runWebQuality, true);

  const webOnly = buildPrePrPlan(["apps/web/src/pages/[lang]/index.astro"], { base: "dev", skipTests: false });
  assert.equal(webOnly.runAppTests, false);
  assert.deepEqual(webOnly.appTestTasks, []);
  assert.equal(webOnly.runWebQuality, true);

  const skipped = buildPrePrPlan(["apps/app/core/src/commonMain/kotlin/A.kt"], { base: "dev", skipTests: true });
  assert.equal(skipped.runAppTests, false);
  assert.deepEqual(skipped.appTestTasks, []);
  assert.equal(skipped.runWebQuality, false);
});

test("工作区未提交的本地 Android 改动纳入完整改动集并选中对应宿主单测任务", (t) => {
  const root = mkdtempSync(join(tmpdir(), "gazekeep pre-pr local "));
  t.after(() => rmSync(root, { recursive: true, force: true }));
  const git = (...args: string[]) => run("git", args, { cwd: root, capture: true }).stdout.trim();
  git("init", "--quiet", "--initial-branch=dev");
  git("config", "user.name", "Test");
  git("config", "user.email", "test@example.invalid");
  git("config", "commit.gpgsign", "false");

  writeFileSync(join(root, "README.md"), "# test\n");
  git("add", "--", "README.md");
  git("commit", "--quiet", "-m", "chore(docs): 🔨 初始化测试仓库");
  git("checkout", "--quiet", "-b", "feat/local-engine");

  // 已提交改动仅涉及文档，本地工作区存在未提交的 engine 源码修改。
  mkdirSync(join(root, "docs"), { recursive: true });
  writeFileSync(join(root, "docs/note.md"), "# note\n");
  git("add", "--", "docs/note.md");
  git("commit", "--quiet", "-m", "docs(docs): 📝 新增说明文档");

  const localEngine = "apps/app/engine/src/main/kotlin/LocalEdit.kt";
  mkdirSync(join(root, "apps/app/engine/src/main/kotlin"), { recursive: true });
  writeFileSync(join(root, localEngine), "class LocalEdit\n");

  const allFiles = collectRangeAndLocalFiles(root, "dev");
  assert.ok(allFiles.includes("docs/note.md"));
  assert.ok(allFiles.includes(localEngine));
  const plan = buildPrePrPlan(allFiles, { base: "dev", skipTests: false });
  assert.equal(plan.runAppTests, true);
  assert.deepEqual(plan.appTestTasks, [":engine:testDebugUnitTest", ":android:testDebugUnitTest"]);
});

test("detectBaseRef 按当前分支选择默认基准：主题分支选 dev，dev 晋升选 main，缺少目标时报错", (t) => {
  const root = mkdtempSync(join(tmpdir(), "gazekeep pre-pr base "));
  t.after(() => rmSync(root, { recursive: true, force: true }));
  const git = (...args: string[]) => run("git", args, { cwd: root, capture: true }).stdout.trim();
  git("init", "--quiet", "--initial-branch=main");
  git("config", "user.name", "Test");
  git("config", "user.email", "test@example.invalid");
  git("config", "commit.gpgsign", "false");
  writeFileSync(join(root, "README.md"), "# test\n");
  git("add", "--", "README.md");
  git("commit", "--quiet", "-m", "chore(docs): 🔨 初始化测试仓库");

  // 模拟 dev 分支存在且已推送 origin/dev，并且领先 main 一个 engine 提交。
  git("checkout", "--quiet", "-b", "dev");
  mkdirSync(join(root, "apps/app/engine/src/main/kotlin"), { recursive: true });
  writeFileSync(join(root, "apps/app/engine/src/main/kotlin/ReleaseFeature.kt"), "class ReleaseFeature\n");
  git("add", "--", "apps/app/engine/src/main/kotlin/ReleaseFeature.kt");
  git("commit", "--quiet", "-m", "feat(engine): ✨ 新增引擎能力");
  git("update-ref", "refs/remotes/origin/dev", "HEAD");

  // 在 dev 分支上默认基准必须落到 main（而非 origin/dev），才能识别 dev -> main 晋升范围与受影响测试。
  const devBase = detectBaseRef(root);
  assert.equal(devBase, "main");
  const devFiles = collectRangeAndLocalFiles(root, devBase);
  assert.deepEqual(devFiles, ["apps/app/engine/src/main/kotlin/ReleaseFeature.kt"]);
  const devPlan = buildPrePrPlan(devFiles, { base: devBase, skipTests: false });
  assert.equal(devPlan.runAppTests, true);
  assert.deepEqual(devPlan.appTestTasks, [":engine:testDebugUnitTest", ":android:testDebugUnitTest"]);
  const promotionReport = analyzePrHygiene(
    inspectGitRange(root, devBase, "HEAD", { baseRef: devBase, headRef: "dev", includeWorkingTree: true }),
  );
  assert.equal(promotionReport.isPromotionPr, true);

  // 若同时存在 origin/main，dev 分支优先选择 origin/main。
  git("update-ref", "refs/remotes/origin/main", "main");
  assert.equal(detectBaseRef(root), "origin/main");

  // 在主题分支上优先选择 origin/dev，显式参数始终优先生效。
  git("checkout", "--quiet", "-b", "chore/sample");
  assert.equal(detectBaseRef(root), "origin/dev");
  assert.equal(detectBaseRef(root, "HEAD"), "HEAD");

  // 在 main 分支上不回退到 dev；存在 origin/main 时选 origin/main，缺失时显式报错要求 --base。
  git("checkout", "--quiet", "main");
  assert.equal(detectBaseRef(root), "origin/main");
  git("update-ref", "-d", "refs/remotes/origin/main");
  assert.throws(() => detectBaseRef(root), /--base/);

  // 若 dev 分支缺少任何 main 基准，同样显式报错而不回退到 dev 自身。
  git("checkout", "--quiet", "dev");
  git("branch", "-D", "main");
  assert.throws(() => detectBaseRef(root), /--base/);
});

test("严格 PR 卫生检查纳入工作区未提交与未跟踪改动以拦截混杂和超体量", (t) => {
  const root = mkdtempSync(join(tmpdir(), "gazekeep pre-pr hygiene local "));
  t.after(() => rmSync(root, { recursive: true, force: true }));
  const git = (...args: string[]) => run("git", args, { cwd: root, capture: true }).stdout.trim();
  git("init", "--quiet", "--initial-branch=dev");
  git("config", "user.name", "Test");
  git("config", "user.email", "test@example.invalid");
  git("config", "commit.gpgsign", "false");

  writeFileSync(join(root, "README.md"), "# test\n");
  git("add", "--", "README.md");
  git("commit", "--quiet", "-m", "chore(docs): 🔨 初始化测试仓库");
  git("checkout", "--quiet", "-b", "feat/mixed-uncommitted");

  // 仅在工作区新增未跟踪的业务源码与仓库工具脚本（零新提交）。
  mkdirSync(join(root, "apps/app/engine/src/main/kotlin"), { recursive: true });
  writeFileSync(join(root, "apps/app/engine/src/main/kotlin/EngineEdit.kt"), "class EngineEdit\n".repeat(10));
  mkdirSync(join(root, "scripts/repo-tools/scripts"), { recursive: true });
  writeFileSync(join(root, "scripts/repo-tools/scripts/helper.ts"), "export const ok = true;\n".repeat(1250));

  const metrics = inspectGitRange(root, "dev", "HEAD", {
    baseRef: "dev",
    headRef: "feat/mixed-uncommitted",
    includeWorkingTree: true,
  });
  assert.equal(metrics.prodFiles.length, 2);
  assert.equal(metrics.prodNetLines, 1260);
  assert.equal(metrics.touchesAppOrWebProd, true);
  assert.equal(metrics.touchesDevWorkflow, true);

  const report = analyzePrHygiene(metrics);
  const codes = report.warnings.map((w) => w.code);
  assert.ok(codes.includes("mixed-dev-workflow"), `应检出 mixed-dev-workflow，实际为 ${codes.join(",")}`);
  assert.ok(codes.includes("oversized-pr"), `应检出 oversized-pr，实际为 ${codes.join(",")}`);
});
