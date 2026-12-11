import { readdir, readFile, writeFile } from "node:fs/promises";
import { fileURLToPath } from "node:url";
import type { AstroIntegration } from "astro";

/** 在加载模块脚本的页面 head 中预加载动态分块；重复注入与无脚本页面保持原样。 */
export function injectModulePreload(html: string, hrefs: string[]) {
  if (!/<script type="module"/.test(html)) return html;
  const links = hrefs
    .filter((href) => !html.includes(`<link rel="modulepreload" href="${href}">`))
    .map((href) => `<link rel="modulepreload" href="${href}">`)
    .join("");
  return links ? html.replace("</head>", `${links}</head>`) : html;
}

/** 从构建分块中筛选当前页面应并行 modulepreload 的首帧核心模块。 */
export function selectFirstFramePreloads(assetNames: readonly string[], html: string): string[] {
  if (!/<html\b[^>]*\bdata-page="home"/.test(html)) return [];
  const threeChunks = assetNames.filter((name) => /^three\.module\.[\w-]+\.js$/.test(name));
  if (threeChunks.length !== 1) throw new Error(`应恰有一个 Three.js 分块，实际：${threeChunks.join(", ") || "无"}`);
  const homeChunks = assetNames.filter(
    (name) => /^HomePage\.[\w.-]+\.js$/.test(name) && html.includes(`"/_astro/${name}"`),
  );
  return [...homeChunks, ...threeChunks].map((name) => `/_astro/${name}`);
}

/** Astro 集成：构建后为首帧机身所需的入口与 Three.js 分块加 modulepreload，与 HTML 解析并行下载。 */
export function preloadFirstFrameChunks(): AstroIntegration {
  return {
    name: "gazekeep:preload-first-frame",
    hooks: {
      "astro:build:done": async ({ dir }) => {
        const root = fileURLToPath(dir);
        const assetNames = await readdir(`${root}/_astro`);
        const files = (await readdir(root, { recursive: true })).filter(
          (name) => name.endsWith(".html") && !name.startsWith("kmp-showcase"),
        );
        for (const file of files) {
          const html = await readFile(`${root}/${file}`, "utf8");
          const next = injectModulePreload(html, selectFirstFramePreloads(assetNames, html));
          if (next !== html) await writeFile(`${root}/${file}`, next);
        }
      },
    },
  };
}
