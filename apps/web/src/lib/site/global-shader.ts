import type { ShaderMountUniforms } from "@paper-design/shaders";

export type ShaderTheme = "dark" | "light";
export type ShaderMood = "hero" | "sampling" | "gaze" | "dim" | "workbench" | "quiet" | "closing" | "subpage";

export interface GlobalShaderEnv {
  hasWebGL2: boolean;
  reducedMotion: boolean;
}

export interface GemSmokePalette {
  colorBack: string;
  colorInner: string;
  colors: readonly string[];
}

export interface GemSmokeSceneResult {
  opacity: number;
  speed: number;
  uniforms: {
    u_colorBack: [number, number, number, number];
    u_colorInner: [number, number, number, number];
    u_colors: [number, number, number, number][];
    u_colorsCount: number;
    u_isImage: boolean;
    u_shape: number;
    u_innerGlow: number;
    u_outerGlow: number;
    u_innerDistortion: number;
    u_outerDistortion: number;
    u_offset: number;
    u_angle: number;
    u_size: number;
    u_fit: number;
    u_scale: number;
    u_rotation: number;
    u_originX: number;
    u_originY: number;
    u_offsetX: number;
    u_offsetY: number;
    u_worldWidth: number;
    u_worldHeight: number;
  } & ShaderMountUniforms;
}

// 与 @paper-design/shaders 的 GemSmokeShapes / ShaderFitOptions 常量对齐，避免静态打包着色器本体。
const SHAPE_NONE = 0;
const SHAPE_CIRCLE = 1;
const FIT_COVER = 2;

function toRgbaVec4(color: string): [number, number, number, number] {
  const hex = /^#([0-9a-f]{6})$/i.exec(color.trim());
  if (hex) {
    const v = parseInt(hex[1], 16);
    return [((v >> 16) & 255) / 255, ((v >> 8) & 255) / 255, (v & 255) / 255, 1];
  }
  const rgba = /^rgba?\(\s*([\d.]+)\s*,\s*([\d.]+)\s*,\s*([\d.]+)(?:\s*,\s*([\d.]+))?\s*\)$/i.exec(color.trim());
  if (rgba) {
    return [Number(rgba[1]) / 255, Number(rgba[2]) / 255, Number(rgba[3]) / 255, rgba[4] ? Number(rgba[4]) : 1];
  }
  return [0.5, 0.5, 0.5, 1];
}

/** 黑白灰光学烟雾色板：深色为暗室铂银烟雾，浅色为哑光银灰薄雾，确保文字阅读高对比。 */
export function gemSmokePalette(theme: ShaderTheme): GemSmokePalette {
  if (theme === "light") {
    return {
      colorBack: "#fafafa",
      colorInner: "rgba(9, 9, 11, 0.015)",
      colors: ["#ececef", "#d8d8de", "#b4b4be", "#8a8a96", "#52525b"],
    };
  }
  return {
    colorBack: "#09090b",
    colorInner: "rgba(255, 255, 255, 0.025)",
    colors: ["#141418", "#34343c", "#646470", "#a6a6b4", "#dcdce4"],
  };
}

/** 判断当前环境是否运行动态 WebGL2 GemSmoke；减少动态或无 WebGL2 时退回静态 CSS 光学氛围。 */
export function shouldUseGlobalShader({ hasWebGL2, reducedMotion }: GlobalShaderEnv): boolean {
  return hasWebGL2 && !reducedMotion;
}

/** 检测软件渲染器（如无头 SwiftShader / llvmpipe）：保留静态精修单帧渲染而不空转 CPU。 */
export function isSoftwareWebGLRenderer(renderer: string): boolean {
  return /swiftshader|llvmpipe|software|mesa offscreen|basic render/i.test(renderer);
}

interface MoodPreset {
  darkOpacity: number;
  lightOpacity: number;
  speed: number;
  shape: number;
  innerGlow: number;
  outerGlow: number;
  innerDistortion: number;
  outerDistortion: number;
  size: number;
  angle: number;
  scale: number;
  offsetX: number;
  offsetY: number;
  mobileOffsetY?: number;
}

const MOOD_PRESETS: Record<ShaderMood, MoodPreset> = {
  // 首屏：绚丽光学烟雾与透镜光环；桌面偏右承托真机，移动端偏下托起手机，保障主文案高对比可读。
  hero: {
    darkOpacity: 0.88,
    lightOpacity: 0.58,
    speed: 0.38,
    shape: SHAPE_CIRCLE,
    innerGlow: 0.86,
    outerGlow: 0.92,
    innerDistortion: 0.64,
    outerDistortion: 0.7,
    size: 0.88,
    angle: 26,
    scale: 1.12,
    offsetX: 0.34,
    offsetY: -0.02,
    mobileOffsetY: -0.34,
  },
  // 持机第一幕：前摄采样脉冲，烟雾收束并移向左侧持机位。
  sampling: {
    darkOpacity: 0.42,
    lightOpacity: 0.3,
    speed: 0.42,
    shape: SHAPE_CIRCLE,
    innerGlow: 0.62,
    outerGlow: 0.68,
    innerDistortion: 0.52,
    outerDistortion: 0.56,
    size: 0.76,
    angle: -18,
    scale: 1.04,
    offsetX: -0.26,
    offsetY: 0.04,
  },
  // 持机第二幕：确认注视，满屏柔雾无边界舒展（SHAPE_NONE 必须居中且放大 ≥1.75，避免画布边界切入视口）。
  gaze: {
    darkOpacity: 0.44,
    lightOpacity: 0.3,
    speed: 0.26,
    shape: SHAPE_NONE,
    innerGlow: 0.66,
    outerGlow: 0.6,
    innerDistortion: 0.44,
    outerDistortion: 0.46,
    size: 0.92,
    angle: 14,
    scale: 1.85,
    offsetX: 0,
    offsetY: 0,
  },
  // 持机第三幕：自然熄屏，光场同步沉入深暗。
  dim: {
    darkOpacity: 0.06,
    lightOpacity: 0.06,
    speed: 0.08,
    shape: SHAPE_NONE,
    innerGlow: 0.22,
    outerGlow: 0.2,
    innerDistortion: 0.28,
    outerDistortion: 0.28,
    size: 0.72,
    angle: 0,
    scale: 1.8,
    offsetX: 0,
    offsetY: 0,
  },
  // 右侧固定工作台：极克制满屏慢雾点缀，无边界干扰文字与 KMP 真机屏。
  workbench: {
    darkOpacity: 0.2,
    lightOpacity: 0.16,
    speed: 0.16,
    shape: SHAPE_NONE,
    innerGlow: 0.46,
    outerGlow: 0.4,
    innerDistortion: 0.34,
    outerDistortion: 0.36,
    size: 0.86,
    angle: 35,
    scale: 1.85,
    offsetX: 0,
    offsetY: 0,
  },
  // 隐私、上手与 FAQ 静谧阅读区：微弱满屏底雾。
  quiet: {
    darkOpacity: 0.12,
    lightOpacity: 0.1,
    speed: 0.12,
    shape: SHAPE_NONE,
    innerGlow: 0.34,
    outerGlow: 0.3,
    innerDistortion: 0.28,
    outerDistortion: 0.3,
    size: 0.88,
    angle: 15,
    scale: 1.85,
    offsetX: 0,
    offsetY: 0,
  },
  // 尾屏收束：光雾柔和重聚，与首屏呼应。
  closing: {
    darkOpacity: 0.54,
    lightOpacity: 0.36,
    speed: 0.28,
    shape: SHAPE_CIRCLE,
    innerGlow: 0.74,
    outerGlow: 0.78,
    innerDistortion: 0.5,
    outerDistortion: 0.56,
    size: 0.86,
    angle: -24,
    scale: 1.12,
    offsetX: 0,
    offsetY: 0.06,
  },
  // 子页（更新日志 / 路线图）：保留一缕满屏低速薄雾。
  subpage: {
    darkOpacity: 0.22,
    lightOpacity: 0.16,
    speed: 0.16,
    shape: SHAPE_NONE,
    innerGlow: 0.46,
    outerGlow: 0.42,
    innerDistortion: 0.34,
    outerDistortion: 0.36,
    size: 0.86,
    angle: 22,
    scale: 1.85,
    offsetX: 0,
    offsetY: 0,
  },
};

/** 计算指定主题与区段氛围对应的 GemSmoke uniforms、动画速率与画布透明度。 */
export function gemSmokeSceneConfig({
  theme,
  mood,
  mobile,
}: {
  theme: ShaderTheme;
  mood: ShaderMood;
  mobile: boolean;
}): GemSmokeSceneResult {
  const palette = gemSmokePalette(theme);
  const preset = MOOD_PRESETS[mood];
  const colorVecs = palette.colors.map((c) => toRgbaVec4(c));
  return {
    opacity: theme === "light" ? preset.lightOpacity : preset.darkOpacity,
    speed: preset.speed,
    uniforms: {
      u_colorBack: toRgbaVec4(palette.colorBack),
      u_colorInner: toRgbaVec4(palette.colorInner),
      u_colors: colorVecs,
      u_colorsCount: colorVecs.length,
      u_isImage: false,
      u_shape: preset.shape,
      u_innerGlow: preset.innerGlow,
      u_outerGlow: preset.outerGlow,
      u_innerDistortion: preset.innerDistortion,
      u_outerDistortion: preset.outerDistortion,
      u_offset: 0,
      u_angle: preset.angle,
      u_size: preset.size,
      u_fit: FIT_COVER,
      u_scale: mobile ? preset.scale * 0.9 : preset.scale,
      u_rotation: 0,
      u_originX: 0.5,
      u_originY: 0.5,
      u_offsetX: mobile ? 0 : preset.offsetX,
      u_offsetY: mobile && preset.mobileOffsetY !== undefined ? preset.mobileOffsetY : preset.offsetY,
      u_worldWidth: 0,
      u_worldHeight: 0,
    },
  };
}
