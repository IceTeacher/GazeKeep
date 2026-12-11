import {
  gemSmokeSceneConfig,
  isSoftwareWebGLRenderer,
  shouldUseGlobalShader,
  type ShaderMood,
  type ShaderTheme,
} from "./global-shader.ts";

export interface GlobalBackdropHandle {
  updateTheme(): void;
  setMood(mood: ShaderMood): void;
  dispose(): void;
}

function readTheme(): ShaderTheme {
  return document.documentElement.dataset.theme === "light" ? "light" : "dark";
}

function probeWebGL2(): { supported: boolean; software: boolean } {
  try {
    const probe = document.createElement("canvas");
    const gl = probe.getContext("webgl2");
    if (!gl) return { supported: false, software: false };
    const dbg = gl.getExtension("WEBGL_debug_renderer_info");
    const renderer = String((dbg ? gl.getParameter(dbg.UNMASKED_RENDERER_WEBGL) : gl.getParameter(gl.RENDERER)) ?? "");
    gl.getExtension("WEBGL_lose_context")?.loseContext();
    return { supported: true, software: isSoftwareWebGLRenderer(renderer) };
  } catch {
    return { supported: false, software: false };
  }
}

/**
 * 全局单实例 GemSmoke 着色器背景：固定在页面最底层，首屏绚丽、滚动至正文后收敛为克制点缀。
 * 对柔焦烟雾按合理像素预算渲染以兼顾 60fps 流畅度；软件渲染器下绘出静态单帧不抢占 CPU；
 * 减少动态或缺少 WebGL2 时退回纯 CSS 黑白灰光学降级。
 */
export function initGlobalBackdrop(initialMood: ShaderMood = "hero"): GlobalBackdropHandle {
  const found = document.getElementById("global-shader");
  const root = document.documentElement;
  if (!found) {
    return { updateTheme() {}, setMood() {}, dispose() {} };
  }
  const host: HTMLElement = found;

  const reduce = matchMedia("(prefers-reduced-motion: reduce)");
  let mood: ShaderMood = initialMood;
  let mount: InstanceType<(typeof import("@paper-design/shaders"))["ShaderMount"]> | undefined;
  let disposed = false;
  let starting = false;
  let softwareGpu = false;

  const isMobile = () => innerWidth <= 760;
  const pixelBudget = () => (isMobile() ? 420 * 240 : 680 * 420);

  const applyVisual = () => {
    const config = gemSmokeSceneConfig({ theme: readTheme(), mood, mobile: isMobile() });
    host.dataset.mood = mood;
    if (reduce.matches) {
      host.hidden = true;
      host.dataset.running = "false";
      root.dataset.shaderMotionPaused = "true";
      mount?.setSpeed(0);
      return;
    }
    host.hidden = false;
    const running = !document.hidden && !softwareGpu;
    root.dataset.shaderMotionPaused = String(!running);
    host.style.setProperty("--shader-opacity", String(config.opacity));
    if (mount) {
      mount.setUniforms(config.uniforms);
      mount.setSpeed(running ? config.speed : 0);
      host.dataset.running = String(running);
    }
  };

  const fallback = () => {
    delete root.dataset.shaderActive;
    host.dataset.fallback = "true";
    host.dataset.running = "false";
    host.style.setProperty("--shader-opacity", "0");
    mount?.dispose();
    mount = undefined;
  };

  async function create() {
    if (disposed || starting || mount) return;
    const webgl = probeWebGL2();
    softwareGpu = webgl.software;
    if (!shouldUseGlobalShader({ hasWebGL2: webgl.supported, reducedMotion: reduce.matches })) {
      host.hidden = reduce.matches;
      return;
    }
    starting = true;
    try {
      await new Promise<void>((resolve) => {
        if ("requestAnimationFrame" in window) requestAnimationFrame(() => setTimeout(resolve, 60));
        else setTimeout(resolve, 60);
      });
      if (disposed || reduce.matches) return;
      const { ShaderMount, gemSmokeFragmentShader } = await import("@paper-design/shaders");
      if (disposed || reduce.matches) return;
      const initial = gemSmokeSceneConfig({ theme: readTheme(), mood, mobile: isMobile() });
      mount = new ShaderMount(
        host,
        gemSmokeFragmentShader,
        initial.uniforms,
        { alpha: false, antialias: false, depth: false, stencil: false, powerPreference: "low-power" },
        document.hidden || softwareGpu ? 0 : initial.speed,
        4200,
        1,
        pixelBudget(),
      );
      mount.canvasElement.setAttribute("aria-hidden", "true");
      mount.canvasElement.addEventListener("webglcontextlost", (event) => {
        event.preventDefault();
        fallback();
      });
      root.dataset.shaderActive = "true";
      delete host.dataset.fallback;
      applyVisual();
    } catch {
      fallback();
    } finally {
      starting = false;
    }
  }

  const onVisibility = () => applyVisual();
  const onReduceChange = () => {
    applyVisual();
    if (!reduce.matches && !mount && !disposed) void create();
  };
  const onResize = () => {
    if (!mount) return;
    mount.setMaxPixelCount(pixelBudget());
    applyVisual();
  };

  document.addEventListener("visibilitychange", onVisibility);
  reduce.addEventListener("change", onReduceChange);
  window.addEventListener("resize", onResize, { passive: true });
  applyVisual();
  void create();

  return {
    updateTheme() {
      applyVisual();
    },
    setMood(nextMood: ShaderMood) {
      if (nextMood === mood) return;
      mood = nextMood;
      applyVisual();
    },
    dispose() {
      disposed = true;
      delete root.dataset.shaderActive;
      document.removeEventListener("visibilitychange", onVisibility);
      reduce.removeEventListener("change", onReduceChange);
      window.removeEventListener("resize", onResize);
      mount?.dispose();
      mount = undefined;
    },
  };
}
