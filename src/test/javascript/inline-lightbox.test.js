import assert from "node:assert/strict";
import {readFileSync} from "node:fs";
import test from "node:test";
import vm from "node:vm";

const script = readFileSync(new URL("../../main/resources/static/assets/inline-lightbox.js", import.meta.url), "utf8");

class FakeElement {
    constructor(name, tagName = "div") {
        this.name = name;
        this.tagName = tagName;
        this.listeners = new Map();
        this.matchesSelectors = [];
        this.attributes = new Map();
        this.dataset = {};
        this.hidden = false;
        this.textContent = "";
        this.value = "";
        this.href = "";
        this.src = "";
        this.alt = "";
        this.open = false;
        this.isConnected = true;
    }

    addEventListener(type, listener) {
        const listeners = this.listeners.get(type) ?? [];
        listeners.push(listener);
        this.listeners.set(type, listeners);
    }

    dispatch(type, details = {}) {
        const event = {
            type,
            target: this,
            preventDefault() {
                this.defaultPrevented = true;
            },
            ...details
        };
        for (const listener of this.listeners.get(type) ?? []) {
            listener(event);
        }
        return event;
    }

    closest(selector) {
        const selectors = selector.split(",").map(value => value.trim());
        return selectors.some(value => this.matchesSelectors.includes(value)) ? this : null;
    }

    matches(selector) {
        return this.matchesSelectors.includes(selector);
    }

    setAttribute(name, value) {
        this.attributes.set(name, String(value));
        if (name === "src") {
            this.src = String(value);
        }
    }

    removeAttribute(name) {
        this.attributes.delete(name);
        if (name === "src") {
            this.src = "";
        }
    }

    replaceWith(replacement) {
        this.parent.replaceImage(this, replacement);
    }

    focus() {}

    select() {}
}

class FakeFigure extends FakeElement {
    constructor() {
        super("figure", "figure");
        this.caption = new FakeElement("figcaption", "figcaption");
        this.image = new FakeElement("current-image", "img");
        this.image.parent = this;
    }

    querySelector(selector) {
        if (selector === "figcaption") {
            return this.caption;
        }
        return null;
    }

    replaceImage(previous, replacement) {
        assert.equal(this.image, previous);
        previous.isConnected = false;
        replacement.isConnected = true;
        replacement.parent = this;
        this.image = replacement;
    }
}

function makeGallery(ids, connection = undefined) {
    const sources = ids.map((id, index) => {
        const source = new FakeElement(`source-${id}`, "a");
        source.href = `https://example.test/media/${id}/inline/`;
        source.matchesSelectors = ["a[data-gallery-image]"];
        source.thumbnail = new FakeElement(`thumbnail-${id}`, "img");
        source.thumbnail.alt = `Image ${id}`;
        source.figure = new FakeFigure();
        source.figure.caption.textContent = `Caption ${index + 1}`;
        source.querySelector = selector => selector === "img" ? source.thumbnail : null;
        source.closest = selector => selector === "figure" ? source.figure : FakeElement.prototype.closest.call(source, selector);
        return source;
    });

    const gallery = new FakeElement("gallery");
    gallery.items = sources;
    gallery.querySelector = selector => selector === "[data-gallery-dialog]" ? dialog : null;
    gallery.querySelectorAll = selector => selector === "a[data-gallery-image]" ? sources : [];
    gallery.contains = element => sources.includes(element);

    const position = new FakeElement("position", "p");
    const imageError = new FakeElement("image-error", "p");
    imageError.hidden = true;
    const retry = new FakeElement("retry", "button");
    retry.hidden = true;
    retry.matchesSelectors = ["[data-gallery-retry]"];
    const controls = {
        close: new FakeElement("close", "button"),
        previous: new FakeElement("previous", "button"),
        next: new FakeElement("next", "button"),
        share: new FakeElement("share", "button"),
        shareStatus: new FakeElement("share-status", "p"),
        shareFallback: new FakeElement("share-fallback"),
        shareLink: new FakeElement("share-link", "input")
    };
    controls.close.matchesSelectors = ["[data-gallery-close]"];
    controls.previous.matchesSelectors = ["[data-gallery-previous]"];
    controls.next.matchesSelectors = ["[data-gallery-next]"];
    controls.shareStatus.dataset = {};

    const figure = new FakeFigure();
    const dialog = new FakeElement("dialog", "dialog");
    dialog.dataset.galleryPositionFormat = "{0} of {1}";
    dialog.open = false;
    dialog.showModal = () => {
        dialog.open = true;
    };
    dialog.close = () => {
        dialog.open = false;
        dialog.dispatch("close");
    };
    dialog.querySelector = selector => ({
        "[data-gallery-current-image]": figure.image,
        "[data-gallery-current-caption]": new FakeElement("caption", "figcaption"),
        "[data-gallery-position]": position,
        "[data-gallery-close]": controls.close,
        "[data-gallery-previous]": controls.previous,
        "[data-gallery-next]": controls.next,
        "[data-gallery-share]": controls.share,
        "[data-gallery-share-status]": controls.shareStatus,
        "[data-gallery-share-fallback]": controls.shareFallback,
        "[data-gallery-share-link]": controls.shareLink,
        "[data-gallery-image-error]": imageError,
        "[data-gallery-retry]": retry
    })[selector] ?? null;

    const location = {
        href: "https://example.test/services/1",
        get origin() {
            return new URL(this.href).origin;
        },
        get hash() {
            return new URL(this.href).hash;
        }
    };
    const history = {
        state: null,
        backCount: 0,
        pushState(state, _title, url) {
            this.state = state;
            location.href = String(url);
        },
        replaceState(state, _title, url) {
            this.state = state;
            location.href = String(url);
        },
        back() {
            this.backCount += 1;
        }
    };
    const window = {
        location,
        history,
        scrollY: 0,
        addEventListener() {},
        scrollTo() {}
    };
    const preloads = [];
    class FakeImage extends FakeElement {
        constructor() {
            super("preload", "img");
            preloads.push(this);
        }
    }
    const document = {
        title: "Gallery",
        querySelector: selector => selector === "[data-image-gallery]" ? gallery : null,
        createElement: tagName => new FakeElement(`created-${tagName}`, tagName)
    };

    vm.runInNewContext(script, {
        document,
        window,
        navigator: {connection},
        URL,
        Element: FakeElement,
        Image: FakeImage
    });

    return {
        gallery,
        dialog,
        sources,
        position,
        imageError,
        retry,
        close: controls.close,
        previous: controls.previous,
        next: controls.next,
        history,
        preloads,
        currentImage: () => figure.image,
        open(index = 0) {
            gallery.dispatch("click", {target: sources[index]});
        },
        click(control) {
            dialog.dispatch("click", {target: control});
        }
    };
}

test("keeps position and navigation available when every gallery image fails", () => {
    const gallery = makeGallery([101, 102, 103]);
    gallery.open();

    for (let index = 0; index < gallery.sources.length; index += 1) {
        gallery.currentImage().dispatch("error");
        assert.equal(gallery.imageError.hidden, false);
        assert.equal(gallery.retry.hidden, false);
        assert.equal(gallery.position.textContent, `${index + 1} of 3`);
        assert.equal(gallery.close.hidden, false);
        if (index < gallery.sources.length - 1) {
            assert.equal(gallery.next.hidden, false);
            gallery.click(gallery.next);
        }
    }
});

test("a late retry response cannot affect the image selected afterward", () => {
    const gallery = makeGallery([201, 202]);
    gallery.open();
    const originalRequest = gallery.currentImage();
    originalRequest.dispatch("error");

    gallery.click(gallery.retry);
    const retryRequest = gallery.currentImage();
    assert.notEqual(retryRequest, originalRequest);
    assert.equal(retryRequest.src, originalRequest.src);

    gallery.click(gallery.next);
    const selectedRequest = gallery.currentImage();
    retryRequest.dispatch("load");

    assert.equal(gallery.position.textContent, "2 of 2");
    assert.equal(gallery.currentImage(), selectedRequest);
    assert.equal(selectedRequest.src, gallery.sources[1].href);
    assert.equal(gallery.imageError.hidden, true);
    assert.equal(gallery.preloads.length, 0);
});

test("a successful retry restores the image and clears the localized error controls", () => {
    const gallery = makeGallery([211, 212]);
    gallery.open();
    gallery.currentImage().dispatch("error");

    gallery.click(gallery.retry);
    const retryRequest = gallery.currentImage();
    retryRequest.dispatch("load");

    assert.equal(retryRequest.hidden, false);
    assert.equal(gallery.imageError.hidden, true);
    assert.equal(gallery.retry.hidden, true);
    assert.equal(gallery.position.textContent, "1 of 2");
});

test("preloads only distinct wrapped neighbors at low priority after a successful load", () => {
    const gallery = makeGallery([301, 302, 303]);
    gallery.open();
    assert.equal(gallery.preloads.length, 0);

    gallery.currentImage().dispatch("load");
    assert.deepEqual(gallery.preloads.map(image => image.src), [
        gallery.sources[2].href,
        gallery.sources[1].href
    ]);
    assert.deepEqual(gallery.preloads.map(image => image.fetchPriority), ["low", "low"]);

    gallery.preloads[0].dispatch("error");
    assert.equal(gallery.imageError.hidden, true);
    assert.equal(gallery.position.textContent, "1 of 3");

    gallery.click(gallery.next);
    gallery.currentImage().dispatch("load");
    assert.equal(gallery.preloads.length, 3);
    gallery.click(gallery.next);
    gallery.currentImage().dispatch("load");
    assert.equal(gallery.preloads.length, 3);
    assert.equal(new Set(gallery.preloads.map(image => image.src)).size, 3);
});

test("does not duplicate the sole neighbor in a two-image gallery or preload a single image", () => {
    const pair = makeGallery([401, 402]);
    pair.open();
    pair.currentImage().dispatch("load");
    assert.deepEqual(pair.preloads.map(image => image.src), [pair.sources[1].href]);

    const single = makeGallery([403]);
    single.open();
    single.currentImage().dispatch("load");
    assert.equal(single.preloads.length, 0);
    assert.equal(single.previous.hidden, true);
    assert.equal(single.next.hidden, true);
});

test("wraps previous and next navigation around the gallery", () => {
    const gallery = makeGallery([451, 452, 453]);
    gallery.open();

    gallery.click(gallery.previous);
    assert.equal(gallery.position.textContent, "3 of 3");
    gallery.click(gallery.next);
    assert.equal(gallery.position.textContent, "1 of 3");
});

test("skips preloading on constrained connections but allows unknown connection quality", () => {
    for (const connection of [
        {effectiveType: "slow-2g"},
        {effectiveType: "2g"},
        {effectiveType: "3g"},
        {saveData: true}
    ]) {
        const gallery = makeGallery([501, 502, 503], connection);
        gallery.open();
        gallery.currentImage().dispatch("load");
        assert.equal(gallery.preloads.length, 0);
    }

    const unknown = makeGallery([504, 505, 506], {});
    unknown.open();
    unknown.currentImage().dispatch("load");
    assert.equal(unknown.preloads.length, 2);

    const unavailable = makeGallery([507, 508, 509]);
    unavailable.open();
    unavailable.currentImage().dispatch("load");
    assert.equal(unavailable.preloads.length, 2);
});