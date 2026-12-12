import {
  sceneState,
  storyPose,
  storyShaderMood,
  workbenchPose,
  heroDrift,
  heroPose,
  selectSection,
  readingOpacity,
  mobileReadingLayout,
  mobileFeaturePhoneHeight,
  mobileStoryProgress,
  mobileStorySnaps,
  screenDim,
  mobileStoryFollow,
  demoScene,
  followPose,
  type FollowPose,
} from "./story-motion.ts";
import type { DemoState, KmpRoute } from "../../../i18n/content";
import type { ShaderMood } from "../../../lib/site/global-shader.ts";
import type { PhonePose } from "../device/phone-display";

/** 同一进度控制路由、演示场景、姿态、全局光场氛围、遮罩与阅读停留；绘制回执只延迟揭示，不改变滚动位置。 */
export function initStoryScroll(
  sync: (route: KmpRoute, status: DemoState, effect: string, scene: string) => void,
  renderPhone: (pose: PhonePose) => void,
  isReady: (route: KmpRoute) => boolean,
  onMood?: (mood: ShaderMood) => void,
) {
  const root = document.documentElement,
    stage = document.querySelector<HTMLElement>("#phone-stage")!,
    phone = document.querySelector<HTMLElement>("#phone-chassis")!;
  const story = document.querySelector<HTMLElement>(".story-steps")!,
    surface = document.querySelector<HTMLElement>(".story-sticky")!;
  const steps = [...document.querySelectorAll<HTMLElement>(".story-step")],
    snapMarks = [...document.querySelectorAll<HTMLElement>(".story-snap")];
  const hero = document.querySelector<HTMLElement>("#hero")!,
    workflow = document.querySelector<HTMLElement>("#workflow")!,
    backend = document.querySelector<HTMLElement>("#backends")!,
    whitelist = document.querySelector<HTMLElement>("#whitelist")!,
    settings = document.querySelector<HTMLElement>("#settings")!,
    diagnostics = document.querySelector<HTMLElement>("#diagnostics")!,
    freeFlow = document.querySelector<HTMLElement>(".free-flow")!,
    closing = document.querySelector<HTMLElement>(".closing")!;
  const showcase = document.querySelector<HTMLElement>("#showcase-story")!;
  const heroSlot = document.querySelector<HTMLElement>(".hero-device-slot")!,
    backendSlot = backend.querySelector<HTMLElement>(".device-slot")!,
    whitelistSlot = whitelist.querySelector<HTMLElement>(".device-slot")!,
    settingsSlot = settings.querySelector<HTMLElement>(".device-slot")!,
    diagnosticsSlot = diagnostics.querySelector<HTMLElement>(".device-slot")!;
  const backendCards = [...document.querySelectorAll<HTMLButtonElement>("[data-backend]")],
    retryButton = document.querySelector<HTMLButtonElement>("#retry-showcase");
  const reduced = matchMedia("(prefers-reduced-motion: reduce)");
  let compact = false,
    disposed = false,
    raf = 0,
    active = "",
    lastRoute = "home",
    lastDim = 0,
    lastTime = 0,
    driftStart: number | undefined,
    driftTimer: ReturnType<typeof setTimeout> | undefined,
    lastScrollY = Number.NaN,
    shown: FollowPose | undefined;
  let geometry = {
    header: 60,
    heroTop: 0,
    heroHeight: 1,
    storyTop: 0,
    storyHeight: 0,
    surfaceHeight: 0,
    showcaseTop: 0,
    workflowTop: 0,
    backendTop: 0,
    whitelistTop: 0,
    settingsTop: 0,
    diagnosticsTop: 0,
    freeFlowTop: 0,
    closingTop: 0,
    stepTops: [] as number[],
    stepCenters: [] as number[],
    heroSlotTop: 0,
    backendSlotTop: 0,
    backendSlotHeight: 0,
    whitelistSlotTop: 0,
    whitelistSlotHeight: 0,
    settingsSlotTop: 0,
    settingsSlotHeight: 0,
    diagnosticsSlotTop: 0,
    diagnosticsSlotHeight: 0,
  };
  const written = new Map<string, string>();
  const write = (key: string, value: string, apply: () => void) => {
    if (written.get(key) === value) return;
    written.set(key, value);
    apply();
  };
  const top = (e: HTMLElement) => e.getBoundingClientRect().top + scrollY;
  const clamp = (v: number) => Math.max(0, Math.min(1, v));
  function measure() {
    const mobile = innerWidth <= 760;
    let maxCopy = 0;
    for (const step of steps) {
      const probe = step.cloneNode(true) as HTMLElement;
      probe.style.cssText = `position:fixed;left:-10000px;top:0;width:${mobile ? innerWidth - 40 : Math.min(innerWidth, 1200) * 0.43}px;min-height:0;height:auto;padding:0;opacity:1;display:block;visibility:hidden`;
      document.body.append(probe);
      maxCopy = Math.max(maxCopy, probe.scrollHeight);
      probe.remove();
    }
    const layout = mobileReadingLayout(innerHeight, maxCopy);
    const phoneHeight = layout.phoneHeight;
    compact = reduced.matches || innerHeight < 600 || (mobile && layout.compact);
    root.dataset.compact = String(compact);
    root.style.setProperty("--mobile-phone-h", `${Math.max(210, phoneHeight)}px`);
    root.style.setProperty("--mobile-feature-phone-h", `${mobileFeaturePhoneHeight(innerHeight)}px`);
    const bottom = (e: HTMLElement) => e.getBoundingClientRect().bottom + scrollY;
    const snapPad = parseFloat(getComputedStyle(root).scrollPaddingTop) || 0;
    mobileStorySnaps(innerHeight, snapMarks.length).forEach((offset, i) => {
      snapMarks[i].style.top = `${offset + snapPad}px`;
    });
    hero.style.setProperty("--hero-snap-extend", `${Math.max(0, top(story) - bottom(hero))}px`);
    geometry = {
      header: parseFloat(getComputedStyle(root).getPropertyValue("--header-h")) || 60,
      heroTop: top(hero),
      heroHeight: hero.offsetHeight,
      storyTop: top(story),
      storyHeight: story.offsetHeight,
      surfaceHeight: surface.offsetHeight,
      showcaseTop: top(showcase),
      workflowTop: top(workflow),
      backendTop: top(backend),
      whitelistTop: top(whitelist),
      settingsTop: top(settings),
      diagnosticsTop: top(diagnostics),
      freeFlowTop: top(freeFlow),
      closingTop: top(closing),
      stepTops: steps.map(top),
      stepCenters: steps.map((e) => top(e) + e.offsetHeight * 0.5),
      heroSlotTop: top(heroSlot),
      backendSlotTop: top(backendSlot),
      backendSlotHeight: backendSlot.offsetHeight,
      whitelistSlotTop: top(whitelistSlot),
      whitelistSlotHeight: whitelistSlot.offsetHeight,
      settingsSlotTop: top(settingsSlot),
      settingsSlotHeight: settingsSlot.offsetHeight,
      diagnosticsSlotTop: top(diagnosticsSlot),
      diagnosticsSlotHeight: diagnosticsSlot.offsetHeight,
    };
    active = "";
    written.clear();
    shown = undefined;
    schedule();
  }
  function render(now = performance.now()) {
    raf = 0;
    if (disposed) return;
    const L = geometry,
      mobile = innerWidth <= 760,
      position = scrollY + innerHeight * 0.5,
      header = L.header;
    const centers = L.stepCenters;
    const progress =
      mobile && !compact
        ? mobileStoryProgress(scrollY, L.storyTop, innerHeight)
        : 1 + (position - centers[0]) / (centers[1] - centers[0]);
    const selected = backendCards.find((card) => card.getAttribute("aria-pressed") === "true");
    // 移动端设备槽在各自内容之后：上一区段的设备槽完全离开视口后才换页，避免可见跳变。
    const inDiagnostics =
        mobile && !compact
          ? L.settingsSlotTop + L.settingsSlotHeight - scrollY < header && position >= L.diagnosticsTop - innerHeight
          : position >= L.diagnosticsTop,
      inSettings =
        !inDiagnostics &&
        (mobile && !compact
          ? L.whitelistSlotTop + L.whitelistSlotHeight - scrollY < header && position >= L.settingsTop - innerHeight
          : position >= L.settingsTop),
      inWhitelist =
        !inDiagnostics &&
        !inSettings &&
        (mobile && !compact
          ? L.backendSlotTop + L.backendSlotHeight - scrollY < header && position >= L.whitelistTop - innerHeight
          : position >= L.whitelistTop),
      inBackend = position >= L.backendTop,
      featured = inBackend || inWhitelist || inSettings || inDiagnostics;
    const scene = sceneState(progress, mobile, innerWidth);
    let route: KmpRoute = scene.route as KmpRoute,
      status = scene.status as DemoState,
      effect = scene.effect;
    if (inDiagnostics) {
      route = "diagnostics";
      status = "diagnostics_ready";
      effect = "none";
    } else if (inSettings) {
      route = "settings";
      status = "idle";
      effect = "none";
    } else if (inWhitelist) {
      route = "whitelist";
      status = "idle";
      effect = "none";
    } else if (inBackend || route === "backend") {
      route = "backend";
      status = `backend_${selected?.dataset.backend ?? "lsposed"}` as DemoState;
      effect = "none";
    }
    if (compact) {
      const i = selectSection(
        [L.heroTop, ...L.stepTops, L.backendTop, L.whitelistTop, L.settingsTop, L.diagnosticsTop],
        position,
      );
      const target = [hero, ...steps, backend, whitelist, settings, diagnostics][i];
      route = target.dataset.route as KmpRoute;
      status = target.dataset.status as DemoState;
      effect = target.dataset.effect ?? "none";
    }
    const demo = compact ? "none" : demoScene({ route, status, tour: position >= L.workflowTop });
    const key = `${route}:${status}:${effect}:${demo}`;
    const routeChanged = route !== lastRoute;
    // 跳到页脚时整段手机舞台已离屏，保留暂停前的场景，避免误切到最后一章。
    if (scrollY < L.freeFlowTop && key !== active) {
      sync(route, status, effect, demo);
      active = key;
    }
    const inHero = scrollY < L.heroHeight * 0.55;
    const inFreeFlow = position >= L.freeFlowTop;
    const inClosing = scrollY + innerHeight * 0.72 >= L.closingTop;
    onMood?.(storyShaderMood({ route, status, inHero, inFreeFlow, inClosing }));

    const ready = isReady(route),
      failed = retryButton?.hidden === false;
    let pose = scene;
    if (route === "privacy" && progress < 2.15 && !ready && !failed)
      pose = { ...scene, ...storyPose(Math.min(progress, 1.45), mobile, innerWidth) };
    let dim = screenDim({
      progress,
      mobile,
      compact,
      inBackend,
      inWhitelist: inWhitelist || inSettings || inDiagnostics,
      slotTop: mobile && inBackend ? L.backendSlotTop - scrollY : undefined,
      viewport: innerHeight,
      status,
    });
    const blackSwap = route === "backend" || (route === "privacy" && progress >= 2.15);
    if (!ready && !failed && (blackSwap || (routeChanged && lastDim > 0.95))) dim = 1;
    if (failed && status !== "dim_fallback") dim = 0;
    write("dim", String(dim), () => phone.style.setProperty("--screen-dim", String(dim)));
    lastDim = dim;
    lastRoute = route;
    const desktop = !mobile && !compact;
    const heroProgress = (scrollY - L.heroHeight * 0.2) / (L.heroHeight * 0.8);
    const initial = heroPose(heroProgress, mobile);
    driftStart ??= now;
    const drift = heroDrift((now - driftStart) / 1000, failed ? 1 : heroProgress, mobile);
    const phoneHeight =
      mobile && !compact && featured
        ? parseFloat(root.style.getPropertyValue("--mobile-feature-phone-h"))
        : mobile || compact
          ? parseFloat(root.style.getPropertyValue("--mobile-phone-h"))
          : Math.min(innerHeight * 0.69, 625);
    let mode: "sticky" | "fixed" | "absolute" = "absolute",
      y = 0,
      opacity = 1;
    const fade = (v: number) => clamp(v / 120);
    // 桌面右侧固定真机工作台：后端、范围、设置、诊断四章稳态停靠右侧，仅切换轻微景深角。
    if (desktop && featured) {
      const chapterIndex = inDiagnostics ? 3 : inSettings ? 2 : inWhitelist ? 1 : 0;
      pose = { ...pose, ...workbenchPose(chapterIndex, innerWidth) };
    }
    if (desktop) mode = "sticky";
    else if (featured) {
      const slotTop = inDiagnostics
          ? L.diagnosticsSlotTop
          : inSettings
            ? L.settingsSlotTop
            : inWhitelist
              ? L.whitelistSlotTop
              : L.backendSlotTop,
        slotHeight = inDiagnostics
          ? L.diagnosticsSlotHeight
          : inSettings
            ? L.settingsSlotHeight
            : inWhitelist
              ? L.whitelistSlotHeight
              : L.backendSlotHeight;
      y = slotTop + Math.max(0, (slotHeight - phoneHeight) / 2);
      opacity = fade(innerHeight - (slotTop - scrollY)) * fade(slotTop + slotHeight - scrollY - header);
    } else if (compact) {
      y = L.heroSlotTop + 16;
      opacity = position < L.storyTop ? 1 : 0;
    } else {
      const releaseAt = L.storyTop + L.storyHeight - L.surfaceHeight - header;
      const follow = mobileStoryFollow(scrollY, L.storyTop, releaseAt, header);
      if (follow.mode === "fixed") {
        mode = "fixed";
        y = follow.top;
        opacity = fade(scrollY - (L.storyTop - header));
      } else if (follow.mode === "absolute") y = follow.y;
      else {
        y = L.heroSlotTop + 16;
        opacity = fade(L.heroSlotTop - scrollY + phoneHeight * 0.6 - header);
      }
    }
    if (desktop) {
      write("position", "sticky", () => {
        stage.style.position = "";
        stage.style.top = "";
        stage.style.transform = "";
        stage.style.visibility = "";
      });
    } else {
      // 移动端/紧凑布局保持 fixed 顶部零偏移，仅通过合成层 translate3d 垂直跟随，避免改写 top 引发高额 CLS。
      const stageY = mode === "fixed" ? y : y - scrollY;
      write("position", "fixed", () => {
        stage.style.position = "fixed";
        stage.style.top = "0px";
      });
      write("stage-y", stageY.toFixed(1), () => {
        stage.style.transform = `translate3d(0, ${stageY.toFixed(1)}px, 0)`;
      });
      write("visibility", opacity <= 0.01 ? "hidden" : "", () => {
        stage.style.visibility = opacity <= 0.01 ? "hidden" : "";
      });
    }
    write("opacity", String(opacity), () => (stage.style.opacity = String(opacity)));
    write("phone-h", String(phoneHeight), () => stage.style.setProperty("--phone-h", `${phoneHeight}px`));
    const flat = compact || (featured && !desktop);
    const target = flat
      ? { x: 0, turn: 0, rotateX: 0, rotateZ: 0, scale: 1 }
      : featured
        ? { x: pose.x, turn: pose.turn, rotateX: pose.rotateX, rotateZ: pose.rotateZ, scale: pose.scale }
        : {
            x: pose.x + drift.x,
            turn: initial.rotateY + pose.turn + drift.rotateY,
            rotateX: initial.rotateX + pose.rotateX + drift.rotateX,
            rotateZ: initial.rotateZ + pose.rotateZ + drift.rotateZ,
            scale: pose.scale + drift.scale,
          };
    shown = followPose(shown, target, lastTime ? Math.min(now - lastTime, 32) : 16);
    lastTime = now;
    const shift = desktop ? (shown.x * Math.min(innerWidth, 1200)) / 2 : 0;
    write("shift", shift.toFixed(2), () => stage.style.setProperty("--device-shift", `${shift.toFixed(2)}px`));
    const gripOpacity = flat || featured ? 0 : pose.grip;
    renderPhone({
      rotateX: shown.rotateX,
      rotateY: shown.turn,
      rotateZ: shown.rotateZ,
      gripProgress: flat || featured ? undefined : pose.scene,
      scale: shown.scale,
      shift,
    });
    write("grip", String(gripOpacity), () => stage.style.setProperty("--grip-opacity", String(gripOpacity)));
    write("grip-visible", String(gripOpacity > 0.01), () => (stage.dataset.gripVisible = String(gripOpacity > 0.01)));
    steps.forEach((step, i) => {
      const alpha = compact ? 1 : readingOpacity(progress, i + 1);
      write(`step-${i}`, String(alpha), () => {
        step.style.setProperty("--copy-opacity", String(alpha));
        step.style.opacity = String(alpha);
      });
      const inert = !compact && alpha < 0.05;
      if (step.inert !== inert) step.inert = inert;
      step.classList.toggle("is-active", Math.round(progress) === i + 1);
    });
    write("scene", String(progress), () => (stage.dataset.scene = String(progress)));
    const keys = ["x", "turn", "rotateX", "rotateZ", "scale"] as const;
    const moving = keys.some((k) => shown![k] !== target[k]);
    const drifting = !flat && !featured && !failed && heroProgress < 1;
    const driftOnly = scrollY === lastScrollY && keys.every((k) => Math.abs(shown![k] - target[k]) < 0.05);
    if (moving && !driftOnly) schedule();
    else if (moving || drifting) {
      clearTimeout(driftTimer);
      driftTimer = setTimeout(schedule, 40);
    }
    lastScrollY = scrollY;
  }
  function schedule() {
    if (!disposed && !raf) raf = requestAnimationFrame((now) => render(now));
  }
  const observer = new ResizeObserver(measure);
  observer.observe(showcase);
  window.addEventListener("scroll", schedule, { passive: true });
  window.addEventListener("resize", measure);
  window.addEventListener("pageshow", measure);
  window.addEventListener("gazekeep:scene-ready", schedule);
  reduced.addEventListener("change", measure);
  document.fonts.ready.then(measure);
  measure();
  return () => {
    disposed = true;
    observer.disconnect();
    cancelAnimationFrame(raf);
    clearTimeout(driftTimer);
    window.removeEventListener("scroll", schedule);
    window.removeEventListener("resize", measure);
    window.removeEventListener("pageshow", measure);
    window.removeEventListener("gazekeep:scene-ready", schedule);
    reduced.removeEventListener("change", measure);
  };
}
