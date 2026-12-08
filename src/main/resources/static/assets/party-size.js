(() => {
    const revealControls = () => {
        document.querySelectorAll('[data-party-size] input[type="number"]').forEach((input) => {
            input.closest('[data-party-size]').querySelectorAll('[data-party-step]').forEach((button) => {
                button.hidden = false;
            });
        });
    };

    if (!document.documentElement.hasAttribute('data-party-size-ready')) {
        document.documentElement.setAttribute('data-party-size-ready', '');
        document.addEventListener('htmx:afterSwap', revealControls);
        document.addEventListener('click', (event) => {
            const button = event.target.closest('[data-party-step]');
            if (!button) {
                return;
            }

            const input = button.closest('[data-party-size]').querySelector('input');
            const min = Number(input.min);
            const max = Number(input.max);
            const step = Number(button.dataset.partyStep);
            const count = input.valueAsNumber;
            const next = Number.isInteger(count) ? count + step : min;
            input.value = String(Math.min(max, Math.max(min, next)));
            input.dispatchEvent(new Event('input', {bubbles: true}));
            input.dispatchEvent(new Event('change', {bubbles: true}));
        });
    }
    revealControls();
})();
