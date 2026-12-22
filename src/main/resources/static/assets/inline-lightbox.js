(() => {
    const gallery = document.querySelector("[data-image-gallery]");
    const dialog = gallery?.querySelector("[data-gallery-dialog]");
    if (!gallery || !dialog || typeof dialog.showModal !== "function") {
        return;
    }

    const image = dialog.querySelector("[data-gallery-current-image]");
    const caption = dialog.querySelector("[data-gallery-current-caption]");
    const position = dialog.querySelector("[data-gallery-position]");
    const closeButton = dialog.querySelector("[data-gallery-close]");
    const previousButton = dialog.querySelector("[data-gallery-previous]");
    const nextButton = dialog.querySelector("[data-gallery-next]");
    if (!image || !caption || !position || !closeButton || !previousButton || !nextButton) {
        return;
    }

    let galleryItems = [];
    let currentIndex = -1;
    let returnFocus = null;
    let swipeStart = null;

    function render(index) {
        currentIndex = (index + galleryItems.length) % galleryItems.length;
        const source = galleryItems[currentIndex];
        const thumbnail = source.querySelector("img");
        const figure = source.closest("figure");
        const text = figure?.querySelector("figcaption")?.textContent.trim() || "";

        image.src = source.href;
        image.alt = thumbnail?.alt || "";
        caption.textContent = text;
        caption.hidden = text.length === 0;
        const format = dialog.dataset.galleryPositionFormat || "{0} of {1}";
        position.textContent = format.replace("{0}", String(currentIndex + 1))
            .replace("{1}", String(galleryItems.length));
        previousButton.hidden = galleryItems.length < 2;
        nextButton.hidden = galleryItems.length < 2;
    }

    function move(step) {
        if (galleryItems.length > 1) {
            render(currentIndex + step);
        }
    }

    function openAt(source) {
        galleryItems = Array.from(gallery.querySelectorAll("a[data-gallery-image]"));
        currentIndex = galleryItems.indexOf(source);
        if (currentIndex < 0 || galleryItems.length === 0) {
            return;
        }
        returnFocus = source;
        render(currentIndex);
        dialog.showModal();
        closeButton.focus({preventScroll: true});
    }

    gallery.addEventListener("click", event => {
        const source = event.target instanceof Element
            ? event.target.closest("a[data-gallery-image]") : null;
        if (!source || !gallery.contains(source)) {
            return;
        }
        event.preventDefault();
        openAt(source);
    });

    dialog.addEventListener("click", event => {
        const control = event.target instanceof Element
            ? event.target.closest("[data-gallery-close], [data-gallery-previous], [data-gallery-next]") : null;
        if (control === closeButton) {
            dialog.close();
        } else if (control === previousButton) {
            move(-1);
        } else if (control === nextButton) {
            move(1);
        }
    });

    dialog.addEventListener("keydown", event => {
        if (event.key === "ArrowLeft" && galleryItems.length > 1) {
            event.preventDefault();
            move(-1);
        } else if (event.key === "ArrowRight" && galleryItems.length > 1) {
            event.preventDefault();
            move(1);
        }
    });

    image.addEventListener("pointerdown", event => {
        if (event.pointerType === "touch" && event.isPrimary) {
            swipeStart = {x: event.clientX, y: event.clientY, pointerId: event.pointerId};
        } else if (!event.isPrimary) {
            swipeStart = null;
        }
    });

    image.addEventListener("pointerup", event => {
        if (!swipeStart || event.pointerId !== swipeStart.pointerId) {
            return;
        }
        const deltaX = event.clientX - swipeStart.x;
        const deltaY = event.clientY - swipeStart.y;
        swipeStart = null;
        if (Math.abs(deltaX) > 48 && Math.abs(deltaX) > Math.abs(deltaY)) {
            move(deltaX < 0 ? 1 : -1);
        }
    });

    image.addEventListener("pointercancel", () => {
        swipeStart = null;
    });

    dialog.addEventListener("close", () => {
        image.removeAttribute("src");
        image.alt = "";
        caption.textContent = "";
        caption.hidden = true;
        position.textContent = "";
        galleryItems = [];
        currentIndex = -1;
        swipeStart = null;
        const target = returnFocus;
        returnFocus = null;
        if (target?.isConnected) {
            target.focus({preventScroll: true});
        }
    });
})();