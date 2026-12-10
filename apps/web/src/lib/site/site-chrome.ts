export type Listen = (target: EventTarget, type: string, fn: EventListener, options?: AddEventListenerOptions) => void;

/** 跨页面复用移动端导航和导航底色切换。 */
export function initSiteChrome(listen: Listen) {
  const menu = document.querySelector<HTMLButtonElement>("#menu-toggle")!;
  const nav = document.querySelector<HTMLElement>(".nav-wrap")!;
  const mobileMenu = document.querySelector<HTMLElement>("#mobile-menu");
  const setMenuOpen = (open: boolean) => {
    menu.setAttribute("aria-expanded", String(open));
    nav.dataset.menu = String(open);
    if (mobileMenu) mobileMenu.inert = !open;
  };
  const closeMenu = () => setMenuOpen(false);
  closeMenu();

  listen(menu, "click", () => {
    setMenuOpen(menu.getAttribute("aria-expanded") !== "true");
  });
  if (mobileMenu) {
    listen(mobileMenu, "click", ((e: MouseEvent) => {
      if ((e.target as Element | null)?.closest("a")) closeMenu();
    }) as EventListener);
  }
  listen(document, "click", ((e: MouseEvent) => {
    if (nav.dataset.menu === "true" && !nav.contains(e.target as Node)) closeMenu();
  }) as EventListener);
  listen(window, "keydown", ((e: KeyboardEvent) => {
    if (e.key === "Escape" && menu.getAttribute("aria-expanded") === "true") {
      closeMenu();
      menu.focus();
    }
  }) as EventListener);

  const heroSection = document.getElementById("hero");
  const updateChrome = () => {
    if (innerWidth > 1050 && nav.dataset.menu === "true") closeMenu();
    nav.dataset.scrolled = String(scrollY > 20);
    // 首屏完全离开导航后才切换为正文区导航底，着色区与底部渐变区都使用渐隐层，非首屏子页固定为正文底。
    nav.dataset.zone =
      heroSection && heroSection.getBoundingClientRect().bottom > nav.offsetHeight ? "hero" : "content";
  };
  listen(window, "scroll", updateChrome, { passive: true });
  listen(window, "resize", updateChrome);
  listen(window, "gazekeep:scene-ready", updateChrome);
  updateChrome();
}
