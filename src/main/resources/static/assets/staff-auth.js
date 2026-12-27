(() => {
  "use strict";

  document.querySelectorAll("[data-password-toggle]").forEach((toggle) => {
    const input = document.getElementById(toggle.getAttribute("aria-controls"));
    const label = toggle.querySelector("[data-password-toggle-label]");
    const showLabel = toggle.getAttribute("data-show-label");
    const hideLabel = toggle.getAttribute("data-hide-label");

    if (!(input instanceof HTMLInputElement) || !label || !showLabel || !hideLabel) {
      return;
    }

    toggle.addEventListener("click", () => {
      const visible = input.type === "password";
      input.type = visible ? "text" : "password";
      toggle.setAttribute("aria-pressed", String(visible));
      label.textContent = visible ? hideLabel : showLabel;
    });
    toggle.removeAttribute("hidden");
  });
})();