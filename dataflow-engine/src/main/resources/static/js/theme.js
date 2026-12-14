/* ============================================================
   Theme dial: four themes, one rotary switch.
   Each click turns the wheel a quarter and the new theme
   spreads out from the dial.
   ============================================================ */

(() => {
  "use strict";

  const THEMES = ["dark", "light", "signal", "lavender"];
  const NAMES = { dark: "Dark", light: "Light", signal: "Signal", lavender: "Lavender" };
  const root = document.documentElement;
  const dial = document.getElementById("themeDial");
  const wheel = document.getElementById("themeWheel");
  const options = document.querySelectorAll("[data-theme-set]");

  let index = Math.max(0, THEMES.indexOf(root.dataset.theme));
  let turns = index; // keeps counting up so the wheel never spins backwards

  function paint() {
    const theme = THEMES[index];
    root.dataset.theme = theme;
    wheel.style.transform = `rotate(${turns * -90}deg)`;
    const next = NAMES[THEMES[(index + 1) % THEMES.length]];
    dial.title = `${NAMES[theme]} theme. Click for ${next}.`;
    dial.setAttribute("aria-label", dial.title);
    options.forEach((b) => b.setAttribute("aria-pressed", String(b.dataset.themeSet === theme)));
  }

  function setTheme(theme, origin) {
    const target = THEMES.indexOf(theme);
    if (target === index || target < 0) return;
    turns += (target - index + THEMES.length) % THEMES.length;
    index = target;
    try { localStorage.setItem("dataflow.theme", theme); } catch { /* storage blocked */ }

    const still = window.matchMedia("(prefers-reduced-motion: reduce)").matches;
    if (!document.startViewTransition || still) { paint(); return; }

    const box = origin.getBoundingClientRect();
    const x = box.left + box.width / 2;
    const y = box.top + box.height / 2;
    const radius = Math.hypot(Math.max(x, innerWidth - x), Math.max(y, innerHeight - y));
    const transition = document.startViewTransition(paint);
    transition.ready.then(() => {
      root.animate(
        { clipPath: [`circle(0px at ${x}px ${y}px)`, `circle(${radius}px at ${x}px ${y}px)`] },
        { duration: 450, easing: "cubic-bezier(0.77, 0, 0.175, 1)", pseudoElement: "::view-transition-new(root)" }
      );
    }).catch(() => { /* transition skipped */ });
  }

  dial.addEventListener("click", () => setTheme(THEMES[(index + 1) % THEMES.length], dial));
  options.forEach((b) => b.addEventListener("click", () => setTheme(b.dataset.themeSet, b)));
  paint();
})();
