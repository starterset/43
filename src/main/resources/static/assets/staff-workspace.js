(() => {
    "use strict";

    let dirty = false;
    let pendingLanguageLink = null;
    const languageEditionForm = document.querySelector("[data-language-edition-form]");
    const languageSwitchDialog = document.querySelector("[data-language-switch-dialog]");

    if (languageEditionForm?.dataset.initiallyDirty === "true") {
        dirty = true;
    }

    document.querySelectorAll("[data-language-switch]").forEach(link => {
        link.removeAttribute("target");
        link.removeAttribute("rel");
        const newTabLabel = link.querySelector("[data-language-switch-new-tab]");
        if (newTabLabel) {
            newTabLabel.hidden = true;
        }
    });

    function isInWorkspace(element) {
        return element instanceof Element && element.closest("#staff-main") !== null;
    }

    function isHtmxGallerySubmitter(submitter) {
        return submitter instanceof Element
            && submitter.closest("#inline-gallery") !== null
            && (submitter.hasAttribute("hx-post") || submitter.hasAttribute("data-hx-post"));
    }

    function isFormSubmission(element) {
        return element instanceof HTMLFormElement
            || (element instanceof Element && element.matches("button, input[type=submit], input[type=image]"));
    }

    function trackChanges(event) {
        const element = event.target;
        if (!isInWorkspace(element) || element.closest("[data-edition-auxiliary-control]") || element.matches(
            "button, input[type=button], input[type=submit], input[type=reset], input[type=hidden]"
        )) {
            return;
        }
        dirty = true;
    }

    document.addEventListener("input", trackChanges, true);
    document.addEventListener("change", trackChanges, true);
    document.addEventListener("staff:form-dirty", event => {
        if (isInWorkspace(event.target)) {
            dirty = true;
        }
    });
    document.addEventListener("staff:form-clean", event => {
        if (isInWorkspace(event.target)) {
            dirty = false;
        }
    });

    document.addEventListener("submit", event => {
        if (event.defaultPrevented) {
            return;
        }
        const form = event.target;
        if (!(form instanceof HTMLFormElement) || !isInWorkspace(form)
            || isHtmxGallerySubmitter(event.submitter)) {
            return;
        }
        dirty = false;
    });

    document.addEventListener("click", event => {
        if (!(event.target instanceof Element)) {
            return;
        }

        const languageLink = event.target.closest("[data-language-switch]");
        if (languageLink) {
            if (!dirty || !languageSwitchDialog || typeof languageSwitchDialog.showModal !== "function") {
                return;
            }
            event.preventDefault();
            pendingLanguageLink = languageLink;
            languageSwitchDialog.showModal();
            return;
        }

        const saveAndSwitch = event.target.closest("[data-language-switch-save]");
        if (saveAndSwitch) {
            event.preventDefault();
            const language = pendingLanguageLink?.dataset.language;
            const switchInput = languageEditionForm?.querySelector("[name=switchToLanguage]");
            if (language && switchInput && typeof languageEditionForm.requestSubmit === "function") {
                switchInput.value = language;
                languageSwitchDialog.close();
                pendingLanguageLink = null;
                languageEditionForm.requestSubmit();
            }
            return;
        }

        const discardAndSwitch = event.target.closest("[data-language-switch-discard]");
        if (discardAndSwitch) {
            event.preventDefault();
            const destination = pendingLanguageLink?.href;
            languageSwitchDialog.close();
            pendingLanguageLink = null;
            if (destination) {
                dirty = false;
                window.location.assign(destination);
            }
            return;
        }

        if (event.target.closest("[data-language-switch-stay]")) {
            event.preventDefault();
            const switchInput = languageEditionForm?.querySelector("[name=switchToLanguage]");
            if (switchInput) {
                switchInput.value = "";
            }
            languageSwitchDialog.close();
            pendingLanguageLink = null;
        }
    });

    document.addEventListener("htmx:confirm", event => {
        const {elt, target, issueRequest} = event.detail;
        if (!dirty || target?.id !== "staff-main" || isFormSubmission(elt)) {
            return;
        }

        event.preventDefault();
        if (window.confirm(document.body.dataset.unsavedChangesMessage) && typeof issueRequest === "function") {
            issueRequest(true);
        }
    });

    document.addEventListener("htmx:afterSettle", event => {
        if (event.detail.elt?.id === "staff-main" || event.detail.target?.id === "staff-main") {
            dirty = false;
        }
    });

    window.addEventListener("beforeunload", event => {
        if (!dirty) {
            return;
        }
        event.preventDefault();
        event.returnValue = "";
    });
})();
