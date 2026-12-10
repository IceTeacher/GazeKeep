import { afterEach, expect, test } from "vitest";
import { page } from "vitest/browser";
import { en } from "../../src/i18n/en.ts";
import { zh } from "../../src/i18n/zh.ts";
import { mountWebsite } from "../_support/page.ts";

let site: Awaited<ReturnType<typeof mountWebsite>> | undefined;
afterEach(() => {
  site?.unmount();
  site = undefined;
});

test("常见问题支持展开收起、分段换行并在原地切换语言时同步更新全部条目", async () => {
  await page.viewport(1440, 900);
  site = await mountWebsite("zh");

  const items = [...document.querySelectorAll<HTMLElement>("#faq .faq-item")];
  expect(items).toHaveLength(zh.faq.items.length);

  const firstTrigger = items[0].querySelector<HTMLButtonElement>(".faq-trigger")!;
  const firstAnswer = items[0].querySelector<HTMLElement>(".faq-answer")!;
  const firstParagraph = firstAnswer.querySelector<HTMLElement>("p")!;

  expect(firstTrigger.getAttribute("aria-expanded")).toBe("false");
  expect(firstAnswer.inert).toBe(true);
  expect(getComputedStyle(firstParagraph).whiteSpace).toBe("pre-line");

  firstTrigger.click();
  expect(firstTrigger.getAttribute("aria-expanded")).toBe("true");
  expect(firstAnswer.inert).toBe(false);

  const comparison = document.querySelector<HTMLElement>("#faq-backends")!;
  const comparisonTrigger = comparison.querySelector<HTMLButtonElement>(".faq-trigger")!;
  comparisonTrigger.click();
  expect(comparisonTrigger.getAttribute("aria-expanded")).toBe("true");
  expect(comparison.querySelectorAll("[data-faq-backend]")).toHaveLength(3);
  const requirements = comparison.querySelector('[data-faq-backend="shizuku"] [data-backend-field="requirements"]')!;
  expect(requirements.querySelector("dt")!.textContent).toBe("前置条件");
  expect(requirements.querySelector("dd")!.textContent).toContain("无线调试");

  await page.getByRole("link", { name: "Switch to English" }).click();
  await expect.poll(() => document.documentElement.lang, { timeout: 5_000 }).toBe("en");

  items.forEach((item, index) => {
    expect(item.querySelector(".faq-question")!.textContent).toBe(en.faq.items[index].question);
    expect(item.querySelector(".faq-answer p")!.textContent).toBe(en.faq.items[index].answer);
  });
  expect(comparisonTrigger.getAttribute("aria-expanded")).toBe("true");
  expect(requirements.querySelector("dt")!.textContent).toBe("Prerequisites");
  expect(requirements.querySelector("dd")!.textContent).toContain("Wireless Debugging");
});

test("跳转到后端选型锚点会展开能力对比，仍可手动收起", async () => {
  await page.viewport(390, 844);
  site = await mountWebsite("zh");

  const comparison = document.querySelector<HTMLElement>("#faq-backends")!;
  const trigger = comparison.querySelector<HTMLButtonElement>(".faq-trigger")!;
  const answer = comparison.querySelector<HTMLElement>(".faq-answer")!;
  expect(answer.inert).toBe(true);

  location.hash = "faq-backends";
  await expect.poll(() => trigger.getAttribute("aria-expanded")).toBe("true");
  expect(answer.inert).toBe(false);

  trigger.click();
  expect(trigger.getAttribute("aria-expanded")).toBe("false");
  expect(answer.inert).toBe(true);
});
