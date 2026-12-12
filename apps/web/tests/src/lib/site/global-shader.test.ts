import { expect, test } from "vitest";
import {
  gemSmokePalette,
  gemSmokeSceneConfig,
  isSoftwareWebGLRenderer,
  shouldUseGlobalShader,
} from "../../../../src/lib/site/global-shader.ts";

test("黑白灰主题色板输出无色偏灰度光谱与对应画布底色", () => {
  const dark = gemSmokePalette("dark");
  const light = gemSmokePalette("light");

  expect(dark.colorBack).toBe("#09090b");
  expect(light.colorBack).toBe("#fafafa");
  expect(dark.colors.length).toBeGreaterThanOrEqual(4);
  expect(dark.colors.length).toBeLessThanOrEqual(6);
  expect(light.colors.length).toBeGreaterThanOrEqual(4);
  expect(light.colors.length).toBeLessThanOrEqual(6);
  // 确认深浅色均不含旧版青绿染色
  for (const color of [...dark.colors, ...light.colors, dark.colorBack, light.colorBack]) {
    expect(color.toLowerCase()).not.toContain("14795e");
    expect(color.toLowerCase()).not.toContain("377e68");
  }
});

test("首屏绚丽、滚动工作台与静谧区克制点缀、熄屏态沉入深暗", () => {
  const hero = gemSmokeSceneConfig({ theme: "dark", mood: "hero", mobile: false });
  const workbench = gemSmokeSceneConfig({ theme: "dark", mood: "workbench", mobile: false });
  const quiet = gemSmokeSceneConfig({ theme: "dark", mood: "quiet", mobile: false });
  const dim = gemSmokeSceneConfig({ theme: "dark", mood: "dim", mobile: false });
  const closing = gemSmokeSceneConfig({ theme: "dark", mood: "closing", mobile: false });
  const subpage = gemSmokeSceneConfig({ theme: "dark", mood: "subpage", mobile: false });

  // 首屏是最强主光场
  expect(hero.opacity).toBeGreaterThan(0.75);
  expect(hero.speed).toBeGreaterThan(workbench.speed);
  expect(hero.uniforms.u_outerGlow).toBeGreaterThan(workbench.uniforms.u_outerGlow);

  // 工作台与静谧区明显收低为点缀
  expect(workbench.opacity).toBeLessThan(0.35);
  expect(quiet.opacity).toBeLessThan(workbench.opacity);

  // 第三幕熄屏时同步暗下，尾屏重新轻度聚拢
  expect(dim.opacity).toBeLessThan(0.12);
  expect(closing.opacity).toBeGreaterThan(quiet.opacity);
  expect(subpage.opacity).toBeLessThan(0.35);
});

test("首屏在桌面与移动端给出不同横向偏移，移动端居中对齐", () => {
  const desktop = gemSmokeSceneConfig({ theme: "dark", mood: "hero", mobile: false });
  const mobile = gemSmokeSceneConfig({ theme: "dark", mood: "hero", mobile: true });
  expect(desktop.uniforms.u_offsetX).toBeGreaterThan(0);
  expect(mobile.uniforms.u_offsetX).toBe(0);
});

test("所有无形状满屏氛围（SHAPE_NONE）均居中且缩放充足，防止画布矩形边界落入视口产生硬切线", () => {
  const moods = ["hero", "sampling", "gaze", "dim", "workbench", "quiet", "closing", "subpage"] as const;
  for (const mood of moods) {
    for (const mobile of [false, true]) {
      const { uniforms } = gemSmokeSceneConfig({ theme: "dark", mood, mobile });
      if (uniforms.u_shape === 0) {
        expect(uniforms.u_offsetX, `${mood} mobile=${mobile} offsetX`).toBe(0);
        expect(uniforms.u_offsetY, `${mood} mobile=${mobile} offsetY`).toBe(0);
        expect(uniforms.u_scale, `${mood} mobile=${mobile} scale`).toBeGreaterThanOrEqual(1.5);
      }
    }
  }
});

test("缺少 WebGL2 或开启减少动态时停用动态 WebGL2 着色器", () => {
  expect(shouldUseGlobalShader({ hasWebGL2: true, reducedMotion: false })).toBe(true);
  expect(shouldUseGlobalShader({ hasWebGL2: false, reducedMotion: false })).toBe(false);
  expect(shouldUseGlobalShader({ hasWebGL2: true, reducedMotion: true })).toBe(false);
});

test("准确识别软件渲染器，避免无头或弱 GPU 空转抢占主线程", () => {
  expect(isSoftwareWebGLRenderer("ANGLE (Google, Vulkan 1.3.0 (SwiftShader Device (Subzero)))")).toBe(true);
  expect(isSoftwareWebGLRenderer("llvmpipe (LLVM 17.0.6, 256 bits)")).toBe(true);
  expect(isSoftwareWebGLRenderer("ANGLE (Apple, Apple M3 Pro, OpenGL 4.1)")).toBe(false);
  expect(isSoftwareWebGLRenderer("ANGLE (NVIDIA, NVIDIA GeForce RTX 4080)")).toBe(false);
});
