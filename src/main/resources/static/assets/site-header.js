const header = document.querySelector('.site-header');

if (header) {
    const updateOffset = () => {
        document.documentElement.style.setProperty('--site-header-height', `${header.offsetHeight}px`);
    };
    const updateCompactState = () => {
        const compact = header.classList.contains('site-header-compact');
        header.classList.toggle('site-header-compact', window.scrollY > (compact ? 24 : 80));
    };

    updateCompactState();
    updateOffset();
    window.addEventListener('scroll', updateCompactState, {passive: true});
    window.addEventListener('pageshow', updateCompactState);
    new ResizeObserver(updateOffset).observe(header);

    const menu = header.querySelector('.site-menu');
    menu.addEventListener('click', event => {
        if (event.target.closest('a[href]')) {
            menu.open = false;
            updateOffset();
        }
    });

    header.addEventListener('keydown', event => {
        const disclosure = event.target.closest('details[open]');
        if (event.key === 'Escape' && disclosure) {
            disclosure.open = false;
            disclosure.querySelector('summary').focus();
        }
    });
}
