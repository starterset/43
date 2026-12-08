const header = document.querySelector('.site-header');

if (header) {
    const updateCompactState = () => {
        const compact = header.classList.contains('site-header-compact');
        header.classList.toggle('site-header-compact', window.scrollY > (compact ? 24 : 80));
    };

    updateCompactState();
    window.addEventListener('scroll', updateCompactState, {passive: true});
    window.addEventListener('pageshow', updateCompactState);

    new ResizeObserver(() => {
        document.documentElement.style.setProperty('--site-header-height', `${header.offsetHeight}px`);
    }).observe(header);
}
