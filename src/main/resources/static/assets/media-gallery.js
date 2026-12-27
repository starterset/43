(() => {
    let previewFiles = [];
    let retryFiles = [];
    let retryFilesId = null;
    let renderedRetryId = null;
    let submission = null;

    function retryId(gallery) {
        return gallery?.querySelector('input[name="inlineImageRetryId"]')?.value || null;
    }

    function fileInput(gallery) {
        return gallery?.querySelector('input[type="file"][name="inlineImage"]');
    }

    function selectFiles(input, files) {
        if (!input) {
            return;
        }
        if (files.length === 0) {
            input.value = "";
            return;
        }
        try {
            const transfer = new DataTransfer();
            files.forEach(file => transfer.items.add(file));
            input.files = transfer.files;
        } catch {
            // The editor can reselect files when the browser cannot assign a FileList.
        }
    }

    function initializeRetryButton(gallery) {
        const button = gallery?.querySelector('[data-inline-upload-action="retry"]');
        if (!button || button.dataset.retryBlocked === "true") {
            return;
        }
        const delay = Number(button.dataset.retryDelay || 0);
        if (delay > 0) {
            button.disabled = true;
            window.setTimeout(() => {
                if (button.isConnected) {
                    button.disabled = false;
                }
            }, delay * 1000);
        }
    }

    document.addEventListener("click", event => {
        const button = event.target instanceof Element
            ? event.target.closest("[data-inline-upload-action]") : null;
        const gallery = button?.closest("#inline-gallery");
        const input = fileInput(gallery);
        if (!input) {
            return;
        }
        const action = button.dataset.inlineUploadAction;
        if (action === "confirm" && previewFiles.length > 0) {
            selectFiles(input, previewFiles);
        } else if (action === "retry" && retryFiles.length > 0 && retryFilesId === retryId(gallery)) {
            selectFiles(input, retryFiles);
        }
    }, true);

    document.addEventListener("htmx:beforeRequest", event => {
        const {elt, xhr} = event.detail;
        const action = elt.dataset.inlineUploadAction;
        const gallery = elt.closest("#inline-gallery");
        if (action && gallery) {
            const id = retryId(gallery);
            submission = {
                xhr,
                action,
                files: action === "cancel" ? [] : Array.from(fileInput(gallery)?.files || []),
                previews: previewFiles,
                retries: retryFilesId === id ? retryFiles : []
            };
        }
    });

    document.addEventListener("htmx:beforeSwap", event => {
        if (event.detail.target?.id === "staff-main") {
            releaseFiles();
        }
    });

    document.addEventListener("htmx:afterSwap", event => {
        const {elt: gallery, xhr} = event.detail;
        if (gallery.id !== "inline-gallery") {
            if (gallery.id === "staff-main" || gallery.querySelector?.("#inline-gallery")) {
                initialize();
            }
            return;
        }
        const request = submission?.xhr === xhr ? submission : null;
        if (request) {
            submission = null;
        }
        const id = retryId(gallery);
        const changedId = id !== renderedRetryId;
        renderedRetryId = id;
        const reset = gallery.querySelector("[data-inline-retry-reset]") !== null;
        const processed = request && gallery.hasAttribute("data-preview-prefix");
        if (changedId || reset) {
            retryFiles = [];
            retryFilesId = null;
        }
        if (request?.action === "cancel") {
            previewFiles = [];
        } else if (processed) {
            const pendingPreviews = [];
            const pendingRetries = [];
            const prefix = Number(gallery.dataset.previewPrefix);
            const keepRetries = !reset && id !== null && id === gallery.dataset.retryFilesId;
            for (const result of gallery.querySelectorAll("[data-inline-upload-result]")) {
                const status = result.dataset.inlineUploadStatus;
                const index = Number(result.dataset.inlineUploadPosition) - 1;
                if (status === "preview") {
                    const file = index < prefix ? request.previews[index] : request.files[index - prefix];
                    if (file) {
                        pendingPreviews.push(file);
                    }
                } else if (status === "unprocessed" && keepRetries) {
                    const file = request.action === "confirm" && index >= request.files.length
                        ? request.retries[index - request.files.length] : request.files[index - prefix];
                    if (file) {
                        pendingRetries.push(file);
                    }
                }
            }
            previewFiles = pendingPreviews;
            if (keepRetries) {
                retryFiles = pendingRetries;
                retryFilesId = id;
            }
        }
        if (processed || changedId || reset || request?.action === "cancel") {
            selectFiles(fileInput(gallery), []);
        }
        gallery.toggleAttribute("data-inline-preview-in-memory", previewFiles.length > 0);
        initializeRetryButton(gallery);
    });

    document.addEventListener("htmx:afterRequest", event => {
        if (submission?.xhr === event.detail.xhr) {
            submission = null;
        }
    });

    function releaseFiles() {
        previewFiles = [];
        retryFiles = [];
        retryFilesId = null;
        submission = null;
        const gallery = document.getElementById("inline-gallery");
        gallery?.removeAttribute("data-inline-preview-in-memory");
        selectFiles(fileInput(gallery), []);
    }

    window.addEventListener("pagehide", releaseFiles);
    document.addEventListener("htmx:beforeHistorySave", releaseFiles);

    function initialize() {
        const gallery = document.getElementById("inline-gallery");
        renderedRetryId = retryId(gallery);
        initializeRetryButton(gallery);
    }

    if (document.readyState === "loading") {
        document.addEventListener("DOMContentLoaded", initialize, {once: true});
    } else {
        initialize();
    }
})();
