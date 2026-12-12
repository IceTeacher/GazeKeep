import { expect, test } from "vitest";
import { readdir, readFile, stat } from "node:fs/promises";
import { injectModulePreload, selectFirstFramePreloads } from "../../scripts/build-performance.ts";

test("Three.js 分块以 modulepreload 提前请求，只注入一次且不影响无脚本页面", () => {
  const page = `<html><head><title>x</title></head><body><script type="module" src="/_astro/Website.js"></script></body></html>`;
  const once = injectModulePreload(page, ["/_astro/three.module.abc.js"]);
  expect(once).toMatch(/<link rel="modulepreload" href="\/_astro\/three\.module\.abc\.js"><\/head>/);
  expect(injectModulePreload(once, ["/_astro/three.module.abc.js"])).toBe(once);
  const redirect = `<html><head><meta http-equiv="refresh" content="0;url=/zh/"></head><body></body></html>`;
  expect(injectModulePreload(redirect, ["/_astro/three.module.abc.js"])).toBe(redirect);
});

test("仅首页预加载页面入口与 Three.js 分块", () => {
  const assets = ["HomePage.astro_astro_type_script_index_0_lang.abc.js", "three.module.xyz.js", "js.other.js"];
  const home = `<html lang="zh" data-page="home"><script type="module" src="/_astro/HomePage.astro_astro_type_script_index_0_lang.abc.js"></script></html>`;
  expect(selectFirstFramePreloads(assets, home)).toEqual([
    "/_astro/HomePage.astro_astro_type_script_index_0_lang.abc.js",
    "/_astro/three.module.xyz.js",
  ]);
  for (const subpage of ["compatibility", "changelog"]) {
    expect(
      selectFirstFramePreloads(
        assets,
        `<html lang="zh" data-page="${subpage}"><script type="module" src="/_astro/subpage.js"></script></html>`,
      ),
    ).toEqual([]);
  }
});

test("页面内图标与 favicon 使用小尺寸资源", async () => {
  const src = new URL("../../src/", import.meta.url);
  const files = (await readdir(src, { recursive: true })).filter((file) => file.endsWith(".astro"));
  const page = (await Promise.all(files.map((file) => readFile(new URL(file, src), "utf8")))).join("\n");
  const sources = [
    ...[...page.matchAll(/<img src="(\/[^"]+)"/g)].map(([, src]) => src),
    ...[...page.matchAll(/<link rel="icon" href="(\/[^"]+)"/g)].map(([, src]) => src),
  ];
  expect(sources.length).toBeGreaterThanOrEqual(4);
  for (const src of new Set(sources)) {
    const { size } = await stat(new URL(`../../public${src}`, import.meta.url));
    expect(size, `${src} ${size} B`).toBeLessThanOrEqual(16 * 1024);
  }
});

test("主页通过 Font Loading API 触发同源 @font-face 加载，避免 Safari link[rel=preload] 重复下载与闲置告警", async () => {
  const layout = await readFile(new URL("../../src/layouts/BaseLayout.astro", import.meta.url), "utf8");
  const home = await readFile(new URL("../../src/features/home/HomePage.astro", import.meta.url), "utf8");
  const css = await readFile(new URL("../../src/features/home/home.css", import.meta.url), "utf8");
  const expectedPath = "/kmp-showcase/wasm/composeResources/gazekeep.shared.generated.resources/files/showcase_cjk.otf";
  expect(layout).not.toContain(expectedPath);
  expect(home).toContain(`GazeKeep Showcase Sans`);
  expect(home).toContain(`document.fonts`);
  expect(css).toContain(expectedPath);
  expect(css).toContain(`font-display: swap`);
});
