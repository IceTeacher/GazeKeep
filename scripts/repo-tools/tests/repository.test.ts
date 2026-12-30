import assert from "node:assert/strict";
import { mkdtempSync, mkdirSync, writeFileSync, readFileSync, rmSync } from "node:fs";
import { tmpdir } from "node:os";
import { join } from "node:path";
import { fileURLToPath } from "node:url";
import { describe, test, type TestContext } from "node:test";
import { runAsync } from "../scripts/common.ts";

const ROOT = fileURLToPath(new URL("../../../", import.meta.url));
function fixture(t: TestContext) {
  const root = mkdtempSync(join(tmpdir(), "gazekeep 仓库检查 "));
  t.after(() => rmSync(root, { recursive: true, force: true }));
  function write(name: string, contents: string) {
    const path = join(root, name);
    mkdirSync(join(path, ".."), { recursive: true });
    writeFileSync(path, contents);
    return path;
  }
  function check(script: string, ...args: string[]) {
    return runAsync(process.execPath, [join(ROOT, "scripts/repo-tools/scripts", script), "--root", root, ...args], {
      capture: true,
      check: false,
    });
  }
  function docs() {
    write("docs/index.md", "# 文档\n\n[开发](development.md)\n");
    write("docs/development.md", "# 开发\n");
  }
  return { root, write, check, docs };
}

describe("仓库文档与架构守卫", { concurrency: 4 }, () => {
  test("文档导航、失效链接与缺失导航检查", async (t) => {
    const f = fixture(t);
    f.docs();
    assert.equal((await f.check("check-docs.ts")).status, 0);
    f.write("docs/development.md", "# 开发\n[缺失](missing.md)\n");
    assert.match((await f.check("check-docs.ts")).stderr, /missing.md/);
    f.write("docs/development.md", "# 开发\n");
    rmSync(join(f.root, "docs/index.md"));
    assert.match((await f.check("check-docs.ts")).stderr, /缺少 docs\/index\.md/);
  });

  test("阻断与仓库既有真源冲突的平行治理文档（PRINCIPLES/GOALS/research）", async (t) => {
    const f = fixture(t);
    f.docs();
    for (const dup of [
      "PRINCIPLES.md",
      "GOALS.md",
      "docs/PRINCIPLES.md",
      "docs/GOALS.md",
      "docs/research/2026-12-30-note.md",
    ]) {
      f.write(dup, "# 平行文档\n");
      const res = await f.check("check-docs.ts");
      assert.notEqual(res.status, 0, `${dup} 应被 check-docs 阻断`);
      assert.match(res.stderr, /平行治理文档/);
      rmSync(join(f.root, dup));
    }
    assert.equal((await f.check("check-docs.ts")).status, 0);
  });

  test("代码块不检查链接，中文重复锚点、编码路径与越界引用正确处理", async (t) => {
    const f = fixture(t);
    f.docs();
    f.write(
      "docs/development.md",
      "# 开发\n\n```md\n[示例](absent.md)\n```\n\n## 章节\n## 章节\n[本页](#开发) [重复](#章节-1)\n[编码路径](%E4%B8%AD%E6%96%87%20%E7%A9%BA%E6%A0%BC.json)\n",
    );
    f.write("docs/中文 空格.json", "{}\n");
    assert.equal((await f.check("check-docs.ts")).status, 0);
    f.write("docs/development.md", "# 开发\n[不存在](#不存在)\n[越界](../../outside.md)\n");
    const result = await f.check("check-docs.ts");
    assert.notEqual(result.status, 0);
    assert.match(result.stderr, /锚点/);
    assert.match(result.stderr, /越出仓库/);
  });

  test("检查四个核心工程 AGENTS.md 与重复 skill name", async (t) => {
    const f = fixture(t);
    f.write("AGENTS.md", "# 根规则\n");
    const result = await f.check("check-agent-assets.ts");
    assert.notEqual(result.status, 0);
    assert.match(result.stderr, /apps\/app\/AGENTS\.md/);
    for (const name of ["apps/app", "apps/web", "scripts/repo-tools"]) f.write(`${name}/AGENTS.md`, "# 工程规则\n");
    for (const name of ["first", "second"])
      f.write(`.agents/skills/${name}/SKILL.md`, "---\nname: first\ndescription: 有效的技能描述\n---\n\n# 技能\n");
    assert.match((await f.check("check-agent-assets.ts")).stderr, /重复/);
  });

  test("检查 Claude Code Skill 适配层与真源同步", async (t) => {
    const f = fixture(t);
    f.write("AGENTS.md", "# 根规则\n");
    for (const name of ["apps/app", "apps/web", "scripts/repo-tools"]) f.write(`${name}/AGENTS.md`, "# 工程规则\n");
    const skill = "---\nname: sample\ndescription: 有效的技能描述\n---\n\n# 技能\n";
    f.write(".agents/skills/sample/SKILL.md", skill);
    f.write(".claude/skills/sample/SKILL.md", skill);
    assert.equal((await f.check("check-agent-assets.ts")).status, 0);
    f.write(".claude/skills/sample/SKILL.md", `${skill}\n漂移\n`);
    assert.match((await f.check("check-agent-assets.ts")).stderr, /适配层与真源不一致/);
    f.write(".claude/skills/extra/SKILL.md", skill.replace("sample", "extra"));
    assert.match((await f.check("check-agent-assets.ts")).stderr, /未登记/);
  });

  test("架构检查阻断模块变动、非法依赖与源码目录错误", async (t) => {
    const f = fixture(t);
    const modules = [
      "android",
      "e2e",
      "shared",
      "core",
      "engine",
      "backend:a11y",
      "backend:shizuku",
      "backend:lsposed",
      "xposed",
      "bridge:protocol",
      "hidden-api-stubs",
    ];
    f.write("apps/app/settings.gradle.kts", modules.map((m) => `include(":${m}")`).join("\n"));
    for (const m of modules) f.write(`apps/app/${m.replaceAll(":", "/")}/build.gradle.kts`, "");
    assert.equal((await f.check("check-architecture.ts")).status, 0);
    f.write("apps/app/xposed/build.gradle.kts", 'compileOnly(project(":hidden-api-stubs"))');
    assert.equal((await f.check("check-architecture.ts")).status, 0);
    f.write("apps/app/xposed/build.gradle.kts", 'implementation(project(":hidden-api-stubs"))');
    assert.match((await f.check("check-architecture.ts")).stderr, /存根只能 compileOnly/);
    f.write("apps/app/xposed/build.gradle.kts", "");
    f.write("apps/app/core/build.gradle.kts", 'implementation(project(":engine"))');
    f.write("apps/app/core/src/commonMain/kotlin/wrong/Rule.kt", "package correct\nimport android.os.PowerManager\n");
    const result = await f.check("check-architecture.ts");
    assert.notEqual(result.status, 0);
    assert.match(result.stderr, /不应依赖/);
    assert.match(result.stderr, /目录与包名/);
    assert.match(result.stderr, /越界导入/);
    f.write(
      "apps/app/settings.gradle.kts",
      modules.map((m) => `include(":${m}")`).join("\n") + '\ninclude(":unexpected")\n',
    );
    assert.match((await f.check("check-architecture.ts")).stderr, /模块与边界规则不一致/);
  });

  test("架构检查阻断 App 主进程无条件 android.util.Log 并放行受控日志与 xposed", async (t) => {
    const f = fixture(t);
    const modules = [
      "android",
      "e2e",
      "shared",
      "core",
      "engine",
      "backend:a11y",
      "backend:shizuku",
      "backend:lsposed",
      "xposed",
      "bridge:protocol",
      "hidden-api-stubs",
    ];
    f.write("apps/app/settings.gradle.kts", modules.map((m) => `include(":${m}")`).join("\n"));
    for (const m of modules) f.write(`apps/app/${m.replaceAll(":", "/")}/build.gradle.kts`, "");

    // xposed 模块、测试源码与已登记且受 debugLogEnabled 门控的 Log.d 应放行。
    f.write(
      "apps/app/xposed/src/main/kotlin/cn/rainafter/app/gazekeep/xposed/Hook.kt",
      'package cn.rainafter.app.gazekeep.xposed\nimport android.util.Log\nfun run() { Log.w("Tag", "ok") }\n',
    );
    f.write(
      "apps/app/android/src/test/kotlin/cn/rainafter/app/gazekeep/ProbeTest.kt",
      'package cn.rainafter.app.gazekeep\nimport android.util.Log\nfun test() { Log.w("Tag", "ok") }\n',
    );
    f.write(
      "apps/app/android/src/main/kotlin/cn/rainafter/app/gazekeep/runtime/BackendSession.kt",
      'package cn.rainafter.app.gazekeep.runtime\nimport android.util.Log\nfun log(debugLogEnabled: Boolean) { if (debugLogEnabled) Log.d("Tag", "ok") }\n',
    );
    assert.equal((await f.check("check-architecture.ts")).status, 0);

    // 未登记的 App 主进程生产文件写入 android.util.Log 必须被阻断。
    f.write(
      "apps/app/android/src/main/kotlin/cn/rainafter/app/gazekeep/controller/Probe.kt",
      'package cn.rainafter.app.gazekeep.controller\nimport android.util.Log\nfun fail() { Log.w("Probe", "boom") }\n',
    );
    const unallowed = await f.check("check-architecture.ts");
    assert.notEqual(unallowed.status, 0);
    assert.match(unallowed.stderr, /android\.util\.Log/);

    // 清理未登记文件后，已登记文件中使用 Log.w 或缺少 debugLogEnabled 门控也必须被阻断。
    rmSync(join(f.root, "apps/app/android/src/main/kotlin/cn/rainafter/app/gazekeep/controller/Probe.kt"));
    f.write(
      "apps/app/android/src/main/kotlin/cn/rainafter/app/gazekeep/runtime/BackendSession.kt",
      'package cn.rainafter.app.gazekeep.runtime\nimport android.util.Log\nfun log(debugLogEnabled: Boolean) { if (debugLogEnabled) Log.w("Tag", "bad") }\n',
    );
    const badLevel = await f.check("check-architecture.ts");
    assert.notEqual(badLevel.status, 0);
    assert.match(badLevel.stderr, /仅允许受 debugLogEnabled 门控的 Log\.d/);

    f.write(
      "apps/app/android/src/main/kotlin/cn/rainafter/app/gazekeep/runtime/BackendSession.kt",
      'package cn.rainafter.app.gazekeep.runtime\nimport android.util.Log\nfun log() { Log.d("Tag", "ungated") }\n',
    );
    const ungated = await f.check("check-architecture.ts");
    assert.notEqual(ungated.status, 0);
    assert.match(ungated.stderr, /debugLogEnabled/);

    // 同文件存在 debugLogEnabled 标识符但调用未受肯定门控保护时，必须逐调用点精准阻断。
    const bypassCases = [
      'package cn.rainafter.app.gazekeep.runtime\nimport android.util.Log\nfun log(debugLogEnabled: Boolean) { Log.d("Tag", "ungated") }\n',
      'package cn.rainafter.app.gazekeep.runtime\nimport android.util.Log\nfun log(debugLogEnabled: Boolean) {\n  if (debugLogEnabled) { Log.d("Tag", "ok") }\n  Log.d("Tag", "leaked")\n}\n',
      'package cn.rainafter.app.gazekeep.runtime\nimport android.util.Log\nfun log(debugLogEnabled: Boolean) {\n  if (!debugLogEnabled) Log.d("Tag", "inverted")\n}\n',
      'package cn.rainafter.app.gazekeep.runtime\nimport android.util.Log\nfun log(debugLogEnabled: Boolean, force: Boolean) {\n  if (debugLogEnabled || force) Log.d("Tag", "weakened")\n}\n',
      'package cn.rainafter.app.gazekeep.runtime\nimport android.util.Log\nfun log(debugLogEnabled: Boolean) {\n  if (debugLogEnabled) { Unit } else { Log.d("Tag", "else") }\n}\n',
      'package cn.rainafter.app.gazekeep.runtime\nimport android.util.Log\nfun log(debugLogEnabled: Boolean) {\n  if (debugLogEnabled) Unit\n  Log.d("Tag", "next-stmt")\n}\n',
      'package cn.rainafter.app.gazekeep.runtime\nimport android.util.Log\nfun log() {\n  // if (debugLogEnabled)\n  Log.d("Tag", "comment-spoof")\n}\n',
      'package cn.rainafter.app.gazekeep.runtime\nimport android.util.Log as SysLog\nfun log(debugLogEnabled: Boolean) {\n  if (debugLogEnabled) SysLog.d("Tag", "aliased")\n}\n',
      'package cn.rainafter.app.gazekeep.runtime\nimport android.util.Log\nfun log(debugLogEnabled: Boolean) {\n  Log\n    .d("Tag", "multiline-ungated")\n}\n',
      'package cn.rainafter.app.gazekeep.runtime\nimport android.util.Log\nfun log(debugLogEnabled: Boolean) {\n  if (debugLogEnabled) Log\n    .w("Tag", "multiline-warn")\n}\n',
      'package cn.rainafter.app.gazekeep.runtime\nimport android.util.Log\nfun log() {\n  if (Log.d("Tag", "ungated-in-cond") > 0) {}\n}\n',
      'package cn.rainafter.app.gazekeep.runtime\nimport android.util.Log\nfun log(debugLogEnabled: Boolean) {\n  if (Log.d("Tag", "before-gate") > 0 && debugLogEnabled) {}\n}\n',
      'package cn.rainafter.app.gazekeep.runtime\nimport android.util.Log\nfun log(debugLogEnabled: Boolean) {\n  if (debugLogEnabled && Log.d("Tag", "in-cond") > 0) {}\n}\n',
      'package cn.rainafter.app.gazekeep.runtime\nimport android.util.Log.d\nfun log() {\n  d("Tag", "direct-member-import")\n}\n',
      'package cn.rainafter.app.gazekeep.runtime\nimport android.util.Log.*\nfun log() {\n  d("Tag", "wildcard-member-import")\n}\n',
      'package cn.rainafter.app.gazekeep.runtime\nimport android.util.Log\nfun log(debugLogEnabled: Boolean) {\n  if (debugLogEnabled) Log.println(Log.ERROR, "Tag", "println-banned")\n}\n',
      'package cn.rainafter.app.gazekeep.runtime\nimport android.util.Log\nfun log() {\n  val message = "result=${Log.d("Tag", "template-ungated")}"\n}\n',
      'package cn.rainafter.app.gazekeep.runtime\nimport android.util.Log\nfun log() {\n  val message = """result=${Log.d("Tag", "raw-template-ungated")}"""\n}\n',
      'package cn.rainafter.app.gazekeep.runtime\nimport android.util.Log\nfun log() {\n  val message = "nested=${run { Log.d("Tag", "nested-template-ungated") }}"\n}\n',
      'package cn.rainafter.app.gazekeep.runtime\nimport android.util.Log\nfun log() {\n  Log.`e`("Tag", "backtick-method")\n}\n',
      'package cn.rainafter.app.gazekeep.runtime\nimport android.util.Log\nfun log() {\n  `Log`.`d`("Tag", "backtick-ungated")\n}\n',
      'package cn.rainafter.app.gazekeep.runtime\nimport android.util.Log.`d`\nfun log() {\n  d("Tag", "backtick-member-import")\n}\n',
    ];
    for (const sample of bypassCases) {
      f.write("apps/app/android/src/main/kotlin/cn/rainafter/app/gazekeep/runtime/BackendSession.kt", sample);
      const result = await f.check("check-architecture.ts");
      assert.notEqual(result.status, 0, `未门控或绕过场景应被阻断：\n${sample}`);
    }

    // 多行块门控、合取门控与单行 if 门控应正常放行。
    f.write(
      "apps/app/android/src/main/kotlin/cn/rainafter/app/gazekeep/runtime/BackendSession.kt",
      [
        "package cn.rainafter.app.gazekeep.runtime",
        "import android.util.Log",
        "fun log(config: Config, extra: Boolean) {",
        '  val literalText = "Log.d(\\"Tag\\", \\"not-a-call\\")"',
        '  val escapedTemplate = "\\${Log.d(\\"Tag\\", \\"escaped\\")}"',
        '  if (config.debugLogEnabled) Log.d("Tag", "single-line")',
        "  if (config.debugLogEnabled && extra) {",
        '    val msg = "multi-line"',
        '    Log.d("Tag", msg)',
        '    if (Log.d("Tag", "outer-gated-cond") > 0) {}',
        '    val gatedTpl = "ok=${Log.d("Tag", "gated-tpl")}"',
        "  }",
        "}",
        "",
      ].join("\n"),
    );
    const gatedOk = await f.check("check-architecture.ts");
    assert.equal(gatedOk.status, 0, gatedOk.stderr);
  });

  test("架构检查阻断 Robolectric Activity 生命周期测试滥用 Dispatchers.Unconfined 并允许纯单测与显式豁免", async (t) => {
    const f = fixture(t);
    const modules = [
      "android",
      "e2e",
      "shared",
      "core",
      "engine",
      "backend:a11y",
      "backend:shizuku",
      "backend:lsposed",
      "xposed",
      "bridge:protocol",
      "hidden-api-stubs",
    ];
    f.write("apps/app/settings.gradle.kts", modules.map((m) => `include(":${m}")`).join("\n"));
    for (const m of modules) f.write(`apps/app/${m.replaceAll(":", "/")}/build.gradle.kts`, "");

    // 非生命周期测试函数使用 Dispatchers.Unconfined、与独立生命周期测试共存时应放行。
    f.write(
      "apps/app/android/src/test/kotlin/cn/rainafter/app/gazekeep/platform/SampleLifecycleTest.kt",
      [
        "package cn.rainafter.app.gazekeep.platform",
        "@RunWith(RobolectricTestRunner::class)",
        "class SampleLifecycleTest {",
        "  @Test fun pureUnitCase() {",
        "    val scope = CoroutineScope(Dispatchers.Unconfined)",
        "  }",
        "  @Test fun survivesDestroy() {",
        "    val controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()",
        "    controller.destroy()",
        "  }",
        "}",
        "",
      ].join("\n"),
    );
    assert.equal((await f.check("check-architecture.ts")).status, 0);

    // 同一生命周期测试函数内同时使用 buildActivity/destroy 与 Dispatchers.Unconfined 必须阻断。
    f.write(
      "apps/app/android/src/test/kotlin/cn/rainafter/app/gazekeep/platform/SampleLifecycleTest.kt",
      [
        "package cn.rainafter.app.gazekeep.platform",
        "@RunWith(RobolectricTestRunner::class)",
        "class SampleLifecycleTest {",
        "  @Test fun fakeAsyncDestroy() {",
        "    val scope = CoroutineScope(Dispatchers.Unconfined)",
        "    val controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()",
        "    controller.destroy()",
        "  }",
        "}",
        "",
      ].join("\n"),
    );
    const blocked = await f.check("check-architecture.ts");
    assert.notEqual(blocked.status, 0);
    assert.match(blocked.stderr, /Dispatchers\.Unconfined/);
    assert.match(blocked.stderr, /CountDownLatch/);

    // 显式注明 // unconfined-ok: <原因> 时放行。
    f.write(
      "apps/app/android/src/test/kotlin/cn/rainafter/app/gazekeep/platform/SampleLifecycleTest.kt",
      [
        "package cn.rainafter.app.gazekeep.platform",
        "@RunWith(RobolectricTestRunner::class)",
        "class SampleLifecycleTest {",
        "  @Test fun explicitlyOptedOut() {",
        "    val scope = CoroutineScope(Dispatchers.Unconfined) // unconfined-ok: 仅同步初始化非 IO 状态",
        "    val controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()",
        "    controller.destroy()",
        "  }",
        "}",
        "",
      ].join("\n"),
    );
    assert.equal((await f.check("check-architecture.ts")).status, 0);
  });

  test("双语聚合 CHANGELOG 校验版本配对、章节结构与提取指定版本", async (t) => {
    const f = fixture(t);
    f.docs();
    const validZh = "# v1.2.0\n\n## 更新日志\n\n### 修复\n\n- 修复问题。\n\n## 启用步骤\n\n- 打开总开关。\n";
    const validEn =
      "# v1.2.0\n\n## Changelog\n\n### Fixed\n\n- Fix an issue.\n\n## Setup\n\n- Turn on the main toggle.\n";
    f.write("docs/CHANGELOG.md", validZh);
    // 缺少配对英文 CHANGELOG 时报错。
    assert.match((await f.check("check-docs.ts")).stderr, /CHANGELOG\.en\.md/);
    f.write("docs/CHANGELOG.en.md", validEn);
    const validResult = await f.check("check-docs.ts");
    assert.equal(validResult.status, 0, validResult.stderr);

    // 测试 --extract-release 提取先中文后英文的双语章节
    const out = join(f.root, "extracted.md");
    const extractOk = await f.check("check-docs.ts", "--extract-release", "v1.2.0", "--output", out);
    assert.equal(extractOk.status, 0, extractOk.stderr);
    const extracted = readFileSync(out, "utf8");
    assert.match(extracted, /^## 更新日志\n/);
    assert.match(extracted, /\n\n---\n\n## Changelog\n/);
    assert.match(extracted, /\n\n## Setup\n/);
    assert.ok(extracted.indexOf("## 更新日志") < extracted.indexOf("## 启用步骤"));
    assert.ok(extracted.indexOf("## 启用步骤") < extracted.indexOf("## Changelog"));
    assert.ok(extracted.indexOf("## Changelog") < extracted.indexOf("## Setup"));
    assert.doesNotMatch(extracted, /^# v1\.2\.0/m);

    const extractMissing = await f.check("check-docs.ts", "--extract-release", "v9.9.9");
    assert.notEqual(extractMissing.status, 0);
    assert.match(extractMissing.stderr, /v9\.9\.9/);

    for (const badZh of [
      `${validZh}\n## 安装包\n\n由 CI 生成。\n`,
      "# v1.2.0\n\n## 启用步骤\n\n- 打开总开关。\n\n## 更新日志\n\n- 修复问题。\n",
      "# v1.2.0\n\n## 更新日志\n\n- 修复问题。\n",
      "# GazeKeep 1.2.0\n\n## 更新日志\n\n- 修复。\n\n## 启用步骤\n\n- 开启。\n",
    ]) {
      f.write("docs/CHANGELOG.md", badZh);
      assert.notEqual((await f.check("check-docs.ts")).status, 0, badZh);
    }
    f.write("docs/CHANGELOG.md", validZh);

    for (const badEn of [
      "# v1.2.0\n\n## Setup\n\n- Turn on.\n\n## Changelog\n\n- Fixed.\n",
      "# v1.2.0\n\n## Changelog\n\n- Fixed.\n",
      "# v1.1.9\n\n## Changelog\n\n- Fixed.\n\n## Setup\n\n- Turn on.\n",
    ]) {
      f.write("docs/CHANGELOG.en.md", badEn);
      assert.notEqual((await f.check("check-docs.ts")).status, 0, badEn);
    }
  });
});
