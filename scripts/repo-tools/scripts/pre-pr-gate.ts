import { join } from "node:path";
import { selectAndroidTestTasks } from "./android-modules.ts";
import { classifyChanges } from "./ci-changes.ts";
import { analyzePrHygiene, inspectGitRange } from "./check-pr-hygiene.ts";
import { cli, context, isMain, run } from "./common.ts";

export interface PrePrPlanOptions {
  base: string;
  skipTests: boolean;
}

export interface PrePrPlan {
  base: string;
  changedFiles: string[];
  runAppTests: boolean;
  appTestTasks: string[];
  runWebQuality: boolean;
}

const DEFAULT_TOPIC_BASE_CANDIDATES = ["origin/dev", "dev", "origin/main", "main"] as const;
const DEFAULT_DEV_BASE_CANDIDATES = ["origin/main", "main"] as const;
const DEFAULT_MAIN_BASE_CANDIDATES = ["origin/main"] as const;

export function detectBaseRef(root: string, explicitBase?: string, headRef?: string): string {
  if (explicitBase) return explicitBase;
  const branch = headRef ?? currentBranchName(root);
  const candidates =
    branch === "dev"
      ? DEFAULT_DEV_BASE_CANDIDATES
      : branch === "main"
        ? DEFAULT_MAIN_BASE_CANDIDATES
        : DEFAULT_TOPIC_BASE_CANDIDATES;
  for (const candidate of candidates) {
    const check = run("git", ["rev-parse", "--verify", "--quiet", candidate], {
      cwd: root,
      capture: true,
      check: false,
    });
    if (check.status === 0) return candidate;
  }
  throw new Error(
    `无法为当前分支 ${branch} 自动解析默认 PR 基准分支（尝试 ${candidates.join("、")} 均失败），请显式传 --base <ref>`,
  );
}

export function buildPrePrPlan(changedFiles: string[], options: PrePrPlanOptions): PrePrPlan {
  const classified = classifyChanges(changedFiles);
  const appTestTasks = options.skipTests ? [] : selectAndroidTestTasks(changedFiles, classified.full);
  return {
    base: options.base,
    changedFiles,
    runAppTests: appTestTasks.length > 0,
    appTestTasks,
    runWebQuality: !options.skipTests && classified.web,
  };
}

export function collectRangeAndLocalFiles(root: string, base: string): string[] {
  const fromRange = run("git", ["diff", "--name-only", "--no-renames", "-z", `${base}...HEAD`], {
    cwd: root,
    capture: true,
  }).stdout;
  const fromLocal = run("git", ["diff", "--name-only", "--no-renames", "-z", "HEAD"], {
    cwd: root,
    capture: true,
  }).stdout;
  const untracked = run("git", ["ls-files", "--others", "--exclude-standard", "-z"], {
    cwd: root,
    capture: true,
  }).stdout;
  return [
    ...new Set([...fromRange.split("\0"), ...fromLocal.split("\0"), ...untracked.split("\0")].filter(Boolean)),
  ].sort();
}

function currentBranchName(root: string): string {
  return run("git", ["rev-parse", "--abbrev-ref", "HEAD"], { cwd: root, capture: true }).stdout.trim();
}

if (isMain(import.meta.url))
  await cli(() => {
    const { root, values } = context({
      base: { type: "string" },
      "skip-tests": { type: "boolean" },
      "no-strict-hygiene": { type: "boolean" },
      "dry-run": { type: "boolean" },
    });
    const headRef = currentBranchName(root);
    const base = detectBaseRef(root, values.base, headRef);
    const baseRef = base.replace(/^(?:refs\/remotes\/)?origin\//, "");
    const changedFiles = collectRangeAndLocalFiles(root, base);
    const plan = buildPrePrPlan(changedFiles, { base, skipTests: Boolean(values["skip-tests"]) });

    console.log(
      `[verify:pr] 基准=${base}，当前分支=${headRef}，受影响文件=${changedFiles.length}（appTests=${plan.runAppTests}, webQuality=${plan.runWebQuality}）`,
    );
    if (values["dry-run"]) return;

    const turboBin = join(root, "node_modules/.bin/turbo");
    run(
      turboBin,
      [
        "run",
        "verify:docs",
        "verify:agent-assets",
        "verify:architecture",
        "verify:lsposed-repo",
        "lint",
        "test",
        "--filter=@gazekeep/repo-tools",
      ],
      { cwd: root },
    );

    run(process.execPath, [join(root, "scripts/repo-tools/scripts/hook-files.ts"), "all", "--check"], { cwd: root });
    run("git", ["diff", "--check", `${base}...HEAD`], { cwd: root });
    run("git", ["diff", "--cached", "--check"], { cwd: root });
    run("git", ["diff", "--check"], { cwd: root });

    const metrics = inspectGitRange(root, base, "HEAD", { baseRef, headRef, includeWorkingTree: true });
    const hygiene = analyzePrHygiene(metrics);
    for (const note of hygiene.notes) console.log(note);
    if (hygiene.warnings.length > 0) {
      const details = hygiene.warnings.map((w) => `- [${w.code}] ${w.message}`).join("\n");
      if (values["no-strict-hygiene"]) {
        console.warn(`[verify:pr] PR 卫生告警（已指定 --no-strict-hygiene 放行）：\n${details}`);
      } else {
        throw new Error(
          `PR 卫生门禁拦截（请先按提示拆分分支或折叠自修提交；仅在确认豁免时追加 --no-strict-hygiene）：\n${details}`,
        );
      }
    } else {
      console.log(
        `[verify:pr] PR 卫生通过（提交 ${metrics.commitCount} 个，生产源码 ${metrics.prodNetLines} 行 / ${metrics.prodFiles.length} 文件）`,
      );
    }

    if (plan.appTestTasks.length > 0) {
      run(process.execPath, [join(root, "scripts/repo-tools/scripts/android-task.ts"), "tasks", ...plan.appTestTasks], {
        cwd: root,
      });
    }
    if (plan.runWebQuality) {
      run(turboBin, ["run", "lint", "check", "test:unit", "--filter=web"], { cwd: root });
    }
    console.log("[verify:pr] 全部发 PR 前本地硬门禁通过。");
  });
