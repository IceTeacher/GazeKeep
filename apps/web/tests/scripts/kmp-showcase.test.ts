import { readFileSync } from "node:fs";
import vm from "node:vm";
import { expect, test } from "vitest";
import { assertFixedPublicPath } from "../../scripts/kmp-showcase.ts";
import {
  buildShowcasePreloads,
  findReferencedWasm,
  hashedAssetName,
  renderShowcaseIndex,
  shouldCopyShowcaseAsset,
} from "../../scripts/kmp-preload.ts";

test("KMP 入口使用自动 publicPath 时构建失败，避免托管方注入的页尾脚本改写 wasm 地址", () => {
  // 摘自 webpack 自动 publicPath 运行时：取不到 currentScript 时回退到页面最后一个 http(s) 脚本。
  const auto = `const a=e.getElementsByTagName("script");if(!_)throw new Error("Automatic publicPath is not supported in this browser");`;
  expect(() => assertFixedPublicPath(auto, "wasmJs")).toThrow(/wasmJs.*publicPath/);
  expect(() => assertFixedPublicPath(`a.p="./",a.b=document.baseURI`, "js")).not.toThrow();
});

test("展示包构建对入口脚本生成稳定指纹、仅预加载被引用 wasm 并按语言预加载词条表", () => {
  const hashed = hashedAssetName("shared.js", "console.log(1)");
  expect(hashed).toMatch(/^shared\.[a-f0-9]{8}\.js$/);
  expect(hashedAssetName("shared.js", "console.log(1)")).toBe(hashed);
  expect(hashedAssetName("shared.js", "console.log(2)")).not.toBe(hashed);

  const webpackJs = `e.exports=n.p+"bfa5198.wasm";locateFile("skiko.wasm")`;
  expect(findReferencedWasm(webpackJs, ["bfa5198.wasm", "skiko.wasm"])).toEqual(["bfa5198.wasm"]);

  const wasmFiles = findReferencedWasm(`load("./app.wasm");load("./skiko-abc.wasm")`, [
    "app.wasm",
    "skiko-abc.wasm",
    "skiko.wasm",
  ]);
  expect(wasmFiles).toEqual(["app.wasm", "skiko-abc.wasm"]);

  const preloads = buildShowcasePreloads({
    entry: hashed,
    wasmFiles,
    hasFont: true,
    hasStrings: true,
  });
  expect(preloads).toContain(`<link rel="modulepreload" href="./${hashed}" />`);
  expect(preloads).not.toContain('as="fetch"');
  expect(preloads).toContain("./app.wasm");
  expect(preloads).toContain("./skiko-abc.wasm");
  expect(preloads).toContain("showcase_cjk.otf");
  expect(preloads).toContain("strings.commonMain.cvr");

  const rendered = renderShowcaseIndex(
    "<html><head><!--SHOWCASE_PRELOAD--></head><body><!--SHOWCASE_ENTRY--></body></html>",
    preloads,
    hashed,
  );
  expect(rendered).toContain(`<script type="module" src="./${hashed}"></script>`);
  expect(() => renderShowcaseIndex("<html><!--SHOWCASE_ENTRY--></html>", preloads, hashed)).toThrow(/SHOWCASE_PRELOAD/);
});

test("展示预加载脚本在无 link[as=fetch] 下通过单次 fetch 复用响应，避免 Safari 重复下载", async () => {
  const preloads = buildShowcasePreloads({
    entry: "shared.deadbeef.js",
    wasmFiles: ["app.wasm"],
    hasFont: true,
    hasStrings: true,
  });
  const scriptMatch = /<script>([\s\S]*?)<\/script>/.exec(preloads);
  expect(scriptMatch).toBeTruthy();

  const networkCalls: Array<{ url: string; init?: unknown }> = [];
  const okUrls = new Set([
    "https://example.test/kmp-showcase/wasm/app.wasm",
    "https://example.test/kmp-showcase/wasm/composeResources/gazekeep.shared.generated.resources/values-en/strings.commonMain.cvr",
  ]);
  const origFetch = async (input: string | URL, init?: unknown) => {
    const url = new URL(String(input), "https://example.test/kmp-showcase/wasm/index.html").href;
    networkCalls.push({ url, init });
    if (url.endsWith("showcase_cjk.otf") && networkCalls.filter((c) => c.url === url).length === 1) {
      throw new Error("transient prefetch error");
    }
    return { ok: okUrls.has(url) || url.endsWith("showcase_cjk.otf"), url };
  };
  const win: Record<string, unknown> = {
    fetch: origFetch,
    parent: null,
    location: { href: "https://example.test/kmp-showcase/wasm/index.html?lang=en", search: "?lang=en" },
    navigator: { language: "zh-CN" },
    document: { documentElement: { lang: "" } },
    URL,
    URLSearchParams,
    Map,
  };
  win.parent = win;
  vm.runInNewContext(scriptMatch![1], win);

  // 立即并行预取 app.wasm、showcase_cjk.otf 与英文 values-en/strings.commonMain.cvr
  expect(networkCalls.map((c) => c.url)).toEqual([
    "https://example.test/kmp-showcase/wasm/app.wasm",
    "https://example.test/kmp-showcase/wasm/composeResources/gazekeep.shared.generated.resources/files/showcase_cjk.otf",
    "https://example.test/kmp-showcase/wasm/composeResources/gazekeep.shared.generated.resources/values-en/strings.commonMain.cvr",
  ]);

  const wrappedFetch = win.fetch as (
    input: string | URL,
    init?: Record<string, unknown>,
  ) => Promise<{ ok: boolean; url: string }>;
  // 首次消费直接复用预取，不增加网络请求
  const wasmRes = await wrappedFetch("https://example.test/kmp-showcase/wasm/app.wasm", { credentials: "same-origin" });
  expect(wasmRes.ok).toBe(true);
  expect(networkCalls).toHaveLength(3);

  // 带 AbortSignal 的 Compose 请求同样复用预取
  const controller = new AbortController();
  const cvrRes = await wrappedFetch(
    "./composeResources/gazekeep.shared.generated.resources/values-en/strings.commonMain.cvr",
    {
      signal: controller.signal,
    },
  );
  expect(cvrRes.ok).toBe(true);
  expect(networkCalls).toHaveLength(3);

  // 预取异常的字体自动回退到原生 fetch，不阻断也不抛未捕获异常
  const fontRes = await wrappedFetch("./composeResources/gazekeep.shared.generated.resources/files/showcase_cjk.otf");
  expect(fontRes.ok).toBe(true);
  expect(networkCalls).toHaveLength(4);

  // 二次请求或已中止请求回退到原生 fetch
  await wrappedFetch("https://example.test/kmp-showcase/wasm/app.wasm");
  expect(networkCalls).toHaveLength(5);
  const aborted = new AbortController();
  aborted.abort();
  await wrappedFetch("https://example.test/kmp-showcase/wasm/app.wasm", { signal: aborted.signal });
  expect(networkCalls).toHaveLength(6);
});

test("展示资源复制只保留运行时实际引用的 wasm/mjs，剔除 source map、重复 skiko.wasm 与未用图标", () => {
  const entry = `const s="file:///.../kotlin/skiko.mjs";e.exports=n.p+"bfa5198.wasm";`;
  const referencedWasm = ["bfa5198.wasm"];

  expect(shouldCopyShowcaseAsset("shared.js.map", entry, referencedWasm)).toBe(false);
  expect(shouldCopyShowcaseAsset("skiko.wasm", entry, referencedWasm)).toBe(false);
  expect(shouldCopyShowcaseAsset("bfa5198.wasm", entry, referencedWasm)).toBe(true);
  expect(shouldCopyShowcaseAsset("skikod8.mjs", entry, referencedWasm)).toBe(false);
  expect(shouldCopyShowcaseAsset("skiko.mjs", entry, referencedWasm)).toBe(false);
  expect(shouldCopyShowcaseAsset("js-reexport-symbols.mjs", entry, referencedWasm)).toBe(false);
  expect(
    shouldCopyShowcaseAsset(
      "composeResources/gazekeep.shared.generated.resources/drawable/app_icon.png",
      entry,
      referencedWasm,
    ),
  ).toBe(false);
  expect(
    shouldCopyShowcaseAsset(
      "composeResources/gazekeep.shared.generated.resources/files/showcase_cjk.otf",
      entry,
      referencedWasm,
    ),
  ).toBe(true);
  expect(
    shouldCopyShowcaseAsset(
      "composeResources/gazekeep.shared.generated.resources/values/strings.commonMain.cvr",
      entry,
      referencedWasm,
    ),
  ).toBe(true);

  // 若未来入口脚本实际通过 import/URL 引用外部 skiko.mjs，则仍会保留。
  const externalImport = `${entry};import("./skiko.mjs");`;
  expect(shouldCopyShowcaseAsset("skiko.mjs", externalImport, referencedWasm)).toBe(true);
});

test("展示页模板在独立打开且父页无 lang 时安全兜底语言标签，并监听 WebGL 上下文丢失", () => {
  const html = readFileSync(
    new URL("../../../app/shared/src/showcaseMain/resources/index.html", import.meta.url),
    "utf8",
  );
  const scriptMatch = /<script>([\s\S]*?)<\/script>/.exec(html);
  expect(scriptMatch).toBeTruthy();

  const dispatched: string[] = [];
  const navigatorMock = { language: "zh-CN" };
  const listeners = new Map<string, () => void>();
  const ctx = {
    location: { search: "" },
    navigator: navigatorMock,
    document: { documentElement: { lang: "" } },
    window: {
      parent: null as unknown,
      addEventListener: (type: string, fn: () => void) => listeners.set(type, fn),
    },
    HTMLCanvasElement: { prototype: { getContext: () => null } },
    URLSearchParams,
    CustomEvent: class {
      type: string;
      detail: unknown;
      constructor(type: string, init?: { detail?: unknown }) {
        this.type = type;
        this.detail = init?.detail;
      }
    },
    addEventListener: (type: string, fn: () => void) => listeners.set(type, fn),
  };
  ctx.window.parent = ctx.window;
  (ctx.window as { dispatchEvent?: (ev: { type: string }) => void }).dispatchEvent = (ev) => {
    dispatched.push(ev.type);
  };
  vm.runInNewContext(scriptMatch![1], ctx);

  expect((navigatorMock as { languages?: string[] }).languages).toEqual(["zh-CN"]);
  expect(html).toContain("webglcontextlost");
  expect(html).toContain("webglcontextcreationerror");
});

test("展示页模板在 WebKit 下包裹 Skiko 非内存类 Wasm 导入并在 Chromium 下保持原样", async () => {
  const html = readFileSync(
    new URL("../../../app/shared/src/showcaseMain/resources/index.html", import.meta.url),
    "utf8",
  );
  const scriptMatch = /<script>([\s\S]*?)<\/script>/.exec(html);
  expect(scriptMatch).toBeTruthy();

  const createEnv = (userAgent: string) => {
    let seenImports: Record<string, unknown> | undefined;
    let seenOpts: unknown;
    const origInstantiate = async (_source: unknown, imports?: Record<string, unknown>) => ({ imports });
    const origInstantiateStreaming = async (_source: unknown, imports?: Record<string, unknown>, opts?: unknown) => {
      seenImports = imports;
      seenOpts = opts;
      return { imports, opts };
    };
    const wasm = {
      instantiate: origInstantiate,
      instantiateStreaming: origInstantiateStreaming,
    };
    const ctx: Record<string, unknown> = {
      location: { search: "" },
      navigator: { language: "zh-CN", userAgent },
      document: { documentElement: { lang: "" } },
      window: {
        parent: null as unknown,
        addEventListener: () => {},
      },
      HTMLCanvasElement: { prototype: { getContext: () => null } },
      WebAssembly: wasm,
      URLSearchParams,
      CustomEvent: class {},
      addEventListener: () => {},
    };
    ctx.window = Object.assign(ctx.window as object, { parent: ctx.window });
    vm.runInNewContext(scriptMatch![1], ctx);
    return {
      wasm,
      origInstantiate,
      origInstantiateStreaming,
      getSeenImports: () => seenImports,
      getSeenOpts: () => seenOpts,
    };
  };

  const memFn = (x: number) => x + 1;
  const renderFn = (x: number) => x * 2;
  const jsCodeFn = () => true;
  const skikoApiObj = { _releaseLocalCallbackScope: () => {} };
  const compileOpts = { builtins: ["js-string"], importedStringConstants: "'" };
  const rawImports = {
    js_code: { helper: jsCodeFn },
    "./skiko.mjs": {
      skia_memSetByte: memFn,
      org_jetbrains_skiko_node_RenderNodeKt_RenderNode_1nMake: renderFn,
      skikoApi: skikoApiObj,
    },
  };

  // Safari / iPadOS WebKit: 应替换 instantiateStreaming 与 instantiate，包裹非 skia_mem 导入且透传第 3 参数
  const webkit = createEnv(
    "Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/27.2 Safari/605.1.15",
  );
  expect(webkit.wasm.instantiate).not.toBe(webkit.origInstantiate);
  expect(webkit.wasm.instantiateStreaming).not.toBe(webkit.origInstantiateStreaming);
  await webkit.wasm.instantiateStreaming({}, rawImports, compileOpts as never);
  const wrappedSkiko = (webkit.getSeenImports() as typeof rawImports)["./skiko.mjs"];
  expect((webkit.getSeenImports() as typeof rawImports).js_code).toBe(rawImports.js_code);
  expect(wrappedSkiko.skia_memSetByte).toBe(memFn);
  expect(wrappedSkiko.skikoApi).toBe(skikoApiObj);
  expect(wrappedSkiko.org_jetbrains_skiko_node_RenderNodeKt_RenderNode_1nMake).not.toBe(renderFn);
  expect(wrappedSkiko.org_jetbrains_skiko_node_RenderNodeKt_RenderNode_1nMake(21)).toBe(42);
  expect(webkit.getSeenOpts()).toBe(compileOpts);

  // Chromium: 保持原生 WebAssembly API 不变
  const chrome = createEnv(
    "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/135.0.0.0 Safari/537.36",
  );
  expect(chrome.wasm.instantiate).toBe(chrome.origInstantiate);
  expect(chrome.wasm.instantiateStreaming).toBe(chrome.origInstantiateStreaming);
});

test("展示页模板在查询未启用扩展的 WebGL 厂商/渲染器前先探测扩展并安全兜底，避免 INVALID_ENUM 错误", () => {
  const html = readFileSync(
    new URL("../../../app/shared/src/showcaseMain/resources/index.html", import.meta.url),
    "utf8",
  );
  const scriptMatch = /<script>([\s\S]*?)<\/script>/.exec(html);
  expect(scriptMatch).toBeTruthy();

  const runWithSupport = (supportExtension: boolean) => {
    let extEnabled = false;
    const errors: number[] = [];
    const glCtx = {
      VENDOR: 0x1f00,
      RENDERER: 0x1f01,
      getExtension(name: string) {
        if (name === "WEBGL_debug_renderer_info" && supportExtension) {
          extEnabled = true;
          return { UNMASKED_VENDOR_WEBGL: 0x9245, UNMASKED_RENDERER_WEBGL: 0x9246 };
        }
        return null;
      },
      getParameter(pname: number) {
        if ((pname === 0x9245 || pname === 0x9246) && !extEnabled) {
          errors.push(pname);
          return null;
        }
        if (pname === 0x9245) return "Unmasked Vendor";
        if (pname === 0x9246) return "Unmasked Renderer";
        if (pname === 0x1f00) return "WebKit";
        if (pname === 0x1f01) return "WebKit WebGL";
        return `param:${pname}`;
      },
    };
    const canvas = { addEventListener: () => {}, glCtx };
    const ctx = {
      location: { search: "" },
      navigator: { language: "zh-CN", userAgent: "Mozilla/5.0 Safari/605.1.15" },
      document: { documentElement: { lang: "" } },
      window: { parent: null as unknown, addEventListener: () => {} },
      HTMLCanvasElement: {
        prototype: {
          getContext(type: string) {
            return type === "webgl2" ? canvas.glCtx : null;
          },
        },
      },
      URLSearchParams,
      CustomEvent: class {},
      addEventListener: () => {},
    };
    ctx.window.parent = ctx.window;
    vm.runInNewContext(scriptMatch![1], ctx);
    const gl = ctx.HTMLCanvasElement.prototype.getContext.call(canvas, "webgl2") as typeof glCtx;
    return {
      errors,
      vendor: gl.getParameter(0x9245),
      renderer: gl.getParameter(0x9246),
      other: gl.getParameter(0x1f02),
    };
  };

  // 支持扩展时先启用扩展再透传，零 INVALID_ENUM
  expect(runWithSupport(true)).toEqual({
    errors: [],
    vendor: "Unmasked Vendor",
    renderer: "Unmasked Renderer",
    other: "param:7938",
  });
  // 不支持扩展时回退到 VENDOR / RENDERER，仍零 INVALID_ENUM
  expect(runWithSupport(false)).toEqual({
    errors: [],
    vendor: "WebKit",
    renderer: "WebKit WebGL",
    other: "param:7938",
  });
});
