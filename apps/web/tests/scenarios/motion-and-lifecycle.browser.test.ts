import { afterEach, describe, expect, test } from "vitest";
import { commands, page } from "vitest/browser";
import { mountWebsite, nextFrame, scrollToY, SHOWCASE_TIMEOUT } from "../_support/page.ts";

let site: Awaited<ReturnType<typeof mountWebsite>> | undefined;
afterEach(async () => {
  site?.unmount();
  site = undefined;
  await commands.emulateMedia({ reducedMotion: null });
});

describe("减少动态偏好", () => {
  test("减少动态时使用紧凑静态布局：关闭吸附与全局 shader，三幕文案全部可读", async () => {
    await page.viewport(1440, 900);
    await commands.emulateMedia({ reducedMotion: "reduce" });
    site = await mountWebsite("zh");
    await nextFrame();
    const root = document.documentElement;
    expect(root.dataset.compact).toBe("true");
    expect(getComputedStyle(root).scrollSnapType).not.toContain("mandatory");
    expect(document.querySelector<HTMLElement>("#global-shader")!.hidden).toBe(true);
    for (const step of document.querySelectorAll<HTMLElement>(".story-step")) {
      expect(step.style.opacity).toBe("1");
      expect(step.inert).toBe(false);
    }
  });

  test("运行中切换减少动态偏好后立即改为紧凑布局，恢复后取消", async () => {
    await page.viewport(1440, 900);
    site = await mountWebsite("zh");
    await nextFrame();
    expect(document.documentElement.dataset.compact).toBe("false");
    await commands.emulateMedia({ reducedMotion: "reduce" });
    await expect.poll(() => document.documentElement.dataset.compact, { timeout: SHOWCASE_TIMEOUT }).toBe("true");
    await commands.emulateMedia({ reducedMotion: "no-preference" });
    await expect.poll(() => document.documentElement.dataset.compact, { timeout: SHOWCASE_TIMEOUT }).toBe("false");
  });

  const chassisTransform = () => document.querySelector<HTMLElement>("#phone-chassis")!.style.transform;

  test("首屏停留时手机缓慢漂移，减少动态时保持静止", async () => {
    await page.viewport(1440, 900);
    site = await mountWebsite("zh");
    // 姿态只作用于 WebGL 实体机身；three.js 加载前的正面降级投影没有姿态。
    await expect
      .poll(() => document.querySelector<HTMLElement>("#phone-visual")!.dataset.renderer, { timeout: SHOWCASE_TIMEOUT })
      .toBe("webgl");
    // 首屏停留期间持续漂移：连续多个 1.2 秒窗口都有变化。
    for (let i = 0; i < 3; i++) {
      const before = chassisTransform();
      await new Promise((resolve) => setTimeout(resolve, 1200));
      expect(chassisTransform()).not.toBe(before);
    }
    site.unmount();

    await commands.emulateMedia({ reducedMotion: "reduce" });
    site = await mountWebsite("zh");
    await expect.poll(chassisTransform, { timeout: SHOWCASE_TIMEOUT }).not.toBe("");
    await document.fonts.ready;
    await expect.poll(() => site!.showcase.calls.length, { timeout: SHOWCASE_TIMEOUT }).toBeGreaterThan(0);
    // 漂移每 40ms 改变一次姿态，任何 1.2 秒窗口都不可能静止；减少动态时一次性重新测量结束后必然出现静止窗口。
    const staticFor = async (ms: number) => {
      const before = chassisTransform();
      await new Promise((resolve) => setTimeout(resolve, ms));
      return chassisTransform() === before;
    };
    await expect.poll(() => staticFor(1200), { timeout: SHOWCASE_TIMEOUT }).toBe(true);
  });

  test("滚动显现：未进入视口的内容先隐藏，进入后显现；减少动态时全部直接可见", async () => {
    await page.viewport(1440, 900);
    site = await mountWebsite("zh");
    const lines = document.querySelector<HTMLElement>(".privacy-lines")!;
    expect(document.documentElement.dataset.motion).toBe("on");
    expect(lines.classList.contains("is-revealed")).toBe(false);
    expect(getComputedStyle(lines).opacity).toBe("0");
    lines.scrollIntoView({ behavior: "instant", block: "center" });
    await expect.poll(() => lines.classList.contains("is-revealed"), { timeout: 5_000 }).toBe(true);
    site.unmount();

    await commands.emulateMedia({ reducedMotion: "reduce" });
    site = await mountWebsite("zh");
    expect(document.documentElement.dataset.motion).toBe("off");
    for (const target of document.querySelectorAll<HTMLElement>("[data-reveal]")) {
      expect(target.classList.contains("is-revealed")).toBe(true);
      expect(getComputedStyle(target).opacity).toBe("1");
    }
  });
});

describe("三幕叙事滚动吸附与布局稳定", () => {
  const steps = () => [...document.querySelectorAll<HTMLElement>(".story-step")];
  const activeIndex = () => steps().findIndex((step) => step.classList.contains("is-active"));
  const scene = () => Number(document.querySelector<HTMLElement>("#phone-stage")!.dataset.scene);
  /** 按元素自身的吸附对齐方式停靠，与浏览器吸附落点一致（含 scroll-padding 与 scroll-margin）。 */
  async function snapTo(el: HTMLElement, block: ScrollLogicalPosition) {
    el.scrollIntoView({ behavior: "instant", block });
    await nextFrame();
    await nextFrame();
  }

  test("桌面原生强制吸附开启，三幕文案的停靠位置对应整数幕并激活对应文案", async () => {
    await page.viewport(1440, 900);
    site = await mountWebsite("zh");
    expect(document.documentElement.dataset.compact).toBe("false");
    expect(getComputedStyle(document.documentElement).scrollSnapType).toContain("mandatory");
    const copies = steps().map((step) => step.querySelector<HTMLElement>(".story-copy")!);
    expect(copies).toHaveLength(3);
    for (const [i, copy] of copies.entries()) {
      await snapTo(copy, "center");
      expect(scene()).toBeCloseTo(i + 1, 1);
      expect(activeIndex()).toBe(i);
      expect(steps()[i].inert).toBe(false);
    }
  });

  test("正向滚动与反向回到同一位置得到相同场景，不依赖经过的路径", async () => {
    await page.viewport(1440, 900);
    site = await mountWebsite("zh");
    const second = steps()[1].querySelector<HTMLElement>(".story-copy")!;
    await snapTo(second, "center");
    const forward = { scene: scene(), active: activeIndex() };
    await scrollToY(document.documentElement.scrollHeight);
    await snapTo(second, "center");
    expect({ scene: scene(), active: activeIndex() }).toEqual(forward);
  });

  test("移动端跨章节滚动使用合成层位移跟随，不产生超标累积布局偏移 (CLS)", async () => {
    await page.viewport(390, 844);
    site = await mountWebsite("zh");
    let cls = 0;
    const observer = new PerformanceObserver((list) => {
      for (const entry of list.getEntries() as Array<PerformanceEntry & { value: number; hadRecentInput: boolean }>) {
        if (!entry.hadRecentInput) cls += entry.value;
      }
    });
    observer.observe({ type: "layout-shift", buffered: false });
    try {
      const targets = [
        "#backends .device-slot",
        "#whitelist .device-slot",
        "#settings .device-slot",
        "#diagnostics .device-slot",
      ];
      for (const selector of targets) {
        await snapTo(document.querySelector<HTMLElement>(selector)!, "center");
      }
      expect(cls).toBeLessThan(0.05);
    } finally {
      observer.disconnect();
    }
  });

  test("移动端三幕由零高标记逐幕强制吸附，每个停靠点落在整数幕", async () => {
    await page.viewport(390, 844);
    site = await mountWebsite("zh");
    expect(document.documentElement.dataset.compact).toBe("false");
    expect(getComputedStyle(document.documentElement).scrollSnapType).toContain("mandatory");
    const marks = [...document.querySelectorAll<HTMLElement>(".story-snap")];
    expect(marks).toHaveLength(3);
    for (const [i, mark] of marks.entries()) {
      expect(getComputedStyle(mark).scrollSnapStop).toBe("always");
      await snapTo(mark, "start");
      expect(scene()).toBeCloseTo(i + 1, 1);
      expect(activeIndex()).toBe(i);
    }
  });
});

describe("页面卸载与往返缓存生命周期", () => {
  test("页面卸载后停止响应滚动与交互，之后可以重新初始化", async () => {
    const first = await mountWebsite("zh");
    const stage = document.querySelector<HTMLElement>("#phone-stage")!;
    await scrollToY(0);
    dispatchEvent(new PageTransitionEvent("pagehide", { persisted: false }));
    const frozen = stage.dataset.scene;
    await scrollToY(innerHeight * 2);
    expect(stage.dataset.scene).toBe(frozen);
    document.querySelector<HTMLButtonElement>("#theme-toggle")!.click();
    expect(document.documentElement.dataset.theme).toBe("dark");
    first.unmount();

    site = await mountWebsite("zh");
    const next = document.querySelector<HTMLElement>("#phone-stage")!;
    await scrollToY(innerHeight * 2);
    expect(Number(next.dataset.scene)).toBeGreaterThan(0);
  });

  test("往返缓存的 pagehide 不释放页面", async () => {
    site = await mountWebsite("zh");
    dispatchEvent(new PageTransitionEvent("pagehide", { persisted: true }));
    // 页面仍响应交互：主题按钮从深色切到下一档（跟随系统）。
    document.querySelector<HTMLButtonElement>("#theme-toggle")!.click();
    await expect.poll(() => document.documentElement.dataset.themePreference, { timeout: 5_000 }).toBe("system");
  });
});
