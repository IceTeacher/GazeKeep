import { afterEach, expect, test } from "vitest";
import { commands, page } from "vitest/browser";
import { mountWebsite, SHOWCASE_TIMEOUT } from "../_support/page.ts";

let site: Awaited<ReturnType<typeof mountWebsite>> | undefined;
afterEach(async () => {
  site?.unmount();
  site = undefined;
  await commands.emulateMedia({ colorScheme: null, reducedMotion: null });
});

test.each([
  { lang: "zh", other: "en", label: "English" },
  { lang: "en", other: "zh", label: "中文" },
] as const)("$lang 页面提供指向 $other 的语言切换，并把语言传给展示内屏", async ({ lang, other, label }) => {
  site = await mountWebsite(lang);
  const links = page.getByRole("link", { name: label, exact: true }).elements();
  expect(links.length).toBeGreaterThan(0);
  for (const link of links) expect(link.getAttribute("href")).toBe(`/${other}/`);
  await expect
    .poll(() => site!.showcase.calls.find(([name]) => name === "setLocaleAndTheme"), { timeout: SHOWCASE_TIMEOUT })
    .toEqual(["setLocaleAndTheme", lang, true]);
});

const toggle = (lang: "zh" | "en" = "zh") =>
  page.getByRole("button", { name: lang === "zh" ? /切换主题/ : /Change theme/ });
const lastAppearance = () => site!.showcase.calls.findLast(([name]) => name === "setLocaleAndTheme");

test("未保存偏好时默认跟随系统，系统明暗变化同步页面与展示内屏", async () => {
  await commands.emulateMedia({ colorScheme: "dark" });
  site = await mountWebsite("zh", { theme: "system" });
  const root = document.documentElement;
  expect(root.dataset.themePreference).toBe("system");
  expect(root.dataset.theme).toBe("dark");
  await expect.poll(lastAppearance, { timeout: SHOWCASE_TIMEOUT }).toEqual(["setLocaleAndTheme", "zh", true]);
  await expect.element(toggle()).toHaveAccessibleName("切换主题（跟随系统）");
  await commands.emulateMedia({ colorScheme: "light" });
  await expect.poll(() => root.dataset.theme).toBe("light");
  expect(lastAppearance()).toEqual(["setLocaleAndTheme", "zh", false]);
  expect(localStorage.getItem("gazekeep-theme")).toBeNull();
});

test("主题按钮按 跟随系统 → 浅色 → 深色 → 跟随系统 循环，只保存显式选择", async () => {
  await commands.emulateMedia({ colorScheme: "light" });
  site = await mountWebsite("zh", { theme: "system" });
  const root = document.documentElement;
  await expect.poll(() => site!.showcase.calls.length, { timeout: SHOWCASE_TIMEOUT }).toBeGreaterThan(0);
  const steps = [
    { preference: "light", theme: "light", stored: "light", label: "浅色" },
    { preference: "dark", theme: "dark", stored: "dark", label: "深色" },
    { preference: "system", theme: "light", stored: null, label: "跟随系统" },
  ] as const;
  for (const step of steps) {
    await toggle().click();
    // 偏好与存储在点击时立即更新，明暗与内屏换肤随视图过渡应用。
    expect(root.dataset.themePreference).toBe(step.preference);
    expect(localStorage.getItem("gazekeep-theme")).toBe(step.stored);
    await expect.poll(() => root.dataset.theme, { timeout: 5_000 }).toBe(step.theme);
    await expect.element(toggle()).toHaveAccessibleName(`切换主题（${step.label}）`);
    await expect.poll(lastAppearance).toEqual(["setLocaleAndTheme", "zh", step.theme === "dark"]);
    await expect.poll(() => root.dataset.themeTransition, { timeout: 5_000 }).toBeUndefined();
  }
});

test("深浅主题按黑白灰光学系统反转画布与强调色，同时保留原有持机手部配色", async () => {
  site = await mountWebsite("zh", { theme: "light" });
  const root = document.documentElement;
  const hand = document.querySelector('[data-grip-path="silhouette"]')!;
  const sample = () => ({
    accent: getComputedStyle(root).getPropertyValue("--accent").trim(),
    accentInk: getComputedStyle(root).getPropertyValue("--accent-ink").trim(),
    hand: getComputedStyle(hand).fill,
    bg: getComputedStyle(root).getPropertyValue("--bg").trim(),
  });
  const light = sample();
  await toggle().click();
  await expect.poll(() => root.dataset.theme).toBe("dark");
  const dark = sample();
  expect(dark.bg).toBe("#09090b");
  expect(light.bg).toBe("#fafafa");
  expect(dark.accent).toBe("#fafafa");
  expect(light.accent).toBe("#09090b");
  expect(dark.accentInk).toBe("#09090b");
  expect(light.accentInk).toBe("#fafafa");
  expect(dark.hand).toBe("rgb(237, 157, 160)");
  expect(light.hand).toBe("rgb(237, 157, 160)");
});

test("切换实际明暗时以视图过渡揭示，减少动态或明暗不变时直接切换", async () => {
  await commands.emulateMedia({ colorScheme: "dark" });
  site = await mountWebsite("zh", { theme: "dark" });
  const original = document.startViewTransition.bind(document);
  let transitions = 0;
  document.startViewTransition = ((update: ViewTransitionUpdateCallback) => {
    transitions++;
    return original(update);
  }) as typeof document.startViewTransition;
  try {
    // 深色 → 跟随系统（系统为深色）：实际明暗不变。
    await toggle().click();
    await expect.poll(() => document.documentElement.dataset.themePreference).toBe("system");
    expect(transitions).toBe(0);
    // 跟随系统（深色）→ 浅色：播放揭示。
    await toggle().click();
    await expect.poll(() => document.documentElement.dataset.theme).toBe("light");
    expect(transitions).toBe(1);
    await expect.poll(() => document.documentElement.dataset.themeTransition, { timeout: 5_000 }).toBeUndefined();
    // 减少动态：浅色 → 深色直接切换。
    await commands.emulateMedia({ reducedMotion: "reduce" });
    await toggle().click();
    await expect.poll(() => document.documentElement.dataset.theme).toBe("dark");
    expect(transitions).toBe(1);
  } finally {
    document.startViewTransition = original;
  }
});

test("切换中英文保留滚动位置与展示内屏，并以圆形视图过渡刷新文案", async () => {
  await page.viewport(1440, 900);
  site = await mountWebsite("zh", { theme: "dark" });
  const frameBefore = document.querySelector("#kmp-frame");
  await expect
    .poll(() => site!.showcase.calls.some(([name]) => name === "setLocaleAndTheme"), {
      timeout: SHOWCASE_TIMEOUT,
    })
    .toBe(true);

  const backends = document.querySelector<HTMLElement>("#backends")!;
  backends.scrollIntoView({ behavior: "instant", block: "start" });
  await new Promise((resolve) => requestAnimationFrame(() => requestAnimationFrame(resolve)));
  const scrollBefore = scrollY;
  expect(scrollBefore).toBeGreaterThan(200);

  const original = document.startViewTransition.bind(document);
  let transitions = 0;
  document.startViewTransition = ((update: ViewTransitionUpdateCallback) => {
    transitions++;
    return original(update);
  }) as typeof document.startViewTransition;
  try {
    await page.getByRole("link", { name: "Switch to English" }).click();
    await expect.poll(() => document.documentElement.lang, { timeout: 5_000 }).toBe("en");
    expect(transitions).toBe(1);
    expect(document.querySelector("#kmp-frame")).toBe(frameBefore);
    expect(location.pathname).toBe("/en/");
    expect(document.querySelector(".fact-item span")!.textContent).toBe("On-device inference");
    expect(document.querySelectorAll(".fact-item svg")).toHaveLength(3);
    expect(scrollY).toBeGreaterThan(200);
    expect(Math.abs(scrollY - scrollBefore)).toBeLessThan(120);
    expect(document.querySelector("[data-scope='blacklist'] strong")!.textContent).toBe("Blacklist");
    await expect.poll(lastAppearance, { timeout: SHOWCASE_TIMEOUT }).toEqual(["setLocaleAndTheme", "en", true]);
    await expect.poll(() => document.documentElement.dataset.localeTransition, { timeout: 5_000 }).toBeUndefined();

    // 减少动态时直接切换，不调用视图过渡。
    await commands.emulateMedia({ reducedMotion: "reduce" });
    await page.getByRole("link", { name: "切换至中文" }).click();
    await expect.poll(() => document.documentElement.lang, { timeout: 5_000 }).toBe("zh");
    expect(transitions).toBe(1);
    expect(location.pathname).toBe("/zh/");
  } finally {
    document.startViewTransition = original;
  }
});

test("连续快速点击主题切换与语言切换时串行排队，不重叠触发视图过渡", async () => {
  await page.viewport(1440, 900);
  await commands.emulateMedia({ colorScheme: "light" });
  site = await mountWebsite("zh", { theme: "system" });
  await expect
    .poll(() => site!.showcase.calls.some(([name]) => name === "setLocaleAndTheme"), { timeout: SHOWCASE_TIMEOUT })
    .toBe(true);

  const original = document.startViewTransition.bind(document);
  let active = 0;
  let maxActive = 0;
  let total = 0;
  document.startViewTransition = ((update: ViewTransitionUpdateCallback) => {
    active += 1;
    total += 1;
    maxActive = Math.max(maxActive, active);
    const transition = original(update);
    void transition.finished.finally(() => {
      active -= 1;
    });
    return transition;
  }) as typeof document.startViewTransition;

  try {
    const themeBtn = document.querySelector<HTMLButtonElement>("#theme-toggle")!;
    const langLink = document.querySelector<HTMLAnchorElement>('a[data-locale-switch][lang="en"]')!;
    // 快速连点：system(light) -> light（无明暗变化）-> dark（触发过渡）-> system(light)（排队过渡）-> 切英文（排队过渡）
    themeBtn.click();
    await new Promise((r) => setTimeout(r, 80));
    themeBtn.click();
    await new Promise((r) => setTimeout(r, 80));
    themeBtn.click();
    await new Promise((r) => setTimeout(r, 80));
    langLink.click();

    await expect.poll(() => document.documentElement.lang, { timeout: 8_000 }).toBe("en");
    await expect.poll(() => document.documentElement.dataset.themePreference, { timeout: 5_000 }).toBe("system");
    await expect.poll(() => document.documentElement.dataset.theme, { timeout: 5_000 }).toBe("light");
    await expect.poll(() => document.documentElement.dataset.themeTransition, { timeout: 5_000 }).toBeUndefined();
    await expect.poll(() => document.documentElement.dataset.localeTransition, { timeout: 5_000 }).toBeUndefined();
    expect(total).toBe(3);
    expect(maxActive).toBe(1);
  } finally {
    document.startViewTransition = original;
  }
});

test("过渡排队应用期间继续点击主题按钮，仍按最新偏好循环且不被旧回调覆盖", async () => {
  await commands.emulateMedia({ colorScheme: "dark" });
  site = await mountWebsite("zh", { theme: "system" });
  const root = document.documentElement;
  const original = document.startViewTransition.bind(document);
  let releaseFirst!: () => void;
  let releaseSecond!: () => void;
  let calls = 0;

  document.startViewTransition = ((update: ViewTransitionUpdateCallback) => {
    calls += 1;
    const gate =
      calls === 1
        ? new Promise<void>((resolve) => {
            releaseFirst = resolve;
          })
        : calls === 2
          ? new Promise<void>((resolve) => {
              releaseSecond = resolve;
            })
          : Promise.resolve();
    let updateDone!: Promise<void>;
    const finished = gate.then(async () => {
      updateDone = Promise.resolve(update());
      await updateDone;
    });
    return {
      ready: finished,
      finished,
      get updateCallbackDone() {
        return updateDone ?? finished;
      },
      skipTransition() {},
    };
  }) as typeof document.startViewTransition;

  try {
    const themeBtn = document.querySelector<HTMLButtonElement>("#theme-toggle")!;
    // 第 1 次点击：system(dark) -> light（卡在过渡 1）；期间连点两次排入 dark、system。
    themeBtn.click();
    await new Promise((r) => setTimeout(r, 20));
    expect(root.dataset.themePreference).toBe("light");
    themeBtn.click();
    expect(root.dataset.themePreference).toBe("dark");
    themeBtn.click();
    expect(root.dataset.themePreference).toBe("system");

    // 放行过渡 1 并等待第 2 个过渡（dark）开始应用时，再点击第 4 次，应落回 light。
    releaseFirst();
    await expect.poll(() => calls, { timeout: 5_000 }).toBe(2);
    themeBtn.click();
    expect(root.dataset.themePreference).toBe("light");
    expect(localStorage.getItem("gazekeep-theme")).toBe("light");

    releaseSecond();
    await expect.poll(() => root.dataset.theme, { timeout: 5_000 }).toBe("light");
    expect(root.dataset.themePreference).toBe("light");
    await expect.element(toggle()).toHaveAccessibleName("切换主题（浅色）");
  } finally {
    document.startViewTransition = original;
  }
});
