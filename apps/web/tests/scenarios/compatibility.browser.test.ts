import { afterEach, expect, inject, test } from "vitest";
import { page } from "vitest/browser";
import { mountCompatibility, nextFrame } from "../_support/page.ts";

let compatPage: Awaited<ReturnType<typeof mountCompatibility>> | undefined;
let originalFetch: typeof window.fetch | undefined;

afterEach(() => {
  if (originalFetch) {
    window.fetch = originalFetch;
    originalFetch = undefined;
  }
  compatPage?.unmount();
  compatPage = undefined;
});

test("路线图展示已发布里程碑、后续计划与原有兼容性记录", async () => {
  await page.viewport(1440, 900);
  compatPage = await mountCompatibility("zh", { theme: "dark" });
  await nextFrame();

  expect(getComputedStyle(document.documentElement).scrollSnapType).toBe("none");
  expect(document.documentElement.scrollWidth).toBeLessThanOrEqual(window.innerWidth);
  await expect.element(page.getByRole("heading", { level: 1, name: "路线图" })).toBeVisible();
  await expect.element(page.getByRole("heading", { name: "一键运行诊断" })).toBeVisible();
  await expect.element(page.getByRole("heading", { name: "扩展跨 ROM 真机验证" })).toBeVisible();
  await expect
    .element(page.getByRole("link", { name: "查看 v1.2.0 更新日志" }))
    .toHaveAttribute("href", "/zh/changelog/#v1.2.0");

  const navLink = document.querySelector<HTMLAnchorElement>(".nav-links a[data-nav-compatibility]")!;
  expect(navLink.getAttribute("href")).toBe("/zh/compatibility/");
  expect(navLink.getAttribute("aria-current")).toBe("page");
  expect(navLink.textContent?.trim()).toBe("路线图");

  for (const status of ["verified", "partial", "theoretical", "known-limitation", "unsupported"]) {
    expect(document.querySelector(`[data-compat-legend="${status}"]`)).not.toBeNull();
  }

  expect(
    document.querySelector<HTMLElement>('[data-compat-device="xiaomi-12-pro-dimensity-hyperos2"]')?.dataset.status,
  ).toBe("verified");
  expect(document.querySelector<HTMLElement>('[data-compat-device="pixel-8-api35-emulator"]')?.dataset.status).toBe(
    "partial",
  );
  expect(document.querySelector<HTMLElement>('[data-compat-device="coloros-oplus"]')?.dataset.status).toBe(
    "theoretical",
  );
  expect(document.querySelectorAll("[data-faq-backend]")).toHaveLength(0);
  await expect
    .element(page.getByRole("link", { name: "三大保亮后端怎么选" }))
    .toHaveAttribute("href", "/zh/#faq-backends");
  expect(document.querySelectorAll("[data-compat-guide]").length).toBeGreaterThanOrEqual(5);
  expect(document.querySelectorAll("[data-compat-limitation]").length).toBeGreaterThanOrEqual(4);

  const feedback = document.querySelector<HTMLAnchorElement>("[data-compat-feedback]")!;
  expect(feedback.href).toBe("https://github.com/IceTeacher/GazeKeep/issues/24");
});

test("状态与后端筛选联动、空结果提示及中英实时切换保持交互", async () => {
  await page.viewport(1440, 900);
  compatPage = await mountCompatibility("zh", { theme: "light" });
  await nextFrame();

  const totalDevices = document.querySelectorAll("[data-compat-device]").length;
  expect(totalDevices).toBeGreaterThanOrEqual(6);
  await page.getByRole("link", { name: "机型与 ROM 实测", exact: true }).click();
  expect(location.hash).toBe("#compatibility");
  await page.getByText("五级验证状态说明", { exact: true }).click();
  expect(document.querySelector<HTMLDetailsElement>("#compat-legend-title")!.open).toBe(true);

  await page.getByRole("button", { name: "已验证" }).click();
  const visibleVerified = [...document.querySelectorAll<HTMLElement>("[data-compat-device]")].filter(
    (el) => !el.hidden,
  );
  expect(visibleVerified).toHaveLength(1);
  expect(visibleVerified[0].dataset.compatDevice).toBe("xiaomi-12-pro-dimensity-hyperos2");
  expect(document.querySelector<HTMLElement>("[data-compat-empty]")!.hidden).toBe(true);

  await page.getByRole("button", { name: "不支持" }).click();
  await page.getByRole("button", { name: "LSPosed" }).click();
  const visibleNone = [...document.querySelectorAll<HTMLElement>("[data-compat-device]")].filter((el) => !el.hidden);
  expect(visibleNone).toHaveLength(0);
  expect(document.querySelector<HTMLElement>("[data-compat-empty]")!.hidden).toBe(false);

  const enCompat = inject("compatibilityPages").en;
  originalFetch = window.fetch.bind(window);
  window.fetch = (async (input, init) => {
    if (String(input) === "/en/compatibility/") {
      return new Response(
        `<html><head><title>${enCompat.meta["og:title"]}</title></head><body>${enCompat.body}</body></html>`,
        {
          status: 200,
          headers: { "content-type": "text/html" },
        },
      );
    }
    return originalFetch!(input, init);
  }) as typeof window.fetch;

  await page.getByRole("link", { name: "Switch to English" }).click();
  await expect.poll(() => document.documentElement.lang, { timeout: 5_000 }).toBe("en");
  expect(location.pathname).toBe("/en/compatibility/");
  expect(location.hash).toBe("#compatibility");
  expect(document.title).toBe("Roadmap - GazeKeep");
  expect(document.querySelector(".roadmap-hero h1")!.textContent).toBe("Roadmap");
  expect(document.querySelector<HTMLDetailsElement>("#compat-legend-title")!.open).toBe(true);
  await expect.element(page.getByRole("button", { name: "Unsupported" })).toHaveAttribute("aria-pressed", "true");
  await expect.element(page.getByRole("button", { name: "LSPosed" })).toHaveAttribute("aria-pressed", "true");
  expect(document.querySelectorAll("[data-compat-device]:not([hidden])")).toHaveLength(0);
  expect(document.querySelector<HTMLElement>("[data-compat-empty]")!.hidden).toBe(false);

  // 切语言后仍保留筛选状态，再切换状态/后端筛选仍可正常工作。
  const allButtons = [...document.querySelectorAll<HTMLButtonElement>('[data-compat-value="all"]')];
  for (const btn of allButtons) btn.click();
  await nextFrame();
  const restored = [...document.querySelectorAll<HTMLElement>("[data-compat-device]")].filter((el) => !el.hidden);
  expect(restored).toHaveLength(totalDevices);
  expect(document.querySelector<HTMLElement>("[data-compat-empty]")!.hidden).toBe(true);

  const coloros = document.querySelector('[data-compat-device="coloros-oplus"]')!;
  expect(coloros.querySelector("h3")!.textContent).toBe("OPPO / OnePlus / realme devices");
  expect(coloros.querySelector("dl")!.textContent).toContain("Pending device testing");

  await page.getByRole("button", { name: "Partial" }).click();
  const partialOnly = [...document.querySelectorAll<HTMLElement>("[data-compat-device]")].filter((el) => !el.hidden);
  expect(partialOnly).toHaveLength(1);
  expect(partialOnly[0].dataset.compatDevice).toBe("pixel-8-api35-emulator");
});

test("移动端兼容性页面与导航菜单尺寸合规且无横向溢出", async () => {
  await page.viewport(390, 844);
  compatPage = await mountCompatibility("en", { theme: "dark" });
  await nextFrame();

  expect(document.documentElement.scrollWidth).toBeLessThanOrEqual(window.innerWidth);

  const menuToggle = document.querySelector<HTMLButtonElement>("#menu-toggle")!;
  const mobileMenu = document.querySelector<HTMLElement>("#mobile-menu")!;
  menuToggle.click();
  await nextFrame();
  // 等菜单位移结束再测量，避免过渡中的亚像素坐标影响触控高度断言。
  await Promise.all(mobileMenu.getAnimations().map((animation) => animation.finished));
  const menuLinks = [...document.querySelectorAll<HTMLAnchorElement>(".mobile-menu-links a")];
  expect(menuLinks.length).toBeGreaterThanOrEqual(6);
  const compatMobileLink = menuLinks.find((a) => a.hasAttribute("data-nav-compatibility"))!;
  expect(compatMobileLink.getAttribute("aria-current")).toBe("page");
  for (const link of menuLinks) {
    const box = link.getBoundingClientRect();
    const style = getComputedStyle(link);
    expect(box.height).toBeGreaterThanOrEqual(44);
    expect(style.borderRadius).toBe("0px");
  }
});
