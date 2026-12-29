#!/usr/bin/env node
import {execFileSync} from "node:child_process";
import fs from "node:fs";
import {createRequire} from "node:module";
import os from "node:os";
import path from "node:path";

const require = createRequire(import.meta.url);

const baseUrl = (process.env.BASE_URL || "http://127.0.0.1:8080").replace(/\/+$/, "");
const staffLogin = process.env.STAFF_LOGIN || "";
const staffPassword = process.env.STAFF_PASSWORD || "";

if (staffLogin && !staffPassword) {
    console.error("STAFF_PASSWORD must be set in the environment when STAFF_LOGIN is provided.");
    process.exit(1);
}
if (!staffLogin && staffPassword) {
    console.error("STAFF_LOGIN must be set in the environment when STAFF_PASSWORD is provided.");
    process.exit(1);
}

const defaultRoutes = staffLogin
    ? ["/staff", "/staff/editor/blog", "/staff/editor/tours", "/staff/editor/services", "/staff/editor/destinations"]
    : ["/", "/tours", "/services", "/blog"];

const routes = parseList(process.env.VERIFY_ROUTES, defaultRoutes);
const locales = parseList(process.env.VERIFY_LOCALES, ["hy", "en", "ru"]);
const viewports = parseList(process.env.VERIFY_VIEWPORTS, ["1440x900", "1280x800", "390x844"]).map(parseViewport);
const jsModes = parseList(process.env.VERIFY_JS_MODES, ["on", "off"]).map(parseJsMode);

function parseList(raw, fallback) {
    if (!raw || !raw.trim()) {
        return fallback;
    }
    return raw.split(",").map((item) => item.trim()).filter(Boolean);
}

function parseViewport(spec) {
    const match = /^(\d+)x(\d+)$/.exec(spec);
    if (!match) {
        console.error(`Invalid viewport "${spec}". Expected WxH (for example 1440x900).`);
        process.exit(1);
    }
    return {width: Number(match[1]), height: Number(match[2]), label: spec};
}

function parseJsMode(mode) {
    if (mode === "on") {
        return true;
    }
    if (mode === "off") {
        return false;
    }
    console.error(`Invalid JS mode "${mode}". Expected "on" or "off".`);
    process.exit(1);
}

function loadPlaywright() {
    const candidates = [];
    if (process.env.PLAYWRIGHT_MODULE) {
        candidates.push(process.env.PLAYWRIGHT_MODULE);
    }
    candidates.push("playwright");
    try {
        const globalRoot = execFileSync("npm", ["root", "-g"], {encoding: "utf8"}).trim();
        if (globalRoot) {
            candidates.push(path.join(globalRoot, "@playwright", "cli", "node_modules", "playwright"));
        }
    } catch {
        // Global npm root lookup is optional.
    }

    for (const candidate of candidates) {
        try {
            return require(candidate);
        } catch {
            // Try next candidate.
        }
    }
    console.error("Could not load Playwright. Set PLAYWRIGHT_MODULE to the installed playwright package path.");
    process.exit(1);
}

function findChromiumExecutable() {
    if (process.env.CHROME_PATH) {
        return process.env.CHROME_PATH;
    }
    const cacheDir = path.join(os.homedir(), ".cache", "ms-playwright");
    if (!fs.existsSync(cacheDir)) {
        return undefined;
    }
    const matches = fs.readdirSync(cacheDir)
        .filter((entry) => entry.startsWith("chromium-"))
        .sort()
        .reverse();
    for (const entry of matches) {
        const candidate = path.join(cacheDir, entry, "chrome-linux64", "chrome");
        if (fs.existsSync(candidate)) {
            return candidate;
        }
    }
    return undefined;
}

function withLang(route, locale) {
    const url = new URL(route, baseUrl);
    url.searchParams.set("lang", locale);
    return url.toString();
}

const {chromium} = loadPlaywright();
const executablePath = findChromiumExecutable();
const launchOptions = {headless: true, args: ["--no-sandbox"]};
if (executablePath) {
    launchOptions.executablePath = executablePath;
}

const failures = [];
let checks = 0;

const browser = await chromium.launch(launchOptions);
try {
    for (const locale of locales) {
        for (const javaScriptEnabled of jsModes) {
            const jsLabel = javaScriptEnabled ? "js-on" : "js-off";
            const context = await browser.newContext({
                viewport: viewports[0],
                locale,
                javaScriptEnabled,
            });
            try {
                const page = await context.newPage();
                const pageErrors = [];
                const consoleErrors = [];
                page.on("pageerror", (error) => pageErrors.push(error.message));
                page.on("console", (message) => {
                    if (message.type() === "error") {
                        consoleErrors.push(message.text());
                    }
                });

                if (staffLogin) {
                    const loginUrl = withLang("/staff/login", locale);
                    const loginResponse = await page.goto(loginUrl, {waitUntil: "domcontentloaded"});
                    if (!loginResponse || loginResponse.status() >= 400) {
                        failures.push(`[${locale}/${jsLabel}] login GET returned ${loginResponse ? loginResponse.status() : "no response"}`);
                        continue;
                    }
                    await page.locator("#staff-username").fill(staffLogin);
                    await page.locator("#staff-password").fill(staffPassword);
                    await Promise.all([
                        page.waitForLoadState("domcontentloaded"),
                        page.locator('form button[type="submit"]').click(),
                    ]);
                    const postLoginPath = new URL(page.url()).pathname;
                    if (postLoginPath === "/staff/login") {
                        failures.push(`[${locale}/${jsLabel}] sign-in did not leave /staff/login`);
                        continue;
                    }
                }

                for (const route of routes) {
                    for (const viewport of viewports) {
                        checks++;
                        pageErrors.length = 0;
                        consoleErrors.length = 0;
                        await page.setViewportSize({width: viewport.width, height: viewport.height});
                        const targetUrl = withLang(route, locale);
                        const response = await page.goto(targetUrl, {waitUntil: "domcontentloaded"});
                        const status = response ? response.status() : 0;
                        if (status === 0 || status >= 400) {
                            failures.push(`[${locale}/${jsLabel}/${viewport.label}] ${route}: HTTP ${status}`);
                            continue;
                        }
                        const overflow = await page.evaluate(() => ({
                            scrollWidth: document.documentElement.scrollWidth,
                            clientWidth: document.documentElement.clientWidth,
                        }));
                        if (overflow.scrollWidth > overflow.clientWidth) {
                            failures.push(
                                `[${locale}/${jsLabel}/${viewport.label}] ${route}: horizontal overflow (${overflow.scrollWidth} > ${overflow.clientWidth})`
                            );
                        }
                        if (pageErrors.length > 0) {
                            failures.push(`[${locale}/${jsLabel}/${viewport.label}] ${route}: pageerror: ${pageErrors.join("; ")}`);
                        }
                        if (consoleErrors.length > 0) {
                            failures.push(`[${locale}/${jsLabel}/${viewport.label}] ${route}: console.error: ${consoleErrors.join("; ")}`);
                        }
                    }
                }
            } finally {
                await context.close();
            }
        }
    }
} finally {
    await browser.close();
}

if (failures.length > 0) {
    console.error(`Browser verification failed (${failures.length} issue(s) across ${checks} check(s)):`);
    for (const failure of failures) {
        console.error(`  - ${failure}`);
    }
    process.exit(1);
}

console.log(`Browser verification passed (${checks} check(s), ${locales.length} locale(s), ${routes.length} route(s)).`);
