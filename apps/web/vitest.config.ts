/// <reference types="vitest/config" />
import { readFile } from "node:fs/promises";
import { playwright } from "@vitest/browser-playwright";
import { getViteConfig } from "astro/config";
import type { Plugin } from "vite";
import { emulateMedia, resetPointer } from "./tests/_support/commands.ts";

// 浏览器测试不依赖 KMP 产物：展示 iframe 由受控 fixture 按真实桥接协议回报就绪、绘制与失败。
const showcaseFixture = (): Plugin => ({
  name: "gazekeep-showcase-fixture",
  configureServer(server) {
    server.middlewares.use(async (req, res, next) => {
      if (!/^\/kmp-showcase\/(wasm|js)\/index\.html/.test(req.url ?? "")) return next();
      res.setHeader("content-type", "text/html; charset=utf-8");
      res.end(await readFile(new URL("tests/fixtures/showcase.html", import.meta.url), "utf8"));
    });
  },
});

export default getViteConfig({
  plugins: [showcaseFixture()],
  test: {
    projects: [
      {
        extends: true,
        test: {
          name: "unit",
          environment: "node",
          include: ["tests/**/*.test.ts"],
          exclude: ["tests/**/*.browser.test.ts"],
        },
      },
      {
        extends: true,
        test: {
          name: "browser",
          include: ["tests/**/*.browser.test.ts"],
          globalSetup: ["tests/_support/render-pages.ts"],
          testTimeout: 30_000,
          maxWorkers: process.env.CI ? 3 : undefined,
          browser: {
            enabled: true,
            commands: { emulateMedia, resetPointer },
            headless: true,
            provider: playwright({ launchOptions: { args: ["--disable-gpu", "--font-render-hinting=none"] } }),
            instances: [{ browser: "chromium", viewport: { width: 1440, height: 900 } }],
            expect: {
              toMatchScreenshot: {
                comparatorName: "pixelmatch",
                comparatorOptions: { threshold: 0.2, allowedMismatchedPixelRatio: 0.01 },
              },
            },
          },
        },
      },
    ],
  },
});
