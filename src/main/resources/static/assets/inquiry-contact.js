(() => {
    const root = document.querySelector("[data-contact-selector]");
    if (!root) {
        return;
    }

    const methodRadios = Array.from(root.querySelectorAll('input[name="contactMethod"]'));
    const subtypeGroup = root.querySelector("[data-telegram-subtype]");
    const subtypeRadios = subtypeGroup
        ? Array.from(subtypeGroup.querySelectorAll('input[name="telegramSubtype"]'))
        : [];
    const panels = Array.from(root.querySelectorAll("[data-contact-panel]"));
    const updateButton = root.querySelector("[data-contact-update]");
    const status = root.querySelector("[data-contact-status]");

    if (updateButton) {
        updateButton.hidden = true;
    }

    function activeSelection() {
        const method = methodRadios.find((radio) => radio.checked)?.value ?? null;
        if (!method) {
            return {method: null, panel: null};
        }
        if (method !== "TELEGRAM") {
            return {method, panel: method};
        }
        const subtype = subtypeRadios.find((radio) => radio.checked)?.value ?? null;
        if (subtype === "USERNAME") {
            return {method, panel: "TELEGRAM"};
        }
        if (subtype === "PHONE") {
            return {method, panel: "TELEGRAM_PHONE"};
        }
        return {method, panel: null};
    }

    function sync(announce) {
        const {method, panel} = activeSelection();
        const isTelegram = method === "TELEGRAM";
        if (subtypeGroup) {
            subtypeGroup.hidden = !isTelegram;
            subtypeRadios.forEach((radio) => {
                radio.disabled = !isTelegram;
                radio.required = isTelegram;
            });
        }
        let activeLabel = null;
        panels.forEach((container) => {
            const show = container.dataset.contactPanel === panel;
            container.hidden = !show;
            container.querySelectorAll("input").forEach((input) => {
                input.disabled = !show;
                input.required = show;
            });
            if (show) {
                activeLabel = container.querySelector("label")?.textContent?.trim() ?? null;
            }
        });
        if (announce && status) {
            const label = activeLabel ?? (isTelegram ? status.dataset.subtypeLabel : null);
            if (label) {
                const template = status.dataset.changedTemplate ?? "{label}";
                status.textContent = "";
                status.textContent = template.replace("{label}", label);
            }
        }
    }

    root.addEventListener("change", (event) => {
        if (event.target.matches('input[name="contactMethod"], input[name="telegramSubtype"]')) {
            sync(true);
        }
    });

    sync(false);
})();
