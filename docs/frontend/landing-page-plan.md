# 43mghon.am UI redesign plan

Use the supplied HTML sketch (`AIR_File_2026-12-15_20-41-24.html`) and the supplied hero, process, and footer
screenshots as the visual reference. The homepage leads with outbound travel and gives visitors three clear paths into
the existing questionnaire, tour catalog, and callback flow. Apply the same design system to public and staff pages. See
the [PRD](../PRD.md), [design brief](README.md), and [frontend verification guide](DELIVERY.md).

## Shared shell

- Link the existing agency icon and wordmark to Home. Use **43mghon.am** in English and Russian and **43 Մղօն.am** in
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

- Place the HY/EN/RU language selector, outlined **Զանգի հայտ ուղարկել** link to `/callback`, and solid ember **Գտնել իմ
  տուրը** link to `/questionnaire` on the right. Below 1024px, use a native navigation disclosure and a callback phone
  icon with a localized accessible name. Keep the primary action visible. Allow the header to grow as needed and retain
  the measured sticky offset for anchor jumps.
- Use a dark four-column footer. The brand column has the icon, wordmark, **Curated expeditions and bespoke overland
  travel**, and **14 Pushkin St, Yerevan, Armenia** marked as a temporary address until verified. The Explore column
  links to Home (**Անհատական ուղևորություններ Հայաստանում և արտերկրում**), Tours, Services, and Blog. The Information
  column lists Privacy, Cookie Policy, FAQ, and The Team as coming-soon text and links to About and Contacts when
  published in the active language. The final column has **Աշխատակիցների մուտք** and **Direct Desk** with callback and
  published contact details. Use `/staff/login` when signed out and show the workspace link and account identity when
  signed in. Add a direct questionnaire link in Explore. Stack or wrap columns on small screens, with the brand full
  width.
- Localize interface copy and controls in the Armenian, English, and Russian message bundles. Retain language-switch
  context, publication eligibility, skip navigation, keyboard focus, and reduced-motion support.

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
  non-null boolean on the tour template, defaulting to false for new and existing tours. Use a new versioned Flyway
  migration and JPA mapping. Include only flagged tours published in the current language with at least one assigned
  country. Build existing interest filters and the All count from this eligible set. Filter before limiting, sort by
  localized title then stable ID, and show up to six distinct tours. Reuse existing detail and destination-cover routes
  with the branded fallback. Keep the empty state and full-catalog link to `/tours` visible even when no picks qualify.
  Catalog and recommendations continue to use their existing eligibility rules. Editors can populate featured tours in
  each locale through the usual tour editor before launch.
- **How It Works.** Use the eyebrow **THE 43MGHON STANDARD**, the serif heading **Two ways to travel. Zero guesswork.**,
  and three pale rounded cards with dark **01** and **02** badges and an ember **03** badge. Describe choosing or
  personalizing a trip, refining it with a travel specialist, and receiving a personalized itinerary and quote. This
  section stays on Home.
- **Services and Blog.** Replace the bare links with preview sections. Show up to three published services in existing
  index order and the three most recent published articles in existing blog order. Include summaries and detail links
  for both, plus dates for articles. Render localized empty states and keep links to `/services` and `/blog` available.
  Use the same active-language publication rules and summary handling as the indexes.

## Delivery slices

Complete and verify each slice before starting the next. List exact files before editing. Use Thymeleaf, the existing
HTMX flows, and locally compiled Tailwind. Keep approval requirements and persistence rules from
the [project instructions](../../AGENTS.md) and [ADRs](../adr/).

| Slice                 | Deliverable                                                                                                                                                                   |
|-----------------------|-------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|
| 1. Design foundations | Establish shared fonts, colors, type, spacing, surfaces, and controls using the [design brief](README.md).                                                                    |
| 2. Shared shell       | Implement the localized brand, sticky navigation, mobile actions, and footer.                                                                                                 |
| 3. Hero and matcher   | Implement the hero, live questionnaire card, and standalone step presentation.                                                                                                |
| 4. Featured tours     | Add the migration, editor checkbox, and homepage filters and cards.                                                                                                           |
| 5. Homepage sections  | Implement How It Works, Services, and Blog with localized preview data.                                                                                                       |
| 6. Public pages       | Apply the design to the Tours hierarchy, service and blog indexes and details, questionnaire results, callback, About, Contacts, and error pages.                             |
| 7. Staff pages        | Apply the design to login, the workspace dashboard, all editors, tables, and inquiry management. Keep role-specific actions, data density, form semantics, and mobile access. |
| 8. Acceptance         | Run visual comparisons, accessibility checks, and end-to-end regression checks.                                                                                               |

## Acceptance

- Compare the shell, hero, process, and footer against the supplied screenshots. Verify desktop, tablet and 320px mobile
  layouts, 200% text size, HY/EN/RU typography and copy, keyboard focus, reduced motion, and navigation with JavaScript
  disabled.
- Exercise questionnaire entry, validation, back, resume, stale definitions, unavailable state, zero matches, and
  private results. Home views and tour-filter changes record zero questionnaire starts. Complete the direct callback and
  a tour-linked callback through known-price and quote-required paths.
- Use PostgreSQL Testcontainers for migration and persistence coverage. Verify editor-only changes to featured status,
  default false on existing tours, no fallback to unfeatured tours, translation withdrawal, missing country coverage,
  duplicate country assignments, counts, filters, ordering, and the six-card cap. Verify localized Services and Blog
  limits, links, and empty states.
- Check staff login, editor and agent permissions, CSRF protection, historical snapshots, and existing inquiry and
  editor workflows. Verify full-page and HTMX rendering. Run IDE code analysis on changed files and the JDK 25 test and
  check suite.
- Rebuild Tailwind twice and compare bytes. Keep the hero within 200 KB and initial first-party homepage transfer within
  500 KB. Reserve image dimensions and lazy-load below-the-fold covers.
