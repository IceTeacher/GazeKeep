import assert from "node:assert/strict";
import { mkdirSync, mkdtempSync, rmSync, writeFileSync } from "node:fs";
import { tmpdir } from "node:os";
import { join } from "node:path";
import test, { type TestContext } from "node:test";
import { classifyChanges, verifiedSource } from "../scripts/ci-changes.ts";
import {
  ANDROID_FULL_VERIFY_TASKS,
  ANDROID_HOST_TEST_TASKS,
  CORE_WEB_COMPILE_TASKS,
  selectAndroidTestTasks,
} from "../scripts/android-modules.ts";
import { collectChangedFiles } from "../scripts/android-task.ts";
import { run } from "../scripts/common.ts";
import { checkWebDeploy } from "../scripts/check-web-deploy.ts";

test("改动范围按工程与模块依赖闭包归类，不再对无关工作流或工具误触全量回归", () => {
  const empty = {
    app: false,
    web: false,
    webKmp: false,
    webBrowser: false,
    coreWebCompile: false,
    full: false,
    appTasks: [],
  };
  for (const path of [
    "docs/index.md",
    "scripts/repo-tools/scripts/check-docs.ts",
    "scripts/repo-tools/scripts/check-apk.ts",
    ".github/workflows/release.yml",
    ".github/workflows/lsposed-repo.yml",
    ".github/ISSUE_TEMPLATE/bug.yml",
  ]) {
    assert.deepEqual(classifyChanges([path]), empty, path);
  }

  assert.deepEqual(classifyChanges(["apps/app/xposed/src/main/kotlin/A.kt"]), {
    app: true,
    web: false,
    webKmp: false,
    webBrowser: false,
    coreWebCompile: false,
    full: false,
    appTasks: [
      ":android:assembleDebug",
      ":android:lintDebug",
      ":xposed:testDebugUnitTest",
      ":android:testDebugUnitTest",
    ],
  });

  assert.deepEqual(classifyChanges(["apps/app/backend/shizuku/src/main/kotlin/A.kt"]), {
    app: true,
    web: false,
    webKmp: false,
    webBrowser: false,
    coreWebCompile: false,
    full: false,
    appTasks: [
      ":android:assembleDebug",
      ":android:lintDebug",
      ":backend:shizuku:testDebugUnitTest",
      ":android:testDebugUnitTest",
    ],
  });

  assert.deepEqual(classifyChanges(["apps/app/e2e/src/main/kotlin/A.kt"]), {
    app: true,
    web: false,
    webKmp: false,
    webBrowser: false,
    coreWebCompile: false,
    full: false,
    appTasks: [":e2e:assembleDebug"],
  });

  assert.deepEqual(classifyChanges(["apps/app/shared/src/commonMain/kotlin/A.kt"]), {
    app: true,
    web: true,
    webKmp: true,
    webBrowser: false,
    coreWebCompile: false,
    full: false,
    appTasks: [
      ":android:assembleDebug",
      ":android:lintDebug",
      ":e2e:assembleDebug",
      ":android:testDebugUnitTest",
      ":shared:testAndroidHostTest",
    ],
  });

  assert.deepEqual(classifyChanges(["apps/app/shared/src/commonMain/composeResources/values/strings.xml"]), {
    app: true,
    web: true,
    webKmp: true,
    webBrowser: true,
    coreWebCompile: false,
    full: false,
    appTasks: [
      ":android:assembleDebug",
      ":android:lintDebug",
      ":e2e:assembleDebug",
      ":android:testDebugUnitTest",
      ":shared:testAndroidHostTest",
    ],
  });

  assert.deepEqual(classifyChanges(["apps/app/core/src/commonMain/kotlin/A.kt"]), {
    app: true,
    web: true,
    webKmp: true,
    webBrowser: false,
    coreWebCompile: true,
    full: false,
    appTasks: [
      ":android:assembleDebug",
      ":android:lintDebug",
      ":e2e:assembleDebug",
      ":core:testAndroidHostTest",
      ":engine:testDebugUnitTest",
      ":backend:a11y:testDebugUnitTest",
      ":backend:shizuku:testDebugUnitTest",
      ":backend:lsposed:testDebugUnitTest",
      ":android:testDebugUnitTest",
      ":shared:testAndroidHostTest",
      ...CORE_WEB_COMPILE_TASKS,
    ],
  });

  assert.deepEqual(classifyChanges(["apps/app/android/build.gradle.kts"]), {
    app: true,
    web: true,
    webKmp: true,
    webBrowser: false,
    coreWebCompile: false,
    full: false,
    appTasks: [":android:assembleDebug", ":android:lintDebug", ":e2e:assembleDebug", ":android:testDebugUnitTest"],
  });

  assert.deepEqual(classifyChanges(["apps/web/src/pages/zh/index.astro"]), {
    app: false,
    web: true,
    webKmp: false,
    webBrowser: true,
    coreWebCompile: false,
    full: false,
    appTasks: [],
  });

  assert.deepEqual(classifyChanges(["apps/web/edge-functions/stats/[[path]].ts"]), {
    app: false,
    web: true,
    webKmp: false,
    webBrowser: false,
    coreWebCompile: false,
    full: false,
    appTasks: [],
  });

  for (const docPath of ["docs/CHANGELOG.md", "docs/CHANGELOG.en.md"]) {
    assert.deepEqual(
      classifyChanges([docPath]),
      {
        app: false,
        web: true,
        webKmp: false,
        webBrowser: false,
        coreWebCompile: false,
        full: false,
        appTasks: [],
      },
      docPath,
    );
  }

  for (const docPath of [
    "docs/product.md",
    "docs/assets/screenshot-diagnostics.png",
    "docs/assets/screenshot-settings-en.png",
  ]) {
    assert.deepEqual(
      classifyChanges([docPath]),
      {
        app: false,
        web: true,
        webKmp: false,
        webBrowser: true,
        coreWebCompile: false,
        full: false,
        appTasks: [],
      },
      docPath,
    );
  }

  for (const path of [
    "apps/app/gradle/libs.versions.toml",
    "apps/app/kotlin-js-store/yarn.lock",
    "apps/app/settings.gradle.kts",
  ]) {
    assert.deepEqual(
      classifyChanges([path]),
      {
        app: true,
        web: true,
        webKmp: true,
        webBrowser: false,
        coreWebCompile: true,
        full: false,
        appTasks: [...ANDROID_FULL_VERIFY_TASKS, ...CORE_WEB_COMPILE_TASKS],
      },
      path,
    );
  }

  assert.deepEqual(classifyChanges(["scripts/repo-tools/scripts/android-task.ts"]), {
    app: true,
    web: false,
    webKmp: false,
    webBrowser: false,
    coreWebCompile: false,
    full: false,
    appTasks: [...ANDROID_FULL_VERIFY_TASKS],
  });
});

test("本地增量宿主单测按依赖闭包裁剪且跳过构建、lint 与 e2e 编译", () => {
  assert.deepEqual(selectAndroidTestTasks(["docs/index.md", "apps/web/src/pages/zh/index.astro"], false), []);
  assert.deepEqual(selectAndroidTestTasks(["apps/app/e2e/src/main/kotlin/A.kt"], false), []);
  assert.deepEqual(selectAndroidTestTasks(["apps/app/backend/shizuku/src/main/kotlin/A.kt"], false), [
    ":backend:shizuku:testDebugUnitTest",
    ":android:testDebugUnitTest",
  ]);
  assert.deepEqual(selectAndroidTestTasks(["apps/app/shared/src/commonMain/kotlin/A.kt"], false), [
    ":android:testDebugUnitTest",
    ":shared:testAndroidHostTest",
  ]);
  assert.deepEqual(selectAndroidTestTasks(["apps/app/gradle/libs.versions.toml"], false), [...ANDROID_HOST_TEST_TASKS]);
  assert.deepEqual(selectAndroidTestTasks(null, false), [...ANDROID_HOST_TEST_TASKS]);
  assert.deepEqual(selectAndroidTestTasks(["apps/app/xposed/src/main/kotlin/A.kt"], true), [
    ...ANDROID_HOST_TEST_TASKS,
  ]);
});

test("增量变更收集保留中文文件路径并在缺失上游基线时保守回退全量", (t) => {
  const root = mkdtempSync(join(tmpdir(), "gazekeep 增量路径 "));
  t.after(() => rmSync(root, { recursive: true, force: true }));
  const git = (...args: string[]) => run("git", args, { cwd: root, capture: true }).stdout.trim();
  git("init", "--quiet", "--initial-branch=dev");
  git("config", "user.name", "CI Test");
  git("config", "user.email", "ci-test@example.invalid");
  git("config", "commit.gpgsign", "false");
  // 显式开启 Git 默认的 core.quotepath，验证非 ASCII 中文路径不会被转义截断。
  git("config", "core.quotepath", "true");

  writeFileSync(join(root, "README.md"), "# test\n");
  git("add", "--", "README.md");
  git("commit", "--quiet", "-m", "init");
  const baseSha = git("rev-parse", "HEAD");

  // 1) 未跟踪中文路径文件应完整保留原始 UTF-8 路径并命中 :core 闭包。
  const zhRelative = "apps/app/core/src/commonTest/kotlin/注视测试.kt";
  mkdirSync(join(root, "apps/app/core/src/commonTest/kotlin"), { recursive: true });
  writeFileSync(join(root, zhRelative), "class Test\n");
  const untracked = collectChangedFiles(root);
  assert.deepEqual(untracked, [zhRelative]);
  assert.ok(selectAndroidTestTasks(untracked, false).includes(":core:testAndroidHostTest"));

  // 2) 提交后工作区干净且未配置 upstream 时，返回 null 以回退全量单测而非静默跳过。
  git("add", "--", zhRelative);
  git("commit", "--quiet", "-m", "add zh test");
  assert.equal(collectChangedFiles(root), null);
  assert.deepEqual(selectAndroidTestTasks(collectChangedFiles(root), false), [...ANDROID_HOST_TEST_TASKS]);

  // 3) 显式传入 --base 时，已提交的中文路径也应无转义地返回。
  assert.deepEqual(collectChangedFiles(root, baseSha), [zhRelative]);

  // 4) 已配置 upstream 且领先含中文路径提交时返回该提交路径；与上游一致时返回空数组以跳过单测。
  git("branch", "upstream", baseSha);
  git("branch", "--set-upstream-to=upstream", "dev");
  assert.deepEqual(collectChangedFiles(root), [zhRelative]);
  git("branch", "-f", "upstream", "HEAD");
  assert.deepEqual(collectChangedFiles(root), []);
});

test("根配置、锁文件、主流水线或未知基线触发全量回归", () => {
  const fullSet = {
    app: true,
    web: true,
    webKmp: true,
    webBrowser: true,
    coreWebCompile: true,
    full: true,
    appTasks: [...ANDROID_FULL_VERIFY_TASKS, ...CORE_WEB_COMPILE_TASKS],
  };
  for (const path of [
    "package.json",
    "pnpm-lock.yaml",
    "pnpm-workspace.yaml",
    "turbo.json",
    ".npmrc",
    ".oxlintrc.json",
    ".oxfmtrc.json",
    ".github/workflows/pipeline.yml",
    ".github/actions/setup/action.yml",
  ]) {
    assert.deepEqual(classifyChanges([path]), fullSet, path);
  }
  assert.deepEqual(classifyChanges(null), fullSet);
  assert.deepEqual(classifyChanges(["apps/web/package.json"]), {
    app: false,
    web: true,
    webKmp: false,
    webBrowser: true,
    coreWebCompile: false,
    full: false,
    appTasks: [],
  });
});

function responder(table: Record<string, [number, string?]>) {
  const calls: string[] = [];
  const fetcher = async (address: string | URL | Request, init?: RequestInit) => {
    assert.equal(init?.redirect, "manual");
    const url = new URL(String(address));
    calls.push(url.pathname);
    const [status, location] = table[url.pathname] ?? [404];
    return new Response(null, { status, headers: location ? { location } : {} });
  };
  return { calls, fetcher };
}
const healthy: Record<string, [number, string?]> = {
  "/": [302, "/zh/"],
  "/zh/": [200],
  "/en/": [200],
  "/kmp-showcase/wasm/": [200],
  "/kmp-showcase/js/": [200],
};

test("部署冒烟要求根路径 302 到中文站且双语与 KMP 入口可用", async () => {
  const { calls, fetcher } = responder(healthy);
  assert.deepEqual(await checkWebDeploy("https://gazekeep-dev.edgeone.example", { fetcher, attempts: 1 }), []);
  assert.deepEqual(calls, Object.keys(healthy));
  const absolute = responder({ ...healthy, "/": [302, "https://gazekeep-dev.edgeone.example/zh/"] });
  assert.deepEqual(
    await checkWebDeploy("https://gazekeep-dev.edgeone.example/", { fetcher: absolute.fetcher, attempts: 1 }),
    [],
  );
});

test("跳转目标、状态码错误或地址非法时冒烟失败", async () => {
  const permanent = responder({ ...healthy, "/": [301, "/zh/"] });
  assert.match(
    (await checkWebDeploy("https://a.example", { fetcher: permanent.fetcher, attempts: 1 })).join("\n"),
    /\/ 返回 301/,
  );
  const english = responder({ ...healthy, "/": [302, "/en/"] });
  assert.match(
    (await checkWebDeploy("https://a.example", { fetcher: english.fetcher, attempts: 1 })).join("\n"),
    /跳转到 \/en\//,
  );
  const missing = responder({ ...healthy, "/kmp-showcase/js/": [404] });
  assert.match(
    (await checkWebDeploy("https://a.example", { fetcher: missing.fetcher, attempts: 1 })).join("\n"),
    /kmp-showcase\/js\/ 返回 404/,
  );
  await assert.rejects(checkWebDeploy("http://a.example", { fetcher: missing.fetcher, attempts: 1 }), /https/);
  await assert.rejects(checkWebDeploy("https://a.example/zh/", { fetcher: missing.fetcher, attempts: 1 }), /站点根/);
});

test("EdgeOne 访问令牌改为 Cookie 携带，探测路径不带查询，其他查询参数仍视为非站点根", async () => {
  // 真实网关对带令牌的查询先 302 写入同值 Cookie 再跳回原路径，令牌留在查询上会让每个探测都变成 302。
  const seen: { search: string; cookie: string | null }[] = [];
  const healthyFetcher = responder(healthy).fetcher;
  const fetcher = async (address: string | URL | Request, init?: RequestInit) => {
    seen.push({ search: new URL(String(address)).search, cookie: new Headers(init?.headers).get("cookie") });
    return healthyFetcher(address, init);
  };
  const preview = "https://gazekeep-abc.edgeone.example/?eo_token=t0k&eo_time=1762500000";
  assert.deepEqual(await checkWebDeploy(preview, { fetcher, attempts: 1 }), []);
  assert.deepEqual(
    seen,
    Array(Object.keys(healthy).length).fill({ search: "", cookie: "eo_token=t0k; eo_time=1762500000" }),
  );
  seen.length = 0;
  await checkWebDeploy("https://a.example", { fetcher, attempts: 1 });
  assert.ok(seen.every(({ cookie }) => cookie === null));
  await assert.rejects(checkWebDeploy("https://a.example/?utm=1", { fetcher, attempts: 1 }), /站点根/);
  await assert.rejects(checkWebDeploy("https://a.example/?eo_token=t0k#x", { fetcher, attempts: 1 }), /站点根/);
});

test("新部署传播期间按次数重试，网络错误计入失败", async () => {
  let round = 0;
  const flaky = async (address: string | URL | Request, init?: RequestInit) => {
    if (new URL(String(address)).pathname === "/") round += 1;
    if (round < 2) throw new Error("connection reset");
    return responder(healthy).fetcher(address, init);
  };
  assert.deepEqual(await checkWebDeploy("https://a.example", { fetcher: flaky, attempts: 3, delayMs: 0 }), []);
  assert.equal(round, 2);
  const down = async () => {
    throw new Error("connection reset");
  };
  assert.match(
    (await checkWebDeploy("https://a.example", { fetcher: down, attempts: 2, delayMs: 0 })).join("\n"),
    /connection reset/,
  );
});

// 主线 A；dev 在 A 上提交 B；main 以 --no-ff 合并 B 得到 M，M 与 B 的树一致。
function mergeFixture(t: TestContext, diverged = false) {
  const root = mkdtempSync(join(tmpdir(), "gazekeep 复用验证 "));
  t.after(() => rmSync(root, { recursive: true, force: true }));
  const git = (...args: string[]) => run("git", args, { cwd: root, capture: true }).stdout.trim();
  git("init", "--quiet", "--initial-branch=main");
  git("config", "user.name", "CI Test");
  git("config", "user.email", "ci-test@example.invalid");
  git("config", "commit.gpgsign", "false");
  const commit = (file: string, message: string) => {
    writeFileSync(join(root, file), message);
    git("add", "--", file);
    git("commit", "--quiet", "-m", message);
    return git("rev-parse", "HEAD");
  };
  commit("a.txt", "A");
  git("switch", "--quiet", "-c", "dev");
  const dev = commit("b.txt", "B");
  git("switch", "--quiet", "main");
  if (diverged) commit("c.txt", "C");
  git("merge", "--quiet", "--no-ff", "-m", "merge", "dev");
  return { root, dev, merge: git("rev-parse", "HEAD") };
}

test("同一棵树已由成功的 push 运行验证时复用结果", async (t) => {
  const { root, dev, merge } = mergeFixture(t);
  const asked: string[] = [];
  const passedDev = async (sha: string) => (asked.push(sha), sha === dev);
  assert.equal(await verifiedSource(root, merge, passedDev), dev);
  assert.deepEqual(asked, [merge, dev]);
  assert.equal(await verifiedSource(root, merge, async (sha) => sha === merge), merge);
  assert.equal(await verifiedSource(root, dev, async (sha) => sha === dev), dev);
  assert.equal(await verifiedSource(root, merge, async () => false), undefined);
});

test("主线分叉导致合并结果与已验证提交不同时不复用", async (t) => {
  const { root, dev, merge } = mergeFixture(t, true);
  const asked: string[] = [];
  assert.equal(await verifiedSource(root, merge, async (sha) => (asked.push(sha), sha === dev)), undefined);
  assert.deepEqual(asked, [merge]);
});
