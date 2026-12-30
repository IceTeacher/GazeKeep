import { expect, test } from "vitest";
import { en } from "../../../src/i18n/en.ts";
import { zh } from "../../../src/i18n/zh.ts";

test("中英文常见问题条目数量一致且无空文案", () => {
  expect(zh.faq.items.length).toBeGreaterThanOrEqual(7);
  expect(zh.faq.items).toHaveLength(en.faq.items.length);

  for (const [index, zhItem] of zh.faq.items.entries()) {
    const enItem = en.faq.items[index];
    expect(zhItem.question.trim().length).toBeGreaterThan(0);
    expect(zhItem.answer.trim().length).toBeGreaterThan(0);
    expect(enItem.question.trim().length).toBeGreaterThan(0);
    expect(enItem.answer.trim().length).toBeGreaterThan(0);
  }
});
