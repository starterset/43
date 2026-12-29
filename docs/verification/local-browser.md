# Local browser verification

Run rendered checks against the local app using [verify-browser.mjs](../../tools/verify-browser.mjs).

## Prerequisites

- JDK 25 (`JAVA_HOME` set to your JDK 25 installation).
- PostgreSQL running locally (`pg_isready -h localhost -p 5432`).
- Node.js with Playwright installed (set `PLAYWRIGHT_MODULE` if not in standard resolution or global `@playwright/cli`).
- Chromium (auto-detected from `$HOME/.cache/ms-playwright/chromium-*/chrome-linux64/chrome`, or set `CHROME_PATH`).

## Run with clean teardown

Run [verify-browser.sh](../../tools/verify-browser.sh) from the repository root. It checks `pg_isready`, fails fast if
`$BASE_URL` is already occupied, starts `bootRun --no-daemon` with logs tee'd to `/tmp/43-bootRun.log`, waits for
`/staff/login`, runs `node tools/verify-browser.mjs`, and tears down the server process group on exit:

```sh
bash tools/verify-browser.sh
```

For authenticated staff routes, export `STAFF_LOGIN` and `STAFF_PASSWORD` in your shell before running the script. Do
not hardcode passwords in scripts, commits, or docs. Optional overrides:

- `SKIP_BOOT_RUN=1` (reuse an already-running server)
- `BOOT_RUN_LOG` (default `/tmp/43-bootRun.log`)
- `BASE_URL` (default `http://127.0.0.1:8080`)
- `VERIFY_ROUTES` (comma-separated paths)
- `VERIFY_LOCALES` (default `hy,en,ru`)
- `VERIFY_VIEWPORTS` (default `1440x900,1280x800,390x844`)
- `VERIFY_JS_MODES` (default `on,off`)
- `CHROME_PATH`, `PLAYWRIGHT_MODULE`
