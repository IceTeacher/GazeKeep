import { readFileSync } from "node:fs";
import { join } from "node:path";
import type { UserConfig } from "@commitlint/types";

const modules = [
  ...readFileSync(join(import.meta.dirname, "../../../apps/app/settings.gradle.kts"), "utf8").matchAll(
    /include\(":([^"]+)"\)/g,
  ),
].map((match) => match[1].replaceAll(":", "-"));
const types = [
  ["feat", "✨", "新增功能"],
  ["fix", "🐛", "修复缺陷"],
  ["docs", "📝", "文档更新"],
  ["style", "🎨", "格式调整"],
  ["refactor", "♻️", "代码重构"],
  ["perf", "⚡️", "性能提升"],
  ["test", "✅", "测试相关"],
  ["chore", "🔨", "开发工具与构建"],
];
const scopes = [...modules, "docs", "dev-workflow", "ci-cd", "release", "deps", "web"];

export default {
  extends: ["@commitlint/config-conventional"],
  plugins: [
    {
      rules: {
        "subject-chinese-emoji": ({ subject }: { subject?: unknown }) => [
          typeof subject === "string" &&
            /^\p{Extended_Pictographic}(?:\uFE0F)? .+[\u3400-\u9FFF\uF900-\uFAFF]/u.test(subject),
          "提交 subject 必须以 emoji 开头、后接空格，并包含中文描述",
        ],
        "no-pr-suffix": ({ subject }: { subject?: unknown }) => [
          typeof subject !== "string" || !/\(#\d+\)\s*$/.test(subject),
          "提交标题禁止附带 GitHub PR 编号后缀（如 (#46)），请在 Squash 合并时使用干净标题",
        ],
        "no-squash-bullet-dump": ({ body }: { body?: unknown }) => [
          typeof body !== "string" || !/^\*\s+(?:feat|fix|docs|style|refactor|perf|test|chore)\([^)]+\):/m.test(body),
          "提交正文禁止保留 GitHub Squash 自动生成的 `* type(scope): ...` 原始子提交碎片列表",
        ],
      },
    },
  ],
  rules: {
    "type-enum": [2, "always", types.map(([type]) => type)],
    "scope-enum": [2, "always", scopes],
    "scope-empty": [2, "never"],
    "subject-chinese-emoji": [2, "always"],
    "no-pr-suffix": [2, "always"],
    "no-squash-bullet-dump": [2, "always"],
  },
  prompt: {
    types: types.map(([value, emoji, description]) => ({
      value,
      emoji,
      name: `${value}: ${emoji} ${description}`,
    })),
    scopes,
    useEmoji: true,
  },
} satisfies Omit<UserConfig, "prompt"> & { prompt: object };
