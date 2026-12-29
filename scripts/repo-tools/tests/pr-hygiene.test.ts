import assert from "node:assert/strict";
import { mkdtempSync, mkdirSync, rmSync, writeFileSync } from "node:fs";
import { tmpdir } from "node:os";
import { join } from "node:path";
import { fileURLToPath } from "node:url";
import { describe, test, type TestContext } from "node:test";
import { run, runAsync } from "../scripts/common.ts";

const ROOT = fileURLToPath(new URL("../../../", import.meta.url));
const SCRIPT = join(ROOT, "scripts/repo-tools/scripts/check-pr-hygiene.ts");

function gitFixture(t: TestContext) {
  const root = mkdtempSync(join(tmpdir(), "gazekeep pr 卫生检查 "));
  t.after(() => rmSync(root, { recursive: true, force: true }));
  const git = (...args: string[]) => run("git", args, { cwd: root, capture: true });
  git("init", "-b", "dev");
  git("config", "user.name", "Test User");
  git("config", "user.email", "test@example.com");

  function write(relPath: string, content: string) {
    const full = join(root, relPath);
    mkdirSync(join(full, ".."), { recursive: true });
    writeFileSync(full, content, "utf8");
  }
  function commit(message: string) {
    git("add", "-A");
    git("commit", "-m", message);
    return git("rev-parse", "HEAD").stdout.trim();
  }
  function check(...args: string[]) {
    return runAsync(process.execPath, [SCRIPT, "--root", root, ...args], {
      capture: true,
      check: false,
    });
  }

  write(
    "apps/app/android/build.gradle.kts",
    'android {\n  defaultConfig {\n    versionCode = 11\n    versionName = "1.2.0"\n  }\n}\n',
  );
  write("docs/CHANGELOG.md", "# v1.2.0\n");
  const base = commit("chore(deps): 🔨 初始化测试基线");
  return { root, write, commit, check, base };
}

describe("PR 卫生与拆分守卫", { concurrency: 4 }, () => {
  test("干净小功能 PR 零告警通过", async (t) => {
    const f = gitFixture(t);
    f.write("apps/app/core/src/commonMain/kotlin/A.kt", "fun a() = 1\n");
    f.write("apps/app/core/src/commonTest/kotlin/ATest.kt", "fun testA() {}\n");
    const head = f.commit("feat(core): ✨ 新增轻量规则");

    const res = await f.check("--base", f.base, "--head", head, "--strict");
    assert.equal(res.status, 0, res.stderr || res.stdout);
    assert.match(res.stdout, /PR 卫生检查通过/);
  });

  test("纯封版 PR 与小型热修复 PR 不触发混杂告警", async (t) => {
    const f = gitFixture(t);
    f.write(
      "apps/app/android/build.gradle.kts",
      'android {\n  defaultConfig {\n    versionCode = 12\n    versionName = "1.2.1"\n  }\n}\n',
    );
    f.write("docs/CHANGELOG.md", "# v1.2.1\n\n# v1.2.0\n");
    const releaseHead = f.commit("chore(release): 🔖 升级至 v1.2.1");
    const releaseRes = await f.check("--base", f.base, "--head", releaseHead, "--strict");
    assert.equal(releaseRes.status, 0, releaseRes.stderr || releaseRes.stdout);

    // 附带 2 个源码修复文件的小型热修复应放行
    f.write("apps/app/core/src/commonMain/kotlin/Fix1.kt", "fun fix1() = 1\n");
    f.write("apps/app/core/src/commonMain/kotlin/Fix2.kt", "fun fix2() = 2\n");
    const hotfixHead = f.commit("fix(core): 🐛 紧急修复热修复边界");
    const hotfixRes = await f.check(
      "--base",
      f.base,
      "--head",
      hotfixHead,
      "--head-ref",
      "hotfix/v1.2.1-crash",
      "--strict",
    );
    assert.equal(hotfixRes.status, 0, hotfixRes.stderr || hotfixRes.stdout);
  });

  test("功能开发与版本升号混杂触发告警，默认软告警退出码 0", async (t) => {
    const f = gitFixture(t);
    f.write(
      "apps/app/android/build.gradle.kts",
      'android {\n  defaultConfig {\n    versionCode = 12\n    versionName = "1.2.1"\n  }\n}\n',
    );
    for (let i = 1; i <= 6; i++) {
      f.write(`apps/app/core/src/commonMain/kotlin/Feature${i}.kt`, `fun f${i}() = ${i}\n`);
    }
    const head = f.commit("feat(core): ✨ 大功能夹带版本升号");

    const soft = await f.check("--base", f.base, "--head", head, "--github-annotations");
    assert.equal(soft.status, 0);
    assert.match(soft.stdout, /::warning::/);
    assert.match(soft.stdout, /版本升号/);

    const strict = await f.check("--base", f.base, "--head", head, "--strict");
    assert.notEqual(strict.status, 0);
    assert.match(strict.stderr, /版本升号/);
  });

  test("生产源码净体量超阈值触发拆分告警，纯测试与截图增长不误报", async (t) => {
    const f = gitFixture(t);
    const bigTest = Array.from({ length: 1500 }, (_, i) => `val t${i} = ${i}`).join("\n") + "\n";
    f.write("apps/app/shared/src/androidHostTest/kotlin/BigUiTest.kt", bigTest);
    const testOnlyHead = f.commit("test(shared): ✅ 补充大量 UI 测试");
    assert.equal((await f.check("--base", f.base, "--head", testOnlyHead, "--strict")).status, 0);

    const bigProd = Array.from({ length: 1300 }, (_, i) => `fun p${i}() = ${i}`).join("\n") + "\n";
    f.write("apps/app/shared/src/commonMain/kotlin/HugeScreen.kt", bigProd);
    const bigHead = f.commit("feat(shared): ✨ 单 PR 写入超量生产源码");
    const res = await f.check("--base", f.base, "--head", bigHead, "--strict");
    assert.notEqual(res.status, 0);
    assert.match(res.stderr, /体量偏大/);
  });

  test("高频自修同一源码文件与混改仓库工具触发对应告警", async (t) => {
    const f = gitFixture(t);
    let head = f.base;
    for (let i = 1; i <= 10; i++) {
      f.write("apps/app/shared/src/commonMain/kotlin/Wizard.kt", `fun step() = ${i}\n`);
      head = f.commit(`fix(shared): 🐛 第 ${i} 次修补向导`);
    }
    f.write("scripts/repo-tools/scripts/new-tool.ts", "export const x = 1;\n");
    head = f.commit("chore(dev-workflow): 🔨 顺手新增仓库脚本");

    const res = await f.check("--base", f.base, "--head", head, "--strict");
    assert.notEqual(res.status, 0);
    assert.match(res.stderr, /反复修改/);
    assert.match(res.stderr, /仓库工具或 Skill/);
  });

  test("Android 变体测试目录不计入生产源码或业务代码，selftest 主源码仍受检", async (t) => {
    const f = gitFixture(t);
    const bigVariantTest = Array.from({ length: 1300 }, (_, i) => `val v${i} = ${i}`).join("\n") + "\n";
    f.write(
      "apps/app/backend/shizuku/src/testDebug/kotlin/cn/rainafter/app/gazekeep/backend/shizuku/UserActivityFaultInjectionTest.kt",
      bigVariantTest,
    );
    f.write("apps/app/android/src/androidTestDebug/kotlin/SmokeTest.kt", "fun smoke() {}\n");
    f.write("scripts/repo-tools/scripts/new-tool.ts", "export const ok = true;\n");
    const variantTestOnly = f.commit("chore(dev-workflow): 🔨 调整测试与仓库工具脚本");

    const okRes = await f.check("--base", f.base, "--head", variantTestOnly, "--strict");
    assert.equal(okRes.status, 0, okRes.stderr || okRes.stdout);
    assert.match(okRes.stdout, /生产源码 1 行 \/ 1 文件/);

    // 生产源码包名中的 selftest 不可被误判为测试目录。
    f.write(
      "apps/app/android/src/main/kotlin/cn/rainafter/app/gazekeep/selftest/SelfTestCoordinator.kt",
      "class SelfTestCoordinator\n",
    );
    const mixedWithSelfTest = f.commit("feat(android): ✨ 同时改动 selftest 生产源码");
    const mixedRes = await f.check("--base", f.base, "--head", mixedWithSelfTest, "--strict");
    assert.notEqual(mixedRes.status, 0);
    assert.match(mixedRes.stderr, /仓库工具或 Skill/);
  });

  test("dev 晋升 main 的发布 PR 豁免拆分告警并提示使用 Merge Commit", async (t) => {
    const f = gitFixture(t);
    f.write(
      "apps/app/android/build.gradle.kts",
      'android {\n  defaultConfig {\n    versionCode = 12\n    versionName = "1.2.1"\n  }\n}\n',
    );
    const bigProd = Array.from({ length: 1500 }, (_, i) => `fun p${i}() = ${i}`).join("\n") + "\n";
    for (let i = 1; i <= 6; i++) {
      f.write(`apps/app/core/src/commonMain/kotlin/Module${i}.kt`, bigProd);
    }
    const head = f.commit("chore(release): 🔖 聚合多个功能切片晋升发版");

    const res = await f.check("--base", f.base, "--head", head, "--base-ref", "main", "--head-ref", "dev", "--strict");
    assert.equal(res.status, 0, res.stderr || res.stdout);
    assert.match(res.stdout, /Merge Commit/);
  });
});
