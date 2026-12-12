import { inject } from "vitest";
import { commands } from "vitest/browser";
import "../../src/styles/tailwind.css";
import "../../src/features/home/home.css";
import "../../src/features/changelog/changelog.css";
import "../../src/features/roadmap/roadmap.css";

export type ShowcaseControl = {
  mode: "ready" | "error" | "silent";
  modes?: ShowcaseControl["mode"][];
  calls: unknown[][];
};
type FixtureWindow = Window & { __showcaseFixture?: ShowcaseControl };

/** 挂载 Astro 渲染的真实页面并初始化脚本；返回的 unmount 走页面自身的 pagehide 清理路径。 */
function applyTestTheme(theme: "dark" | "light" | "system") {
  try {
    if (theme === "system") localStorage.removeItem("gazekeep-theme");
    else localStorage.setItem("gazekeep-theme", theme);
  } catch {
    /* 无存储权限的环境按跟随系统处理。 */
  }
}

function createUnmount(initialUrl: string) {
  const root = document.documentElement;
  return () => {
    dispatchEvent(new PageTransitionEvent("pagehide", { persisted: false }));
    document.body.innerHTML = "";
    delete (window as FixtureWindow).__showcaseFixture;
    for (const key of ["phone", "theme", "themePreference", "scroll", "page", "themeTransition", "localeTransition"]) {
      delete root.dataset[key];
    }
    history.replaceState(null, "", initialUrl);
    try {
      localStorage.clear();
    } catch {
      /* 无存储权限的环境无需清理。 */
    }
  };
}

/** 挂载 Astro 渲染的真实页面并初始化脚本；返回的 unmount 走页面自身的 pagehide 清理路径。 */
export async function mountWebsite(
  lang: "zh" | "en",
  { theme = "dark" as "dark" | "light" | "system", showcase = { mode: "ready", calls: [] } as ShowcaseControl } = {},
) {
  const initialUrl = `${location.pathname}${location.search}${location.hash}`;
  await commands.resetPointer();
  const page = inject("pages")[lang];
  const root = document.documentElement;
  root.lang = page.lang;
  root.dataset.page = "home";
  applyTestTheme(theme);
  root.dataset.phone = "pending";
  (window as FixtureWindow).__showcaseFixture = showcase;
  document.body.innerHTML = page.body;
  scrollTo(0, 0);
  const { initHome } = await import("../../src/features/home/showcase/init-home.ts");
  initHome();
  return {
    showcase,
    unmount: createUnmount(initialUrl),
  };
}

/** 挂载 Astro 渲染的更新日志子页并初始化脚本。 */
export async function mountChangelog(lang: "zh" | "en", { theme = "dark" as "dark" | "light" | "system" } = {}) {
  const initialUrl = `${location.pathname}${location.search}${location.hash}`;
  const page = inject("changelogPages")[lang];
  const root = document.documentElement;
  root.lang = page.lang;
  root.dataset.page = "changelog";
  applyTestTheme(theme);
  document.body.innerHTML = page.body;
  scrollTo(0, 0);
  const { initSubpage } = await import("../../src/lib/site/subpage.ts");
  initSubpage("changelog");
  return {
    unmount: createUnmount(initialUrl),
  };
}

/** 挂载 Astro 渲染的兼容性矩阵子页并初始化脚本。 */
export async function mountCompatibility(lang: "zh" | "en", { theme = "dark" as "dark" | "light" | "system" } = {}) {
  const initialUrl = `${location.pathname}${location.search}${location.hash}`;
  const page = inject("compatibilityPages")[lang];
  const root = document.documentElement;
  root.lang = page.lang;
  root.dataset.page = "compatibility";
  applyTestTheme(theme);
  document.body.innerHTML = page.body;
  scrollTo(0, 0);
  const { initRoadmap } = await import("../../src/features/roadmap/compatibility-filter.ts");
  initRoadmap();
  return {
    unmount: createUnmount(initialUrl),
  };
}

/** 内屏加载在 requestIdleCallback（最长 1.5 秒）后才开始，繁忙机器上还会更慢；等待内屏事件统一使用此上限。 */
export const SHOWCASE_TIMEOUT = 15_000;

export const nextFrame = () => new Promise<void>((resolve) => requestAnimationFrame(() => resolve()));

/** 等待浏览器原生滚动与其后至少两帧的渲染更新。 */
export async function scrollToY(y: number) {
  scrollTo({ top: y, behavior: "instant" });
  await nextFrame();
  await nextFrame();
}
