import { setAttr, setText } from "./localized-dom.ts";
import type { Locale, SiteContent } from "./content.ts";
import { navigationSections, site } from "../config/site.ts";
import { clickOrigin, runCircularReveal } from "../lib/site/reveal-transition.ts";

export type SitePage = "home" | "changelog" | "compatibility";

export function alternateLocale(locale: Locale): Locale {
  return locale === "zh" ? "en" : "zh";
}

export function resolveLocalePath(locale: Locale, page: SitePage, hash = "") {
  const base = page === "home" ? `/${locale}/` : `/${locale}/${page}/`;
  return hash ? `${base}${hash}` : base;
}

export function localeFromPath(pathname: string): Locale {
  return pathname.startsWith("/en") ? "en" : "zh";
}

const bundleCache = new Map<Locale, Promise<SiteContent>>();
const subpageCache = new Map<string, Promise<{ title: string; description: string; mainHtml: string }>>();

function loadLocaleContent(locale: Locale): Promise<SiteContent> {
  let cached = bundleCache.get(locale);
  if (!cached) {
    cached = locale === "en" ? import("./en.ts").then((m) => m.en) : import("./zh.ts").then((m) => m.zh);
    bundleCache.set(locale, cached);
  }
  return cached;
}

async function fetchSubpage(page: Exclude<SitePage, "home">, locale: Locale) {
  const cacheKey = `${page}:${locale}`;
  let cached = subpageCache.get(cacheKey);
  if (!cached) {
    cached = fetch(`/${locale}/${page}/`)
      .then((res) => {
        if (!res.ok) throw new Error(`Failed to load ${locale} ${page}: ${res.status}`);
        return res.text();
      })
      .then((html) => {
        const doc = new DOMParser().parseFromString(html, "text/html");
        const main = doc.querySelector("main#main");
        if (!main) throw new Error(`Missing #main in ${page} document`);
        return {
          title: doc.title,
          description: doc.querySelector<HTMLMetaElement>('meta[name="description"]')?.content ?? "",
          mainHtml: main.innerHTML,
        };
      });
    subpageCache.set(cacheKey, cached);
  }
  return cached;
}

function setMeta(selector: string, content: string) {
  const meta = document.querySelector<HTMLMetaElement>(selector);
  if (meta) meta.content = content;
}

function applyHeadAndChrome(c: SiteContent, page: SitePage, customMeta?: { title?: string; description?: string }) {
  const other = alternateLocale(c.locale);
  const subPath = page === "home" ? "" : `${page}/`;
  const pageUrl = new URL(`/${c.locale}/${subPath}`, site.url).href;
  const image = new URL(`/og/og-${c.locale}.png`, site.url).href;
  const ogLocale = c.locale === "zh" ? "zh_CN" : "en_US";
  const altOgLocale = other === "zh" ? "zh_CN" : "en_US";
  const defaultTitle = page === "changelog" ? c.changelog.title : page === "compatibility" ? c.roadmap.title : c.title;
  const defaultDescription =
    page === "changelog" ? c.changelog.description : page === "compatibility" ? c.roadmap.description : c.description;
  const pageTitle = customMeta?.title || defaultTitle;
  const pageDescription = customMeta?.description || defaultDescription;

  document.documentElement.lang = c.locale;
  document.title = pageTitle;
  setMeta('meta[name="description"]', pageDescription);
  setAttr(document, 'link[rel="canonical"]', "href", pageUrl);
  setMeta('meta[property="og:url"]', pageUrl);
  setMeta('meta[property="og:title"]', pageTitle);
  setMeta('meta[property="og:description"]', pageDescription);
  setMeta('meta[property="og:image"]', image);
  setMeta('meta[property="og:image:alt"]', c.ogImageAlt);
  setMeta('meta[property="og:locale"]', ogLocale);
  setMeta('meta[property="og:locale:alternate"]', altOgLocale);
  setMeta('meta[name="twitter:title"]', pageTitle);
  setMeta('meta[name="twitter:description"]', pageDescription);
  setMeta('meta[name="twitter:image"]', image);
  setMeta('meta[name="twitter:image:alt"]', c.ogImageAlt);

  setText(document, ".skip-link", c.ui.skip);
  document.querySelectorAll<HTMLAnchorElement>("[data-home-link]").forEach((a) => {
    a.setAttribute("href", `/${c.locale}/`);
  });
  setAttr(document, "nav.nav", "aria-label", c.menu);
  setAttr(document, "#menu-toggle", "aria-label", c.menu);

  navigationSections.forEach((id, i) => {
    const href = page === "home" ? `#${id}` : `/${c.locale}/#${id}`;
    document.querySelectorAll<HTMLAnchorElement>(`[data-nav-section="${id}"]`).forEach((a) => {
      a.setAttribute("href", href);
      const span = a.querySelector("span");
      if (span) span.textContent = c.nav[i];
      else a.textContent = c.nav[i];
    });
  });

  document.querySelectorAll<HTMLAnchorElement>("[data-nav-changelog]").forEach((a) => {
    a.setAttribute("href", `/${c.locale}/changelog/`);
    const span = a.querySelector("span");
    if (span) span.textContent = c.changelog.nav;
    else a.textContent = c.changelog.nav;
  });

  document.querySelectorAll<HTMLAnchorElement>("[data-nav-compatibility]").forEach((a) => {
    a.setAttribute("href", `/${c.locale}/compatibility/`);
    const span = a.querySelector("span");
    if (span) span.textContent = c.roadmap.heading;
    else a.textContent = c.roadmap.heading;
  });

  document.querySelectorAll("[data-nav-download] span").forEach((span) => {
    span.textContent = c.download;
  });

  const langHref = resolveLocalePath(other, page);
  document.querySelectorAll<HTMLAnchorElement>("[data-locale-switch]").forEach((a) => {
    a.setAttribute("href", langHref);
    a.setAttribute("lang", other);
    if (a.dataset.localeSwitch === "short") {
      a.setAttribute("aria-label", c.ui.switchLanguage);
      a.textContent = c.ui.languageShort;
    } else {
      a.textContent = c.ui.languageName;
    }
  });

  setText(document, "[data-footer-tagline]", c.ui.tagline);
  setText(document, "[data-footer-meta]", c.footer.openSource);
  setText(document, "[data-footer-nav-title]", c.footer.navTitle);
  setText(document, "[data-footer-links-title]", c.footer.linksTitle);
  setText(document, "[data-footer-docs]", c.footer.docs);
  setText(document, "[data-footer-license]", c.footer.license);
}

function captureScrollAnchor() {
  const y = scrollY;
  if (y <= 4) return { restore: () => window.scrollTo({ top: 0, behavior: "instant" }) };
  const candidates = [...document.querySelectorAll<HTMLElement>("main section, .changelog-card, .compat-card")];
  let anchor: HTMLElement | undefined;
  for (let i = candidates.length - 1; i >= 0; i--) {
    const box = candidates[i].getBoundingClientRect();
    if (box.top <= 140 && box.bottom > 40) {
      anchor = candidates[i];
      break;
    }
  }
  anchor ??= candidates.find((el) => el.getBoundingClientRect().bottom > 0);
  if (!anchor) return { restore: () => window.scrollTo({ top: y, behavior: "instant" }) };
  const { id } = anchor;
  const beforeTop = anchor.getBoundingClientRect().top;
  return {
    restore() {
      const restored = id ? document.getElementById(id) : anchor;
      if (!restored?.isConnected) return;
      const delta = restored.getBoundingClientRect().top - beforeTop;
      if (Math.abs(delta) > 1) window.scrollBy({ top: delta, behavior: "instant" });
    },
  };
}

export function initLocaleSwitch(
  options: {
    onApplied?: (content: SiteContent) => void;
  } & (
    | {
        page: "home";
        frame: HTMLIFrameElement;
        prepareHome: (locale: Locale) => Promise<(content: SiteContent) => void>;
      }
    | { page: Exclude<SitePage, "home"> }
  ),
) {
  const reduce = matchMedia("(prefers-reduced-motion: reduce)");
  let switching = false;

  const preload = (locale: Locale) => {
    void loadLocaleContent(locale).catch(() => {});
    if (options.page === "home") void options.prepareHome(locale).catch(() => {});
    else void fetchSubpage(options.page, locale).catch(() => {});
  };

  const applyLocale = async (next: Locale, origin: { x: number; y: number }, pushHistory: boolean) => {
    if (switching || document.documentElement.lang === next) return;
    switching = true;
    try {
      const [content, applyHome, subpageData] = await Promise.all([
        loadLocaleContent(next),
        options.page === "home" ? options.prepareHome(next) : undefined,
        options.page !== "home" ? fetchSubpage(options.page, next) : undefined,
      ]);
      await runCircularReveal({
        origin,
        animate: !reduce.matches,
        frame: options.page === "home" ? options.frame : undefined,
        flag: "localeTransition",
        apply: () => {
          const anchor = captureScrollAnchor();
          if (options.page !== "home" && subpageData) {
            const main = document.querySelector("main#main");
            if (main) {
              const openDisclosures = [...main.querySelectorAll<HTMLDetailsElement>("details[id][open]")].map(
                (details) => details.id,
              );
              main.innerHTML = subpageData.mainHtml;
              for (const id of openDisclosures) {
                const details = document.getElementById(id);
                if (details instanceof HTMLDetailsElement) details.open = true;
              }
            }
            applyHeadAndChrome(content, options.page, {
              title: subpageData.title,
              description: subpageData.description,
            });
          } else {
            applyHome?.(content);
            applyHeadAndChrome(content, options.page);
          }
          options.onApplied?.(content);
          window.dispatchEvent(new Event("resize"));
          anchor.restore();
          if (pushHistory) {
            const nextUrl = resolveLocalePath(next, options.page, location.hash);
            if (`${location.pathname}${location.hash}` !== nextUrl) {
              history.pushState({ locale: next }, "", nextUrl);
            }
          }
        },
      });
    } catch {
      location.href = resolveLocalePath(next, options.page, location.hash);
    } finally {
      switching = false;
    }
  };

  const onClick = (event: MouseEvent) => {
    if (!(event.target instanceof Element)) return;
    const link = event.target.closest<HTMLAnchorElement>("[data-locale-switch]");
    if (!link) return;
    if (event.button !== 0 || event.metaKey || event.ctrlKey || event.shiftKey || event.altKey) return;
    event.preventDefault();
    const next = link.getAttribute("lang") === "en" ? "en" : "zh";
    void applyLocale(next, clickOrigin(link, event), true);
  };

  const onPointerIntent = (event: Event) => {
    if (!(event.target instanceof Element)) return;
    const link = event.target.closest<HTMLAnchorElement>("[data-locale-switch]");
    if (!link) return;
    preload(link.getAttribute("lang") === "en" ? "en" : "zh");
  };

  const onPopState = () => {
    const next = localeFromPath(location.pathname);
    if (next === document.documentElement.lang) return;
    void applyLocale(next, { x: innerWidth / 2, y: 36 }, false);
  };

  document.addEventListener("click", onClick);
  document.addEventListener("pointerenter", onPointerIntent, true);
  document.addEventListener("focusin", onPointerIntent);
  window.addEventListener("popstate", onPopState);
  return () => {
    document.removeEventListener("click", onClick);
    document.removeEventListener("pointerenter", onPointerIntent, true);
    document.removeEventListener("focusin", onPointerIntent);
    window.removeEventListener("popstate", onPopState);
  };
}
