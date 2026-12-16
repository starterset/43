const header = document.querySelector('.site-header');

if (header) {
    const sectionLinks = [...header.querySelectorAll('.site-primary-links a[href], .site-menu-links a[href]')];
    const sectionTargets = new Map();
    for (const link of sectionLinks) {
        const url = new URL(link.href, window.location.href);
        const target = url.pathname === window.location.pathname && url.hash
            ? document.getElementById(url.hash.slice(1))
            : null;
        if (target) {
            sectionTargets.set(target, [...(sectionTargets.get(target) ?? []), link]);
        }
    }
    const updateActiveSection = () => {
        if (window.location.pathname !== '/' || sectionTargets.size === 0) {
            return;
        }
        const activationPoint = header.offsetHeight + Math.min(window.innerHeight * 0.25, 160);
        let activeLinks = sectionTargets.values().next().value;
        for (const [target, links] of sectionTargets) {
            if (target.getBoundingClientRect().top <= activationPoint) {
                activeLinks = links;
            }
        }
        for (const link of sectionLinks) {
            link.removeAttribute('aria-current');
        }
        for (const link of activeLinks) {
            link.setAttribute('aria-current', 'location');
        }
    };
    const updateOffset = () => {
        document.documentElement.style.setProperty('--site-header-height', `${header.offsetHeight}px`);
        updateActiveSection();
    };
    const updateCompactState = () => {
        const compact = header.classList.contains('site-header-compact');
        header.classList.toggle('site-header-compact', window.scrollY > (compact ? 24 : 80));
    };

    updateCompactState();
    updateOffset();
    window.addEventListener('scroll', () => {
        updateCompactState();
        updateActiveSection();
    }, {passive: true});
    window.addEventListener('pageshow', () => {
        updateCompactState();
        updateActiveSection();
    });
    window.addEventListener('hashchange', updateActiveSection);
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
