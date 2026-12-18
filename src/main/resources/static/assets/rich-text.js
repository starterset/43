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

        if (!textarea || !shell || !toolbar || !editorHost) {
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

        let savedRange = null;

        const clearLinkError = () => {
            if (!linkError || !linkInput) {
                return;
            }
            linkError.textContent = "";
            linkError.hidden = true;
            linkInput.removeAttribute("aria-invalid");
        };

        const closeLinkDialog = (focusTarget) => {
            if (!linkDialog) {
                return;
            }
            clearLinkError();
            linkDialog.hidden = true;
            if (focusTarget === "editor") {
                quill.focus();
                if (savedRange) {
                    quill.setSelection(savedRange.index, savedRange.length, "silent");
                }
            } else if (focusTarget instanceof HTMLElement) {
                focusTarget.focus();
            }
        };

        const openLinkDialog = () => {
            if (!linkDialog || !linkInput) {
                return;
            }
            const range = quill.getSelection(true) ?? {index: Math.max(0, quill.getLength() - 1), length: 0};
            savedRange = range;
            const format = quill.getFormat(range);
            const existing = typeof format.link === "string" ? format.link : "";
            linkInput.value = existing;
            if (linkRemove) {
                linkRemove.hidden = !existing;
            }
            clearLinkError();
            linkDialog.hidden = false;
            linkInput.focus();
            linkInput.select();
        };

        const applyLink = () => {
            if (!linkInput) {
                return;
            }
            const validUrl = validateHttpUrl(linkInput.value);
            if (!validUrl) {
                if (linkError) {
                    linkError.textContent = container.dataset.invalidLinkMessage ?? "Invalid URL";
                    linkError.hidden = false;
                }
                linkInput.setAttribute("aria-invalid", "true");
                linkInput.focus();
                return;
            }
            const range = savedRange ?? {index: Math.max(0, quill.getLength() - 1), length: 0};
            if (range.length === 0) {
                const existingRange = findLinkRange(quill, range.index);
                if (existingRange) {
                    quill.formatText(existingRange.index, existingRange.length, "link", validUrl, "user");
                    savedRange = {index: existingRange.index + existingRange.length, length: 0};
                } else {
                    quill.insertText(range.index, validUrl, {link: validUrl}, "user");
                    savedRange = {index: range.index + validUrl.length, length: 0};
                }
            } else {
                quill.formatText(range.index, range.length, "link", validUrl, "user");
                savedRange = {index: range.index + range.length, length: 0};
            }
            updateToolbarState();
            closeLinkDialog("editor");
        };

        const removeLink = () => {
            const range = savedRange ?? quill.getSelection(true);
            if (range) {
                if (range.length > 0) {
                    quill.formatText(range.index, range.length, "link", false, "user");
                } else {
                    const existingRange = findLinkRange(quill, range.index);
                    if (existingRange) {
                        quill.formatText(existingRange.index, existingRange.length, "link", false, "user");
                    } else {
                        quill.format("link", false, "user");
                    }
                }
            }
            updateToolbarState();
            closeLinkDialog("editor");
        };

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

            const range = quill.getSelection(true) ?? {index: Math.max(0, quill.getLength() - 1), length: 0};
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

            updateToolbarState();
            quill.focus();
        });

        if (linkApply) {
            linkApply.addEventListener("click", applyLink);
        }
        if (linkRemove) {
            linkRemove.addEventListener("click", removeLink);
        }
        if (linkCancel) {
            linkCancel.addEventListener("click", () => {
                const linkButton = toolbar.querySelector('[data-rt-cmd="link"]');
                closeLinkDialog(linkButton ?? "editor");
            });
        }
        if (linkInput) {
            linkInput.addEventListener("keydown", (event) => {
                if (event.key === "Enter") {
                    event.preventDefault();
                    applyLink();
                } else if (event.key === "Escape") {
                    event.preventDefault();
                    const linkButton = toolbar.querySelector('[data-rt-cmd="link"]');
                    closeLinkDialog(linkButton ?? "editor");
                }
            });
        }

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
                    return Quill;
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

    document.addEventListener("htmx:afterSwap", boot);
    document.addEventListener("htmx:historyRestore", boot);
    if (document.readyState === "loading") {
        document.addEventListener("DOMContentLoaded", boot, {once: true});
    } else {
        boot();
    }
})();
