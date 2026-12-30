import { appendFileSync, readFileSync, statSync } from "node:fs";
import { join } from "node:path";
import { cli, context, isMain, run } from "./common.ts";

export interface PrHygieneThresholds {
  maxProdLines: number;
  maxProdFiles: number;
  minChurnCommits: number;
  maxFileTouches: number;
  maxMixedReleaseProdFiles: number;
}

export const DEFAULT_THRESHOLDS: PrHygieneThresholds = {
  maxProdLines: 1200,
  maxProdFiles: 25,
  minChurnCommits: 10,
  maxFileTouches: 4,
  maxMixedReleaseProdFiles: 5,
};

export interface PrHygieneMetrics {
  baseRef?: string;
  headRef?: string;
  commitCount: number;
  prodFiles: string[];
  prodNetLines: number;
  versionBumped: boolean;
  touchesAppOrWebProd: boolean;
  touchesDevWorkflow: boolean;
  hotSourceFiles: { path: string; touches: number }[];
}

export interface PrHygieneWarning {
  code: "mixed-release-and-feature" | "oversized-pr" | "rework-commit-churn" | "mixed-dev-workflow";
  message: string;
}

export interface PrHygieneReport {
  isPromotionPr: boolean;
  notes: string[];
  warnings: PrHygieneWarning[];
}

const NON_PROD_EXTENSIONS = new Set([".png", ".webp", ".jpg", ".jpeg", ".gif", ".ico", ".svg", ".md", ".txt", ".lock"]);

export function isTestOrSnapshotPath(path: string): boolean {
  return (
    path.startsWith("apps/app/e2e/") ||
    path.startsWith("apps/web/tests/") ||
    path.startsWith("scripts/repo-tools/tests/") ||
    /^apps\/app\/.+\/src\/(?:test(?:[A-Z0-9_][^/]*)?|[^/]*Test[^/]*)\//.test(path) ||
    /\/(test|tests|screenshots)\//.test(path)
  );
}

export function isDocOrLockPath(path: string): boolean {
  if (path.startsWith("docs/") || path === "pnpm-lock.yaml" || path.endsWith("yarn.lock")) return true;
  if (path === "AGENTS.md" || path.endsWith("/AGENTS.md") || path === "DESIGN.md") return true;
  const dot = path.lastIndexOf(".");
  const ext = dot >= 0 ? path.slice(dot).toLowerCase() : "";
  return NON_PROD_EXTENSIONS.has(ext);
}

export function isProdSourcePath(path: string): boolean {
  return !isTestOrSnapshotPath(path) && !isDocOrLockPath(path);
}

export function isAppOrWebBusinessProdPath(path: string): boolean {
  if (!isProdSourcePath(path)) return false;
  return (
    /^apps\/app\/(core|engine|android|shared|xposed|backend|bridge)\//.test(path) || path.startsWith("apps/web/src/")
  );
}

export function isDevWorkflowPath(path: string): boolean {
  return (
    path.startsWith("scripts/repo-tools/") || path.startsWith(".agents/skills/") || path.startsWith(".claude/skills/")
  );
}

export function analyzePrHygiene(
  metrics: PrHygieneMetrics,
  thresholds: PrHygieneThresholds = DEFAULT_THRESHOLDS,
): PrHygieneReport {
  const isPromotionPr = metrics.headRef === "dev" && metrics.baseRef === "main";
  if (isPromotionPr) {
    return {
      isPromotionPr: true,
      notes: [
        "检测到 dev -> main 发布晋升 PR：豁免拆分与体积告警；请务必使用 Merge Commit（不要 Squash），以保持与 dev 同树并复用 CI 缓存。",
      ],
      warnings: [],
    };
  }

  const warnings: PrHygieneWarning[] = [];
  const nonReleaseProdFiles = metrics.prodFiles.filter((file) => file !== "apps/app/android/build.gradle.kts");

  if (metrics.versionBumped && nonReleaseProdFiles.length > thresholds.maxMixedReleaseProdFiles) {
    warnings.push({
      code: "mixed-release-and-feature",
      message: `功能开发与版本升号混杂：本 PR 修改了 versionCode/versionName，同时改动了 ${nonReleaseProdFiles.length} 个业务源码文件（阈值 <= ${thresholds.maxMixedReleaseProdFiles}）；建议将版本升号与 CHANGELOG 拆至独立的 release/vX.Y.Z 封版 PR。`,
    });
  }

  if (metrics.prodNetLines > thresholds.maxProdLines || metrics.prodFiles.length > thresholds.maxProdFiles) {
    warnings.push({
      code: "oversized-pr",
      message: `单 PR 生产源码体量偏大：净改动 ${metrics.prodNetLines} 行 / ${metrics.prodFiles.length} 个生产源码文件（建议 <= ${thresholds.maxProdLines} 行且 <= ${thresholds.maxProdFiles} 个文件，已排除测试、文档与截图）；建议按垂直工作包拆分为多个小 PR 逐个合入 dev。`,
    });
  }

  if (metrics.commitCount >= thresholds.minChurnCommits && metrics.hotSourceFiles.length > 0) {
    const sample = metrics.hotSourceFiles
      .slice(0, 3)
      .map((item) => `${item.path}(${item.touches}次)`)
      .join("、");
    warnings.push({
      code: "rework-commit-churn",
      message: `存在高频自修碎片提交：本 PR 共 ${metrics.commitCount} 个非合并提交，且源码文件被反复修改（${sample}）；建议合并前折叠自修与评审补丁提交，或在合入 dev 时使用 Squash and Merge。`,
    });
  }

  if (metrics.touchesAppOrWebProd && metrics.touchesDevWorkflow) {
    warnings.push({
      code: "mixed-dev-workflow",
      message:
        "业务代码与仓库工具或 Skill 改造混入同一 PR；建议将 scripts/repo-tools 与 Skill 规范沉淀拆分为独立的 chore(dev-workflow) PR。",
    });
  }

  return { isPromotionPr: false, notes: [], warnings };
}

function parseNumstatZ(stdout: string): { path: string; added: number; deleted: number }[] {
  const tokens = stdout.split("\0");
  const rows: { path: string; added: number; deleted: number }[] = [];
  for (let i = 0; i < tokens.length; i++) {
    const entry = tokens[i];
    if (!entry) continue;
    const parts = entry.split("\t");
    if (parts.length < 3) continue;
    const added = /^\d+$/.test(parts[0]) ? Number(parts[0]) : 0;
    const deleted = /^\d+$/.test(parts[1]) ? Number(parts[1]) : 0;
    const path = parts.slice(2).join("\t");
    if (path) rows.push({ path, added, deleted });
  }
  return rows;
}

function countTextFileLines(filePath: string): number {
  const stats = statSync(filePath, { throwIfNoEntry: false });
  if (!stats?.isFile() || stats.size === 0) return 0;
  const buf = readFileSync(filePath);
  if (buf.includes(0)) return 0;
  const text = buf.toString("utf8");
  const trimmed = text.endsWith("\n") ? text.slice(0, -1) : text;
  return trimmed.length === 0 ? 0 : trimmed.split(/\r?\n/).length;
}

export function inspectGitRange(
  root: string,
  base: string,
  head: string,
  options: { baseRef?: string; headRef?: string; maxFileTouches?: number; includeWorkingTree?: boolean } = {},
): PrHygieneMetrics {
  const range = `${base}..${head}`;
  const diffRange = `${base}...${head}`;
  const includeWorkingTree = Boolean(options.includeWorkingTree);
  const diffTarget = includeWorkingTree
    ? run("git", ["merge-base", base, head], { cwd: root, capture: true }).stdout.trim()
    : diffRange;
  const numstatOut = run("git", ["diff", "--numstat", "--no-renames", "-z", diffTarget], {
    cwd: root,
    capture: true,
  }).stdout;
  const rows = parseNumstatZ(numstatOut);
  if (includeWorkingTree) {
    const seen = new Set(rows.map((row) => row.path));
    const untracked = run("git", ["ls-files", "--others", "--exclude-standard", "-z"], {
      cwd: root,
      capture: true,
    })
      .stdout.split("\0")
      .filter(Boolean);
    for (const relPath of untracked) {
      if (seen.has(relPath)) continue;
      rows.push({ path: relPath, added: countTextFileLines(join(root, relPath)), deleted: 0 });
    }
  }

  const prodFiles: string[] = [];
  let prodNetLines = 0;
  let touchesAppOrWebProd = false;
  let touchesDevWorkflow = false;

  for (const row of rows) {
    if (isProdSourcePath(row.path)) {
      prodFiles.push(row.path);
      prodNetLines += row.added + row.deleted;
    }
    if (isAppOrWebBusinessProdPath(row.path)) touchesAppOrWebProd = true;
    if (isDevWorkflowPath(row.path)) touchesDevWorkflow = true;
  }

  const gradleDiff = run("git", ["diff", "-U0", diffTarget, "--", "apps/app/android/build.gradle.kts"], {
    cwd: root,
    capture: true,
  }).stdout;
  const versionBumped = /^[+-]\s*(versionCode|versionName)\s*=/m.test(gradleDiff);

  const commits = run("git", ["rev-list", "--no-merges", range], { cwd: root, capture: true })
    .stdout.split("\n")
    .filter(Boolean);

  const touches = new Map<string, number>();
  for (const sha of commits) {
    const files = run("git", ["diff-tree", "--no-commit-id", "--name-only", "-r", "-z", sha], {
      cwd: root,
      capture: true,
    })
      .stdout.split("\0")
      .filter(Boolean);
    for (const file of files) {
      if (!isProdSourcePath(file)) continue;
      touches.set(file, (touches.get(file) ?? 0) + 1);
    }
  }

  const minTouches = options.maxFileTouches ?? DEFAULT_THRESHOLDS.maxFileTouches;
  const hotSourceFiles = [...touches.entries()]
    .filter(([, count]) => count >= minTouches)
    .map(([path, count]) => ({ path, touches: count }))
    .sort((a, b) => b.touches - a.touches || a.path.localeCompare(b.path));

  return {
    baseRef: options.baseRef,
    headRef: options.headRef,
    commitCount: commits.length,
    prodFiles,
    prodNetLines,
    versionBumped,
    touchesAppOrWebProd,
    touchesDevWorkflow,
    hotSourceFiles,
  };
}

function formatSummary(metrics: PrHygieneMetrics, report: PrHygieneReport): string {
  const lines = [
    "## PR 卫生检查",
    "",
    `- 非合并提交数：\`${metrics.commitCount}\``,
    `- 生产源码净改动：\`${metrics.prodNetLines}\` 行 / \`${metrics.prodFiles.length}\` 个文件（已排除测试、文档与截图）`,
    `- 涉及版本升号：\`${metrics.versionBumped ? "是" : "否"}\``,
  ];
  for (const note of report.notes) lines.push(`- 提示：${note}`);
  if (report.warnings.length === 0) {
    lines.push("- 结论：通过，无拆分或混杂告警。");
  } else {
    lines.push("", "### 建议优化项（软告警，不阻断合并）", "");
    for (const warning of report.warnings) lines.push(`- \`${warning.code}\`：${warning.message}`);
  }
  return `${lines.join("\n")}\n`;
}

function positiveInt(value: string | undefined, fallback: number, name: string): number {
  if (value === undefined) return fallback;
  if (!/^\d+$/.test(value)) throw new Error(`${name} 必须为非负整数：${value}`);
  return Number(value);
}

if (isMain(import.meta.url))
  await cli(() => {
    const { root, values } = context({
      base: { type: "string" },
      head: { type: "string" },
      "base-ref": { type: "string" },
      "head-ref": { type: "string" },
      summary: { type: "string" },
      "github-annotations": { type: "boolean" },
      strict: { type: "boolean" },
      "max-prod-lines": { type: "string" },
      "max-prod-files": { type: "string" },
      "min-churn-commits": { type: "string" },
      "max-file-touches": { type: "string" },
      "max-mixed-release-prod-files": { type: "string" },
    });
    if (!values.base) throw new Error("用法：check-pr-hygiene.ts --base <SHA> [--head <SHA>] [--summary <文件>]");
    const head = values.head ?? "HEAD";
    const thresholds: PrHygieneThresholds = {
      maxProdLines: positiveInt(values["max-prod-lines"], DEFAULT_THRESHOLDS.maxProdLines, "--max-prod-lines"),
      maxProdFiles: positiveInt(values["max-prod-files"], DEFAULT_THRESHOLDS.maxProdFiles, "--max-prod-files"),
      minChurnCommits: positiveInt(
        values["min-churn-commits"],
        DEFAULT_THRESHOLDS.minChurnCommits,
        "--min-churn-commits",
      ),
      maxFileTouches: positiveInt(values["max-file-touches"], DEFAULT_THRESHOLDS.maxFileTouches, "--max-file-touches"),
      maxMixedReleaseProdFiles: positiveInt(
        values["max-mixed-release-prod-files"],
        DEFAULT_THRESHOLDS.maxMixedReleaseProdFiles,
        "--max-mixed-release-prod-files",
      ),
    };
    const metrics = inspectGitRange(root, values.base, head, {
      baseRef: values["base-ref"],
      headRef: values["head-ref"],
      maxFileTouches: thresholds.maxFileTouches,
    });
    const report = analyzePrHygiene(metrics, thresholds);
    if (values.summary) appendFileSync(values.summary, formatSummary(metrics, report), "utf8");
    for (const note of report.notes) console.log(note);
    if (report.warnings.length === 0) {
      console.log(
        `PR 卫生检查通过（提交 ${metrics.commitCount} 个，生产源码 ${metrics.prodNetLines} 行 / ${metrics.prodFiles.length} 文件）`,
      );
      return;
    }
    for (const warning of report.warnings) {
      if (values["github-annotations"]) console.log(`::warning::${warning.message}`);
      else console.warn(`[${warning.code}] ${warning.message}`);
    }
    if (values.strict) throw new Error(report.warnings.map((w) => `[${w.code}] ${w.message}`).join("\n"));
  });
