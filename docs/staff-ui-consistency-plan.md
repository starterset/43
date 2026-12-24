# Staff UI Layout & Consistency Plan

Actionable slice-by-slice implementation plan derived from the dual-agent `/impeccable critique` of all staff pages
(baseline score **14/40 — Poor**, 36 findings: 10 P0, 18 P1, 7 P2, 1 P3).

## Locked Design Decisions

- **Execution order (`1A`):** Foundation first — build the unified staff shell, Operate CSS token layer, and reusable
  Thymeleaf page-archetype fragments before migrating routes and redesigning complex workbenches.
- **UI language control (`2A`):** Place an explicit `"UI language: ՀԱՅ / EN / РУ"` control in the compact Staff Top
  Bar so interface language stays visibly distinct from content language tabs (`HY` / `EN` / `RU`).
- **Language editions:** Each tour, service, article or site page has one identity and up to three independent
  [language editions](../GLOSSARY.md#multilingual-content). Editors may start in any language and publish or
  withdraw each edition independently. Armenian remains the default interface language. No edition is required
  as a source for another. An English article may include advice for overseas visitors that its Armenian edition omits.
- **Shared facts:** Editions can differ in title, summary, body, itinerary prose, inline image placement, alt text
  and captions. Tour destinations, rates and options, service key and order, article date, contact channels and
  the owner's media library remain shared. Preserve required tour activity markers and shared publication checks.
- **Rollout scope (`3A`):** Full staff surface across the 26 original templates and new views, message bundles (`hy`,
  `en`, `ru`),
  compiled Tailwind assets, staff design documentation, and an automated `StaffLayoutContractTest` guardrail (using the
  already-declared `org.jsoup:jsoup` dependency; zero new dependencies).
- **Daily staff work:** Optimize for specialists who repeatedly edit content and handle inquiries. Keep the brand
  recognizable through color and typography. Favor compact, readable layouts and quick access to frequent actions.
- **Workflow scope:** Include dashboard counts, search, filters, publication readiness and shortcuts. Each needs an
  observable acceptance check in the slice that delivers it.
- **Shared layouts:** Reuse navigation, spacing and action placement. Show controls only when the record supports
  the action. Distinguish [independently authored content from localized names](../GLOSSARY.md#multilingual-content).
- **Data preservation:** Each slice owns the safety of the workflows it changes. Exercise unsaved input, validation
  failures and stale submissions with and without JavaScript before accepting that slice. S6 consolidates feedback
  and verifies coverage across workflows. Save only on explicit actions, including the save shortcut.
  Defer automatic draft saving.
- **Release:** S1–S7 are part of frontend F7. Record the integrated verification in the [delivery plan](PLAN.md)
  before starting F8.
- **External identifiers:** Complete the [external identifier milestone](PLAN.md#external-identifiers) before S1.
  Follow [ADR 0005](adr/0005-external-identifiers.md) for both public and staff workflows. Use stable UUIDv4
  references in place of database keys and keep intentional business keys. Lead with human titles. Provide
  `Copy reference` for the full public UUID and `Copy link` for the complete staff record URL. Support full UUID
  search without displaying long identifiers in headings. Opening a copied link still requires authorization.

## Constraints & Spec Alignment

- **Binding ADRs:** Complies with [ADR 0001](adr/0001-stack.md) (Spring MVC, Thymeleaf, HTMX, local compiled Tailwind,
  message bundles, CSRF, JUnit/Testcontainers) and [ADR 0003](adr/0003-staff-accounts.md) (role-gated editor, agent,
  and dual-role access, shared `/staff` landing page, creator attribution).
- **F7 spec update required in Slice S1:** [docs/frontend/README.md](frontend/README.md) currently specifies sharing
  the public dark header/footer with staff shells and keeping logout only on `/staff`. Slice S1 intentionally supersedes
  that rule for `/staff*` routes per decision `1A`/`2A`, updating [docs/frontend/README.md](frontend/README.md) and any
  affected MVC tests in the same slice so `bash ./gradlew testClasses test check` stays green.
- **No-JS & HTMX parity:** Every form, navigation link, delete confirmation, and language switch must remain usable
  without JavaScript and keep consistent HTMX targets.
- **Verification command:** Run `bash ./gradlew testClasses test check` after Java/template changes and verify
  deterministic Tailwind rebuild parity whenever `src/main/frontend/**` changes.

---

## Consistency Architecture (Target State)

1. **One Authenticated Shell (`templates/staff/layout.html`) + Auth Shell (`templates/staff/auth-layout.html`)**
    - On desktop the compact `52px` top bar contains the `43mghon Staff` link to `/staff`, `View site ↗`,
      `UI language: ՀԱՅ / EN / РУ`, signed-in username and CSRF-protected `Sign out` form.
    - Below `64rem`, keep the menu, brand and UI language visible. Move the username, View site and Sign out
      into the drawer. Keep the menu operable without scripts. Stack secondary sections below the main form.
    - Always-expanded role-aware desktop sidebar (`16rem`, `<dialog>`/drawer on `< 64rem`) with 4 flat sections:
      *Operations* (`Inquiry queue`), *Travel catalog* (`Destinations`, `Tours`, `Tags`), *Site content* (`Services`,
      `Blog`, `Site pages`), and *Matcher* (`Questionnaire`). Active item uses `aria-current="page"` and a calm tinted
      indicator with a `3px` Ember left bar and high-contrast light text on dark basalt.
    - Zero public marketing header or 5-column public footer on `/staff*`.
    - Centralized HTMX plumbing: `#staff-main` swap target, `#staff-flash` OOB status/error region, and a top-edge
      `.htmx-indicator` loading bar.

2. **Four Strict Page Archetypes (`templates/staff/fragments.html`)**
    - **Dashboard Hub** (`/staff`): Role-aware summary cards + live queue/draft counts.
    - **Resource Index** (`inquiry-queue`, `editions`, `destinations`, `tours`, `tags`, `services`, `blog`, `pages`):
      `:: pageHeader` + `:: filterBar` + `.staff-list` rows. Use `:: languageBadges` only for records with
      independent publication by language.
    - **Entity Workbench** (`blog-article`, `tour`, `service`, `destination`, `tag`, `tag-type`, `page-contacts`,
      `inquiry-detail`): `:: breadcrumbs` + human title `<h1>` + 2-column grid (`1fr` + `20–22rem` sticky
      rail). Choose applicable sections from `:: formFooter`, `:: languageRail`, `:: subResourceCard` and
      `:: recordDangerCard`. Omit an empty rail.
    - **Content / Config Workbench** (language editor, `questionnaire/editor`, `rates`, `options`):
      `:: breadcrumbs` + `:: languageTabs` / `:: sectionTabs` + `:: stickyActionBar` + carded items.

3. **Scoped Operate CSS Layer (`src/main/frontend/staff.css` imported by `src/main/frontend/tailwind.input.css`)**
    - Pair the dark basalt sidebar with a light neutral workspace and white editing surfaces. Use Ember accents
      sparingly for emphasis. Reserve red for destructive actions and errors.
    - Fixed sans-serif type scale under `.staff-shell` (`h1: 1.5rem/700`, `h2: 1.0625rem/700`, `body: 0.9375rem`,
      `meta: 0.8125rem`); no fluid display serifs in staff UI.
    - Explicit semantic classes only (`.staff-card`, `.staff-form-card`, `.staff-actions`, `.staff-alert-*`), removing
      fragile `form.space-y-4`/`form.space-y-2` auto-card selectors.
    - Unified control vocabulary (`0.5rem` radius; `999px` pills reserved for status badges): `.btn-primary` (max 1 per
      header/form bar), `.btn-secondary`, `.btn-ghost`, `.btn-danger` (solid red, final delete confirmation only),
      `.btn-danger-outline` (delete/remove/withdraw triggers), all 9 status badge tokens including `DECLINED`, complete
      `:disabled` states, `>= 3:1` WCAG 1.4.11 non-text borders, `>= 44px` tap targets, and one `:focus-visible` ring.

4. **Automated Guardrail (`StaffLayoutContractTest`)**
    - JUnit 5 + MockMvc + Jsoup assertions across all `/staff/**` routes in `hy`, `en`, and `ru`.

---

## Slice Roadmap & Dependencies

| Slice  | Goal                                                                               | Depends On           | Findings Covered                                                                |
|--------|------------------------------------------------------------------------------------|----------------------|---------------------------------------------------------------------------------|
| **S1** | Unified Staff Shell, Auth Shell, Operate CSS Layer & HTMX Plumbing                 | External identifiers | `F1, F3, F4, F15, F27*, F28*, F30*, F31, F33, F34*, F35*, F36*`                 |
| **S2** | Shared Archetype Fragments, Cover Decoupling & Entity Workbench Unification        | S1                   | `F2, F10, F11, F16*, F17*, F25*, F26, F27*, F28*, F29*, F30*, F32*, F34*, F36*` |
| **S3** | Multilingual writing and inline media                                              | S2                   | `F8, F9, F12*, F19, F21, F23, F24*, F32*, F35*, F36*`                           |
| **S4** | Scannable Resource Indexes, Operational Hub (`/staff`) & Inquiry Queue/Detail      | S1, S2               | `F13, F14, F16*, F17*, F25*, F27*, F29*, F30*`                                  |
| **S5** | Questionnaire Builder Simplification (`questionnaire/editor*`)                     | S1, S2               | `F18, F20, F22*, F28*, F30*, F36*`                                              |
| **S6** | System Feedback (`#staff-flash`), Safety Guards, Shortcuts & Stale-Edit Recovery   | S1–S5                | `F5, F6, F7, F12*, F22*, F24*`                                                  |
| **S7** | Accessibility/i18n Verification, `DESIGN.md` & `StaffLayoutContractTest` Guardrail | S1–S6                | Full verification of `F1–F36` (`F28, F31–F36`)                                  |

An asterisk marks a finding shared across slices. In addition to the findings listed above, apply the unsaved
changes check (finding F7) in every affected slice from S1 through S5. S6 verifies the combined behavior.

---

## Detailed Slice Specifications

### Slice S1 — Unified Staff Shell, Auth Shell, Operate CSS Layer & HTMX Plumbing

**Objective:** Eliminate public marketing chrome from all `/staff*` routes, restore persistent sidebar navigation on
agent pages, establish the Operate CSS layer, and ship the explicit `"UI language: ՀԱՅ / EN / РУ"` top-bar control.

**Planned Files:**

- Create: `src/main/resources/templates/staff/layout.html`
- Create: `src/main/resources/templates/staff/auth-layout.html`
- Create: `src/main/resources/static/assets/staff-workspace.js` for shared navigation safeguards. Load it once
  in the authenticated layout and extend it as workflows change.
- Create: `src/main/frontend/staff.css`
- Modify: `src/main/frontend/tailwind.input.css` (import `staff.css`; remove utility-coupled `form.space-y-4`/
  `.space-y-2`
  auto-card rules, orphaned `.editor-nav-group h2`, and duplicate `.editor-main .editor-stale`) + regenerate
  `src/main/resources/static/assets/tailwind.css`
- Modify: `src/main/resources/templates/editor/layout.html` (delegate to `staff/layout.html` or migrate callers
  directly)
- Modify: `src/main/resources/templates/staff-login.html`, `staff.html`, `inquiry-queue.html`, `inquiry-detail.html`
- Modify: `src/main/java/am/mghon/_43/staff/StaffSecurity.java` and logout integration tests
- Modify: `src/main/resources/messages*.properties` (HY, EN, RU keys for top bar, `"UI language"`, `View site`, drawer
  toggle)
- Modify: `docs/frontend/README.md` (update F7 staff-shell specification) and affected staff shell MVC tests

**Work Items:**

- Build `staff/layout.html` with the responsive top bar and account controls defined above. Omit `publicFooter`.
- Protect unsaved changes when navigation would replace an edited form. Preserve targeted gallery updates,
  including pending captions and 409 responses, without prompting on requests that keep the form intact.
- Build flat always-expanded role-aware desktop sidebar (`16rem`, collapsible drawer `< 64rem`) with
  `aria-current="page"`, calm active indicator, and consistent HTMX swap target (`#staff-main` + OOB `#staff-flash` +
  `.htmx-indicator`).
- Build `staff/auth-layout.html` for `/staff/login`; bind `aria-describedby="staff-login-error"` and `aria-invalid` to
  both username and password. Add a password visibility toggle and distinct logout and session-expiry messages.
  After successful sign-out, return to `/staff/login` with a localized confirmation and a separate public site link.
- Define Operate CSS tokens in `staff.css`: fixed sans-serif type scale, explicit `.staff-card`/`.staff-form-card`,
  `.btn-primary`/`.btn-secondary`/`.btn-ghost`/`.btn-danger`/`.btn-danger-outline`, all 9 status badge styles including
  `[data-status="DECLINED"]`, `>= 3:1` borders (`F33`), `:disabled` states (`F34`), and unified `:focus-visible`
  (`F35`).

**Acceptance Criteria:**

- Zero `/staff*` routes render `.site-header`, `.site-tailor-link`, or `.site-footer`.
- Agent-only, editor-only, and dual-role accounts see only permitted sidebar groups across `/staff`,
  `/staff/agent/inquiries*`, and `/staff/editor/*`, with Sign out and `"UI language"` available everywhere.
- Zero duplicate `<nav>` landmark accessible names (`F31`); all active sidebar links emit `aria-current="page"`.
- Navigate from the inquiry queue to an editor as dual-role staff. Check that editor assets initialize once and
  that navigation guards protect pending edits without interrupting gallery actions or form submissions.
- At 390px in HY, EN and RU, verify the menu, brand and UI language fit. Sign out from the drawer with and
  without JavaScript. Verify the confirmation appears after logout and is absent on an ordinary login visit.
- Two pinned Tailwind builds match byte-for-byte; `bash ./gradlew testClasses test check` passes.

---

### Slice S2 — Shared Archetype Fragments, Cover Decoupling & Entity Workbench Unification

**Objective:** Promote `blog-article.html`'s 2-column workbench + sticky right rail into reusable Thymeleaf fragments
and migrate every entity edit page (`tour`, `service`, `destination`, `tag`, `tag-type`, `page-contacts`, `rates`,
`options`, `tour-countries`, `delete-confirmation`) onto one predictable geometry and destructive-action grammar.

**Planned Files:**

- Create: `src/main/resources/templates/staff/fragments.html`
- Modify: `src/main/resources/templates/editor/cover.html`, `blog-article.html`, `tour.html`, `service.html`,
  `destination.html`, `tag.html`, `tag-type.html`, `page-contacts.html`, `tour-countries.html`, `rates.html`,
  `options.html`, `delete-confirmation.html`
- Modify: relevant editor controllers (expose localized human titles, publication status by language, and sub-resource
  counts for `tour`, `service`, `destination`)
- Modify: `src/main/resources/static/assets/cover-crop.js` (polite `aria-live` readout on crop move/zoom; collapse
  pixel coords until file selected)
- Modify: `src/main/resources/messages*.properties` (replace `editor.blog.cover.*` with neutral `"Cover image"` keys,
  plain upload limits without `MiB`/`steps of 16`, concise language guidance, fix `service.html` nav label)
- Modify: `src/main/frontend/staff.css` + regenerate `tailwind.css`

**Work Items:**

- Create reusable fragments in `staff/fragments.html`: `pageHeader`, `breadcrumbs`, `flashBanner`, `filterBar`,
  `languageBadges`, `languageRail`, `subResourceCard`, `recordDangerCard`, `formFooter`.
- Fix HY/RU right-rail overflow (`F29`): widen sticky rail to `20–22rem`, stack or wrap status chips cleanly with
  localized labels (`Not created` / `Draft` / `Published` / `Withdrawn`), and replace global `overflow-wrap: anywhere`
  with `overflow-wrap: break-word` (keeping `anywhere` only for URLs/codes).
- Use the same [publication labels](../GLOSSARY.md#multilingual-content) and distinct indicators in rails,
  language tabs and list badges. `Not created` means no content has been saved in that language. Never rely on color
  alone.
- Decouple parent `Save changes` from `editor/cover.html` into `.staff-form-footer`; move pixel coordinate inputs
  inside a `<details>` revealed after selecting a file; align `destination.html` cover upload with the shared control;
  move `touch-action: none` from inline `style=` to CSS; ensure crop range slider has `min-block-size: 2.75rem`
  (`44px`); add ARIA role + `aria-live` to `<canvas>`; switch `aria-errormessage` → `aria-describedby` + `aria-invalid`.
- Migrate `tour.html`, `service.html`, `destination.html`, `tag.html`, `tag-type.html`, `page-contacts.html`,
  `tour-countries.html`, `rates.html`, and `options.html`:
    - Unified breadcrumb bar, human localized `<h1>` without a database key and consistent Cancel on sub-forms.
    - Show HY/EN/RU publication status in the rail for articles, tours and services. Include tour sub-resource
      links and counts (`Rates`, `Options`, `Countries`), creator metadata and deletion controls where applicable.
    - Keep destination and tag names together in one form. Use the destination rail for hierarchy and record actions.
      Only regions and countries have a cover upload.
    - Replace legacy `border-basalt/20` cards in `rates.html`/`options.html` with `.staff-card`; remove
      `hx-select="main"`
      override in `rates.html`; fix `service.html` `aria-label` and remove unlabeled `<nav>` in `tag.html`.
- Update `delete-confirmation.html` to use `.btn-danger` (solid crimson) for final irreversible deletion and
  `.btn-secondary` for Cancel/Withdraw.
- Add explicit `type="submit"` to all submit `<button>` elements in touched templates.

**Acceptance Criteria:**

- Tour, article, service and destination editors share desktop columns and rail alignment when a rail is present.
  Check region, country and subregion forms separately. Neither destinations nor tags display publication states.
- Zero occurrences of `"Article cover"` / `Հոդվածի շապիկ` on Tours or Services; zero `style=` attributes in
  `cover.html`.
- Armenian (`hy`) and Russian (`ru`) language rail rows render full titles without clipping at `1280px` and `1440px`.
- Delete confirmation uses `.btn-danger`, never `.btn-primary`.

---

### Slice S3 — Multilingual writing and inline media

**Objective:** Let editors write, illustrate and publish each language edition independently.

**Planned Files:**

- Rename the existing `src/main/resources/templates/editor/translation.html` to reflect the language edition model.
- Apply the [staff route specification](PRD.md#staff-routes) to controllers, links, forms, redirects, media
  actions and tests together. Align the [contract](CONTRACT.md#publication-and-editing) and message bundles
  with the language edition terminology. The edition rename leaves public route structure unchanged. The
  external identifier requirement also applies to public route parameters.
- Refactor remaining domain types, repositories and references with IDE refactoring tools. Use the language
  edition schema and JPA mappings delivered in the [fresh baseline](CONTRACT.md#database-baseline).
- Modify: language editing controllers, editorial services and integration tests for tours, services, articles and
  site pages. Supply titles, sibling publication states and readiness items. Implement atomic `Save & Publish`.
- Modify: `src/main/resources/static/assets/rich-text.js`, `src/main/resources/static/assets/media-gallery.js`
- Modify: `src/main/frontend/staff.css`, `src/main/frontend/tailwind.input.css` (unify Quill/toolbar tokens & focus
  ring)
    + regenerate `tailwind.css`
- Modify: `src/main/resources/messages*.properties` (HY, EN, RU)

**Work Items:**

- Use `Language edition` in the domain model and concise localized labels such as `Languages`, `Edit English`
  and `Create Armenian edition` in the interface. Remove legacy staff URL aliases when the new routes land.
- Use `/article/{language}` under a blog article and `/editions/{language}` under a tour, service or fixed page.
  Identify the parent by its public UUID or fixed page key. The URL needs no separate edition ID.
  Apply the same paths to publish, withdraw, gallery actions, image replacement and blog inline uploads.
  Keep shared cover and contact settings on their existing routes.
- When creating a missing edition, default to `Start empty`. Offer `Copy from another language` for any saved
  edition of the same record. Show the source language and its Draft, Published or Withdrawn status. Prefill
  an editable form. Only `Save draft` creates the edition. Never overwrite an existing edition, even if another
  editor created it while the form was open. Later edits and publication changes remain independent.
- Copy text, formatting, shared image placements and tour activity identifiers. Keep activity labels editable.
  Preserve any alt text and captions already supplied in the target language. Leave missing values blank.
  Require target-language alt text for each placed inline image at publication.
- Offer a collapsed read-only reference panel with a language selector. On mobile, open a separate reference
  view while preserving the unfinished form. Reading an edition never copies or saves its content.
- Add `staff/fragments :: breadcrumbs`, include entity human title in `<h1>` and `<title>`, and add a segmented **HY /
  EN / RU** tab bar with live status dots right below the header (`F9`).
- Group actions in a sticky bar. The first save in a language must be `Save draft`. After that, offer
  `Save draft` or `Save & Publish` for drafts. Withdrawn content can be saved privately or republished with edits.
  For published content use `Save live changes` and keep the immediate public effect visible.
- Confirm withdrawal (`F12`). With pending edits offer `Withdraw and keep editing`, `Discard changes and withdraw`
  and `Cancel`. The first choice withdraws the saved content and redisplays the pending input for private editing.
  Discard only after successful withdrawal. Cancel leaves the content public and the input intact.
- Submit the complete form for `Save & Publish` (`F8`). Under the parent lock, check the revision and validate
  the submitted copy, media metadata, pending captions and publication requirements. Save and publish in one
  transaction following the [publication lifecycle](CONTRACT.md#publication-and-editing). On failure, commit
  nothing and redisplay the input with localized errors or conflict choices.
- When switching content languages with pending changes, offer `Save and switch`, `Discard and switch` and
  `Stay`. Explain the immediate public effect of saving published copy. Navigate after a successful save or
  explicit discard only. Without JavaScript, label links to other languages as opening in a new tab.
- Add a compact **Publication Readiness** checklist (required fields, cover/inline alt text, tour country assignment)
  and style inline alt warnings with `.staff-alert-warning` (`F23`).
- Group the 12 rich-text toolbar buttons into visual clusters with clear icons (replacing cryptic `×`/`URL`), hide raw
  `<p>[image:UUID]</p>` HTML instructions when Quill WYSIWYG is active, fix `.rich-text-btn.focus-ring` specificity
  clash
  and Quill editor focus ring (`F21`, `F35`), and add quick-insert chips for configured Tour swap `activityKey`s beside
  the itinerary field.
- Rebuild `#inline-gallery` (`F19`):
    - Distinct `.gallery-item-card` cards (thumbnail left, metadata/alt/caption stack center, action controls right).
    - Move "Add photos" upload panel to the top of the gallery; scope replacement inline inside each photo card instead
      of
      a detached top `#bodyReplacementFile`.
    - Show 48×48 thumbnails alongside caption conflict alerts (`F23`), keep single canonical caption editing, fix
      duplicate
      `id="gallery-duplicate"` (`id="'gallery-duplicate-' + ${iter.index}"`), and concatenate help + error IDs in
      `aria-describedby` (`F32`).
    - Add explicit `type="submit"` on all submit buttons (`F36`).

**Acceptance Criteria:**

- Create editions on the fresh baseline. Exercise editing, publication, withdrawal and nested media actions
  using the parent reference and language. Verify that legacy paths no longer serve or mutate records.
- Create one edition from an empty form and test copying from each saved status. Cancel before saving and verify
  no edition was created. Save a copy as a draft, then edit or withdraw the source and verify the draft is unchanged.
  Check concurrent creation preserves the winning edition and the other editor's input.
- Copy an itinerary containing a swap and an inline image. Verify that the swap still works after changing its
  label. Check both existing and missing target-language image metadata. Opening and closing a reference on
  desktop and mobile must preserve pending text and captions.
- Switching HY ↔ EN ↔ RU takes one click with no pending edits. Exercise all three choices with pending copy and
  captions. A failed save keeps the editor in the current language. Without JavaScript the original tab retains
  its inputs when another language opens.
- Start an article in Russian with no other language present. Save a draft first, then publish. Add a longer
  English article with an extra section. Verify that editing or withdrawing either leaves the other's text and
  publication status unchanged. Test all three withdrawal choices with pending captions and with scripts disabled.
- Readiness distinguishes blocking errors such as missing alt text for a placed inline image from advisory
  warnings such as missing detail-cover alt text. Verify both against the server's publication rules.
- With and without scripts, publish a draft with changed copy and, where supported, pending captions. Verify the
  submitted version becomes public. Repeat with invalid fields and a stale revision. Neither failure may change
  stored content or publication state. Confirm that saving published copy updates the site immediately and that
  withdrawal requires confirmation.
- Zero duplicate DOM IDs when multiple duplicate uploads occur; rich-text editor still loads Quill once per document
  with full no-JS textarea fallback and canonical marker validation preserved per [CONTRACT.md](CONTRACT.md).

---

### Slice S4 — Scannable Resource Indexes, Operational Hub (`/staff`) & Inquiry Queue/Detail

**Objective:** Make every list view immediately scannable, searchable/filterable, and multilingual-status aware, and
turn
`/staff` and `/staff/agent/inquiries*` into crisp operational tools.

**Planned Files:**

- Modify: `src/main/resources/templates/staff.html`
- Create: `src/main/resources/templates/editor/editions.html` and the editor-only list handler, read queries
  and tests for the [combined edition list](PRD.md#staff-workflows).
- Modify: `src/main/resources/templates/inquiry-queue.html`, `inquiry-detail.html`
- Modify: `src/main/resources/templates/editor/destinations.html`, `tours.html`, `tags.html`, `services.html`,
  `blog.html`, `pages.html`
- Modify: staff landing, inquiry, and editor list controllers/read queries (add localized titles + HY/EN/RU status maps
  for list rows, optional query/status/assignee filter params, and `/staff` summary counts)
- Modify: `src/main/resources/messages*.properties` (HY, EN, RU)
- Modify: `src/main/frontend/staff.css` + regenerate `tailwind.css`

**Work Items:**

- Show role-specific counts above the links on `/staff`. Each card opens the corresponding filtered list.
  Dual-role staff see both groups.
    - Agents see `Unassigned inquiries`, `My open inquiries` and `All open inquiries`.
    - Editors see `Draft`, `Withdrawn` and `Published` counts across tours, services, articles and site pages.
      Count each saved language edition separately. Do not count missing languages as unfinished work.
- Open `/staff/editor/editions` from each editorial card with its status selected. Show one row per saved
  edition with its own title, content type, language and status. Link directly to the corresponding S3 editor.
  Combine content type, language and publication status filters. Calculate counts across all matching pages.
- Paginate frequently used lists on the server, including the queue and combined edition list. Use consistent
  ordering across pages. Default to 25 rows and offer 25, 50 or 100. Use comfortable spacing by default.
  On desktop, offer compact spacing while retaining 44px targets and visible keyboard focus.
- Keep the search term, filters, ordering, page size and page when returning from an editor or detail view. Restore the
  previous scroll position where possible, including on browser Back.
- Upgrade `inquiry-queue.html` and `inquiry-detail.html`:
    - Default to `Open` (Queued, Claimed or Contacted), oldest first, across all agents. Offer each individual
      status, including Booked and Declined, plus `All retained`. Assignee filters are `All`, `Unassigned` and `Mine`.
    - Search external inquiry reference, destination and frozen tour or service titles. Exclude traveler contact
      details (`F14`).
    - Render styled `DECLINED` badge (`F13`) and localized human-readable timestamps with full UTC in `<time title>`
      (`F17`,
      `F29`).
    - Add a compact visual inquiry lifecycle stepper (`Queued → Claimed → Contacted → Booked / Declined`) (`F25`).
    - Use human tour and service titles. Move profile weights, rate information and consent notice version into
      a collapsible "Technical details" block. Exclude internal IDs from both the summary and details (`F16`).
- Upgrade all 6 catalog/content list views (`destinations`, `tours`, `tags`, `services`, `blog`, `pages`):
    - Show localized titles or names and key metadata. Add compact `HY · EN · RU` publication badges for tours,
      articles, services and site pages (`F13`).
    - For staff list titles, use the first nonblank title in the UI language, then HY, EN and RU, skipping repeats.
      Mark a fallback title with its language. If all are blank, show localized `Untitled` with `Copy reference`.
      Public pages still require eligible content in the requested language.
    - Search saved titles and names in all languages, stable business keys and external references, regardless of
      the UI language.
    - Move `tags.html` create actions into `staff/fragments :: pageHeader`; wrap `pages.html` entries in `.staff-card`
      rows; standardize list spacing (`space-y-2`) and consistent `hx-boost` (`F27`, `F30`).
    - Add shared `staff/fragments :: filterBar` (search + status/type filters) to `tours`, `blog`, `services`, and
      `tags`
      (`F14`).

**Acceptance Criteria:**

- Verify title fallback with Armenian-only content in the English interface and with a record missing all titles.
  Show language status chips only where editors publish each language separately.
- Match each dashboard count to its filtered results. Test empty lists, dual-role access and one article with
  two published languages and a third draft. Check that each row opens the correct language and that an
  agent-only account receives 403 on the combined edition list.
- With 101 matching editions across content types, verify page sizes of 25, 50 and 100 yield 5, 3 and 2 pages
  respectively. Check for missing or repeated rows. Combine all three filters and return from an editor with
  the same selection. Check both desktop densities, keyboard access and no-JS pagination.
- Copy a reference and search by the full UUID. Copy the record link and open it with permitted and
  unauthorized accounts. Verify the correct record opens only for permitted staff and no database key appears
  in headings, technical details, form fields or generated links.
- Test cross-language search, combined and cleared filters, no results, and return navigation after editing
  with and without scripts. Verify closed inquiries appear only under the relevant status or `All retained`.
- Agents can filter `inquiry-queue` by status and assignee without JS and with HTMX; `DECLINED` badges pass `>= 3:1`
  boundary and `>= 4.5:1` text contrast.
- All timestamps render in localized readable format across `hy`, `en`, and `ru` with zero mid-token wrapping.

---

### Slice S5 — Questionnaire Builder Simplification (`questionnaire/editor*`)

**Objective:** Replace the 30-CTA flat nested tree with a calm, scannable, diagnostic questionnaire manager.

**Planned Files:**

- Modify: `src/main/resources/templates/questionnaire/editor.html`
- Modify: `src/main/resources/templates/questionnaire/editor-form.html`
- Modify: questionnaire editor controller (expose per-rule reopen diagnostics, localized tag labels for mappings, and
  dynamic form title + parent breadcrumb context)
- Modify: `src/main/resources/messages*.properties` (HY, EN, RU)
- Modify: `src/main/frontend/staff.css` + regenerate `tailwind.css`

**Work Items:**

- Split `questionnaire/editor.html` into three sections with ordinary navigation that works without JavaScript.
  Keep the Available or Unavailable badge visible in every section (`F20`).
    - `Questions` contains questions, options and mappings. Use `Add a question` as the primary action here.
    - `Scoring` contains weights and scoring configuration.
    - `Readiness` contains availability controls and a checklist showing exactly which rules prevent reopening (`F22`).
- Allow at most one primary action in the current section. Use compact `.btn-secondary`/`.btn-ghost` for
  nested `Add option` / `Add mapping` and `.btn-danger-outline` for `Delete questionnaire` / `Delete question`.
- Collapse options and mappings inside expandable `<details>` question cards; display localized tag names instead of
  raw `key.key()` codes and style missing-weight warnings with `.staff-alert-warning`.
- Update `questionnaire/editor-form.html` (`F18`, `F28`, `F30`, `F36`): dynamic action + entity `<h1>` and `<title>`,
  parent breadcrumb, Cancel link, `.staff-danger-zone` (removing unlabeled `<nav>`), remove `hx-select="main"` override,
  and add explicit `type="submit"`.

**Acceptance Criteria:**

- At most 1 `.btn-primary` exists in the `questionnaire/editor.html` header/main section regardless of question count.
- Visit all three sections with and without scripts. Verify consistent availability, check a failing rule in
  Readiness, correct it in the relevant section and verify the updated result before reopening.
- Opening any create/edit form (`question`, `option`, `mapping`, `weight`) shows the specific entity in `<h1>` and a
  working breadcrumb back to `/staff/editor/questionnaire`.
- Existing questionnaire concurrency, revision-lock, and availability tests pass unchanged.

---

### Slice S6 — System Feedback (`#staff-flash`), Safety Guards, Shortcuts & Stale-Edit Recovery

**Objective:** Close the feedback loop on every staff action and prevent accidental data loss during daily editing.

**Planned Files:**

- Extend: `src/main/resources/static/assets/staff-workspace.js` from S1
- Modify: staff & editor controllers (attach localized flash confirmation attributes on successful POST/redirect and
  HTMX responses for save, create, publish, withdraw, delete, claim, and inquiry status transitions)
- Modify: `src/main/resources/templates/staff/layout.html`, `staff/fragments.html`, `editor/rates.html`,
  `editor/options.html`, `editor/cover.html` and the language edition editor
- Modify: `src/main/resources/static/assets/cover-crop.js` (visible `aria-live="polite"` processing indicator during
  `form.inert = true`; surface server error messages instead of one generic fetch error)
- Modify: `src/main/resources/messages*.properties` (HY, EN, RU flash messages, confirmation prompts, stale-edit
  actions)

**Work Items:**

- Wire `#staff-flash` (`role="status"` for success, `role="alert"` for error) on every mutation across inquiries and all
  editor entities (`F5`).
- Add global HTMX request progress bar + button busy styling (`aria-busy="true"`) and visible cover-processing feedback
  (`F6`).
- Complete and verify the shared safeguards in `staff-workspace.js`:
    - Check `input`, `change` and Quill `text-change` handling across the workspace. Verify `beforeunload` and
      HTMX navigation prompt only when the action risks losing unsaved edits (`F7`).
    - `Cmd/Ctrl+S` shortcut submitting the active form and `/` focusing list search inputs (`F24`).
    - Confirmation prompts (inline or native `<dialog>`) before `Remove` on `rates.html`, `options.html`, and
      `cover.html`,
      and before `Withdraw` in the language edition editor (`F12`).
- On `STALE_EDIT` (409), compare submitted and current saved values side by side. Stack each labeled pair on
  narrow screens. Mark differences in text as well as color. Keep submitted values copyable and allow editors
  to reapply selected fields to the latest form. Retain `Reload latest` and `Open latest in new tab` (`F22`).
- Reapplying fields never writes to the database. Require an explicit save against the revision displayed in
  the comparison and repeat validation and conflict checks. Preserve the separate media review and caption
  conflict rules in the [contract](CONTRACT.md#editorial-media).

**Acceptance Criteria:**

- Every save, publish, withdraw, delete, claim, and inquiry transition announces a localized `role="status"` banner.
- Verify the protections shipped in each slice. With JavaScript, `Cmd/Ctrl+S` saves the active form and `/` focuses
  list search without interrupting typing. With JavaScript disabled, test the equivalent visible controls.
- With two editors, change different fields and then the same field. After a 409, reapply one submitted value
  and verify other saved values remain intact. Change the record again before saving and verify another 409
  retains the input. Repeat without JavaScript. Typing, waiting and comparing must never save or publish.

---

### Slice S7 — Accessibility/i18n Verification, `DESIGN.md` & `StaffLayoutContractTest` Guardrail

**Objective:** Lock in long-term consistency with executable tests, verify WCAG 2.2 AA and HY/EN/RU parity across all
original staff templates and new views, and document the staff design system.

**Planned Files:**

- Create: `DESIGN.md` (documenting the 4 Staff Page Archetypes, Operate tokens, button/status rules, and PR checklist)
- Create: `src/test/java/am/mghon/_43/staff/StaffLayoutContractTest.java` (or matching existing staff test package)
- Modify: any remaining templates/bundles/CSS surfaced during verification

**Work Items:**

- Implement `StaffLayoutContractTest` (MockMvc + Jsoup across `hy`, `en`, and `ru` locales for agent, editor, and
  dual-role sessions) asserting on every staff route:
    1. Authenticated routes render `#staff-topbar`, `#staff-sidebar`, `#staff-logout-form`, and `#staff-flash`, and do
       **not** render `.site-footer` or `.site-tailor-link`.
    2. Every `<nav>` has a unique non-empty `aria-label`; zero duplicate `id` attributes exist in any rendered page.
    3. Zero `.btn-primary` buttons appear on delete confirmation routes; at most 1 `.btn-primary` appears in any page
       header or form action bar.
    4. All `<button>` elements declare an explicit `type`; zero inline `style=` attributes exist in staff templates.
    5. Zero leaked `editor.blog.cover.*` or `editor.tour.sections` strings appear on mismatched entities.
- Run full HY/EN/RU visual and keyboard walkthrough at `1440px`, `820px`, and `390px` (plus `200%` zoom and no-JS).
- Verify WCAG 2.2 AA (`>= 4.5:1` text, `>= 3:1` non-text borders/badges, `>= 44px` tap targets, `:focus-visible`,
  `:disabled`).
- Rebuild Tailwind twice and verify byte parity; run `bash ./gradlew testClasses test check`.
- Re-run `/impeccable critique` against the updated staff pages to verify score improvement (target **>= 32/40**).

---

## Master Findings Traceability Matrix (`F1`–`F36`)

| ID  | Sev | Heuristic | Summary                                                                                   | Primary Slice(s)                   |
|-----|-----|-----------|-------------------------------------------------------------------------------------------|------------------------------------|
| F1  | P0  | H4, H8    | Public marketing header & 5-col footer wrap staff pages; Sign out only on `/staff`        | S1                                 |
| F2  | P0  | H4, H6    | Edit-page archetype drift (`blog-article.html` vs raw CRUD elsewhere)                     | S2                                 |
| F3  | P0  | H4, H3    | Staff sidebar disappears on `/staff/agent/inquiries*`                                     | S1                                 |
| F4  | P1  | H6, H7    | Auto-collapsing `<details>` sidebar groups + mixed `hx-boost`                             | S1                                 |
| F5  | P0  | H1        | Zero save/publish/withdraw/claim/transition `role="status"` confirmations                 | S6                                 |
| F6  | P1  | H1        | Missing HTMX loading indicators + silent `form.inert = true` freeze                       | S6                                 |
| F7  | P1  | H3, H5    | No unsaved-changes guard on editorial forms                                               | S1–S5 as affected, S6 verification |
| F8  | P0  | H5, H6    | Publish uses the saved revision despite pending edits, even with a warning                | S3                                 |
| F9  | P0  | H6, H7    | `translation.html` omits entity title and lacks HY/EN/RU switcher tabs                    | S3                                 |
| F10 | P1  | H3, H4    | 4 conflicting Back/Cancel patterns (missing on 6 templates)                               | S2                                 |
| F11 | P0  | H4, H5    | 5 destructive-action styles; `"Delete permanently"` uses orange `.button-primary`         | S2                                 |
| F12 | P1  | H5, H3    | 1-click `Remove` (`rates`/`options`/`cover`) & `Withdraw` with no confirm                 | S3, S6                             |
| F13 | P0  | H6, H1    | Lists hide titles (`blog`, `services`) & HY/EN/RU statuses; `DECLINED` unstyled           | S1, S4                             |
| F14 | P1  | H7        | Zero search, filtering, sorting, or refresh on all 8 list views                           | S4                                 |
| F15 | P1  | H8, H4    | Fluid display serifs, 6 `<h2>` styles, full-bleed Ember active nav, dual tokens           | S1                                 |
| F16 | P1  | H2, H6    | Raw DB IDs & slugs lead titles; technical inquiry metadata rivals contact info            | S2, S4                             |
| F17 | P1  | H2, H4    | `"Article cover"` leaks onto Tours/Services; raw UTC ISO & `MiB`/`steps of 16`            | S2, S4                             |
| F18 | P1  | H6, H1    | `questionnaire/editor-form.html` hardcodes `<h1>Questionnaire</h1>`                       | S5                                 |
| F19 | P0  | H8, H4    | Uncarded `.editor-actions` gallery, detached replace input, bottom upload                 | S3                                 |
| F20 | P0  | H8, H6    | 30+ `.button-primary` buttons on `questionnaire/editor.html`; identical status boxes      | S5                                 |
| F21 | P1  | H2, H10   | 12 ungrouped toolbar buttons; `<p>[image:ID]</p>` help shown in WYSIWYG; manual swaps     | S3                                 |
| F22 | P1  | H9, H3    | Destructive `STALE_EDIT` reload; generic questionnaire reopen rules                       | S5, S6                             |
| F23 | P2  | H9, H1    | Media conflicts lack thumbnails; unstyled warnings; no publish readiness checklist        | S3                                 |
| F24 | P2  | H7        | No `Cmd/Ctrl+S` or `/` shortcuts; brittle multi-file reselect on retries                  | S3, S6                             |
| F25 | P2  | H10, H2   | Missing contextual guidance on shared-vs-localized, `activityKey`, inquiry lifecycle      | S2, S4                             |
| F26 | P1  | H4, H8    | `cover.html` owns parent Save & exposes raw pixel inputs; `destination.html` diverges     | S2                                 |
| F27 | P1  | H4, H8    | Utility-coupled `form.space-y-4`/`.space-y-2` cards; legacy cards; uncarded `pages`       | S1, S2, S4                         |
| F28 | P1  | H4, H6    | Wrong/missing `<nav>` labels, flag-only lang trigger, crop `<canvas>` ARIA, login binding | S1, S2, S5, S7                     |
| F29 | P1  | H8, H4    | HY/RU rail overflow (`white-space: nowrap` pills) & `overflow-wrap: anywhere` splits      | S2, S4                             |
| F30 | P2  | H4, H7    | Per-template `hx-select="main"` overrides & inconsistent list `hx-boost`                  | S1, S2, S4, S5                     |
| F31 | P1  | H4, H6    | Duplicate `<nav aria-label="#{staff.title}">` landmark collision on every staff page      | S1, S7                             |
| F32 | P1  | H9, H4    | Duplicate `id="gallery-duplicate"`, `aria-errormessage`, dropped `aria-describedby`       | S2, S3, S7                         |
| F33 | P2  | H8, H4    | WCAG 1.4.11 non-text border contrast `< 3:1` (nav divider, `NEW`, danger, basalt)         | S1, S7                             |
| F34 | P2  | H4, H1    | Missing `:disabled` states & `< 44px` tap targets (crop slider, footer links)             | S1, S2, S7                         |
| F35 | P2  | H4        | `aria-current="location"` instead of `"page"` & mismatched focus rings                    | S1, S3, S7                         |
| F36 | P3  | H4        | 13 `<button>`s omit `type="submit"`, inline `style=`, dead/duplicate CSS, raw hexes       | S1, S2, S3, S5, S7                 |
