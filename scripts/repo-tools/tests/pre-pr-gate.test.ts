import assert from "node:assert/strict";
import { mkdirSync, mkdtempSync, rmSync, writeFileSync } from "node:fs";
import { tmpdir } from "node:os";
import { join } from "node:path";
import test from "node:test";
import { buildPrePrPlan, detectBaseRef } from "../scripts/pre-pr-gate.ts";
import { run } from "../scripts/common.ts";

test("pre-pr 门禁按改动范围规划最小充分检查步骤", () => {
  const docsOnly = buildPrePrPlan(["docs/index.md"], { base: "origin/dev", skipTests: false });
  assert.equal(docsOnly.runAppTests, false);
  assert.equal(docsOnly.runWebQuality, false);

  const appOnly = buildPrePrPlan(["apps/app/core/src/commonMain/kotlin/A.kt"], { base: "dev", skipTests: false });
  assert.equal(appOnly.runAppTests, true);
  assert.equal(appOnly.runWebQuality, true);

  const webOnly = buildPrePrPlan(["apps/web/src/pages/[lang]/index.astro"], { base: "dev", skipTests: false });
  assert.equal(webOnly.runAppTests, false);
  assert.equal(webOnly.runWebQuality, true);

  const skipped = buildPrePrPlan(["apps/web/src/pages/[lang]/index.astro"], { base: "dev", skipTests: true });
  assert.equal(skipped.runAppTests, false);
  assert.equal(skipped.runWebQuality, false);
});

test("detectBaseRef 在独立仓库中按 dev -> main 顺序回退解析默认基准", (t) => {
  const root = mkdtempSync(join(tmpdir(), "gazekeep pre-pr base "));
  t.after(() => rmSync(root, { recursive: true, force: true }));
  const git = (...args: string[]) => run("git", args, { cwd: root, capture: true }).stdout.trim();
  git("init", "--quiet", "--initial-branch=dev");
  git("config", "user.name", "Test");
  git("config", "user.email", "test@example.invalid");
  git("config", "commit.gpgsign", "false");
  writeFileSync(join(root, "README.md"), "# test\n");
  git("add", "--", "README.md");
  git("commit", "--quiet", "-m", "chore(docs): 🔨 初始化测试仓库");
  git("checkout", "--quiet", "-b", "chore/sample");
  assert.equal(detectBaseRef(root), "dev");

  mkdirSync(join(root, "docs"), { recursive: true });
  writeFileSync(join(root, "docs/a.md"), "# a\n");
  assert.equal(detectBaseRef(root, "HEAD"), "HEAD");
});
