import { afterEach, describe, expect, inject, test } from "vitest";
import { page, userEvent } from "vitest/browser";
import { en } from "../../src/i18n/en.ts";
import { zh } from "../../src/i18n/zh.ts";
import { mountChangelog, mountCompatibility, mountWebsite, nextFrame } from "../_support/page.ts";

describe("页面元数据与统计脚本", () => {
  const origin = "https://gazekeep.rainafter.cn";
  const websiteId = "35f452cf-4935-4581-9b9a-fac2c27cdd07";

  test.each(["zh", "en"] as const)("%s 页面提供完整的 Open Graph 与 Twitter 分享信息", async (lang) => {
    const { meta } = inject("pages")[lang];
    const changelog = inject("changelogPages")[lang];
    const compatibility = inject("compatibilityPages")[lang];
    const url = `${origin}/${lang}/`;
    const image = `${origin}/og/og-${lang}.png`;
    expect(meta["og:url"]).toBe(url);
    expect(meta["og:type"]).toBe("website");
    expect(meta["og:site_name"]).toBe("GazeKeep");
    expect(meta["og:title"]).toBe(meta["twitter:title"]);
    expect(meta["og:title"]).toMatch(/^GazeKeep/);
    expect(meta["og:description"]).toBe(meta["description"]);
    expect(meta["twitter:description"]).toBe(meta["description"]);
    expect(meta["og:image"]).toBe(image);
    expect(meta["twitter:image"]).toBe(image);
    expect(meta["og:image:width"]).toBe("1200");
    expect(meta["og:image:height"]).toBe("630");
    expect(meta["og:image:alt"]).toBeTruthy();
    expect(meta["twitter:card"]).toBe("summary_large_image");
    expect(meta["og:locale"]).toBe(lang === "zh" ? "zh_CN" : "en_US");
    expect(meta["og:locale:alternate"]).toBe(lang === "zh" ? "en_US" : "zh_CN");
    expect(changelog.meta["og:url"]).toBe(`${origin}/${lang}/changelog/`);
    expect(changelog.meta["og:locale"]).toBe(lang === "zh" ? "zh_CN" : "en_US");
    expect(compatibility.meta["og:url"]).toBe(`${origin}/${lang}/compatibility/`);
    expect(compatibility.meta["og:locale"]).toBe(lang === "zh" ? "zh_CN" : "en_US");
    expect(compatibility.meta["og:title"]).toBe(compatibility.meta["twitter:title"]);
    // 图片需随站点发布，尺寸与声明一致。
    const response = await fetch(`/og/og-${lang}.png`);
    expect(response.ok).toBe(true);
    const bitmap = await createImageBitmap(await response.blob());
    expect([bitmap.width, bitmap.height]).toEqual([1200, 630]);
  });

  test.each(["zh", "en"] as const)("%s 页面经同站 /stats 代理加载 Umami 统计与会话录制，统计只计生产域名", (lang) => {
    const { scripts } = inject("pages")[lang];
    const umami = scripts.filter((script) => script.src?.startsWith("/stats/"));
    expect(umami).toEqual([
      {
        src: "/stats/script.js",
        async: "",
        fetchpriority: "low",
        "data-website-id": websiteId,
        "data-domains": "gazekeep.rainafter.cn",
      },
      { src: "/stats/recorder.js", async: "", fetchpriority: "low", "data-website-id": websiteId },
    ]);
  });
});

describe("导航与更新日志子页", () => {
  let mounted: { unmount: () => void } | undefined;
  let originalFetch: typeof window.fetch | undefined;

  afterEach(() => {
    mounted?.unmount();
    mounted = undefined;
    if (originalFetch) {
      window.fetch = originalFetch;
      originalFetch = undefined;
    }
  });

  test("平板与移动端导航提供抽屉菜单、键盘关闭、外部点击关闭与足够触控区域", async () => {
    await page.viewport(900, 800);
    mounted = await mountWebsite("zh");
    const toggle = document.querySelector<HTMLButtonElement>("#menu-toggle")!;
    const navLinks = document.querySelector<HTMLElement>(".nav-links")!;
    const mobileMenu = document.querySelector<HTMLElement>("#mobile-menu")!;

    expect(getComputedStyle(navLinks).display).toBe("none");
    expect(getComputedStyle(toggle).display).not.toBe("none");
    expect(mobileMenu.inert).toBe(true);

    await page.viewport(390, 844);
    toggle.click();
    expect(toggle.getAttribute("aria-expanded")).toBe("true");
    expect(mobileMenu.inert).toBe(false);

    const mobileLinks = [...document.querySelectorAll<HTMLElement>(".mobile-menu-links a")];
    expect(mobileLinks.length).toBeGreaterThanOrEqual(5);
    for (const link of mobileLinks) {
      expect(link.getBoundingClientRect().height).toBeGreaterThanOrEqual(44);
      expect(getComputedStyle(link).borderRadius).toBe("0px");
    }

    const menuRect = mobileMenu.getBoundingClientRect();
    const menuStyle = getComputedStyle(mobileMenu);
    expect(Math.abs(menuRect.width - innerWidth)).toBeLessThanOrEqual(1);
    expect(menuStyle.borderTopLeftRadius).toBe("0px");
    expect(menuStyle.borderTopWidth).toBe("0px");

    const mobileFoot = document.querySelector<HTMLElement>(".mobile-menu-foot")!;
    expect(getComputedStyle(mobileFoot).borderTopWidth).toBe("0px");
    const mobileCta = document.querySelector<HTMLElement>(".mobile-menu-cta")!;
    const ctaRect = mobileCta.getBoundingClientRect();
    expect(ctaRect.height).toBeGreaterThanOrEqual(44);
    expect(ctaRect.width).toBeLessThan(innerWidth * 0.6);

    await userEvent.keyboard("{Escape}");
    expect(toggle.getAttribute("aria-expanded")).toBe("false");
    expect(mobileMenu.inert).toBe(true);

    toggle.click();
    expect(toggle.getAttribute("aria-expanded")).toBe("true");
    document.querySelector("main")!.dispatchEvent(new MouseEvent("click", { bubbles: true }));
    expect(toggle.getAttribute("aria-expanded")).toBe("false");

    const footer = document.querySelector("footer")!;
    expect(document.documentElement.scrollWidth).toBeLessThanOrEqual(innerWidth + 1);
    for (const link of footer.querySelectorAll<HTMLElement>("a")) {
      expect(link.getBoundingClientRect().height).toBeGreaterThanOrEqual(44);
    }
  });

  test("更新日志页面渲染全部版本、表格与可折叠启用步骤，并支持原地语言切换", async () => {
    await page.viewport(1280, 900);
    mounted = await mountChangelog("zh");

    const versions = [...document.querySelectorAll<HTMLElement>(".changelog-card")].map((el) => el.dataset.version);
    expect(versions).toEqual(inject("changelogVersions"));
    expect(document.documentElement.dataset.page).toBe("changelog");
    expect(getComputedStyle(document.documentElement).scrollSnapType).toBe("none");
    expect(document.querySelector<HTMLElement>(".nav-wrap")!.dataset.zone).toBe("content");
    expect(document.querySelectorAll(".changelog-card table").length).toBeGreaterThanOrEqual(2);

    const setup = document.querySelector<HTMLDetailsElement>(".changelog-card .changelog-setup")!;
    expect(setup.open).toBe(false);
    expect(getComputedStyle(setup).borderRadius).toBe("0px");
    expect(getComputedStyle(setup).backgroundColor).toBe("rgba(0, 0, 0, 0)");

    const hero = document.querySelector<HTMLElement>(".changelog-hero")!;
    expect(getComputedStyle(hero).borderBottomWidth).toBe("0px");
    const cardBody = document.querySelector<HTMLElement>(".changelog-body")!;
    const cardBodyStyle = getComputedStyle(cardBody);
    expect(cardBodyStyle.borderRadius).toBe("0px");
    expect(cardBodyStyle.borderTopWidth).toBe("0px");
    expect(cardBodyStyle.backgroundColor).toBe("rgba(0, 0, 0, 0)");
    expect(cardBody.getBoundingClientRect().width).toBeGreaterThan(800);

    const addedBadge = document.querySelector<HTMLElement>('.changelog-badge[data-kind="added"]')!;
    const improvedBadge = document.querySelector<HTMLElement>('.changelog-badge[data-kind="improved"]')!;
    expect(getComputedStyle(addedBadge).borderRadius).toBe("0px");
    expect(getComputedStyle(addedBadge).color).toBe(getComputedStyle(improvedBadge).color);

    setup.querySelector("summary")!.click();
    expect(setup.open).toBe(true);

    document.querySelector("#v1\\.1\\.4")!.scrollIntoView({ behavior: "instant", block: "start" });
    const scrollBefore = scrollY;
    expect(scrollBefore).toBeGreaterThan(100);

    const enChangelog = inject("changelogPages").en;
    originalFetch = window.fetch.bind(window);
    window.fetch = (async (input, init) => {
      if (String(input) === "/en/changelog/") {
        return new Response(
          `<html><head><title>Changelog - GazeKeep</title></head><body>${enChangelog.body}</body></html>`,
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
    expect(location.pathname).toBe("/en/changelog/");
    expect(document.querySelector(".changelog-hero h1")!.textContent).toBe("Changelog");
    expect(scrollY).toBeGreaterThan(100);
    expect(Math.abs(scrollY - scrollBefore)).toBeLessThan(150);
  });
});

describe("路线图与兼容性子页", () => {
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
});

describe("首页常见问题折叠与锚点", () => {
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
});
