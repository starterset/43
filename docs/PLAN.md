# Delivery status

| Slice                                                              | State                                                                                 |
|--------------------------------------------------------------------|---------------------------------------------------------------------------------------|
| 1. Foundation                                                      | Merged                                                                                |
| 2. Callback submission, notification, agent handling and retention | Merged                                                                                |
| 3. Tour catalog                                                    | Merged. Dedicated exact-date-gap and server-time-zone regression coverage unverified. |
| 4. Admin for tours and tags                                        | Merged                                                                                |
| 5. Questionnaire and recommendations                               | Merged                                                                                |
| 6. Result page to inquiry                                          | Merged                                                                                |
| 7. Services                                                        | Merged                                                                                |
| 8. Blog                                                            | Merged                                                                                |
| 9. About and Contacts                                              | Merged                                                                                |
| Admin and callback increments 1–10                                 | Merged                                                                                |
| [Frontend redesign](frontend/README.md)                            | Active                                                                                |

## Media delivery

The [approved design](media-images-plan.md) provides technical milestones for
the [media spec](https://github.com/starterset/43/issues/1).
Deliver one milestone at a time. The linked issues track observable journeys, so a journey can span several milestones.

| Milestone | Deliverable                                                        | GitHub journeys                                                                                                                                                                                                                                                                                                                                  |
|-----------|--------------------------------------------------------------------|--------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|
| M0        | Record the contract and release prerequisites                      | [#2](https://github.com/starterset/43/issues/2)                                                                                                                                                                                                                                                                                                  |
| M1        | Fresh V1 media storage and bounded processing                      | [#3](https://github.com/starterset/43/issues/3) storage and variants                                                                                                                                                                                                                                                                             |
| M2        | Private previews and publication-aware HTTP delivery               | [#3](https://github.com/starterset/43/issues/3) previews and delivery                                                                                                                                                                                                                                                                            |
| M3        | Atomic cover editing, crop, replacement and deletion               | Complete [#3](https://github.com/starterset/43/issues/3), then [#4](https://github.com/starterset/43/issues/4), [#5](https://github.com/starterset/43/issues/5), [#6](https://github.com/starterset/43/issues/6)                                                                                                                                 |
| M4        | Public DETAIL covers, fallbacks and homepage budget                | [#7](https://github.com/starterset/43/issues/7), [#8](https://github.com/starterset/43/issues/8)                                                                                                                                                                                                                                                 |
| M5        | Inline marker validation, publication rules and snapshot isolation | [#9](https://github.com/starterset/43/issues/9), [#10](https://github.com/starterset/43/issues/10) rules and text paths                                                                                                                                                                                                                          |
| M6        | Inline upload, placement, captions, replacement and recovery       | [#9](https://github.com/starterset/43/issues/9) private upload and source editing, [#11](https://github.com/starterset/43/issues/11), [#12](https://github.com/starterset/43/issues/12), [#13](https://github.com/starterset/43/issues/13), [#14](https://github.com/starterset/43/issues/14), [#15](https://github.com/starterset/43/issues/15) |
| M7        | Public figures, lightbox and integrated release verification       | Complete [#9](https://github.com/starterset/43/issues/9) and [#10](https://github.com/starterset/43/issues/10), then [#16](https://github.com/starterset/43/issues/16), [#17](https://github.com/starterset/43/issues/17), [#18](https://github.com/starterset/43/issues/18), [#19](https://github.com/starterset/43/issues/19)                  |

**Shared upload limits.** Apply the [automatic resizing decision](media-images-plan.md#automatic-resizing)
to M1 processing, M3 cover editing, M4 country fallbacks and M6 inline uploads. At M7 verify the same
4624 × 3472 original across editors, full zoom on editable covers and bounded destination tiles.

Before starting M1, record a pass for each [frontend slice F1–F5](frontend/README.md#delivery-slices) against its
acceptance checks at the current baseline. Record the revision, commands or browser flows, outcomes and remaining
failures against the [historical baseline](CONTRACT.md#recorded-frontend-test-failures). Keep M1 blocked while any
F1–F5 acceptance remains unverified. Existing F6 public-page and F7 staff-page work, including Ember Banner, workspace
navigation and rich-text fixes, carries forward. Integrate the media changes into F6 and F7 and record the integrated
acceptance evidence before starting F8. F7 includes the [staff UI and workflow redesign](staff-ui-consistency-plan.md).
Complete the [external identifier milestone](#external-identifiers) before S1. Deliver S1–S7 in dependency order
and record S7 verification alongside the integrated F7 evidence before F8.

### Frontend prerequisite evidence

At application revision `8489a16`, the JDK 25 test run and focused rerun established the
[automated baseline](CONTRACT.md#recorded-frontend-test-failures). The checks below passed in M0. The remaining browser
checks from that run are recorded in the rendered evidence below.

| Slice | Verified in M0                                                                                                   | Acceptance evidence pending in M0                                   |
|-------|------------------------------------------------------------------------------------------------------------------|---------------------------------------------------------------------|
| F1    | Pinned Tailwind builds matched each other and the checked-in stylesheet. Message bundle tests passed.            | Rendered typography, control labels, linked errors and focus        |
| F2    | Application, site page and staff integration shell tests passed.                                                 | Rendered shell, language links, anchor behavior and role navigation |
| F3    | Questionnaire controller and concurrency tests passed, including Home entry, resume and no starts from browsing. | Rendered homepage and standalone matcher flows                      |
| F4    | Catalog persistence and editor tests passed, including the false default and role-gated toggling.                | Rendered featured-tour acceptance checks                            |
| F5    | Service and blog controller tests passed, including localized preview order and empty states.                    | Rendered homepage sections and index navigation                     |

### Rendered frontend prerequisite evidence

On 2026-12-20, Chromium 160 exercised application revision `bd89d52` built with JDK 25.0.4 using the pinned Gradle
wrapper (`bash ./gradlew --offline bootJar`). The app ran against a disposable PostgreSQL 16.16 database with Flyway V1.
The first
browser pass used the clean baseline. The seeded pass used the committed fictional fixtures via
`tools/dev-seed/seed.py plan` and `apply` and temporary editor, agent and dual-role accounts.

| Slice | Rendered checks                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                            |
|-------|--------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|
| F1    | Checked the self-hosted display and body fonts, including Armenian and Cyrillic fallbacks and italic hero emphasis. Checked persistent login labels, visible input focus and linked localized login errors in HY, EN and RU. The matcher validation error linked to and focused the invalid choice. Two Tailwind 4.3.5 builds matched the checked-in CSS byte for byte.                                                                                                                                                                                                                                                                    |
| F2    | Checked the sticky shell, localized 404s, keyboard skip link, and section anchor position in HY, EN and RU. Home reflowed at 320, 390, 820 and 1440 CSS px and at 320 px with a 200% root font size. The compact Russian menu navigated with JavaScript disabled and reduced motion enabled. The empty baseline hid About and Contacts, and the seeded homepage linked to published translations in each locale. Withdrawing English About hid that footer link and language option while Armenian About stayed available. Checked anonymous navigation and the workspace link and account identity for editor, agent and dual-role staff. |
| F3    | Verified the unavailable matcher links in all three languages. On the seeded English homepage, a missing CSRF token returned 403 and invalid input showed a linked error. PostgreSQL recorded zero starts from browsing and invalid input, one from the first valid answer, and still one after Back and resubmission. Verified resume, retained answers, optional skip, the reset prompt after reordering questions in the editor, and first-step submission from the standalone matcher without JavaScript.                                                                                                                              |
| F4    | The empty baseline showed no fallback picks and kept the catalog link. On seeded Home, the All counts were 8 in HY and EN and 7 in RU, including the multi-country tour once. Verified localized title order, eligibility by active language, the six-card cap, and interest filtering before the cap. Checked the shared editor checkbox, the PostgreSQL false default, agent denial for GET and a CSRF-valid POST, and exclusion of a simulated legacy published tour without a country. Withdrawing English removed its card and detail while preserving the Armenian detail. Republication restored the English detail.                |
| F5    | Checked the three How It Works steps and localized empty previews with index links. After seeding, checked that each locale showed the first three entries in each published index's order with summaries, blog dates and working localized detail links.                                                                                                                                                                                                                                                                                                                                                                                  |

The pinned `bash ./gradlew --offline test check` run on the same revision completed 834 tests with zero failures,
zero errors and 0 skipped. The historical frontend failures in
the [contract](CONTRACT.md#recorded-frontend-test-failures)
did not recur.

F1–F5 passed the rendered prerequisite checks for M1 at this revision.

## External identifiers

**Planned prerequisite for S1.** Apply [ADR 0005](adr/0005-external-identifiers.md) across the application.
The [contract](CONTRACT.md#external-identifiers) defines the boundary. Keep the existing order of the media
milestones and apply the [approved development reset](CONTRACT.md#database-baseline) once.

1. Inventory public and staff resource references. Consolidate V1 and V2 into one fresh V1 with the final media
   ordering constraints, language edition schema and unique non-null public UUIDs. Align JPA mappings and test
   fixtures in the same change. Start with an empty development database. No old records or links carry over.
2. Update generation and resolution together for pages, forms, HTMX, questionnaire results, callback flows,
   media, notifications and staff actions. Retire numeric resource URLs. Preserve existing business keys.
3. Update `BaselineStartupTests` to expect only V1 and retain the checks for all six structural rows. Use
   PostgreSQL Testcontainers to verify fresh installation, deferred media ordering for articles, services and
   tours, unique UUIDs and stable references after editing and replacement. With records created on this
   baseline, verify ranking, historical reads and replay after deletion.
4. Add `ExternalIdentifierContractTest` for public, agent, editor and dual-role routes, rendered HTML, forms,
   media markers, redirects and notifications. Check for leaked keys, 404s on retired numeric URLs, rejection
   of numeric form references, and authorization and eligibility with known valid UUIDs. Exercise the same
   journeys in the browser with and without scripts.
5. Record the revision, migration and browser results and the JDK 25 `bash ./gradlew testClasses test check`
   outcome before starting S1.

### Issue #42 verification evidence

[Issue #42](https://github.com/starterset/43/issues/42) verifies the
[external identifier spec](https://github.com/starterset/43/issues/27).

On 2026-12-26, the focused `ExternalIdentifierContractTest` and full `bash ./gradlew testClasses test check` run
passed with JDK 25.0.4 and PostgreSQL 17 Testcontainers on fresh V1. The full run completed 963 tests with zero failures
and zero skipped. The tested changes on top of `6512447` are in `90f92ac`. The suite covers rendered and HTMX
references, opaque token contents, validation and authorization, fresh V1 and persistence, and captured mail.

For the browser run, Chrome 159.0.8154.113 used a disposable profile. The clean `90f92ac` checkout built with
JDK 25.0.4 and `bash ./gradlew --offline bootJar`. Flyway validated and applied only V1 to empty PostgreSQL 17.12.
The run used fictional integration fixtures and isolated staff accounts. Each combination of HY, EN and RU, anonymous,
agent-only, editor-only and dual-role, and JavaScript enabled or disabled was exercised. Chrome DevTools disabled page
script execution for the ordinary-form runs.

| Surface                    | Browser evidence                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                    |
|----------------------------|-------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|
| Public catalog             | Followed rendered region, country, tour, service and article UUID links and preserved selected UUIDs into callback forms. Retired numeric public and staff routes returned 404 without redirects. A numeric service query and numeric callback country submission returned 400. Two countries sharing a slug had distinct callback UUIDs, and a country UUID under the wrong region returned 404. The tour showed the same May 2027 estimate of 120,000 AMD through HTMX and an ordinary GET form in all three languages.                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                           |
| Questionnaire and callback | Ran all six questions through HTMX and ordinary forms. A numeric choice redisplayed validation at the same step. Completed matched journeys with an itinerary extra and zero-match referrals. A tied shortlist kept its original creation order even when UUID sort order was reversed. Direct, service and package callbacks produced traveler confirmation UUIDs. Changing language or switching from email to phone preserved the service UUID, signed key and entered values. Refresh after a rejected key retained the service and country UUIDs and the entered name, and renewed the key. Equivalent retries returned the original confirmation and changed party size returned 409. Separate EN and RU browser runs confirmed successful replay after deleting a test destination and preserved the original destination label in the staff view. Successful callback submissions used a local Turnstile test double and disposable Mailpit.                                                                                |
| Editorial and media        | Followed UUID links for destinations, tours, rates, options, country assignments, tags, services, articles, language editions and questionnaire questions. Concurrent article edits returned 409 and retained the losing input. Stale destination delete confirmations returned 409. Rejected a numeric inline marker in the ordinary source form and an article image UUID submitted to a tour editor in both modes. Placed an uploaded image through the visual editor and the source form. Reopened its UUID photo fragment with scripts and followed the JPEG link without scripts in HY, EN and RU. Withdrawal returned 404 for the affected edition and for the image after the last eligible edition was withdrawn. A stale digest returned 404 with `no-store`. Republication restored the original image URL. A country upload rendered a UUID tile and a DETAIL fallback on the tour in both modes and all three languages. The fallback returned 404 with `no-store` after withdrawal of the last eligible tour edition. |
| Agent workflow             | Followed six captured notification links through sign-in. Each used the staff inquiry UUID and omitted the traveler confirmation UUID and contact information. Checked editor-only denial and both workspaces for dual-role staff. Competing claims returned one success and one 409 using HTMX and ordinary forms. The assignee advanced to contacted. A different agent with a valid CSRF token received 403, as did a write with a missing token. The disposable database held 48 distinct committed submissions and Mailpit captured 48 notifications.                                                                                                                                                                                                                                                                                                                                                                                                                                                                          |

### Issue #43 verification evidence

On 2026-12-26, `DestinationCatalogControllerTests` passed with JDK 25.0.4 and PostgreSQL 17 Testcontainers. The full
`bash ./gradlew testClasses test check` run also passed. Regression coverage verifies eligible region and country slug
routes, disambiguates a country slug shared across regions, rejects unknown, ineligible and wrong-region paths, and
retains UUID routes, UUID callback selections, slug cover paths and retired numeric URL 404s.

The requested browser journey was not run: this environment has no browser executable or cached browser image, and the
repository's development seeder requires an interactive editor account. The MockMvc tests above are not browser
evidence.

**Remaining gaps**

- The #43 browser journey remains unverified for the environment limitations recorded above. The development seeder
  redirect gap was resolved and verified in Issue #44 below.

### Issue #44 verification evidence

On 2026-12-26, the development seeder was exercised against a fresh PostgreSQL 17.12 database with Flyway V1 using
JDK 25.0.4. The verified working tree based on `fd4f4d5` passed `check` and the read-only `plan` before writes; `apply`
created 5 services, 7 blog articles, 6 questionnaire questions, 17 options, 14 mappings and 11 weights. A subsequent
plan reported all fixtures seeded with no identity conflicts, and a repeat `apply` completed with zero creations or
updates. `PYTHONPATH=tools/dev-seed python3 -m unittest test_uuid_redirects` passed all five tests, and
`bash ./gradlew testClasses test check` passed.

Keep the external identifier milestone pending and S1 blocked until the remaining acceptance gaps are resolved.
The integrated media release evidence remains tracked in [#19](https://github.com/starterset/43/issues/19).

### Issue #45 verification evidence

On 2026-12-26, the local scripts-enabled 403 was traced to missing Turnstile runtime configuration. No
`TURNSTILE_SITE_KEY`, `TURNSTILE_SECRET_KEY` or `TURNSTILE_HOSTNAMES` environment overrides were present, and
`application-local.properties` defines none. `application.properties` defaults the verifier secret and allowed
hostnames to empty. The site key is configured separately, so the form still renders the widget markup while
`Turnstile.verify` rejects the submission before calling Siteverify. Client-side challenge success was not verified.
This explains local rejection but does not prove that Cloudflare rejected a valid token. No credential values are
recorded.

The successful `InquiryIntegrationTests` submissions do not exercise Cloudflare: the test replaces `Turnstile` with a
Mockito bean and stubs verification to succeed. `TurnstileTests` covers the success, action and hostname predicate
using synthetic responses, not the Siteverify request. Cloudflare's
[documented test keys](https://developers.cloudflare.com/turnstile/troubleshooting/testing/) return `example.com` as
the hostname and omit `action`. The verifier requires the allowed hostname and `callback_request` action. Cloudflare's
[server-side validation guidance](https://developers.cloudflare.com/turnstile/get-started/server-side-validation/)
also requires validating tokens on the server.

The callback markup supplies a JavaScript Turnstile widget and script, with no no-script challenge or alternate
anti-abuse path. Without JavaScript, the form cannot produce the token required by the server, and the submission is
rejected. The prior browser run recorded localized 403 responses in HY, EN and RU with scripts disabled. The product
decision on 2026-12-26 is to require JavaScript for callback submission while server-side Turnstile remains mandatory;
no alternative anti-abuse flow is authorized. No verifier change was made.

The product decision is to skip the live stock-verifier success check and remove it from the external identifier
milestone acceptance criteria. The stock-verifier browser submission remains unverified. JavaScript and server-side
Turnstile verification remain required for callbacks.

### Issue #46 verification evidence

On 2026-12-26, Chrome 159.0.8154.113 ran against revision `a9ae9f2` in a disposable profile. The pinned Gradle
wrapper built the application with JDK 25.0.4. Flyway validated and applied only V1 to fresh PostgreSQL 16.16.
The run used fictional article, service and tour fixtures with published HY, EN and RU editions. The editor
flows used EN and exercised both JavaScript-enabled and JavaScript-disabled sessions.
The pinned `bash ./gradlew --offline testClasses test check` run on the same revision passed all 964 tests
with zero failures and zero skipped.

- **Dedicated covers.** For articles, services and tours, uploaded, previewed, replaced and removed the cover
  through the editor. The enhanced flow displayed the crop guide and previewed the default crop. The ordinary
  flow reselected the file after preview. Verified private, uncached previews, anonymous denial for preview URLs,
  acknowledgment
  for all three published languages, and anonymous JPEG delivery from the public detail page. Replacement
  retained the cover UUID and changed its DETAIL digest. The obsolete URL and the removed cover URL returned
  404 with `no-store`. In ordinary browser sessions, agent-only accounts received 403 on the cover editor.
  The cover remained available after one edition was withdrawn, returned 404 with `no-store` after the last
  withdrawal, and was served at the same URL after republication.
- **Inline images.** For articles, services and tours, placed two UUID markers, reordered the gallery with
  HTMX and ordinary forms, and replaced a referenced image through its UUID action. Checked the gallery order
  and the public figures in the order set by the edition text. Replacement preserved both markers and placements,
  changed only the replaced figure's delivery link, and left the old digest returning 404 with `no-store`.
  Opened the replacement through the UUID lightbox when scripts were enabled and opened the rendered JPEG
  URL with scripts disabled. Service and tour replacement started with existing BODY images created as fixtures.
- **Editor regressions.** After an enhanced article upload, reopening the translation restored the hidden
  insertion control ([#47](https://github.com/starterset/43/issues/47)). Direct inline replacement confirmation
  after acknowledgment could return 409 with the review redisplayed. Updating the preview and review after
  acknowledgment, then confirming, completed replacement ([#48](https://github.com/starterset/43/issues/48)).

## Launch verification

Complete the [frontend acceptance checks](frontend/README.md#acceptance) in slice order. Use the [contract](CONTRACT.md)
for existing behavior and recorded frontend test failures.
The [media evidence](frontend/README.md#media-evidence-before-f8)
and [Armenia restore rehearsal](BACKLOG.md#armenia-restore-rehearsal) feed into F8.

Review all 12 tours with agency specialists. Exercise one direct request and one personalized request through agent
follow-up. Verify metric counts, retention cleanup, notification retries and backup restoration in the selected
Armenia-hosted environment.
