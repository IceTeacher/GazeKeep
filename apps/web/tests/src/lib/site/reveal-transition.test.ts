import { expect, test } from "vitest";
import { clickOrigin, revealRadius, runCircularReveal } from "../../../../src/lib/site/reveal-transition.ts";

test("揭示半径覆盖最远视口角", () => {
  expect(revealRadius({ x: 0, y: 0 }, { width: 300, height: 400 })).toBe(500);
});

test("点击坐标取自指针事件，键盘触发时取控件中心", () => {
  const el = {
    getBoundingClientRect: () => ({ left: 100, top: 20, width: 40, height: 20 }),
  } as unknown as Element;
  expect(clickOrigin(el, { detail: 1, clientX: 112, clientY: 28 })).toEqual({ x: 112, y: 28 });
  expect(clickOrigin(el, { detail: 0, clientX: 0, clientY: 0 })).toEqual({ x: 120, y: 30 });
});

test("连续触发视图过渡时串行排队执行，绝不重叠调用 startViewTransition", async () => {
  const events: string[] = [];
  let active = 0;
  let maxActive = 0;
  let currentTheme = "light";
  const controls: Array<{ resolveReady: () => void; resolveFinish: () => void; rejectFinish: (e: unknown) => void }> =
    [];
  const dataset: Record<string, string | undefined> = {};

  const prevDoc = globalThis.document;
  const prevRaf = globalThis.requestAnimationFrame;
  const prevWidth = globalThis.innerWidth;
  const prevHeight = globalThis.innerHeight;

  Object.assign(globalThis, {
    innerWidth: 1200,
    innerHeight: 800,
    requestAnimationFrame: (cb: FrameRequestCallback) => {
      setTimeout(() => cb(0), 0);
      return 1;
    },
    document: {
      documentElement: {
        dataset,
        animate: () => ({}),
      },
      startViewTransition(update: () => Promise<void>) {
        active += 1;
        maxActive = Math.max(maxActive, active);
        const index = controls.length + 1;
        events.push(`start:${index}`);
        let resolveReady!: () => void;
        let resolveFinish!: () => void;
        let rejectFinish!: (e: unknown) => void;
        const ready = new Promise<void>((r) => {
          resolveReady = r;
        });
        const finished = new Promise<void>((r, j) => {
          resolveFinish = r;
          rejectFinish = j;
        }).finally(() => {
          active -= 1;
          events.push(`end:${index}`);
        });
        controls.push({ resolveReady, resolveFinish, rejectFinish });
        void Promise.resolve().then(async () => {
          await update();
          resolveReady();
        });
        return { ready, finished, updateCallbackDone: Promise.resolve(), skipTransition() {} };
      },
    },
  });

  try {
    const p1 = runCircularReveal({
      origin: { x: 10, y: 10 },
      animate: () => currentTheme !== "dark",
      apply: () => {
        currentTheme = "dark";
        events.push("apply:1");
      },
      flag: "themeTransition",
    });

    await new Promise((r) => setTimeout(r, 15));
    expect(controls).toHaveLength(1);

    // 第二个过渡（动态计算 animate() 在前一过渡尚未结束时触发）以及随后的无动画切换都必须排队等待
    const p2 = runCircularReveal({
      origin: { x: 20, y: 20 },
      animate: () => currentTheme !== "light",
      apply: () => {
        currentTheme = "light";
        events.push("apply:2");
      },
      flag: "localeTransition",
    });
    const p3 = runCircularReveal({
      origin: { x: 30, y: 30 },
      animate: false,
      apply: () => {
        events.push("apply:3");
      },
    });

    await new Promise((r) => setTimeout(r, 15));
    expect(maxActive).toBe(1);
    expect(controls).toHaveLength(1);
    expect(events).toEqual(["start:1", "apply:1"]);

    // 模拟首个过渡失败后仍应释放队列，后续过渡继续正常执行
    controls[0]!.rejectFinish(new Error("aborted"));
    await p1;
    await new Promise((r) => setTimeout(r, 15));

    expect(controls).toHaveLength(2);
    expect(maxActive).toBe(1);
    controls[1]!.resolveFinish();
    await Promise.all([p2, p3]);

    expect(events).toEqual(["start:1", "apply:1", "end:1", "start:2", "apply:2", "end:2", "apply:3"]);
    expect(dataset.themeTransition).toBeUndefined();
    expect(dataset.localeTransition).toBeUndefined();
  } finally {
    Object.assign(globalThis, {
      document: prevDoc,
      requestAnimationFrame: prevRaf,
      innerWidth: prevWidth,
      innerHeight: prevHeight,
    });
  }
});
