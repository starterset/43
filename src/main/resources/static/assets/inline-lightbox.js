(() => {
    const HISTORY_STATE_KEY = "galleryLightbox";
    const gallery = document.querySelector("[data-image-gallery]");
    const dialog = gallery?.querySelector("[data-gallery-dialog]");
    if (!gallery || !dialog || typeof dialog.showModal !== "function") {
        return;
    }

    let image = dialog.querySelector("[data-gallery-current-image]");
    const caption = dialog.querySelector("[data-gallery-current-caption]");
    const position = dialog.querySelector("[data-gallery-position]");
    const imageError = dialog.querySelector("[data-gallery-image-error]");
    const retryButton = dialog.querySelector("[data-gallery-retry]");
    const closeButton = dialog.querySelector("[data-gallery-close]");
    const previousButton = dialog.querySelector("[data-gallery-previous]");
    const nextButton = dialog.querySelector("[data-gallery-next]");
    const shareButton = dialog.querySelector("[data-gallery-share]");
    const shareStatus = dialog.querySelector("[data-gallery-share-status]");
    const shareFallback = dialog.querySelector("[data-gallery-share-fallback]");
    const shareLink = dialog.querySelector("[data-gallery-share-link]");
    if (!image || !caption || !position || !imageError || !retryButton || !closeButton || !previousButton || !nextButton
        || !shareButton || !shareStatus || !shareFallback || !shareLink) {
        return;
    }

    let galleryItems = [];
    let currentIndex = -1;
    let returnFocus = null;
    let returnImageId = null;
    let returnScrollY = null;
    let hasLightboxEntry = false;
    let swipeStart = null;
    let currentImageRequest = 0;
    const preloadedImageIds = new Set();
    const preloadedImages = new Map();

    function imageIdFor(source) {
        if (!source) {
            return null;
        }
        try {
            const url = new URL(source.href, window.location.href);
            const match = url.origin === window.location.origin
                ? url.pathname.match(/^\/media\/([0-9a-f]{8}-(?:[0-9a-f]{4}-){3}[0-9a-f]{12})\//i) : null;
            return match?.[1].toLowerCase() ?? null;
        } catch {
            return null;
        }
    }

    function renderedImages() {
        return Array.from(gallery.querySelectorAll("a[data-gallery-image]"))
            .filter(source => imageIdFor(source) !== null);
    }

    function findSource(imageId) {
        return renderedImages().find(source => imageIdFor(source) === imageId) || null;
    }

    function fragmentImageId() {
        return window.location.hash.match(/^#image-([0-9a-f]{8}-(?:[0-9a-f]{4}-){3}[0-9a-f]{12})$/i)?.[1].toLowerCase() ?? null;
    }

    function lightboxState(state = window.history.state) {
        if (!state || typeof state !== "object") {
            return null;
        }
        const value = state[HISTORY_STATE_KEY];
        return value && typeof value === "object" && typeof value.imageId === "string" ? value : null;
    }

    function urlForImage(imageId) {
        const url = new URL(window.location.href);
        url.hash = `image-${imageId}`;
        return url;
    }

    function historyStateFor(imageId) {
        const currentState = window.history.state;
        return {
            ...(currentState && typeof currentState === "object" ? currentState : {}),
            [HISTORY_STATE_KEY]: {
                imageId,
                originImageId: returnImageId || imageId,
                scrollY: returnScrollY ?? window.scrollY
            }
        };
    }

    function updateHistoryForSelection() {
        const imageId = imageIdFor(galleryItems[currentIndex]);
        if (imageId && hasLightboxEntry) {
            window.history.replaceState(historyStateFor(imageId), "", urlForImage(imageId).href);
        }
    }

    function showManualLink() {
        shareFallback.hidden = false;
        shareLink.focus({preventScroll: true});
        shareLink.select();
    }

    function preloadAdjacentImages() {
        const connection = navigator.connection;
        if (galleryItems.length < 2 || connection?.saveData
            || ["slow-2g", "2g", "3g"].includes(connection?.effectiveType)) {
            return;
        }

        const currentImageId = imageIdFor(galleryItems[currentIndex]);
        const neighborIndices = [
            (currentIndex - 1 + galleryItems.length) % galleryItems.length,
            (currentIndex + 1) % galleryItems.length
        ];
        const seenNeighborIds = new Set();
        for (const neighborIndex of neighborIndices) {
            const source = galleryItems[neighborIndex];
            const imageId = imageIdFor(source);
            if (neighborIndex === currentIndex || !imageId || imageId === currentImageId
                || seenNeighborIds.has(imageId) || preloadedImageIds.has(imageId)) {
                continue;
            }
            seenNeighborIds.add(imageId);
            try {
                const preload = new Image();
                preload.fetchPriority = "low";
                preloadedImageIds.add(imageId);
                preloadedImages.set(imageId, preload);
                preload.src = source.href;
            } catch {
                preloadedImageIds.delete(imageId);
                preloadedImages.delete(imageId);
            }
        }
    }

    function render(index) {
        currentIndex = (index + galleryItems.length) % galleryItems.length;
        swipeStart = null;
        const source = galleryItems[currentIndex];
        const thumbnail = source.querySelector("img");
        const figure = source.closest("figure");
        const text = figure?.querySelector("figcaption")?.textContent.trim() || "";

        const requestId = ++currentImageRequest;
        const requestedImage = document.createElement("img");
        requestedImage.className = "image-lightbox-image";
        requestedImage.dataset.galleryCurrentImage = "";
        requestedImage.alt = thumbnail?.alt || "";
        requestedImage.hidden = true;
        requestedImage.addEventListener("load", () => {
            if (requestId !== currentImageRequest || galleryItems[currentIndex] !== source) {
                return;
            }
            requestedImage.hidden = false;
            imageError.hidden = true;
            retryButton.hidden = true;
            preloadAdjacentImages();
        });
        requestedImage.addEventListener("error", () => {
            if (requestId !== currentImageRequest || galleryItems[currentIndex] !== source) {
                return;
            }
            requestedImage.hidden = true;
            imageError.hidden = false;
            retryButton.hidden = false;
        });
        image.replaceWith(requestedImage);
        image = requestedImage;
        imageError.hidden = true;
        retryButton.hidden = true;
        image.src = source.href;
        caption.textContent = text;
        caption.hidden = text.length === 0;
        const format = dialog.dataset.galleryPositionFormat || "{0} of {1}";
        position.textContent = format.replace("{0}", String(currentIndex + 1))
            .replace("{1}", String(galleryItems.length));
        previousButton.hidden = galleryItems.length < 2;
        nextButton.hidden = galleryItems.length < 2;
        shareStatus.textContent = "";
        shareFallback.hidden = true;
        const imageId = imageIdFor(source);
        if (imageId) {
            shareLink.value = urlForImage(imageId).href;
        }
    }

    function move(step) {
        if (galleryItems.length > 1) {
            render(currentIndex + step);
            updateHistoryForSelection();
        }
    }

    function openAt(source, savedState = null) {
        galleryItems = renderedImages();
        currentIndex = galleryItems.indexOf(source);
        if (currentIndex < 0 || galleryItems.length === 0) {
            return false;
        }
        const imageId = imageIdFor(source);
        if (!imageId) {
            return false;
        }
        if (savedState) {
            const saved = lightboxState(savedState);
            if (!saved || saved.imageId !== imageId) {
                return false;
            }
            returnScrollY = Number.isFinite(saved.scrollY) ? saved.scrollY : window.scrollY;
            returnImageId = typeof saved.originImageId === "string" ? saved.originImageId : imageId;
            returnFocus = findSource(returnImageId) || source;
        } else {
            returnFocus = source;
            returnImageId = imageId;
            returnScrollY = window.scrollY;
            window.history.pushState(historyStateFor(imageId), "", urlForImage(imageId).href);
        }
        hasLightboxEntry = true;
        render(currentIndex);
        if (!dialog.open) {
            dialog.showModal();
        }
        closeButton.focus({preventScroll: true});
        return true;
    }

    function closeFromHistory() {
        if (hasLightboxEntry && lightboxState()?.imageId === fragmentImageId()) {
            window.history.back();
        } else if (dialog.open) {
            hasLightboxEntry = false;
            dialog.close();
        }
    }

    async function shareCurrentImage() {
        const imageId = imageIdFor(galleryItems[currentIndex]);
        if (!imageId) {
            return;
        }
        const url = urlForImage(imageId).href;
        shareLink.value = url;
        shareStatus.textContent = "";
        shareFallback.hidden = true;

        if (typeof navigator.share === "function") {
            try {
                await navigator.share({title: document.title, url});
                shareStatus.textContent = shareStatus.dataset.shareSuccess;
            } catch (error) {
                if (error?.name !== "AbortError") {
                    shareStatus.textContent = shareStatus.dataset.shareFailure;
                    showManualLink();
                }
            }
            return;
        }

        try {
            if (typeof navigator.clipboard?.writeText !== "function") {
                throw new Error("Clipboard unavailable");
            }
            await navigator.clipboard.writeText(url);
            shareStatus.textContent = shareStatus.dataset.copySuccess;
        } catch {
            shareStatus.textContent = shareStatus.dataset.copyFailure;
            showManualLink();
        }
    }

    gallery.addEventListener("click", event => {
        const source = event.target instanceof Element
            ? event.target.closest("a[data-gallery-image]") : null;
        if (!source || !gallery.contains(source)) {
            return;
        }
        if (!imageIdFor(source)) {
            return;
        }
        event.preventDefault();
        openAt(source);
    });

    dialog.addEventListener("click", event => {
        const control = event.target instanceof Element
            ? event.target.closest("[data-gallery-close], [data-gallery-previous], [data-gallery-next], [data-gallery-retry]")
            : null;
        if (control === closeButton) {
            closeFromHistory();
        } else if (control === previousButton) {
            move(-1);
        } else if (control === nextButton) {
            move(1);
        } else if (control === retryButton && currentIndex >= 0) {
            render(currentIndex);
        }
    });

    dialog.addEventListener("cancel", event => {
        event.preventDefault();
        closeFromHistory();
    });

    window.addEventListener("popstate", event => {
        const saved = lightboxState(event.state);
        const imageId = fragmentImageId();
        if (saved && saved.imageId === imageId) {
            const source = findSource(saved.imageId);
            if (source && openAt(source, event.state)) {
                return;
            }
        }
        hasLightboxEntry = false;
        if (dialog.open) {
            dialog.close();
        }
    });

    shareButton.addEventListener("click", () => {
        void shareCurrentImage();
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

    dialog.addEventListener("pointerdown", event => {
        if (event.target !== image) {
            return;
        }
        if (event.pointerType === "touch" && event.isPrimary) {
            swipeStart = {x: event.clientX, y: event.clientY, pointerId: event.pointerId};
        } else if (!event.isPrimary) {
            swipeStart = null;
        }
    });

    dialog.addEventListener("pointerup", event => {
        if (event.target !== image || !swipeStart || event.pointerId !== swipeStart.pointerId) {
            return;
        }
        const deltaX = event.clientX - swipeStart.x;
        const deltaY = event.clientY - swipeStart.y;
        swipeStart = null;
        if (Math.abs(deltaX) > 48 && Math.abs(deltaX) > Math.abs(deltaY)) {
            move(deltaX < 0 ? 1 : -1);
        }
    });

    dialog.addEventListener("pointercancel", () => {
        swipeStart = null;
    });

    dialog.addEventListener("close", () => {
        if (dialog.open) {
            return;
        }
        currentImageRequest += 1;
        image.removeAttribute("src");
        image.alt = "";
        imageError.hidden = true;
        retryButton.hidden = true;
        caption.textContent = "";
        caption.hidden = true;
        position.textContent = "";
        shareStatus.textContent = "";
        shareFallback.hidden = true;
        galleryItems = [];
        currentIndex = -1;
        swipeStart = null;
        const target = returnFocus;
        const scrollY = returnScrollY;
        returnFocus = null;
        returnImageId = null;
        returnScrollY = null;
        hasLightboxEntry = false;
        if (target?.isConnected) {
            target.focus({preventScroll: true});
        }
        if (Number.isFinite(scrollY)) {
            window.scrollTo(0, scrollY);
        }
    });

    function initializeHistory() {
        const imageId = fragmentImageId();
        const saved = lightboxState();
        if (saved && saved.imageId === imageId) {
            const source = findSource(saved.imageId);
            if (source) {
                openAt(source, window.history.state);
            }
            return;
        }
        if (!imageId) {
            return;
        }
        const source = findSource(imageId);
        if (!source) {
            return;
        }
        const pageUrl = new URL(window.location.href);
        pageUrl.hash = "";
        window.history.replaceState(window.history.state, "", pageUrl.href);
        openAt(source);
    }

    initializeHistory();
})();