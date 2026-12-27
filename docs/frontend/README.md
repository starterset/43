# Frontend redesign

Use the supplied HTML sketch (`AIR_File_2026-12-15_20-41-24.html`) and hero, process and footer screenshots. Lead with
outbound travel on Home and keep entry to the questionnaire, catalog and callback. Apply the design to public and staff
pages with Thymeleaf, HTMX and local compiled Tailwind. Keep the [product contract](../CONTRACT.md)
and [project instructions](../../AGENTS.md) in scope for each slice.

## Design system and assets

| Element | Specification                                                                                                                                                                                                                                                                                 |
|---------|-----------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|
| Palette | Use obsidian `#0B0D10` for the shell, charcoal `#161A20` for the matcher, and white and alabaster `#F8F9FA` for content. Use ember `#E85D3F` for accents and primary actions, with obsidian button text and `#E15638` hover to maintain contrast.                                             |
| Type    | Self-host Instrument Serif for display and Plus Jakarta Sans for body and controls, with Noto Serif and Noto Sans coverage for Armenian and Cyrillic. Include the font licenses. Proof mixed-script labels and italic emphasis in HY/EN/RU. Use responsive headings and 1.6 body line height. |
| Layout  | Use an 80rem outer container, 24px gutters below 1024px and 48px above, with a 65-character reading measure where appropriate. Use rounded cards and pill actions. Allow localized text and controls to wrap.                                                                                 |

Apply `design-body` for the shared body type and `display-heading` with `text-headline` or `text-section-title`
for display type. Use `design-container` for responsive gutters and `max-w-reading` for the reading measure.
Pair `design-card` with `surface-white`, `surface-alabaster`, `surface-shell`, or `surface-matcher`.
Surface classes also set foreground, border, and control colors for nested components.

Use `button-ember`, `button-outline`, or `button-white` for pill actions. Add `field-design` to `field`
and `field-error-design` to `field-error` for the surface-aware form styles. Keep native disabled semantics,
visible labels, and server-rendered errors linked with `aria-describedby` and `aria-invalid`. Use `design-focus`
for a matching keyboard outline on other controls. On light surfaces, reserve ember for fills and decorative accents.

The local WOFF2 subsets come from Fontsource 5.3.1 for Instrument Serif, Plus Jakarta Sans Variable,
Noto Serif Armenian, Noto Serif, and Noto Sans Variable. The matching SIL Open Font License files ship
next to the fonts in `static/assets`. The design reuses the existing Noto Sans Armenian subset.
Latin and Cyrillic headlines have dedicated italic faces. Armenian emphasis uses browser-synthesized italic
from the upright Noto Serif Armenian face. Font requests follow the rendered scripts and styles.

Use [43.webp](../../src/main/resources/static/assets/43.webp) for the linked home mark and
the [homepage landscape](../../src/main/resources/static/assets/home-landscape.webp) with its credit. Editors supply
rights-cleared destination covers. Use closely spaced tiles with readable labels on covers and a branded text fallback.
Reserve image dimensions and lazy-load below-the-fold covers. See
the [pinned asset build](../FOUNDATION.md#local-frontend-assets).

## Shared shell

- Link the existing agency icon and wordmark to Home. Use **43mghon.am** in English and Russian and **43 Մղոն.am** in
  Armenian. Highlight `.am` in ember.
- Use one sticky dark header row on desktop. The five navigation items link to the homepage sections from every page and
  preserve the active language.

  | Armenian label           | Destination  |
  |--------------------------|--------------|
  | Գտնել իմ տուրը           | `/#tailor`   |
  | Դիտել շրջագայությունները | `/#tours`    |
  | Ինչպես է աշխատում        | `/#process`  |
  | Ծառայություններ          | `/#services` |
  | Բլոգ                     | `/#blog`     |

- Place the language selector, outlined **Զանգի հայտ ուղարկել** link to `/callback`, and solid ember **Գտնել իմ
  տուրը** link to `/questionnaire` on the right. Show the current language and each available Armenian, English, and
  Russian option as a flag image with the language name as alternative text. Mark the current option with
  `aria-current="true"`. Below 1024px, use a native navigation disclosure and a callback phone icon with a localized
  accessible name. Keep the primary action visible. Allow the header to grow as needed and retain the measured sticky
  offset for anchor jumps.
- Use a dark five-column footer. The brand column has the icon, wordmark, **Curated expeditions and bespoke overland
  travel**, and **14 Pushkin St, Yerevan, Armenia** marked as a temporary address until verified. The Explore column
  links to Home (**Անհատական ուղևորություններ Հայաստանում և արտերկրում**), Tours, Services, and Blog. The Information
  column lists Privacy, Cookie Policy, FAQ, and The Team as coming-soon text and links to About and Contacts when
  published in the active language. Keep **Direct Desk** in its own column with callback and published contact details.
  Give **Աշխատակիցների մուտք** a separate column with a staff icon; use `/staff/login` when signed out and show the
  workspace link and account identity when signed in. Add a direct questionnaire link in Explore. Stack or wrap columns
  on small screens, with the brand full width. Use a flex-column body with `min-height: 100vh` then `100dvh` and a
  growing
  direct-child `main`.
  Keep the public footer outside HTMX swap targets on public pages. Staff routes use a dedicated authenticated shell and
  do not render the public marketing header or footer.
- Localize interface copy and controls in the Armenian, English, and Russian message bundles. Retain language-switch
  context, publication eligibility, and skip navigation. Keep both landmarks visible when neither editorial page is
  published.

## Homepage and questionnaire

- **Hero.** Darken the existing credited outbound landscape and keep a 7:5 text-to-matcher split from 1024px. On mobile,
  show the introduction and browse button before the matcher. Use **43 Mghon Travel Agency** as the badge and **Every
  great journey starts *43 miles* off the main road.** as the headline, with *43 miles* in italic ember serif. English
  description: “Explore the world beyond the familiar, from Mediterranean coastlines to Asia’s vibrant cities. Choose
  one of our signature tours or let us create a journey around you.” Use a white **Browse Signature Tours ↓** pill
  linking to `#tours` and the adjacent **or customize yours on the right →** link to `#tailor` (point down on mobile).
  Show trust metrics and stories only when verified.
- **Tailored Route Matcher.** Style the live first question and standalone questionnaire with a rounded charcoal panel,
  an ember label, a light heading, actual step progress, dark inputs, selected tiles with a white surface, and a
  full-width ember continue button. Use two columns for compatible choices where space permits. Reuse the shared
  question fields and `POST /questionnaire/steps/1`, keep resume at `/questionnaire`, and use the same styling for HTMX
  transitions and the results page. Preserve validation, previous answers, multiple selection and the unavailable-state
  links to tours and callback.
- **Featured tours.** Add an editor-only **Feature on homepage** checkbox shared across translations. Store it as a
  non-null boolean on the tour template, defaulting to false. Include it in the development baseline and JPA mapping.
  Include only flagged tours published in the current language with at least one assigned
  country. Build existing interest filters and the All count from this eligible set. Filter before limiting, sort by
  localized title then stable ID, and show up to six distinct tours. At M4, resolve the explicit tour cover first, then
  the lowest-ID assigned country with DETAIL, then the branded tile. Use the same precedence for catalog cards,
  detail pages and recommendations. Render tour, service, article and country fallback covers with DETAIL as the sole
  source, including questionnaire results and no-JS views. Reserve its actual dimensions. See the
  [media rendering rules](../media-images-plan.md#rendering) for country fallbacks. Destination
  grids keep their existing routes. Keep the empty state and full-catalog link to `/tours` visible when no picks
  qualify.
  Editors populate featured tours through the usual tour editor before launch.
- **How It Works.** Use the eyebrow **THE 43MGHON STANDARD**, the serif heading **Two ways to travel. Zero guesswork.**,
  and three pale rounded cards with dark **01** and **02** badges and an ember **03** badge. Describe choosing or
  personalizing a trip, refining it with a travel specialist, and receiving a personalized itinerary and quote. This
  section stays on Home.
- **Services and Blog.** Replace the bare links with preview sections. Show up to three published services in existing
  index order and the three most recent published articles in existing blog order. Include summaries and detail links
  for both, plus dates for articles. Render localized empty states and keep links to `/services` and `/blog` available.
  Use the same active-language publication rules and summary handling as the indexes.

## Delivery slices

Complete each slice's verification before starting the
next. [F1–F5 passed](../verification/frontend.md#rendered-frontend-prerequisite-evidence)
before media implementation. Preserve the delivered Ember Banner, workspace navigation and rich-text fixes
during F6 and F7. Integrate media into both slices and complete the [media evidence](#media-evidence-before-f8)
before F8. See the [delivery plan](../PLAN.md#media-delivery) for milestone order. List exact files before editing.
Update the HY, EN and RU
message bundles for UI copy and regenerate compiled assets when their inputs change.

| Slice                 | Deliverable and verification                                                                                                                                                                                                                                                                                          |
|-----------------------|-----------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|
| 1. Design foundations | Install the shared fonts, tokens, surfaces and controls. Give controls persistent labels, linked errors and visible focus. Verify the deterministic local asset build and bundle parity.                                                                                                                              |
| 2. Shared shell       | Apply the public header and footer to public shells and a dedicated authenticated shell to staff routes. Verify anchor offset, localized publication links, error layouts and anonymous versus signed-in staff navigation.                                                                                            |
| 3. Hero and matcher   | Implement Home and standalone first-step presentation. Test questionnaire entry, CSRF, validation, reordered questions, back, resume, optional skip, stale definitions and the unavailable state. Confirm homepage browsing adds no questionnaire starts.                                                             |
| 4. Featured tours     | Implement the editor control, baseline schema and homepage filter. Use PostgreSQL Testcontainers to verify the baseline column and false default. Verify editor-only writes, translation withdrawal, missing countries, multi-country deduplication, filter counts, ordering, no fallback picks and the six-card cap. |
| 5. Homepage sections  | Implement How It Works and verify active-language service and blog previews, limits, index order, empty states and links.                                                                                                                                                                                             |
| 6. Public pages       | Style catalog, questionnaire results, Services, Blog, About, Contacts and errors. Implement the approved [Ember Banner callback](#callback-ember-banner) and exercise the public route checks.                                                                                                                        |
| 7. Staff pages        | After the public pages slice, implement the [workspace and editor refresh](#staff-workspace-and-editors) and [rich-text fixes](#rich-text-loading-and-scrolling). Style login, queue and snapshots. Verify role access, CSRF, rendered HTMX 409s, and stored snapshots with manual quotes.                            |
| 8. Acceptance         | Complete the checklist below, including end-to-end traveler and staff regression checks.                                                                                                                                                                                                                              |

### Public route checks

- **Tours.** Show region and country grids with breadcrumbs and country tour lists. Use three tile columns on desktop
  and one on phones. Stack signature experience, audience, pace, itinerary and estimate on detail. Display whole-package
  AMD first, followed by per-person AMD where calculated. Pair known or quote pricing with package callbacks. Verify
  empty branches, legacy detail URLs, invalid dates, exact-date gaps, partial or split months, time-zone independence,
  and price parity on full-page GET and HTMX. Cover destination persistence, editor permissions and JPEG/PNG uploads
  that validate byte size and pixel dimensions before processing and keep bounded images in PostgreSQL backups.
- **Questionnaire results.** Present one question per screen. Stack up to three ranked tours with reasons, swaps, extras
  and estimates. Test zero, one and three matches, revisions, stale or invalid selections, quote state and private
  history. Check focus after swaps, announce refreshed estimates and provide an explicit no-JS update.
- **Callback.** Apply the [Ember Banner layout](#callback-ember-banner). Use a native destination select with localized
  region groups. Give party size a labeled number input with `inputmode="numeric"`, `min="1"`, `max="999"`, `step="1"`
  and 44 px minus/plus buttons. Preserve invalid raw input in a text input with linked error. Use labeled contact radios
  with 44 px targets, reveal only the selected field and announce changes. Use a CSRF-protected, non-committing “Update
  contact fields” POST without JS, focusing the chosen field and retaining the signed token. Refresh by non-committing
  POST, carry entered values and signed assisted context, and renew consent if the notice changed. Keep personal data
  out of URLs. Use the non-committing POST for locale changes. Verify direct, service, tour and assisted paths, the
  existing date fallback, input retention, challenge failure, review, expiry, replay and 409 restart. Explain the chosen
  follow-up channel on confirmation. Reserve “quote requested” for a submitted request.
- **Editorial pages.** Use compact indexes and single-column details. Keep both About blocks and group available
  Contacts channels with callback. Test empty indexes, missing optional fields, localized 404s and preserved callback
  context.
- **Errors.** Give 403 and 404 distinct recovery guidance and retain generic errors. Preserve status and numeric
  `status` model attribute on both Boot error dispatch and direct agent-controller renders. Reuse `staff.title`,
  `pages.nav.*`, `language.*` and `error.{title,home}`. Localize `nav.skipToContent` and
  `error.{403,404}.{title,guidance}`.

### Callback Ember Banner

- Use a full-width ember (`#E85D3F`) band below the shared header with the localized callback title in obsidian
  (`#0B0D10`). Use the existing display fonts and a responsive size of `clamp(2.8rem, 6vw, 5.8rem)` with balanced
  wrapping. Align the title and form on the same content grid. Use the shared page gutters and cap the form at 74rem.
- Set the form on alabaster (`#F8F9FA`) with white, bordered trip and contact panels, 1rem corner radii, and responsive
  panel padding of 1–2rem. From 58rem, place the two panels in equal columns with a 1.25rem gap on requests without an
  itinerary section. Stack them below 58rem. When itinerary review or options appear, use one column in the order
  trip, itinerary, contact. Put consent, verification when present, and the localized primary action after the panels.
- Use persistent, semibold labels and 48px minimum heights for text fields and selects. Pair destination and traveler
  count, and pair start and end dates, above 37.5rem. Stack the pairs on smaller screens. Keep the destination a native
  select, the traveler count a single bordered stepper with 44px minus and plus targets, and the date mode a pair of
  native radios styled as pills. Give contact radios full-width label targets within their grid and separate the active
  contact input with a rule. Use obsidian fill and white text for selected radio options and a visible keyboard focus
  outline. Keep consent initially unchecked and use the shared ember button for review or submission.
- Scope the layout to the Callback template and the existing Tailwind input, then regenerate the checked-in CSS with
  the pinned build. Keep field names, localization, server validation, linked errors, and the existing date, contact,
  consent and no-JS form updates. Ship the approved layout as the default Callback view.
- Compare the rendered Callback in HY, EN, and RU at 390px, 820px, and 1440px. Verify the 58rem column transition,
  long labels and error text, visible focus and keyboard order, and that validation redisplay retains entered values.
  Run the existing Callback route checks above for direct, service, tour, and assisted requests.

### Staff workspace and editors

- Use a shared authenticated staff shell with a compact top bar containing the brand, visible UI-language switcher,
  signed-in username, public **View site** link and CSRF-protected **Sign out** form. Below 64rem, keep the menu
  trigger,
  brand and language switcher visible while moving account controls into a native drawer that works without JavaScript.
  Keep the public marketing header and footer off authenticated staff routes.
- Group the `/staff` links under localized headings. Put the agent **Inquiry queue** under **Operations**, Destinations,
  Tours and Tags under **Travel catalog**, Services, Blog and Pages under **Site content**, and the questionnaire editor
  under **Matcher**. Show Operations to agents and the three editorial groups to editors. Show all four to dual-role
  staff
  and use the existing server-side role checks.
- Use the brand's obsidian for navigation, ember for primary actions and the current section, and Plus Jakarta Sans
  with the existing script fallbacks for controls. Place grouped navigation in a persistent sidebar rail from 64rem and
  inside the native top-bar drawer below 64rem. Mark the current section visually and expose it to assistive technology on index
  and nested routes, including translations. Keep the workspace link easy to find.
- Give Destinations, Tours, Services and Blog a consistent hierarchy. Place the section title and primary create
  action together above compact linked rows and show the existing localized empty message when there are no results.
  Use existing labels, ordering and list data. Stack actions on phones and allow long labels to wrap. Preserve
  standard navigation and existing HTMX swaps.
- Run the affected editor and agent suites. Verify editor-only, agent-only and dual-role navigation, keyboard access
  and current-section indication in HY, EN and RU at phone, tablet and desktop widths. Check empty lists, failed login,
  forbidden access, claim conflicts and stale edits with reload. Include CSRF and rendered HTMX 409 coverage.

### Rich-text loading and scrolling

- Reproduce the reported issue by opening `/staff/editor/tours/1/translations/HY` from the staff editor on a cold
  cache. Use a seeded tour with an Armenian translation if local IDs differ. Record any remaining scroll trigger
  before changing focus behavior.
- Load the rich-text bootstrap once from the editor shell, outside the HTMX swap target. Request the local Quill
  stylesheet and script once per document when rich-text fields first appear. Initialize each connected field once
  after its assets load, on both full navigation and HTMX swaps. Keep the escaped source textarea available while
  loading, when JavaScript is off, and if the assets or enhancement fail. Preserve sanitized initial and redisplayed
  content, linked errors, and synchronization on standard and HTMX submission as required by the contract.
- Use document scrolling for long writing fields. Let fields grow with their content and wrap the toolbar with
  keyboard-operable 44 px targets, visible focus and clear formatting. Restore the selection and caret after
  toolbar and link actions without jumping the page when the caret is already visible. Retain ordinary keyboard
  scrolling so authors can reach an offscreen caret.
- Cover the shared tour, service and blog translation editor with a regression for the first HTMX visit, navigation
  away and back, language changes, and direct reload. Verify one Quill stylesheet and script request per enhanced
  document, one editor per field, and no console errors. Exercise long content, link and formatting actions,
  no-JS and asset-failure fallbacks, save, and validation and stale-edit redisplay.

## Acceptance

- Compare shell, hero, process and footer against supplied references at desktop, tablet and mobile sizes. Review mobile
  crops, HY/EN/RU type and translated actions. Run
  the [shared navigation checks](../FOUNDATION.md#shared-navigation-checks). Verify public and error footers on short
  and
  long pages, including HTMX swaps; verify the authenticated staff shell and its main swap target separately.
- Run the slice and route checks above. Exercise direct and tour callbacks through priced and quote paths and the
  zero-match referral through confirmation with JavaScript enabled. Check full-page and HTMX rendering and keyboard
  navigation. Without JavaScript verify form updates retain input and new submissions are rejected under the
  [callback rules](../CONTRACT.md#callback-snapshots-and-replay).
  Run affected MVC, persistence and template suites, IDE code analysis, and the pinned JDK 25 test and check suite for
  Java changes.
- Rebuild Tailwind twice and compare bytes. Keep the mobile hero within 200 KB and initial first-party homepage transfer
  within [2,750 KB](../media-images-plan.md#homepage-transfer-budget).
- Proposed launch targets include WCAG 2.2 AA, 4.5:1 normal text contrast, 3:1 large text and essential control
  boundaries, 44 × 44 CSS px primary controls, and a keyboard and screen-reader walkthrough. Time representative
  travelers on phones from the first question to results and target a median of three minutes or
  less. [WCAG 2.2](https://www.w3.org/TR/WCAG22/)
- Proposed mobile field targets are p75 LCP ≤2.5 s, INP ≤200 ms and CLS ≤0.1. Before launch, record five cold-cache runs
  each on home, detail and results using the same mobile 4G and CPU
  profile. [Web Vitals](https://web.dev/articles/vitals)

### Media evidence before F8

Record results in [release readiness issue #19](https://github.com/starterset/43/issues/19) with the tested revision,
environment, commands, captures and open failures. Include the following evidence from M7.

- Compare the current JDK 25 suite with
  the [recorded frontend failures](../verification/frontend.md#recorded-frontend-test-failures).
  Identify resolved and reproducible failures by test and record any new regressions. Include fresh V1 migration
  coverage, editor-to-publication journeys through withdrawal and deletion, and unchanged historical reads and replay.
- Record five cold-cache runs each on Home, detail and results using the same mobile 4G and CPU profile. Verify the
  200 KB mobile hero and 2,750 KB initial first-party homepage limits in HY, EN and RU. Use the credited hero and
  original 1254 × 1254 logo (147,363 bytes). Fill all twelve slots (six tours, three services and three articles) with
  worst-case DETAIL covers. Count early lazy loads and record post-scroll transfers separately. Check that
  covers including country fallbacks request only DETAIL before and after scrolling at standard and high pixel
  densities, with
  and without JavaScript. Verify that countries without DETAIL are skipped.
- Exercise public and staff journeys in HY, EN and RU on phone, tablet and desktop. Run standard and HTMX flows, then
  verify fallbacks with JavaScript disabled. Record keyboard and screen-reader checks, focus and 44 px controls, gallery
  and caption editing, and layout stability. Check lightbox navigation and recovery with JavaScript and direct photo
  links without it. Review real-photo quality and original reupload with editors.
- Record upload memory under concurrent processing, origin cost of revalidation, residency and deployment CSP.
  Verify CDN revalidation and immediate withdrawal, including conditional requests, in a disposable deployment.
  Verify origin fallback if the CDN cannot enforce the policy. Attach the
  [Armenia restore rehearsal](../BACKLOG.md#armenia-restore-rehearsal) results.
