import { initLocaleSwitch, type SitePage } from "../../i18n/locale-switch.ts";
import { initSiteChrome } from "./site-chrome.ts";
import { initThemeSwitch } from "./theme-switch.ts";

let initialized = false;

export function initSubpage(
  page: Exclude<SitePage, "home">,
  initPage?: () => { sync: () => void; dispose: () => void },
) {
  if (initialized) return;
  initialized = true;
  document.documentElement.dataset.phone = "ready";
  const disposers: (() => void)[] = [];
  function listen(target: EventTarget, type: string, fn: EventListener, options?: AddEventListenerOptions) {
    target.addEventListener(type, fn, options);
    disposers.push(() => target.removeEventListener(type, fn, options));
  }
  const themeSwitch = initThemeSwitch({ onChange: () => {} });
  disposers.push(themeSwitch.dispose);
  const pageControls = initPage?.();
  if (pageControls) disposers.push(pageControls.dispose);
  initSiteChrome(listen);
  disposers.push(
    initLocaleSwitch({
      page,
      onApplied(next) {
        themeSwitch.updateLabels(next.theme);
        pageControls?.sync();
      },
    }),
  );
  listen(window, "pagehide", ((event: PageTransitionEvent) => {
    if (event.persisted) return;
    disposers.splice(0).forEach((dispose) => dispose());
    initialized = false;
  }) as EventListener);
}
