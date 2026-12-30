import assert from "node:assert/strict";
import {readFileSync} from "node:fs";
import test from "node:test";
import vm from "node:vm";

const script = readFileSync(new URL("../../main/resources/static/assets/rich-text.js", import.meta.url), "utf8");

class FakeInput {
    constructor(name, value, dataset = {}) {
        this.name = name;
        this.value = value;
        this.dataset = dataset;
    }

    matches() {
        return false;
    }

    closest(selector) {
        return selector === "#inline-gallery" ? {} : null;
    }
}

function runCaptionInput(name, publicId, value) {
    const listeners = new Map();
    const input = new FakeInput(name, value);
    const preview = new FakeInput("", "Original", {imageId: publicId});
    const gallery = {querySelectorAll: selector => selector === "input[name]" ? [input] : []};
    const document = {
        currentScript: {src: "https://example.test/assets/rich-text.js"},
        querySelector: () => null,
        querySelectorAll: selector => selector === "[data-inline-preview-caption]" ? [preview] : [],
        getElementById: id => id === "inline-gallery" ? gallery : null,
        addEventListener(type, listener) {
            listeners.set(type, listener);
        }
    };

    vm.runInNewContext(script, {
        document,
        window: {},
        Node: {TEXT_NODE: 3},
        Element: class {
        },
        HTMLInputElement: FakeInput,
        HTMLFormElement: class {
        }
    });
    listeners.get("input")({target: input});
    return preview.value;
}

test("syncs rich-text caption previews using public UUID fields", () => {
    const publicId = "6c81e592-51ba-4c54-9eb3-88e784f3e758";

    assert.equal(runCaptionInput(`inlineCaptions[${publicId}]`, publicId, "Updated caption"), "Updated caption");
    assert.equal(runCaptionInput("inlineCaptions[42]", "42", "Must not sync"), "Original");
});

function runGallerySwap(editorReady) {
    const listeners = new Map();
    const button = {hidden: true};
    const source = {hidden: editorReady};
    const field = {
        querySelector: selector => selector === "[data-rich-text-source]" ? source : null
    };
    const form = {parentElement: {querySelectorAll: () => []}};
    const gallery = {
        id: "inline-gallery",
        querySelector: selector => selector === "input[name=revision]" ? {value: "2"} : null,
        querySelectorAll: selector => selector === "[data-inline-image-insert]" ? [button] : [],
        closest: selector => selector === "form" ? form : null
    };
    const document = {
        currentScript: {src: "https://example.test/assets/rich-text.js"},
        readyState: "complete",
        querySelector: () => null,
        querySelectorAll: selector => selector === "[data-rich-text-field]" ? [field] : [],
        getElementById: () => null,
        addEventListener(type, listener) {
            const registered = listeners.get(type) ?? [];
            registered.push(listener);
            listeners.set(type, registered);
        }
    };

    vm.runInNewContext(script, {
        document,
        window: {},
        Node: {TEXT_NODE: 3},
        Element: class {
        },
        HTMLInputElement: FakeInput,
        HTMLFormElement: class {
        }
    });
    for (const listener of listeners.get("htmx:afterSwap") ?? []) {
        listener({detail: {elt: gallery, xhr: {status: 200}}});
    }
    return button.hidden;
}

test("reveals new inline image insertion controls after gallery swaps in visual mode", () => {
    assert.equal(runGallerySwap(true), false);
    assert.equal(runGallerySwap(false), true);
});

class FakeElement {
    constructor(closestValues = {}) {
        this.closestValues = closestValues;
        this.dataset = {};
    }

    closest(selector) {
        return this.closestValues[selector] ?? null;
    }
}

function runItinerarySwapClick(value, selectionStart, selectionEnd, marker) {
    const listeners = new Map();
    const dispatchedEvents = [];
    const textarea = {
        value,
        selectionStart,
        selectionEnd,
        setRangeText(replacement, start, end, selectMode) {
            this.value = this.value.slice(0, start) + replacement + this.value.slice(end);
            this.selectionStart = selectMode === "end" ? start + replacement.length : start;
            this.selectionEnd = this.selectionStart;
        },
        dispatchEvent(event) {
            dispatchedEvents.push(event.type);
            return true;
        },
        focus() {
        }
    };
    const container = {
        querySelector: selector => selector === "[data-rich-text-source]" ? textarea : null
    };
    const button = new FakeElement({"[data-rich-text-field]": container});
    button.dataset.itinerarySwap = marker;
    const target = new FakeElement({"[data-itinerary-swap]": button});
    let prevented = false;
    const document = {
        currentScript: {src: "https://example.test/assets/rich-text.js"},
        readyState: "complete",
        querySelector: () => null,
        querySelectorAll: () => [],
        getElementById: () => null,
        addEventListener(type, listener) {
            const registered = listeners.get(type) ?? [];
            registered.push(listener);
            listeners.set(type, registered);
        }
    };

    vm.runInNewContext(script, {
        document,
        window: {},
        Node: {TEXT_NODE: 3},
        Element: FakeElement,
        HTMLInputElement: FakeInput,
        HTMLFormElement: class {
        },
        CustomEvent: class {
            constructor(type) {
                this.type = type;
            }
        },
        Event: class {
            constructor(type) {
                this.type = type;
            }
        }
    });
    for (const listener of listeners.get("click") ?? []) {
        listener({
            target,
            preventDefault() {
                prevented = true;
            }
        });
    }

    return {value: textarea.value, dispatchedEvents, prevented};
}

test("inserts itinerary swap markers over the textarea selection and marks the form dirty", () => {
    const marker = "[[forest-trail|Forest trail]]";
    const result = runItinerarySwapClick("Walk this trail", 5, 9, marker);

    assert.equal(result.value, `Walk ${marker} trail`);
    assert.deepEqual(result.dispatchedEvents, ["input", "staff:form-dirty"]);
    assert.equal(result.prevented, true);
});