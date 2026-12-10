import type { Locale, SiteContent } from "../../i18n/content.ts";
import { setAttr, setText } from "../../i18n/localized-dom.ts";
import { BACKEND_COMPATIBILITY, pickText } from "../roadmap/compatibility.ts";

export async function prepareHomeLocale(locale: Locale) {
  const { default: privacy } = await import("../../i18n/privacy.generated.json");
  return (content: SiteContent) => applyHomeLocale(content, privacy[locale]);
}

function applyHomeLocale(c: SiteContent, privacyLines: readonly string[]) {
  setAttr(document, "#retry-hit", "aria-label", c.retry);
  setAttr(document, "#kmp-frame", "title", c.demo);
  setText(document, "#retry-showcase", c.retry);

  const hero = document.querySelector("#hero");
  if (hero) {
    setText(hero, "[data-hero-note]", c.ui.productNote);
    hero.querySelectorAll("h1 span").forEach((span, i) => {
      if (c.hero.title[i] !== undefined) span.textContent = c.hero.title[i];
    });
    setText(hero, ".hero-description", c.hero.subtitle);
    setText(hero, "[data-dl-link] span", c.download);
    setText(hero, "[data-source-link] span", c.source);
    hero.querySelectorAll(".trust-pills .pill-label").forEach((el, i) => {
      if (c.hero.pills[i] !== undefined) el.textContent = c.hero.pills[i];
    });
    setText(hero, ".explore-label", c.hero.explore);
  }

  const workflow = document.querySelector("#workflow");
  if (workflow) {
    setText(workflow, ".story-heading .section-kicker", c.ui.kickers.workflow);
    setText(workflow, ".story-heading h2", c.story.title);
    setText(workflow, ".story-heading p", c.story.intro);
    workflow.querySelectorAll(".story-step").forEach((step, i) => {
      const data = c.story.steps[i];
      if (!data) return;
      setText(step, "h3", data.title);
      setText(step, "p", data.text);
    });
  }

  const backends = document.querySelector("#backends");
  if (backends) {
    setText(backends, ".section-kicker", c.ui.kickers.backends);
    setText(backends, "h2", c.backends.title);
    setText(backends, ".section-heading p", c.backends.intro);
    backends.querySelectorAll<HTMLElement>("[data-backend]").forEach((card) => {
      const item = c.backends.items.find((x) => x.id === card.dataset.backend);
      if (!item) return;
      setText(card, ".backend-tag", item.tag);
      setText(card, "h3", item.name);
      setText(card, "p", item.text);
      setText(card, ".requirement", item.requirement);
    });
  }

  const whitelist = document.querySelector("#whitelist");
  if (whitelist) {
    setText(whitelist, ".section-kicker", c.ui.kickers.whitelist);
    setText(whitelist, ".section-heading h2", c.whitelist.title);
    setText(whitelist, ".section-heading p", c.whitelist.text);
    setAttr(whitelist, ".whitelist-modes", "aria-label", c.whitelist.scopeLabel);
    whitelist.querySelectorAll<HTMLElement>("[data-scope]").forEach((card) => {
      const mode = c.whitelist.modes.find((x) => x.id === card.dataset.scope);
      if (!mode) return;
      setText(card, "strong", mode.label);
      setText(card, ".scope-copy span", mode.summary);
    });
  }

  const settings = document.querySelector("#settings");
  if (settings) {
    setText(settings, ".section-kicker", c.ui.kickers.settings);
    setText(settings, ".section-heading h2", c.settings.title);
    setText(settings, ".section-heading p", c.settings.text);
    settings.querySelectorAll<HTMLElement>("[data-setting]").forEach((card) => {
      const item = c.settings.items.find((x) => x.id === card.dataset.setting);
      if (!item) return;
      setText(card, ".setting-label", item.label);
      setText(card, ".setting-detail", item.detail);
    });
  }

  const privacy = document.querySelector("#privacy");
  if (privacy) {
    setText(privacy, ".section-kicker", c.ui.kickers.privacy);
    setText(privacy, ".section-heading h2", c.privacy.title);
    setText(privacy, ".section-heading p", c.privacy.text);
    privacy.querySelectorAll(".privacy-lines article").forEach((article, i) => {
      if (c.privacy.labels[i] !== undefined) setText(article, "h3", c.privacy.labels[i]);
      if (privacyLines[i] !== undefined) setText(article, "p", privacyLines[i]);
    });
    setText(privacy, ".manifest-card summary", c.privacy.permission);
    setText(privacy, ".manifest-card .text-link span", c.source);
  }

  const start = document.querySelector("#start");
  if (start) {
    setText(start, "h2", c.start.title);
    start.querySelectorAll(".start-grid article").forEach((article, i) => {
      const step = c.start.steps[i];
      if (!step) return;
      setText(article, "h3", step.title);
      setText(article, "p", step.text);
    });
  }

  const faq = document.querySelector("#faq");
  if (faq) {
    setText(faq, "h2", c.faq.title);
    faq.querySelectorAll(".faq-item").forEach((itemEl, i) => {
      const item = c.faq.items[i];
      if (!item) return;
      setText(itemEl, ".faq-question", item.question);
      setText(itemEl, ".faq-answer p", item.answer);
    });
    for (const backend of BACKEND_COMPATIBILITY) {
      const panel = faq.querySelector(`[data-faq-backend="${backend.id}"]`);
      if (!panel) continue;
      setText(panel, "h4", pickText(backend.name, c.locale));
      for (const field of panel.querySelectorAll<HTMLElement>("[data-backend-field]")) {
        const key = field.dataset.backendField as keyof typeof c.faq.backendLabels;
        setText(field, "dt", c.faq.backendLabels[key]);
        setText(field, "dd", pickText(backend[key], c.locale));
      }
    }
  }

  const closing = document.querySelector(".closing");
  if (closing) {
    setText(closing, "h2", c.footer.title);
    setText(closing, "p", c.footer.text);
    setText(closing, ".button span", c.download);
  }
}
