import type { Listen } from "../../lib/site/site-chrome.ts";

/** 绑定首页的工作流锚点、FAQ 与手机演示重试。 */
export function initHomeActions(listen: Listen, onRetry: () => void) {
  const reduce = matchMedia("(prefers-reduced-motion: reduce)");
  const explore = document.querySelector(".explore");
  const workflow = document.querySelector("#workflow");
  if (explore && workflow) {
    listen(explore, "click", ((event: MouseEvent) => {
      if (event.button !== 0 || event.metaKey || event.ctrlKey || event.shiftKey || event.altKey) return;
      event.preventDefault();
      if (location.hash !== "#workflow") history.pushState(null, "", "#workflow");
      workflow.scrollIntoView({ behavior: reduce.matches ? "instant" : "smooth", block: "start" });
    }) as EventListener);
  }

  for (const button of document.querySelectorAll<HTMLButtonElement>(".faq-trigger")) {
    const answer = document.getElementById(button.getAttribute("aria-controls")!)!;
    const setOpen = (open: boolean) => {
      button.setAttribute("aria-expanded", String(open));
      answer.inert = !open;
    };
    listen(button, "click", () => setOpen(button.getAttribute("aria-expanded") !== "true"));
    if (button.closest("#faq-backends")) {
      const openLinkedAnswer = () => {
        if (location.hash === "#faq-backends") setOpen(true);
      };
      listen(window, "hashchange", openLinkedAnswer);
      openLinkedAnswer();
    }
  }

  // 内屏中的重试按钮随 3D 投影变形，另以页面层的固定命中区承接点击。
  const retryHit = document.querySelector<HTMLButtonElement>("#retry-hit");
  if (retryHit) listen(retryHit, "click", onRetry);
  let hitRaf = 0;
  const updateRetryHit = () => {
    cancelAnimationFrame(hitRaf);
    const button = document.querySelector<HTMLElement>("#retry-showcase");
    if (!retryHit || !button) return;
    const box = button.getBoundingClientRect();
    retryHit.hidden =
      button.hidden ||
      box.bottom < 72 ||
      box.top > innerHeight ||
      getComputedStyle(document.querySelector(".screen-dim")!).opacity === "1";
    retryHit.style.left = `${box.left + box.width / 2}px`;
    retryHit.style.top = `${box.top + box.height / 2}px`;
    if (!button.hidden && !document.hidden) hitRaf = requestAnimationFrame(updateRetryHit);
  };
  listen(window, "scroll", updateRetryHit, { passive: true });
  listen(window, "resize", updateRetryHit);
  listen(window, "gazekeep:scene-ready", updateRetryHit);
  listen(document, "visibilitychange", updateRetryHit);
  updateRetryHit();
  return () => cancelAnimationFrame(hitRaf);
}
