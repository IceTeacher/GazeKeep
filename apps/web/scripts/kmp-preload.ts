import { createHash } from "node:crypto";

/** 根据内容生成带 8 位指纹的文件名，供 CDN 长期强缓存并在构建变化时自动失效。 */
export function hashedAssetName(filename: string, content: string | Buffer): string {
  const hash = createHash("sha256").update(content).digest("hex").slice(0, 8);
  const dot = filename.lastIndexOf(".");
  if (dot <= 0) return `${filename}.${hash}`;
  return `${filename.slice(0, dot)}.${hash}${filename.slice(dot)}`;
}

/** 只预加载被入口脚本实际引用的 .wasm，避免把 JS 目标里未被引用的 skiko.wasm 冗余副本推入首帧队列。 */
export function findReferencedWasm(entryCode: string, files: readonly string[]): string[] {
  const fileSet = new Set(files.filter((name) => name.endsWith(".wasm")));
  const webpackAssets = new Set<string>();
  for (const match of entryCode.matchAll(/\.p\s*\+\s*["']([^"']+\.wasm)["']/g)) {
    if (fileSet.has(match[1])) webpackAssets.add(match[1]);
  }
  if (webpackAssets.size > 0) return [...webpackAssets].sort();
  return [...fileSet].filter((name) => entryCode.includes(name)).sort();
}

export interface ShowcasePreloadOptions {
  entry: string;
  wasmFiles: readonly string[];
  hasFont: boolean;
  hasStrings: boolean;
}

function escapeRegExp(text: string): string {
  return text.replace(/[.*+?^${}()|[\]\\]/g, "\\$&");
}

function hasExternalModuleReference(entryCode: string, filename: string): boolean {
  const escaped = escapeRegExp(filename);
  return new RegExp(`(?:import\\s*\\(|new\\s+URL\\(|from\\s+|\\.p\\s*\\+\\s*)["'](?:\\.\\/)?${escaped}["']`).test(
    entryCode,
  );
}

/**
 * 过滤展示页无需分发到 CDN 的构建产物：
 * 剔除 source map、js 冗余的未引用 skiko.wasm/skikod8.mjs/内联化 mjs，以及 Showcase 裁剪掉的 About 图标。
 */
export function shouldCopyShowcaseAsset(
  relativePath: string,
  entryCode: string,
  referencedWasm: readonly string[],
): boolean {
  const normalized = relativePath.replaceAll("\\", "/").replace(/^\.\//, "");
  if (!normalized || normalized.endsWith(".map")) return false;
  if (normalized === "composeResources/gazekeep.shared.generated.resources/drawable/app_icon.png") return false;
  if (normalized.endsWith(".wasm")) return referencedWasm.includes(normalized);
  if (normalized === "skikod8.mjs") return false;
  if (normalized === "skiko.mjs" || normalized === "js-reexport-symbols.mjs") {
    return hasExternalModuleReference(entryCode, normalized);
  }
  return true;
}

function buildPrefetchScript(urls: readonly string[], hasStrings: boolean): string {
  const staticList = JSON.stringify(urls.map((file) => (file.startsWith("./") ? file : `./${file}`)));
  const stringsSnippet = hasStrings
    ? `var l="zh";try{l=new URLSearchParams(location.search).get("lang")||(g.parent&&g.parent.document&&g.parent.document.documentElement.lang)||navigator.language||"zh"}catch(e){}list=list.concat("./composeResources/gazekeep.shared.generated.resources/"+(String(l).toLowerCase().startsWith("en")?"values-en":"values")+"/strings.commonMain.cvr");`
    : "";
  // Safari/WebKit 对 <link rel="preload" as="fetch"> 与同源 fetch() 的缓存分区不匹配，会触发二次完整下载；
  // 改由内联脚本在首轮并发发起原生 fetch() 并向首个同源 GET 请求移交 in-flight Response。
  return `<script>(function(){var g=globalThis,orig=g.fetch;if(typeof orig!=="function")return;var list=${staticList};${stringsSnippet}var cache=new Map();for(var i=0;i<list.length;i++){try{var href=new URL(list[i],location.href).href;var p=orig.call(g,href,{credentials:"same-origin"});p.catch(function(){});cache.set(href,p);}catch(e){}}g.fetch=function(input,init){var reqUrl=typeof input==="string"?input:input instanceof URL?input.href:"";if(reqUrl&&(!init||((!init.method||String(init.method).toUpperCase()==="GET")&&!init.headers&&!init.body&&(!init.credentials||init.credentials==="same-origin")&&(!init.mode||init.mode==="cors"||init.mode==="same-origin")&&(!init.signal||!init.signal.aborted)))){try{var target=new URL(reqUrl,location.href).href;var hit=cache.get(target);if(hit){cache.delete(target);return hit.then(function(res){return res&&res.ok?res:orig.call(g,input,init);},function(){return orig.call(g,input,init);});}}catch(e){}}return orig.call(g,input,init);};})();</script>`;
}

/** 生成展示页 iframe 所需的并行预加载标签，将原本串行的入口、WASM、字体与词条表折叠到同一轮网络往返。 */
export function buildShowcasePreloads({ entry, wasmFiles, hasFont, hasStrings }: ShowcasePreloadOptions): string {
  const links = [`<link rel="modulepreload" href="./${entry}" />`];
  const prefetchUrls = wasmFiles.map((file) => `./${file}`);
  if (hasFont) {
    prefetchUrls.push("./composeResources/gazekeep.shared.generated.resources/files/showcase_cjk.otf");
  }
  if (prefetchUrls.length > 0 || hasStrings) {
    links.push(buildPrefetchScript(prefetchUrls, hasStrings));
  }
  return links.join("\n    ");
}

/** 将预加载清单与模块入口脚本注入 showcaseMain 模板。 */
export function renderShowcaseIndex(template: string, preloads: string, entry: string): string {
  if (!template.includes("<!--SHOWCASE_PRELOAD-->")) {
    throw new Error("showcaseMain 模板缺少 <!--SHOWCASE_PRELOAD--> 占位符");
  }
  if (!template.includes("<!--SHOWCASE_ENTRY-->")) {
    throw new Error("showcaseMain 模板缺少 <!--SHOWCASE_ENTRY--> 占位符");
  }
  return template
    .replace("<!--SHOWCASE_PRELOAD-->", preloads)
    .replace("<!--SHOWCASE_ENTRY-->", `<script type="module" src="./${entry}"></script>`);
}
