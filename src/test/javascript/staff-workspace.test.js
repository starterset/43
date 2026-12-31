import assert from "node:assert/strict";
import {readFileSync} from "node:fs";
import test from "node:test";
import vm from "node:vm";

const script = readFileSync(new URL("../../main/resources/static/assets/staff-workspace.js", import.meta.url), "utf8");

function createHarness({initiallyDirty = "false", withdrawalPending = "false"} = {}) {
    const listeners = new Map();
    const workspace = {};
    const navigations = [];

    class FakeElement {
        constructor({insideWorkspace = false, insideForm = false, dataset = {}, attributes = {}} = {}) {
            this.insideWorkspace = insideWorkspace;
            this.insideForm = insideForm;
            this.dataset = dataset;
            this.attributes = {...attributes};
            this.hidden = false;
        }

        closest(selector) {
            if (selector === "#staff-main" && this.insideWorkspace) {
                return workspace;
            }
            if (selector === "[data-language-switch]" && this.dataset.language) {
                return this;
            }
            if (selector === "[data-language-switch-save]" && this.dataset.languageSwitchSave !== undefined) {
                return this;
            }
            if (selector === "[data-language-switch-discard]" && this.dataset.languageSwitchDiscard !== undefined) {
                return this;
            }
            if (selector === "[data-language-switch-stay]" && this.dataset.languageSwitchStay !== undefined) {
                return this;
            }
            if (selector === "[data-edition-action=withdraw]" && this.dataset.editionAction === "withdraw") {
                return this;
            }
            if (selector === "[data-withdrawal-cancel]" && this.dataset.withdrawalCancel !== undefined) {
                return this;
            }
            if (selector === "[data-edition-auxiliary-control]" && this.dataset.editionAuxiliaryControl !== undefined) {
                return this;
            }
            return null;
        }

        matches() {
            return false;
        }

        removeAttribute(name) {
            delete this.attributes[name];
        }
    }

    class FakeForm extends FakeElement {
        constructor() {
            super({insideWorkspace: true, dataset: {initiallyDirty, withdrawalPending}});
            this.requestSubmitCount = 0;
            this.switchLanguage = {value: ""};
        }

        querySelector(selector) {
            return selector === "[name=switchToLanguage]" ? this.switchLanguage : null;
        }

        contains(element) {
            return element === this || element?.insideForm === true;
        }

        requestSubmit() {
            this.requestSubmitCount++;
        }
    }

    const link = new FakeElement({
        insideWorkspace: true,
        dataset: {language: "RU"},
        attributes: {target: "_blank", rel: "noopener"}
    });
    link.href = "/staff/editor/blog/example/article/RU";
    link.newTabLabel = {hidden: false};
    link.querySelector = selector => selector === "[data-language-switch-new-tab]" ? link.newTabLabel : null;

    const form = new FakeForm();
    const input = new FakeElement({insideWorkspace: true, insideForm: true});
    const auxiliaryControl = new FakeElement({insideWorkspace: true, dataset: {editionAuxiliaryControl: ""}});
    const dialog = {
        open: false,
        showModal() {
            this.open = true;
        },
        close() {
            this.open = false;
        }
    };
    const withdrawalDialog = {
        open: false,
        showModal() {
            this.open = true;
        },
        close() {
            this.open = false;
        }
    };
    const withdrawalCleanActions = {hidden: false};
    const withdrawalPendingActions = {hidden: true};
    const withdrawalCleanDescription = {hidden: false};
    const withdrawalPendingDescription = {hidden: true};
    const buttons = {
        save: new FakeElement({dataset: {languageSwitchSave: ""}}),
        discard: new FakeElement({dataset: {languageSwitchDiscard: ""}}),
        stay: new FakeElement({dataset: {languageSwitchStay: ""}}),
        withdraw: new FakeElement({dataset: {editionAction: "withdraw"}}),
        withdrawalCancel: new FakeElement({dataset: {withdrawalCancel: ""}})
    };
    const document = {
        body: {dataset: {unsavedChangesMessage: "Unsaved changes"}},
        readyState: "complete",
        addEventListener(type, listener) {
            const registered = listeners.get(type) ?? [];
            registered.push(listener);
            listeners.set(type, registered);
        },
        querySelector(selector) {
            if (selector === "[data-language-edition-form]") {
                return form;
            }
            if (selector === "[data-language-switch-dialog]") {
                return dialog;
            }
            if (selector === "[data-withdrawal-dialog]") {
                return withdrawalDialog;
            }
            if (selector === "[data-withdrawal-clean-actions]") {
                return withdrawalCleanActions;
            }
            if (selector === "[data-withdrawal-pending-actions]") {
                return withdrawalPendingActions;
            }
            if (selector === "[data-withdrawal-clean-description]") {
                return withdrawalCleanDescription;
            }
            if (selector === "[data-withdrawal-pending-description]") {
                return withdrawalPendingDescription;
            }
            return null;
        },
        querySelectorAll(selector) {
            return selector === "[data-language-switch]" ? [link] : [];
        }
    };
    const window = {
        location: {
            assign(path) {
                navigations.push(path);
            }
        },
        addEventListener(type, listener) {
            const registered = listeners.get(`window:${type}`) ?? [];
            registered.push(listener);
            listeners.set(`window:${type}`, registered);
        }
    };

    vm.runInNewContext(script, {document, window, Element: FakeElement, HTMLFormElement: FakeForm});

    function dispatch(type, target, detail = {}) {
        let prevented = false;
        for (const listener of listeners.get(type) ?? []) {
            listener({
                target,
                detail,
                defaultPrevented: false,
                preventDefault() {
                    prevented = true;
                }
            });
        }
        return prevented;
    }

    function dispatchWindow(type) {
        let prevented = false;
        const event = {
            preventDefault() {
                prevented = true;
            }
        };
        for (const listener of listeners.get(`window:${type}`) ?? []) {
            listener(event);
        }
        return {prevented, returnValue: event.returnValue};
    }

    return {
        auxiliaryControl, buttons, dialog, dispatch, dispatchWindow, form, input, link, navigations,
        withdrawalCleanActions, withdrawalCleanDescription, withdrawalDialog, withdrawalPendingActions,
        withdrawalPendingDescription
    };
}

test("enhances no-JavaScript language links and prompts only for dirty editions", () => {
    const harness = createHarness();
    assert.equal(harness.link.attributes.target, undefined);
    assert.equal(harness.link.newTabLabel.hidden, true);
    assert.equal(harness.dispatch("click", harness.link), false);

    harness.dispatch("input", harness.input);
    assert.equal(harness.dispatch("click", harness.link), true);
    assert.equal(harness.dialog.open, true);
});

test("saves pending changes before switching and keeps the requested language", () => {
    const harness = createHarness();
    harness.dispatch("input", harness.input);
    harness.dispatch("click", harness.link);
    harness.dispatch("click", harness.buttons.save);

    assert.equal(harness.form.switchLanguage.value, "RU");
    assert.equal(harness.form.requestSubmitCount, 1);
    assert.equal(harness.dialog.open, false);
    assert.deepEqual(harness.navigations, []);
    assert.equal(harness.dispatchWindow("beforeunload").prevented, true);
});

test("discards to the requested language or stays on the current edition", () => {
    const stay = createHarness();
    stay.dispatch("input", stay.input);
    stay.dispatch("click", stay.link);
    stay.dispatch("click", stay.buttons.stay);
    assert.equal(stay.dialog.open, false);
    assert.equal(stay.form.switchLanguage.value, "");
    assert.equal(stay.dispatchWindow("beforeunload").prevented, true);
    assert.deepEqual(stay.navigations, []);

    const discard = createHarness();
    discard.dispatch("input", discard.input);
    discard.dispatch("click", discard.link);
    discard.dispatch("click", discard.buttons.discard);
    assert.deepEqual(discard.navigations, [discard.link.href]);
    assert.equal(discard.dialog.open, false);
});

test("opens withdrawal confirmation with clean or pending choices and supports cancel", () => {
    const clean = createHarness();
    assert.equal(clean.dispatch("click", clean.buttons.withdraw), true);
    assert.equal(clean.withdrawalDialog.open, true);
    assert.equal(clean.withdrawalCleanActions.hidden, false);
    assert.equal(clean.withdrawalPendingActions.hidden, true);
    assert.equal(clean.withdrawalCleanDescription.hidden, false);
    assert.equal(clean.withdrawalPendingDescription.hidden, true);
    clean.dispatch("click", clean.buttons.withdrawalCancel);
    assert.equal(clean.withdrawalDialog.open, false);

    const pending = createHarness();
    pending.dispatch("input", pending.input);
    assert.equal(pending.dispatch("click", pending.buttons.withdraw), true);
    assert.equal(pending.withdrawalCleanActions.hidden, true);
    assert.equal(pending.withdrawalPendingActions.hidden, false);
    assert.equal(pending.withdrawalCleanDescription.hidden, true);
    assert.equal(pending.withdrawalPendingDescription.hidden, false);

    const redisplayed = createHarness({initiallyDirty: "true"});
    redisplayed.dispatch("click", redisplayed.buttons.withdraw);
    assert.equal(redisplayed.withdrawalCleanActions.hidden, true);
    assert.equal(redisplayed.withdrawalPendingActions.hidden, false);
});

test("keeps copy and read-only reference controls outside editor dirty tracking", () => {
    const harness = createHarness();
    harness.dispatch("input", harness.auxiliaryControl);
    harness.dispatch("change", harness.auxiliaryControl);
    assert.equal(harness.dispatchWindow("beforeunload").prevented, false);

    harness.dispatch("input", harness.input);
    assert.equal(harness.dispatchWindow("beforeunload").prevented, true);
});