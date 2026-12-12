import type { BrowserCommand } from "vitest/node";

type Media = { reducedMotion?: "reduce" | "no-preference" | null; colorScheme?: "dark" | "light" | null };

/** 由 Playwright 模拟系统偏好；媒体查询的 change 事件与真实切换一致。 */
export const emulateMedia: BrowserCommand<[Media]> = async (context, media) => {
  if (context.provider.name !== "playwright") throw new Error("emulateMedia 只支持 Playwright provider");
  await context.page.emulateMedia(media);
};

/** 每次挂载测试页面前将指针移回安全角落，避免同 worker 前序测试残留光标位置触发滚动悬停。 */
export const resetPointer: BrowserCommand<[]> = async (context) => {
  if (context.provider.name !== "playwright") return;
  await context.page.mouse.move(0, 0);
};

declare module "vitest/browser" {
  interface BrowserCommands {
    emulateMedia: (media: Media) => Promise<void>;
    resetPointer: () => Promise<void>;
  }
}
