(() => {
    const ALLOWED_FORMATS = [
        "bold",
        "italic",
        "underline",
        "header",
        "list",
        "blockquote",
        "link",
        "softbreak"
    ];

    const assetBase = document.currentScript.src;
    const scheduledFields = new WeakSet();
    let quillAssets;

    function registerQuillFormats(Quill) {
        const Parchment = Quill.import("parchment");
        const EmbedBlot = Parchment.EmbedBlot;

        class SoftBreakBlot extends EmbedBlot {
            static blotName = "softbreak";
            static tagName = "BR";
            static className = "ql-softbreak";

            static create() {
                return super.create();
            }

            static value() {
                return true;
            }

            html() {
                return "<br>";
            }
        }

        const BaseLink = Quill.import("formats/link");

        class SafeHttpLink extends BaseLink {
            static create(value) {
                const node = super.create(value);
                node.setAttribute("rel", "noopener noreferrer");
                node.removeAttribute("target");
                return node;
            }

            static sanitize(url) {
                return validateHttpUrl(url) ?? "about:blank";
            }
        }

        Quill.register(SoftBreakBlot, true);
        Quill.register(SafeHttpLink, true);
    }

    function validateHttpUrl(raw) {
        if (typeof raw !== "string") {
            return null;
        }
        const trimmed = raw.trim();
        if (!trimmed || /[\u0000-\u001F\u007F\s]/.test(trimmed)) {
            return null;
        }
        try {
            const parsed = new URL(trimmed);
            if (parsed.protocol !== "http:" && parsed.protocol !== "https:") {
                return null;
            }
            if (!parsed.hostname) {
                return null;
            }
            return trimmed;
        } catch {
            return null;
        }
    }

    function isBlankHtml(html) {
        if (!html) {
            return true;
        }
        const template = document.createElement("template");
        template.innerHTML = html;
        const text = template.content.textContent ?? "";
        return text.replace(/[\s\u00A0\u200B\uFEFF]/g, "").length === 0;
    }

    function exportHtml(quill) {
        const raw = quill.getSemanticHTML();
        const normalized = raw.replace(/((?:&nbsp;)*)&nbsp;/g, "$1 ");
        if (isBlankHtml(normalized)) {
            return "";
        }
        return normalized;
    }

    function insertSoftBreak(quill, range) {
        const target = range ?? quill.getSelection(true) ?? {index: Math.max(0, quill.getLength() - 1), length: 0};
        if (target.length > 0) {
            quill.deleteText(target.index, target.length, "user");
        }
        quill.insertEmbed(target.index, "softbreak", true, "user");
        quill.setSelection(target.index + 1, 0, "silent");
    }

    function findLinkRange(quill, index) {
        const [leaf] = quill.getLeaf(index);
        if (!leaf) {
            return null;
        }
        let blot = leaf;
        while (blot && blot !== quill.scroll) {
            if (blot.statics && blot.statics.blotName === "link") {
                return {index: quill.getIndex(blot), length: blot.length()};
            }
            blot = blot.parent;
        }
        return null;
    }

    function enhanceField(container, Quill) {
        const textarea = container.querySelector("[data-rich-text-source]");
        const shell = container.querySelector("[data-rich-text-shell]");
        const toolbar = container.querySelector("[data-rich-text-toolbar]");
        const editorHost = container.querySelector("[data-rich-text-editor]");
        const sourceHelp = container.querySelector("[data-rich-text-source-help]");
        const linkDialog = container.querySelector("[data-rich-text-link-dialog]");
        const linkInput = container.querySelector("[data-rich-text-link-input]");
        const linkError = container.querySelector("[data-rich-text-link-error]");
        const linkApply = container.querySelector("[data-rich-text-link-apply]");
        const linkRemove = container.querySelector("[data-rich-text-link-remove]");
        const linkCancel = container.querySelector("[data-rich-text-link-cancel]");

        if (!textarea || !shell || !toolbar || !editorHost
            || !linkDialog || !linkInput || !linkError || !linkApply || !linkRemove || !linkCancel) {
            return;
        }

        const Delta = Quill.import("delta");
        const quill = new Quill(editorHost, {
            theme: "snow",
            formats: ALLOWED_FORMATS,
            modules: {
                toolbar: false,
                clipboard: {
                    matchers: [
                        ["BR", (node) => {
                            const parent = node.parentNode;
                            if (parent && parent.childNodes.length === 1) {
                                return new Delta();
                            }
                            return new Delta().insert({softbreak: true});
                        }]
                    ]
                },
                keyboard: {
                    bindings: {
                        tab: false,
                        indent: false,
                        outdent: false,
                        "remove tab": false,
                        softbreak: {
                            key: "Enter",
                            shiftKey: true,
                            handler(range) {
                                insertSoftBreak(this.quill, range);
                                return false;
                            }
                        }
                    }
                }
            }
        });

        const initialHtml = textarea.value;
        if (initialHtml && !isBlankHtml(initialHtml)) {
            const delta = quill.clipboard.convert({html: initialHtml});
            quill.setContents(delta, "silent");
        }

        const buttons = Array.from(toolbar.querySelectorAll("[data-rt-cmd]"));
        buttons.forEach((button, index) => {
            button.tabIndex = index === 0 ? 0 : -1;
        });

        const updateToolbarState = () => {
            const range = quill.getSelection();
            const format = range ? quill.getFormat(range) : {};
            buttons.forEach((button) => {
                const cmd = button.dataset.rtCmd;
                const value = button.dataset.rtValue;
                let pressed = null;
                if (cmd === "bold" || cmd === "italic" || cmd === "underline" || cmd === "blockquote" || cmd === "link") {
                    pressed = Boolean(format[cmd]);
                } else if (cmd === "header") {
                    pressed = String(format.header ?? "") === value;
                } else if (cmd === "list") {
                    pressed = format.list === value;
                } else if (cmd === "paragraph") {
                    pressed = !format.header && !format.list && !format.blockquote;
                }
                if (pressed !== null) {
                    button.setAttribute("aria-pressed", pressed ? "true" : "false");
                }
            });
        };

        let linkSelection;

        const readSelection = () => {
            quill.focus({preventScroll: true});
            const range = quill.getSelection() ?? {index: Math.max(0, quill.getLength() - 1), length: 0};
            return {range, backward: window.getSelection().direction === "backward"};
        };

        const restoreSelectionDirection = (backward) => {
            const selection = window.getSelection();
            if (backward && selection.direction === "forward") {
                selection.setBaseAndExtent(selection.focusNode, selection.focusOffset,
                    selection.anchorNode, selection.anchorOffset);
            }
        };

        const revealCaret = () => {
            const selection = window.getSelection();
            if (!quill.root.contains(selection.focusNode)) {
                return;
            }
            const caretRange = document.createRange();
            caretRange.setStart(selection.focusNode, selection.focusOffset);
            const caret = caretRange.getClientRects()[0];
            if (!caret) {
                return;
            }
            const viewport = window.visualViewport;
            const viewportTop = viewport?.offsetTop ?? 0;
            const viewportBottom = viewportTop + (viewport?.height ?? window.innerHeight);
            const headerBottom = document.querySelector(".site-header")?.getBoundingClientRect().bottom ?? 0;
            const visibleTop = Math.max(viewportTop, headerBottom);
            if (caret.top < visibleTop) {
                window.scrollBy({top: caret.top - visibleTop, behavior: "instant"});
            } else if (caret.bottom > viewportBottom) {
                window.scrollBy({top: caret.bottom - viewportBottom, behavior: "instant"});
            }
        };

        const clearLinkError = () => {
            linkError.textContent = "";
            linkError.hidden = true;
            linkInput.removeAttribute("aria-invalid");
        };

        const closeLinkDialog = () => {
            const {range, backward} = linkSelection;
            clearLinkError();
            linkInput.value = "";
            linkDialog.close();
            quill.focus({preventScroll: true});
            quill.setSelection(range.index, range.length, "silent");
            restoreSelectionDirection(backward);
            updateToolbarState();
            revealCaret();
        };

        const openLinkDialog = () => {
            linkSelection = readSelection();
            const format = quill.getFormat(linkSelection.range);
            const existing = typeof format.link === "string" ? format.link : "";
            linkInput.value = existing;
            linkRemove.hidden = !existing;
            clearLinkError();
            linkDialog.showModal();
            linkInput.select();
        };

        const applyLink = () => {
            const validUrl = validateHttpUrl(linkInput.value);
            if (!validUrl) {
                linkError.textContent = container.dataset.invalidLinkMessage ?? "Invalid URL";
                linkError.hidden = false;
                linkInput.setAttribute("aria-invalid", "true");
                linkInput.focus();
                return;
            }
            const {range} = linkSelection;
            if (range.length === 0) {
                const existingRange = findLinkRange(quill, range.index);
                if (existingRange) {
                    quill.formatText(existingRange.index, existingRange.length, "link", validUrl, "user");
                } else {
                    quill.insertText(range.index, validUrl, {link: validUrl}, "user");
                    linkSelection.range = {index: range.index + validUrl.length, length: 0};
                }
            } else {
                quill.formatText(range.index, range.length, "link", validUrl, "user");
            }
            closeLinkDialog();
        };

        const removeLink = () => {
            const selection = linkSelection.range;
            const range = selection.length > 0 ? selection : findLinkRange(quill, selection.index);
            if (range) {
                quill.formatText(range.index, range.length, "link", false, "user");
            }
            closeLinkDialog();
        };

        toolbar.addEventListener("mousedown", (event) => {
            if (event.button === 0 && event.target.closest("[data-rt-cmd]")) {
                event.preventDefault();
            }
        });

        toolbar.addEventListener("keydown", (event) => {
            const currentIndex = buttons.indexOf(document.activeElement);
            if (currentIndex === -1) {
                return;
            }
            let nextIndex = null;
            if (event.key === "ArrowRight") {
                nextIndex = (currentIndex + 1) % buttons.length;
            } else if (event.key === "ArrowLeft") {
                nextIndex = (currentIndex - 1 + buttons.length) % buttons.length;
            } else if (event.key === "Home") {
                nextIndex = 0;
            } else if (event.key === "End") {
                nextIndex = buttons.length - 1;
            }
            if (nextIndex !== null) {
                event.preventDefault();
                buttons[currentIndex].tabIndex = -1;
                buttons[nextIndex].tabIndex = 0;
                buttons[nextIndex].focus();
            }
        });

        toolbar.addEventListener("click", (event) => {
            const button = event.target.closest("[data-rt-cmd]");
            if (!button || !toolbar.contains(button)) {
                return;
            }
            buttons.forEach((candidate) => {
                candidate.tabIndex = candidate === button ? 0 : -1;
            });
            const cmd = button.dataset.rtCmd;
            const value = button.dataset.rtValue;

            if (cmd === "link") {
                openLinkDialog();
                return;
            }

            const {range, backward} = readSelection();
            const format = quill.getFormat(range);

            if (cmd === "bold" || cmd === "italic" || cmd === "underline" || cmd === "blockquote") {
                quill.format(cmd, !format[cmd], "user");
            } else if (cmd === "paragraph") {
                quill.format("header", false, "user");
                quill.format("list", false, "user");
                quill.format("blockquote", false, "user");
            } else if (cmd === "header") {
                const level = Number(value);
                quill.format("header", format.header === level ? false : level, "user");
            } else if (cmd === "list") {
                quill.format("list", format.list === value ? false : value, "user");
            } else if (cmd === "softbreak") {
                insertSoftBreak(quill, range);
            } else if (cmd === "clean") {
                if (range.length > 0) {
                    quill.removeFormat(range.index, range.length, "user");
                } else {
                    quill.format("bold", false, "user");
                    quill.format("italic", false, "user");
                    quill.format("underline", false, "user");
                    quill.format("link", false, "user");
                    quill.format("header", false, "user");
                    quill.format("list", false, "user");
                    quill.format("blockquote", false, "user");
                }
            }

            restoreSelectionDirection(backward);
            updateToolbarState();
            revealCaret();
        });

        linkApply.addEventListener("click", applyLink);
        linkRemove.addEventListener("click", removeLink);
        linkCancel.addEventListener("click", closeLinkDialog);
        linkDialog.addEventListener("cancel", (event) => {
            event.preventDefault();
            closeLinkDialog();
        });
        linkInput.addEventListener("keydown", (event) => {
            if (event.key === "Enter") {
                event.preventDefault();
                applyLink();
            }
        });

        const editable = quill.root;
        editable.setAttribute("role", "textbox");
        editable.setAttribute("aria-multiline", "true");
        const labelId = container.dataset.labelId;
        if (labelId) {
            editable.setAttribute("aria-labelledby", labelId);
        }
        if (textarea.getAttribute("aria-invalid") === "true") {
            editable.setAttribute("aria-invalid", "true");
        }
        const describedBy = textarea.getAttribute("aria-describedby");
        if (describedBy && !describedBy.startsWith("editor-source-help-")) {
            editable.setAttribute("aria-describedby", describedBy);
        }

        quill.on("text-change", () => {
            textarea.value = exportHtml(quill);
            updateToolbarState();
        });
        quill.on("selection-change", updateToolbarState);

        updateToolbarState();
        document.getElementById(labelId)?.addEventListener("click", (event) => {
            event.preventDefault();
            quill.focus();
        });
        shell.hidden = false;
        textarea.hidden = true;
        if (sourceHelp) {
            sourceHelp.hidden = true;
        }
    }

    function loadAsset(element) {
        return new Promise((resolve, reject) => {
            element.addEventListener("load", resolve, {once: true});
            element.addEventListener("error", reject, {once: true});
            document.head.append(element);
        });
    }

    function loadQuill() {
        if (!quillAssets) {
            const stylesheet = document.createElement("link");
            stylesheet.rel = "stylesheet";
            stylesheet.href = new URL("quill.snow.css", assetBase);
            const script = document.createElement("script");
            script.src = new URL("quill.js", assetBase);
            quillAssets = Promise.all([loadAsset(stylesheet), loadAsset(script)])
                .then(() => {
                    const Quill = window.Quill;
                    registerQuillFormats(Quill);
                    return class TranslationEditor extends Quill {
                        // Quill formatting also focuses the editor while reading its selection.
                        #formatting = false;

                        format(name, value, source) {
                            this.#formatting = true;
                            try {
                                return super.format(name, value, source);
                            } finally {
                                this.#formatting = false;
                            }
                        }

                        focus(options) {
                            super.focus(this.#formatting ? {preventScroll: true} : options);
                        }
                    };
                })
                .catch(() => null);
        }
        return quillAssets;
    }

    async function boot() {
        if (!document.querySelector("[data-rich-text-field]")) {
            return;
        }
        const Quill = await loadQuill();
        if (!Quill) {
            return;
        }

        document.querySelectorAll("[data-rich-text-field]").forEach((container) => {
            if (scheduledFields.has(container)) {
                return;
            }
            scheduledFields.add(container);

            const enhance = () => {
                if (container.isConnected) {
                    try {
                        enhanceField(container, Quill);
                    } catch (error) {
                        console.warn("Rich-text enhancement failed", error);
                    }
                }
            };
            const textarea = container.querySelector("[data-rich-text-source]");
            if (textarea === document.activeElement) {
                textarea.addEventListener("blur", enhance, {once: true});
            } else {
                enhance();
            }
        });
    }

    document.addEventListener("htmx:beforeSwap", (event) => {
        const {target, xhr} = event.detail;
        if (target.id === "inline-gallery" && [409, 503].includes(xhr.status)) {
            event.detail.shouldSwap = true;
            event.detail.isError = false;
        }
    });

    document.addEventListener("htmx:afterSwap", (event) => {
        const {elt, xhr} = event.detail;
        if (elt.id === "inline-gallery" && (xhr.status < 400 || xhr.status === 503)) {
            const revision = elt.querySelector("input[name=revision]").value;
            elt.closest("form").parentElement.querySelectorAll("[data-gallery-transition-revision]")
                .forEach((field) => {
                    field.value = revision;
                });
        }
    });

    document.addEventListener("htmx:afterSettle", (event) => {
        const {elt} = event.detail;
        if (elt.id === "inline-gallery") {
            const hasFiles = elt.hasAttribute("data-inline-preview-in-memory")
                || (elt.querySelector("#inlineImages")?.files.length ?? 0) > 0;
            elt.querySelectorAll("[data-gallery-reselect]").forEach((reselect) => {
                reselect.hidden = hasFiles;
            });
        }
    });

    document.addEventListener("htmx:afterSwap", boot);
    document.addEventListener("htmx:historyRestore", boot);
    if (document.readyState === "loading") {
        document.addEventListener("DOMContentLoaded", boot, {once: true});
    } else {
        boot();
    }
})();
