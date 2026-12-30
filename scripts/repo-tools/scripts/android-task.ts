import { join } from "node:path";
import {
  ANDROID_FULL_VERIFY_TASKS,
  ANDROID_HOST_TEST_TASKS,
  CORE_WEB_COMPILE_TASKS,
  selectAndroidTestTasks,
} from "./android-modules.ts";
import { cli, context, isMain, run } from "./common.ts";

export const TEST_TASKS = ANDROID_HOST_TEST_TASKS;

export function collectChangedFiles(root: string, base?: string): string[] | null {
  if (base) {
    const diff = run("git", ["diff", "--name-only", "--no-renames", "-z", `${base}...HEAD`], {
      cwd: root,
      capture: true,
      check: false,
    });
    if (diff.status !== 0) return null;
    return diff.stdout.split("\0").filter(Boolean);
  }
  const tracked = run("git", ["diff", "--name-only", "--no-renames", "-z", "HEAD"], {
    cwd: root,
    capture: true,
    check: false,
  });
  const untracked = run("git", ["ls-files", "--others", "--exclude-standard", "-z"], {
    cwd: root,
    capture: true,
    check: false,
  });
  if (tracked.status !== 0 || untracked.status !== 0) return null;
  const local = [...new Set([...tracked.stdout.split("\0"), ...untracked.stdout.split("\0")].filter(Boolean))];
  if (local.length > 0) return local;
  const upstream = run("git", ["diff", "--name-only", "--no-renames", "-z", "@{upstream}...HEAD"], {
    cwd: root,
    capture: true,
    check: false,
  });
  return upstream.status === 0 ? upstream.stdout.split("\0").filter(Boolean) : null;
}

if (isMain(import.meta.url))
  await cli(() => {
    const { root, android, positionals, values } = context({ base: { type: "string" } }, true);
    const [command, ...rest] = positionals;
    // Kotlin/JS 的 生成目录使用自带 Yarn；显式跳过外层 pnpm workspace 的 Corepack 拦截。
    const gradleEnv = { ...process.env, SKIP_YARN_COREPACK_CHECK: "1" };
    if (command === "tasks") {
      if (!rest.length) throw new Error("用法：android-task.ts tasks <Gradle任务...>");
      for (const task of rest) {
        if (!/^:[a-zA-Z0-9:_-]+$/.test(task)) throw new Error(`非法 Gradle 任务名：${task}`);
      }
      const args = rest.includes("--console=plain") ? rest : [...rest, "--console=plain"];
      run(join(android, "gradlew"), args, { cwd: android, env: gradleEnv });
      return;
    }
    if (command === "test-changed") {
      if (rest.length !== 0) throw new Error("用法：android-task.ts test-changed [--base <提交或分支>]");
      const files = collectChangedFiles(root, values.base);
      const selected = selectAndroidTestTasks(files, false);
      if (!selected.length) {
        console.log("当前改动未影响任何 Android 主机测试模块，已跳过增量单测。");
        return;
      }
      console.log(`增量宿主单测：${selected.join(" ")}`);
      run(join(android, "gradlew"), selected, { cwd: android, env: gradleEnv });
      return;
    }
    const tasks: Record<string, readonly string[]> = {
      build: [":android:assembleDebug"],
      lint: [":android:lintDebug"],
      test: TEST_TASKS,
      "core-web-compile": [...CORE_WEB_COMPILE_TASKS, "--console=plain"],
      // 综合验证编译实机套件，确保其随实现演进；实际运行需设备与授权，单独由 device 执行。
      verify: ANDROID_FULL_VERIFY_TASKS,
      // 实机套件为独立进程的自插桩模块；保留安装，避免 AGP 在结束后卸载被测应用并清空用户数据。
      device: [":e2e:connectedDebugAndroidTest", "-Pandroid.injected.androidTest.leaveApksInstalledAfterRun=true"],
    };
    if (positionals.length !== 1 || !Object.hasOwn(tasks, command))
      throw new Error(
        "用法：android-task.ts build|lint|test|test-changed|core-web-compile|verify|device|tasks <任务...>",
      );
    // 综合验证只启动一个 Gradle 进程，模块依赖继续由 Gradle 管理。
    run(join(android, "gradlew"), [...tasks[command]], { cwd: android, env: gradleEnv });
  });
