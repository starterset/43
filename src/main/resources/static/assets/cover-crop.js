(() => {
    const activeForms = new WeakSet();

    function enhance(form, guide = null, retainedFile = null) {
        const controls = form.querySelector("[data-cover-controls]");
        if (!controls || activeForms.has(form)) return;
        activeForms.add(form);

        const file = form.elements.cover;
        const frame = controls.querySelector("[data-crop-frame]");
        const tools = controls.querySelector("[data-crop-tools]");
        const zoom = controls.querySelector("[data-crop-zoom]");
        const coordinates = controls.querySelector("[data-crop-coordinates]");
        const readout = controls.querySelector("[data-crop-readout]");
        const preview = form.querySelector("[data-cover-preview]");
        const previewButton = form.querySelector('[value="preview"]');
        const save = form.querySelector("[data-cover-save]");
        const saveLabel = save.textContent;
        const requestError = controls.querySelector("[data-crop-request-error]");
        const x = form.elements["crop.x"];
        const y = form.elements["crop.y"];
        const width = form.elements["crop.width"];
        let needsPreview = !preview;
        let guideRequest;
        let drag;

        if (retainedFile) {
            const selection = new DataTransfer();
            selection.items.add(retainedFile);
            file.files = selection.files;
            coordinates.open = true;
            const reselect = preview?.querySelector("[data-cover-reselect]");
            if (reselect) reselect.hidden = true;
        }

        function invalidatePreview() {
            needsPreview = true;
            if (preview) preview.hidden = true;
            save.textContent = file.files.length ? previewButton.textContent : saveLabel;
            save.formNoValidate = file.files.length > 0;
        }

        function bounds() {
            const maxWidth = 16 * Math.floor(Math.min(guide.width / 16, guide.height / 9));
            const cropWidth = width.value === "" ? maxWidth : width.valueAsNumber;
            const cropHeight = cropWidth / 16 * 9;
            const right = guide.width - cropWidth;
            const bottom = guide.height - cropHeight;
            const left = x.value === "" ? Math.floor(right / 2) : x.valueAsNumber;
            const top = y.value === "" ? Math.floor(bottom / 2) : y.valueAsNumber;
            return {maxWidth, cropWidth, cropHeight, right, bottom, left, top};
        }

        function draw(announce = true) {
            frame.hidden = !guide;
            tools.hidden = !guide;
            if (!guide) {
                readout.textContent = "";
                for (const input of [width, x, y]) input.removeAttribute("max");
                return;
            }
            const {maxWidth, cropWidth, cropHeight, right, bottom, left, top} = bounds();
            if (announce) {
                const values = [left, top, cropWidth, cropHeight];
                if (values.every(Number.isFinite)) {
                    const numberFormat = new Intl.NumberFormat(document.documentElement.lang || undefined);
                    readout.textContent = readout.dataset.readoutFormat.replace(/\{(\d)\}/g,
                        (_, index) => numberFormat.format(values[Number(index)]));
                } else {
                    readout.textContent = "";
                }
            }
            zoom.max = (maxWidth - 1280) / 16;
            zoom.value = (maxWidth - cropWidth) / 16;
            zoom.disabled = Number(zoom.max) === 0;
            width.max = maxWidth;
            x.max = Math.max(0, right);
            y.max = Math.max(0, bottom);
            const context = frame.getContext("2d");
            context.fillStyle = "white";
            context.fillRect(0, 0, frame.width, frame.height);
            if (!width.validity.valid || !x.validity.valid || !y.validity.valid) return;
            const sx = guide.image.width / guide.width;
            const sy = guide.image.height / guide.height;
            context.drawImage(guide.image, left * sx, top * sy, cropWidth * sx, cropHeight * sy,
                0, 0, frame.width, frame.height);
        }

        function limit(value, max) {
            return Math.round(Math.min(max, Math.max(0, value)));
        }

        function markDirty() {
            form.dispatchEvent(new CustomEvent("staff:form-dirty", {bubbles: true}));
        }

        function pan(left, top, announce = true) {
            const {right, bottom} = bounds();
            x.value = limit(left, right);
            y.value = limit(top, bottom);
            invalidatePreview();
            draw(announce);
            markDirty();
        }

        function reset() {
            x.value = "";
            y.value = "";
            width.value = "";
            invalidatePreview();
            draw();
        }

        async function loadGuide(resetCrop) {
            guideRequest?.abort();
            guide?.image.close();
            guide = null;
            requestError.hidden = true;
            if (resetCrop) reset();
            draw();
            const selected = file.files[0];
            coordinates.open = Boolean(selected);
            if (!selected) return;

            const request = new AbortController();
            guideRequest = request;
            const body = new FormData();
            body.set("cover", selected);
            if (form.elements._csrf) body.set("_csrf", form.elements._csrf.value);
            try {
                const response = await fetch(controls.dataset.sourceUrl, {
                    method: "POST", body, signal: request.signal
                });
                if (!response.ok) {
                    requestError.hidden = false;
                    return;
                }
                const image = await createImageBitmap(await response.blob());
                if (request.signal.aborted || !form.isConnected) {
                    image.close();
                    return;
                }
                guide = {
                    image,
                    width: Number(response.headers.get("Cover-Width")),
                    height: Number(response.headers.get("Cover-Height"))
                };
                draw();
            } catch (error) {
                if (!request.signal.aborted) requestError.hidden = false;
            }
        }

        file.addEventListener("change", () => {
            // File reselection after a full-page preview keeps the submitted crop.
            loadGuide(!preview || needsPreview || Boolean(guide));
        });
        controls.querySelector("[data-crop-reset]").addEventListener("click", () => {
            reset();
            markDirty();
        });
        const sharedFields = form.querySelectorAll("input:not([type=hidden]):not([type=file]), select");
        for (const input of [...sharedFields].filter(input => input !== zoom && !input.closest("[data-cover-review]"))) {
            input.addEventListener("input", () => {
                invalidatePreview();
                draw();
            });
        }
        zoom.addEventListener("input", () => {
            const old = bounds();
            width.value = old.maxWidth - 16 * zoom.valueAsNumber;
            const current = bounds();
            pan(old.left + (old.cropWidth - current.cropWidth) / 2,
                old.top + (old.cropHeight - current.cropHeight) / 2);
        });
        frame.addEventListener("pointerdown", event => {
            if (drag || !event.isPrimary || event.button !== 0) return;
            const {left, top} = bounds();
            drag = {clientX: event.clientX, clientY: event.clientY, left, top};
            frame.setPointerCapture(event.pointerId);
        });
        frame.addEventListener("pointermove", event => {
            if (!drag || !frame.hasPointerCapture(event.pointerId)) return;
            const {cropWidth, cropHeight} = bounds();
            pan(drag.left + (drag.clientX - event.clientX) * cropWidth / frame.clientWidth,
                drag.top + (drag.clientY - event.clientY) * cropHeight / frame.clientHeight, false);
        });
        frame.addEventListener("lostpointercapture", () => {
            if (!drag) return;
            drag = null;
            draw(true);
        });
        frame.addEventListener("keydown", event => {
            const direction = {ArrowLeft: [-1, 0], ArrowRight: [1, 0], ArrowUp: [0, -1], ArrowDown: [0, 1]}[event.key];
            if (!direction) return;
            event.preventDefault();
            const step = event.shiftKey ? 16 : 1;
            const {left, top} = bounds();
            pan(left + step * direction[0], top + step * direction[1]);
        });

        form.addEventListener("submit", async event => {
            const action = event.submitter?.value;
            if (action === "cancel") {
                guideRequest?.abort();
                file.value = "";
                return;
            }
            const selected = file.files[0];
            if (action === "remove" || !selected) return;
            const confirmReview = action === "confirm" && !needsPreview && form.querySelector("[data-cover-review]");
            if (!confirmReview && action !== "preview" && !needsPreview) return;
            event.preventDefault();
            const body = new FormData(form);
            body.set("coverAction", confirmReview ? "confirm" : "preview");
            requestError.hidden = true;
            form.inert = true;
            try {
                const response = await fetch(form.action, {method: "POST", body});
                if (response.redirected) {
                    form.dispatchEvent(new CustomEvent("staff:form-clean", {bubbles: true}));
                    window.location.assign(response.url);
                    return;
                }
                const page = new DOMParser().parseFromString(await response.text(), "text/html");
                const replacement = page.querySelector("[data-cover-form]");
                if (!replacement) {
                    requestError.hidden = false;
                    return;
                }
                guideRequest?.abort();
                form.replaceWith(replacement);
                if (replacement.querySelector("[data-cover-controls]")) {
                    enhance(replacement, guide, selected);
                } else {
                    guide?.image.close();
                }
                (replacement.querySelector("[data-cover-save]") ??
                    replacement.querySelector("[role=alert]"))?.focus();
            } catch {
                requestError.hidden = false;
            } finally {
                form.inert = false;
            }
        });
        draw();
        if (retainedFile && !guide) loadGuide(false);
    }

    function boot() {
        document.querySelectorAll("[data-cover-form]").forEach(form => enhance(form));
    }

    boot();
    document.addEventListener("htmx:afterSwap", boot);
    document.addEventListener("htmx:historyRestore", boot);
})();
