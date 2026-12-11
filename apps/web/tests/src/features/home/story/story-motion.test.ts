import { describe, expect, test } from "vitest";
import {
  demoScene,
  followPose,
  heroDrift,
  heroPose,
  mobileFeaturePhoneHeight,
  mobileReadingLayout,
  mobileStoryFollow,
  mobileStoryProgress,
  mobileStorySnaps,
  readingOpacity,
  sceneState,
  screenDim,
  selectSection,
  storyPose,
  storyShaderMood,
  workbenchPose,
} from "../../../../../src/features/home/story/story-motion.ts";

describe("首屏与三幕姿态", () => {
  test("首屏保留柔和悬浮倾斜，滚出后逐轴回正", () => {
    expect(heroPose(0)).toEqual({ rotateX: 7, rotateY: -12, rotateZ: 6 });
    expect(heroPose(0, true)).toEqual({ rotateX: 5, rotateY: -10, rotateZ: 5 });
    expect(heroPose(1)).toEqual({ rotateX: 0, rotateY: 0, rotateZ: 0 });
    const mid = heroPose(0.5);
    expect(mid.rotateX > 0 && mid.rotateX < 7).toBe(true);
    expect(mid.rotateY < 0 && mid.rotateY > -12).toBe(true);
  });

  test("首屏电影式漂移：缓慢、有界、连续，滚出首屏后归零", () => {
    const samples = Array.from({ length: 600 }, (_, i) => heroDrift(i * 0.1, 0));
    for (const d of samples) {
      expect(Math.abs(d.rotateX)).toBeLessThanOrEqual(2.5);
      expect(Math.abs(d.rotateY)).toBeLessThanOrEqual(4.5);
      expect(Math.abs(d.rotateZ)).toBeLessThanOrEqual(1.5);
      expect(Math.abs(d.x)).toBeLessThanOrEqual(0.02);
      expect(d.scale).toBeGreaterThanOrEqual(0);
      expect(d.scale).toBeLessThanOrEqual(0.03);
    }
    expect(Math.max(...samples.map((d) => d.rotateY)) - Math.min(...samples.map((d) => d.rotateY))).toBeGreaterThan(4);
    for (let i = 1; i < samples.length; i++)
      expect(Math.abs(samples[i]!.rotateY - samples[i - 1]!.rotateY)).toBeLessThan(0.2);
    expect(heroDrift(12, 1)).toEqual({ x: 0, rotateX: 0, rotateY: 0, rotateZ: 0, scale: 0 });
    const half = heroDrift(12, 0.5);
    expect(Math.abs(half.rotateY)).toBeLessThan(Math.abs(heroDrift(12, 0).rotateY));
    expect(Math.abs(heroDrift(12, 0, true).rotateY)).toBeLessThan(Math.abs(heroDrift(12, 0).rotateY));
  });

  test("工作流标题停靠时（进度约 0.07）手机完全回正且不露出手部", () => {
    for (const progress of [0, 0.065, 0.15]) {
      for (const mobile of [false, true]) {
        const pose = storyPose(progress, mobile);
        expect(pose.grip).toBe(0);
        expect(pose.scene).toBe(0);
        expect(pose.turn).toBe(0);
        expect(pose.rotateX).toBe(0);
        expect(pose.rotateZ).toBe(0);
        expect(pose.scale).toBe(1);
        expect(pose.x).toBe(storyPose(0, mobile).x);
      }
    }
    expect(storyPose(1).grip).toBe(1);
    expect(storyPose(1).turn).toBe(-28);
  });

  test("三幕位置在边界连续，侧面仍保留正面投影", () => {
    expect(storyPose(-1).turn).toBe(0);
    expect(storyPose(1).turn).toBe(-28);
    expect(storyPose(1).x).toBeLessThan(0);
    expect(storyPose(2).grip).toBe(0);
    expect(storyPose(2).scale).toBe(1);
    expect(storyPose(3).x).toBe(storyPose(0).x);
    expect(storyPose(2).turn).toBe(0);
    expect(storyPose(3).turn).toBe(0);
    expect(storyPose(3).dim).toBe(1);
    for (const boundary of [1, 2, 2.25, 3]) {
      const before = storyPose(boundary - 0.00001);
      const after = storyPose(boundary + 0.00001);
      for (const key of Object.keys(before) as (keyof typeof before)[])
        expect(Math.abs(before[key] - after[key]), key).toBeLessThan(0.002);
    }
    expect(Math.cos((storyPose(1).turn * Math.PI) / 180)).toBeGreaterThan(0.6);
  });

  test("正反滚动和直接跳转使用相同姿态，小屏缩短侧转", () => {
    const positions = [0, 0.5, 1, 1.8, 2.5, 3];
    const forward = positions.map((p) => storyPose(p));
    expect(
      positions
        .toReversed()
        .map((p) => storyPose(p))
        .toReversed(),
    ).toEqual(forward);
    expect(storyPose(1, true).turn).toBe(-20);
    expect(storyPose(3, true).turn).toBe(0);
  });

  test("阶段由位置确定，快速反向与重叠区不依赖观察器回调顺序", () => {
    const starts = [0, 100, 200, 300];
    expect(selectSection(starts, 250)).toBe(2);
    expect(selectSection(starts, 100)).toBe(1);
    expect(selectSection(starts, -20)).toBe(0);
    expect(selectSection(starts, 999)).toBe(3);
  });

  test("持机三轴与缩放统一插值，结束后恢复正面", () => {
    const held = storyPose(1),
      mobile = storyPose(1, true);
    expect(held.rotateX).toBe(3);
    expect(held.rotateZ).toBe(-6);
    expect(Math.abs(held.scale - 0.82)).toBeLessThan(1e-10);
    expect(Math.abs(held.x + (0.38 * 1280) / 1200)).toBeLessThan(1e-10);
    expect(mobile.rotateX).toBe(2);
    expect(mobile.rotateZ).toBe(-4);
    expect(Math.abs(mobile.scale - 0.78)).toBeLessThan(1e-10);
    expect(Math.abs(mobile.x + 0.06)).toBeLessThan(1e-10);
    for (const p of [0, 3]) {
      const pose = storyPose(p);
      expect(pose.rotateX).toBe(0);
      expect(pose.rotateZ).toBe(0);
      expect(pose.scale).toBe(1);
    }
    expect(storyPose(2.25).grip).toBe(0);
    expect(storyPose(1.8).turn).toBe(-28);
  });

  test("持机投影中心按视口比例定位，首尾保留原位置", () => {
    for (const width of [320, 390, 768, 1280, 1920]) {
      const mobile = width <= 760,
        held = storyPose(1, mobile, width);
      const unit = (mobile ? width : Math.min(width, 1200)) / 2;
      expect(Math.abs(width / 2 + held.x * unit - width * (mobile ? 0.47 : 0.31))).toBeLessThan(1e-8);
      expect(storyPose(0, mobile, width).x).toBe(mobile ? 0.12 : 0.52);
      expect(storyPose(3, mobile, width).x).toBe(storyPose(0, mobile, width).x);
    }
  });

  test("黑屏连续进入并在后端区域前恢复", () => {
    expect(storyPose(2).dim).toBe(0);
    expect(storyPose(2.25).dim > 0 && storyPose(2.25).dim < 1).toBe(true);
    expect(storyPose(2.5).dim).toBe(1);
    expect(storyPose(4).dim).toBe(0);
  });

  test("功能工作台固定在右侧不再左右横跳，各章节仅做轻微景深转角", () => {
    const rightX = storyPose(4, false, 1280).x;
    const chapters = [0, 1, 2, 3].map((idx) => workbenchPose(idx, 1280));
    for (const pose of chapters) {
      expect(pose.x).toBe(rightX);
      expect(Math.abs(pose.turn)).toBeLessThanOrEqual(4);
      expect(Math.abs(pose.rotateX)).toBeLessThanOrEqual(2);
      expect(Math.abs(pose.rotateZ)).toBeLessThanOrEqual(1.5);
      expect(pose.scale).toBeGreaterThanOrEqual(0.98);
      expect(pose.scale).toBeLessThanOrEqual(1.03);
    }
    // 运行诊断采用正对微放大姿态，突出检视感
    expect(chapters[3]!.turn).toBe(0);
    expect(chapters[3]!.scale).toBeGreaterThan(1);
    // 不同章节之间姿态有克制区分
    expect(chapters[0]!.turn).not.toBe(chapters[1]!.turn);
  });

  test("阻尼跟随收敛到位置决定的姿态，长间隔直接对齐", () => {
    const target = { x: 1, turn: -20, rotateX: 0, rotateZ: 4, scale: 0.9 };
    let pose = { x: 0, turn: 0, rotateX: 0, rotateZ: 0, scale: 1 };
    const first = followPose(pose, target, 16);
    expect(first.x > 0 && first.x < 1).toBe(true);
    for (let i = 0; i < 120; i++) pose = followPose(pose, target, 16);
    expect(pose).toEqual(target);
    expect(followPose({ ...target, x: -5 }, target, 500)).toEqual(target);
    expect(followPose(undefined, target, 16)).toEqual(target);
  });
});

describe("场景路由、全局氛围与阅读布局", () => {
  test("隐私先换页，手部后淡出；后端只在全黑期间切换", () => {
    expect(sceneState(1.4).route).toBe("privacy");
    expect(sceneState(1.4).grip).toBe(1);
    expect(sceneState(2).grip).toBe(0);
    expect(sceneState(3.39).route).toBe("privacy");
    expect(sceneState(3.41).route).toBe("backend");
    for (const p of [3.39, 3.41]) expect(sceneState(p).dim).toBe(1);
    expect(sceneState(4).dim).toBe(0);
  });

  test("文案拥有完整阅读区间，正反滚动结果一致", () => {
    for (const p of [0.7, 1, 1.3]) expect(readingOpacity(p, 1)).toBe(1);
    const p = [1, 1.4, 1.6, 2, 2.5, 3.4, 4];
    expect(p.map((v) => sceneState(v))).toEqual(
      p
        .toReversed()
        .map((v) => sceneState(v))
        .toReversed(),
    );
  });

  test("各区段的内屏演示场景：标题处自动浏览，第一幕检测、第二幕滚动隐私页，功能区各自演示", () => {
    expect(demoScene({ route: "home", status: "idle", tour: false })).toBe("none");
    expect(demoScene({ route: "home", status: "idle", tour: true })).toBe("tour");
    expect(demoScene({ route: "home", status: "sampling", tour: true })).toBe("detect");
    expect(demoScene({ route: "privacy", status: "gaze_detected", tour: false })).toBe("privacy");
    expect(demoScene({ route: "privacy", status: "dim_fallback", tour: false })).toBe("none");
    expect(demoScene({ route: "backend", status: "backend_shizuku", tour: false })).toBe("backends");
    expect(demoScene({ route: "whitelist", status: "idle", tour: false })).toBe("apps");
    expect(demoScene({ route: "settings", status: "idle", tour: false })).toBe("settings");
    expect(demoScene({ route: "diagnostics", status: "diagnostics_ready", tour: false })).toBe("diagnostics");
  });

  test("滚动位置与场景映射到全局 GemSmoke 氛围模式", () => {
    expect(storyShaderMood({ route: "home", status: "idle", inHero: true, inFreeFlow: false, inClosing: false })).toBe(
      "hero",
    );
    expect(
      storyShaderMood({ route: "home", status: "sampling", inHero: false, inFreeFlow: false, inClosing: false }),
    ).toBe("sampling");
    expect(
      storyShaderMood({
        route: "privacy",
        status: "gaze_detected",
        inHero: false,
        inFreeFlow: false,
        inClosing: false,
      }),
    ).toBe("gaze");
    expect(
      storyShaderMood({ route: "privacy", status: "dim_fallback", inHero: false, inFreeFlow: false, inClosing: false }),
    ).toBe("dim");
    expect(
      storyShaderMood({
        route: "backend",
        status: "backend_lsposed",
        inHero: false,
        inFreeFlow: false,
        inClosing: false,
      }),
    ).toBe("workbench");
    expect(
      storyShaderMood({
        route: "diagnostics",
        status: "diagnostics_ready",
        inHero: false,
        inFreeFlow: false,
        inClosing: false,
      }),
    ).toBe("workbench");
    expect(
      storyShaderMood({ route: "diagnostics", status: "idle", inHero: false, inFreeFlow: true, inClosing: false }),
    ).toBe("quiet");
    expect(
      storyShaderMood({ route: "diagnostics", status: "idle", inHero: false, inFreeFlow: true, inClosing: true }),
    ).toBe("closing");
  });

  test("移动端设备与最长正文分区，短屏与大字号改为自然阅读", () => {
    for (const height of [740, 844, 932]) {
      const layout = mobileReadingLayout(height, 220);
      expect(layout.compact).toBe(false);
      expect(layout.copyTop).toBeGreaterThan(layout.phoneHeight + 16);
      expect(layout.copyTop + 220).toBeLessThan(height - 60);
    }
    expect(mobileReadingLayout(390, 220).compact).toBe(true);
    expect(mobileReadingLayout(740, 500).compact).toBe(true);
  });

  test("移动端常规高度下手机占据更多上半屏，正文下移但不越过底部留白", () => {
    const layout = mobileReadingLayout(875, 220);
    expect(layout.compact).toBe(false);
    expect(layout.phoneHeight, `phoneHeight=${layout.phoneHeight}`).toBeGreaterThanOrEqual(420);
    expect(layout.copyTop + 220).toBeLessThan(875 - 60);
    expect(mobileReadingLayout(2000, 220).phoneHeight).toBeLessThanOrEqual(460);
  });

  test("移动端后端与范围设备槽不受正文挤压，比三幕手机更大且有上限", () => {
    for (const height of [740, 875, 932]) {
      const feature = mobileFeaturePhoneHeight(height);
      expect(feature).toBeGreaterThan(mobileReadingLayout(height, 220).phoneHeight);
      expect(feature).toBeLessThanOrEqual((height - 60) * 0.7 + 1e-9);
    }
    expect(mobileFeaturePhoneHeight(2000)).toBe(560);
    expect(mobileFeaturePhoneHeight(300)).toBe(210);
  });

  test("移动端三幕吸附点落在整数幕，且都在面板固定期间", () => {
    for (const height of [740, 875, 932]) {
      const snaps = mobileStorySnaps(height, 3);
      expect(snaps.length).toBe(3);
      snaps.forEach((offset, i) => {
        expect(Math.abs(mobileStoryProgress(1000 + offset, 1000, height) - (i + 1))).toBeLessThan(1e-9);
        expect(readingOpacity(i + 1, i + 1)).toBe(1);
      });
      expect(snaps[2]).toBeLessThan(height * 3.65 - height);
    }
  });
});

describe("屏幕遮罩与移动端跟随", () => {
  test("第三幕至后端区：进入后端区时仍全黑，随滚动连续渐亮，正反一致", () => {
    const at = (progress: number) => screenDim({ progress, inBackend: progress >= 3.5 });
    expect(at(3.4)).toBe(1);
    expect(at(3.5)).toBe(1);
    expect(at(3.75) > 0.1 && at(3.75) < 0.9).toBe(true);
    expect(at(4.05)).toBe(0);
    let last = 1;
    for (let p = 3.5; p <= 4.05; p += 0.01) {
      const d = at(p);
      expect(d).toBeLessThanOrEqual(last + 1e-9);
      last = d;
    }
    expect(screenDim({ progress: 3.6, inWhitelist: true })).toBe(0);
  });

  test("移动端后端设备槽从视口下方进入时由黑渐亮", () => {
    const at = (slotTop: number) => screenDim({ progress: 3.6, mobile: true, inBackend: true, slotTop, viewport: 844 });
    expect(at(844)).toBe(1);
    expect(at(844 * 0.62) > 0 && at(844 * 0.62) < 1).toBe(true);
    expect(at(844 * 0.4)).toBe(0);
    for (const progress of [3.3, 3.6, 3.9, 4.2]) expect(screenDim({ progress, mobile: true })).toBe(1);
  });

  test("紧凑模式只按阶段状态显示黑屏", () => {
    expect(screenDim({ progress: 3, compact: true, status: "dim_fallback" })).toBe(1);
    expect(screenDim({ progress: 3, compact: true, status: "backend_lsposed" })).toBe(0);
  });

  test("移动端视口固定段位置与滚动无关，前后边界与文档锚定连续", () => {
    const storyTop = 2000,
      releaseAt = 4200,
      header = 60;
    expect(mobileStoryFollow(storyTop - header - 1, storyTop, releaseAt, header).mode).toBe("before");
    const fixed = [storyTop - header, 2600, 3333, releaseAt].map((y) =>
      mobileStoryFollow(y, storyTop, releaseAt, header),
    );
    for (const f of fixed) expect(f).toEqual({ mode: "fixed", top: header + 16 });
    const after = [releaseAt + 1, releaseAt + 500].map((y) => mobileStoryFollow(y, storyTop, releaseAt, header));
    expect(after[0]).toEqual(after[1]);
    expect(after[0]).toEqual({ mode: "absolute", y: releaseAt + header + 16 });
  });
});
