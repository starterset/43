(() => {
    "use strict";

    let dirty = false;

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
        if (!isInWorkspace(element) || element.matches(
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
