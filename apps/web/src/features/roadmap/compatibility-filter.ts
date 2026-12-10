import { initSubpage } from "../../lib/site/subpage.ts";
import type { CompatibilityStatus } from "./compatibility.ts";

export type BackendFilter = "all" | "lsposed" | "shizuku" | "accessibility";
export type StatusFilter = "all" | CompatibilityStatus;

export function matchesCompatibilityFilter(
  deviceStatus: string,
  deviceBackends: string,
  activeStatus: StatusFilter,
  activeBackend: BackendFilter,
): boolean {
  const statusOk = activeStatus === "all" || deviceStatus === activeStatus;
  if (!statusOk) return false;
  if (activeBackend === "all") return true;
  return deviceBackends
    .toLowerCase()
    .split(/[\s,/]+/)
    .filter(Boolean)
    .some((token) => token.includes(activeBackend));
}

export function formatVisibleCount(template: string, visible: number, total: number): string {
  return template.replace("{n}", String(visible)).replace("{total}", String(total));
}

function initCompatibilityFilter() {
  let activeStatus: StatusFilter = "all";
  let activeBackend: BackendFilter = "all";

  const sync = () => {
    const pills = document.querySelectorAll<HTMLButtonElement>("[data-compat-filter]");
    pills.forEach((button) => {
      const group = button.dataset.compatFilter;
      const value = button.dataset.compatValue ?? "all";
      const pressed =
        (group === "status" && value === activeStatus) || (group === "backend" && value === activeBackend);
      button.setAttribute("aria-pressed", pressed ? "true" : "false");
    });

    const cards = [...document.querySelectorAll<HTMLElement>("[data-compat-device]")];
    let visible = 0;
    for (const card of cards) {
      const matched = matchesCompatibilityFilter(
        card.dataset.status ?? "",
        card.dataset.backends ?? "",
        activeStatus,
        activeBackend,
      );
      card.hidden = !matched;
      if (matched) visible++;
    }

    const empty = document.querySelector<HTMLElement>("[data-compat-empty]");
    if (empty) empty.hidden = visible > 0;

    const countEl = document.querySelector<HTMLElement>("[data-compat-count]");
    if (countEl) {
      const template = countEl.dataset.template ?? "{n}/{total}";
      countEl.textContent = formatVisibleCount(template, visible, cards.length);
    }
  };

  const onClick = (event: MouseEvent) => {
    if (!(event.target instanceof Element)) return;
    const button = event.target.closest<HTMLButtonElement>("[data-compat-filter]");
    if (!button) return;
    const group = button.dataset.compatFilter;
    const value = button.dataset.compatValue ?? "all";
    if (group === "status") {
      activeStatus = value as StatusFilter;
      sync();
    } else if (group === "backend") {
      activeBackend = value as BackendFilter;
      sync();
    }
  };

  document.addEventListener("click", onClick);
  sync();

  return {
    sync,
    dispose() {
      document.removeEventListener("click", onClick);
    },
  };
}

export function initRoadmap() {
  initSubpage("compatibility", initCompatibilityFilter);
}
