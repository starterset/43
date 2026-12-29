# Staff redesign verification

## Slice S1 verification evidence

[Issue #49](https://github.com/starterset/43/issues/49) (with implementation tickets
[#50](https://github.com/starterset/43/issues/50), [#51](https://github.com/starterset/43/issues/51),
[#52](https://github.com/starterset/43/issues/52), [#53](https://github.com/starterset/43/issues/53) and
[#54](https://github.com/starterset/43/issues/54)) delivers Slice S1 of the
[staff redesign](../staff-ui-consistency-plan.md#slice-s1--unified-staff-shell-auth-shell-operate-css-layer--htmx-plumbing).

Implementation landed on `master` in commits `dbcc410` through `03489a9` (review fixes on top of `1df3dbf`).

### Automated and build checks (passed at `03489a9`)

- **Full Gradle verification:** On 2026-12-28, `bash ./gradlew testClasses test check` passed with JDK 25 and
  PostgreSQL 17 Testcontainers: 49 test suites, 971 tests, 0 failures, 0 errors, 0 skipped.
    - `StaffIntegrationTests`, `InquiryIntegrationTests`, `BlogControllerTests` and `ApplicationTests` verify:
        - Zero `.site-header`, `.site-tailor-link` or `.site-footer` on `/staff/login`, `/staff`,
          `/staff/agent/inquiries*` and `/staff/editor/*` across `hy`, `en` and `ru` (standard and `HX-Request: true`).
        - Role-aware flat sidebar visibility for agent-only, editor-only and dual-role accounts, 403 enforcement on
          unauthorized routes, `aria-current="page"` on index and nested routes, unique `<nav aria-label>` landmarks,
          explicit `"UI language"` switcher, `#staff-main`, `#staff-flash`, `.htmx-indicator`, and CSRF-protected
          `POST /staff/logout` redirecting to `/staff/login?logout`.
        - Standalone auth shell on `/staff/login` with `aria-describedby` and `aria-invalid` on both inputs on error,
          distinct logout and session-expiry messages, password visibility toggle markup and public site link.
        - Single-load markup for `rich-text.js`, `cover-crop.js`, `media-gallery.js` and `staff-workspace.js`, localized
          `data-unsaved-changes-message` attributes across `hy`, `en` and `ru`, and Operate CSS tokens in
          `src/main/resources/static/assets/tailwind.css` (removing utility-coupled `form.space-y-4`/`.space-y-2`,
          `.editor-nav-group h2` and duplicate `.editor-main .editor-stale`).
    - `MessageBundleTests` verifies key parity across `hy`, `en` and `ru`.
- **Deterministic asset build:** On 2026-12-28, two pinned `tailwindcss@4.3.5` minified builds of
  `src/main/frontend/tailwind.input.css` matched each other and `src/main/resources/static/assets/tailwind.css`
  byte-for-byte.
- **Documentation:** `docs/frontend/README.md` was updated in `03489a9` to reflect the dedicated authenticated staff
  shell and top-bar/drawer layout for F7.

### Browser checks and explicit acceptance

- Mobile `390px` auth/drawer/logout captures in `hy`, `en` and `ru` (JS on and off) were exercised during `#51`
  (`e53673b`) and removed from git in `03489a9`.
- A post-`03489a9` live browser rerun of the `390px` HY/EN/RU drawer sign-out flow and the client-side dual-role
  inquiry-queue → editor navigation guard / single-init walkthrough was **not** executed in this closure pass.
- On 2026-12-28, the maintainer explicitly accepted and closed Slice S1 (`#49`) based on the passed automated suite (971
  tests), deterministic Tailwind build parity and prior `#51` checks, waiving a separate post-`03489a9` browser
  rerun for S1 closure.
- Full HY/EN/RU rendered browser, keyboard and WCAG 2.2 AA verification across staff workflows remains required in
  Slice S7 and integrated F7 acceptance before F8.

## Slice S2 verification evidence

[Issue #55](https://github.com/starterset/43/issues/55) (with implementation tickets
[#56](https://github.com/starterset/43/issues/56), [#57](https://github.com/starterset/43/issues/57),
[#58](https://github.com/starterset/43/issues/58), [#59](https://github.com/starterset/43/issues/59) and
[#60](https://github.com/starterset/43/issues/60)) delivers Slice S2 of the
[staff redesign](../staff-ui-consistency-plan.md#slice-s2--shared-archetype-fragments-cover-decoupling--entity-workbench-unification).

Implementation landed on `master` in commits `f161b74` (`#56`), `3cebe9f` (`#57`), `3a80a82` (`#58`), `e2ad8ab` (`#59`),
`69cd2d0` (`#60`) and `dee863d` (`#55` code-review fixes).

### Automated and build checks (passed at `dee863d`)

- **Full Gradle verification:** On 2026-12-29, `bash ./gradlew testClasses test check` passed with JDK 25 and
  PostgreSQL 17 Testcontainers: 49 test suites, 991 tests, 0 failures, 0 errors, 0 skipped.
    - `BlogControllerTests`, `CatalogEditorControllerTests`, `DestinationEditorTests`, `ServiceEditorTests`,
      `SitePageStaffTests`, `CatalogCoverEditorTests`, `StaffIntegrationTests` and `MessageBundleTests` verify:
        - Shared archetype fragments (`staff/fragments.html`) and 2-column workbench with sticky `20–22rem` right rail
          across `blog-article`, `tour`, `service` and `destination` (region, country and subregion forms), omitting
          empty rails on creation, tag, tag-type and shared Contacts forms.
        - Unified breadcrumbs without self-links, localized human `<h1>` free of raw database keys, shared
          `LanguageEditionSummary` rail (`Not created`, `Draft`, `Published`, `Withdrawn` with non-color cues) on
          edition-backed entities only (absent on destinations and tags), and live tour sub-resource links and counts
          (`Rates`, `Options`, `Countries`).
        - Decoupled `.staff-form-footer` with Cancel, neutral plain-language cover copy (zero `Article cover`,
          `Հոդվածի շապիկ`, `MiB`, `ՄիԲ`, `МиБ` or `steps of 16` across `hy`, `en` and `ru`), progressive `<details>`
          crop disclosure, accessible `<canvas>` with polite `aria-live` readout, `aria-describedby` and `aria-invalid`,
          and destination cover parity on regions and countries (omitted on subregions).
        - Destructive-action grammar (`.btn-danger` and zero `.btn-primary` on delete confirmation;
          `.btn-danger-outline` on delete/remove triggers), `.staff-card` on rates and options, unified `#staff-main`
          HTMX target without per-template `hx-select`/`hx-target` overrides, unique `<nav aria-label>` landmarks
          (`Language editions`), explicit `type="submit"`, and `@media (width < 64rem)` / `overflow-wrap: break-word`
          CSS rules.
- **Deterministic asset build:** On 2026-12-29, two pinned `tailwindcss@4.3.5` minified builds of
  `src/main/frontend/tailwind.input.css` matched each other and `src/main/resources/static/assets/tailwind.css`
  byte-for-byte.

### Browser checks and closure status

- Pre-`dee863d` Playwright Chromium checks in `hy`, `en` and `ru` (JS on and off) ran during `#57`, `#58`, `#59` and
  `#60`. Ticket `#56` did not run authenticated browser verification due to missing local credentials.
- A post-`dee863d` live browser rerun across `hy`, `en` and `ru` at `1280px`, `1440px` and narrow stacked widths
  (confirming zero HY/RU rail clipping, crop `<details>` reveal / `aria-live` updates, and unsaved-changes / 409 input
  retention) was **not** executed after `dee863d`.
- Issue `#55` closed on 2026-12-29 via `dee863d` (`fix #55`) based on the passed 991-test suite, deterministic Tailwind
  build parity and pre-`dee863d` ticket browser checks. Full HY/EN/RU rendered browser, keyboard and WCAG 2.2 AA
  verification across staff workflows remains required in Slice S7 and integrated F7 acceptance before F8.
