# Frontend delivery and acceptance

Review one increment at a time against the [design brief](README.md). Template paths below are relative to
`src/main/resources/templates`. For each increment, list the actual files before editing, update all three
`messages*.properties` bundles for UI copy and regenerate `static/assets/tailwind.css` when its inputs change.

| Increment and files                                                                                                                                                                  | Page and mobile behavior                                                                                                                                                                                                                                                                                                                                                                                  | Verification                                                                                                                                                                                                                                                                                                                                                                                              |
|--------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|-----------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|-----------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|
| 1. Foundation · `layout.html`, `error.html`, `InquiryAgentController.java`, `src/main/frontend/tailwind.input.css`, compiled CSS, all three message bundles and `docs/FOUNDATION.md` | Build the shared shell and controls. Keep both landmarks visible when neither About nor Contacts is published. Show each editorial link independently for the active locale. Apply the shared navigation requirements below and preserve language-switch URLs and eligible languages. Give 403 and 404 distinct recovery guidance and retain a generic error view.                                        | Rebuild twice with Tailwind 4.3.5 and compare bytes. Extend `ApplicationTests`, `SitePageControllerTests` and `MessageBundleTests` for landmark and link visibility, error copy and statuses, locale and key parity. Check anonymous and signed-in staff navigation, sticky and compact header states, reduced motion, keyboard focus, skip navigation, 320 CSS px reflow and 200% text size in HY/EN/RU. |
| 2. Home · `home.html`, shared fields from `questionnaire/step.html`, `HomeController`, `QuestionnaireController`, approved assets                                                    | Use the credited landscape edge to edge with a dark overlay and a centered questionnaire panel. Keep **Find my tour** primary. Submit explicitly to `/questionnaire/steps/1`. Reuse questionnaire session initialization and field rendering. Returning travelers resume through `/questionnaire`. Keep **Browse destinations** and **Request a callback** available even when questions are unavailable. | In `QuestionnaireControllerTests`, submit a fresh multi-choice form with CSRF and question key. Exercise validation, reordered questions, resume, completion and unavailable questions. A home view alone counts zero starts.                                                                                                                                                                             |
| 3. Destination catalog · public catalog, staff editor, and persistence                                                                                                               | Show region and country tile grids and country tour lists. Apply the destination catalog requirements below. Stack signature experience, audience, pace, itinerary and date/month estimate on detail. Pair known or quote pricing with package-linked callback.                                                                                                                                           | Cover migration from the existing catalog with PostgreSQL Testcontainers, editor permissions and uploads, multi-country listings, localized publication, empty states, and legacy detail URLs. Verify invalid dates, known and uncertain prices, and full-page GET and HTMX price parity.                                                                                                                 |
| 4. Questionnaire · `questionnaire/{step,results}.html`, shared question fields                                                                                                       | One question per screen with progress, validation, back and optional skip. Stack up to three ranked tours with reasons, swaps, extras and estimates. Zero matches offers revision or sending preferences to an agent.                                                                                                                                                                                     | Extend `QuestionnaireControllerTests` for zero/one/three matches, revisions, stale or invalid selections, quote state and private history. Check focus after swaps and explicit update with JS disabled.                                                                                                                                                                                                  |
| 5. Callback · `inquiry-{form,refresh,confirmation}.html`                                                                                                                             | Stack trip, itinerary review, contact and unchecked consent. Link errors to fields. Show refresh for expired forms and recovery for changed-replay 409s. Confirmation explains follow-up through the chosen channel. Reserve “quote requested” for a submitted request.                                                                                                                                   | Extend `InquiryIntegrationTests` for direct, service, tour and assisted paths, retained inputs, challenge failure, review, expiry, identical replay and conflict. Check existing date fallback.                                                                                                                                                                                                           |
| 6. Editorial pages · `services.html`, `service-detail.html`, `blog.html`, `blog-detail.html`, `about.html`, `contacts.html`                                                          | Compact indexes and single-column detail copy. About retains both editorial sections. Contacts groups available channels with callback. Handle empty indexes, absent contact fields and unpublished translations.                                                                                                                                                                                         | Exercise list/detail visibility, localized 404s and callback context in `ServiceShowcaseTests`, `BlogControllerTests` and `SitePageControllerTests`.                                                                                                                                                                                                                                                      |
| 7. Staff · `staff*.html`, `inquiry-{queue,detail}.html`, `editor/*.html`, `questionnaire/editor*.html`                                                                               | Compact login and role-specific landing links. Stack queue rows, snapshot sections, editor fields and actions on phones. Distinguish empty, failed login, forbidden, claim conflict and stale edit with reload.                                                                                                                                                                                           | Run staff, inquiry and feature editor suites. Check single/dual roles, CSRF, rendered HTMX 409s and historical snapshots including manual quotes.                                                                                                                                                                                                                                                         |

### Foundation implementation notes

- Use the numeric `status` model attribute for the error title and guidance. Spring Boot supplies it for HTML error
  dispatches. Supply the same attribute when `InquiryAgentController` renders the error template directly, and preserve
  the HTTP status in both paths.
- Reuse `home.title` for the linked home label, `staff.title` for the staff workspace link, and the existing
  `pages.nav.*`, `language.*` and `error.{title,home}` keys. Reuse existing destination labels for the shared
  navigation. Add `nav.skipToContent` and `error.{403,404}.{title,guidance}` in all three bundles.

### Shared navigation

- Link the 43 logo to Home and center Tours, Services, and Blog on desktop. Place published About Us and Contacts
  at the upper right, followed by the person icon and **Staff login**. Show **Staff workspace** and the account
  name when signed in. Keep staff access visible on mobile.
- Keep the full-width header sticky and smoothly reduce its height on scroll. Respect reduced motion and keep
  keyboard focus visible. Keep navigation usable without JavaScript.
- Link Home, Tours, Services, Blog, the questionnaire, callback, published About Us and Contacts, and staff access
  from the footer. List Privacy, Cookie Policy, FAQ, and The Team as plain text under **Coming soon**.

### Destination catalog

- Use `/tours` as the region index. Give each region and country a shareable URL and breadcrumbs. Use three tile
  columns on desktop and one on phones. Show countries within their region and tours assigned to each country.
  Preserve `/tours/{id}` and provide an **All tours** view that includes published tours awaiting assignment.
- Let editors manage regions and their countries with Armenian, English, and Russian names and optional covers.
  Let editors assign each tour to multiple countries. Add the relationships in a Flyway migration with JPA mappings.
  Derive questionnaire geographic matching from destination assignments after cutover. Display branches only when they
  contain tours published in the
  active language.
- Accept editor-only JPEG and PNG uploads. Validate file size and pixel dimensions before processing, then store
  bounded tile images in PostgreSQL so covers survive redeployment and are included in database backups.
  Display a branded text tile when no cover is available.

On short pages the footer meets the viewport bottom. On long pages it follows the content.
Check public, staff, and error pages, including HTMX swaps, at 320 CSS px, 200% text size, and with
mobile dynamic toolbars. Rebuild Tailwind twice and compare bytes using [FOUNDATION](../FOUNDATION.md).

## Proposed launch checks

- **Accessibility.** Meet WCAG 2.2 AA. Check 4.5:1 normal text contrast, 3:1 large text and essential control
  boundaries, and aim for 44 × 44 CSS px primary controls. Walk the flow with keyboard and screen reader. Check
  unobscured focus, announcements, reduced motion, 200% text size and 320 CSS px reflow in HY/EN/RU. Repeat existing
  JS-optional flows with JS disabled. [WCAG 2.2](https://www.w3.org/TR/WCAG22/)
- **Usability.** Time representative travelers on phones from the first question to results. Target a median of three
  minutes or less. Also exercise the direct callback and zero-match referral through confirmation.
- **Performance.** Target mobile field p75 LCP ≤2.5 s, INP ≤200 ms and CLS ≤0.1 when data is available. Before launch,
  record five cold-cache runs each on home, detail and results with the same mobile 4G/CPU profile. Budget ≤200 KB for
  the mobile hero and ≤500 KB initial first-party transfer on home. [Web Vitals](https://web.dev/articles/vitals)
- **Regression.** Run the affected MVC and rendered-template suites with the pinned wrapper. For Java changes, set
  `JAVA_HOME` to JDK 25 and run `bash ./gradlew testClasses test check`.
