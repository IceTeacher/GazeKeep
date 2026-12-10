import { expect, test } from "vitest";
import {
  formatVisibleCount,
  matchesCompatibilityFilter,
} from "../../../../src/features/roadmap/compatibility-filter.ts";

test("兼容性筛选按状态与后端组合精确匹配", () => {
  expect(matchesCompatibilityFilter("verified", "LSPosed / Shizuku / Accessibility", "all", "all")).toBe(true);
  expect(matchesCompatibilityFilter("verified", "LSPosed / Shizuku / Accessibility", "verified", "shizuku")).toBe(true);
  expect(matchesCompatibilityFilter("theoretical", "Shizuku / Accessibility", "theoretical", "lsposed")).toBe(false);
  expect(matchesCompatibilityFilter("unsupported", "N/A", "unsupported", "lsposed")).toBe(false);
  expect(matchesCompatibilityFilter("unsupported", "N/A", "unsupported", "all")).toBe(true);
});

test("可见数量模板正确替换占位符", () => {
  expect(formatVisibleCount("当前显示 {n} / {total} 条记录", 2, 9)).toBe("当前显示 2 / 9 条记录");
  expect(formatVisibleCount("Showing {n} of {total} entries", 0, 9)).toBe("Showing 0 of 9 entries");
});
