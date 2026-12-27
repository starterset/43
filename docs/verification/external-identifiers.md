# External identifier verification

## Issue #42 verification evidence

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

## Issue #43 verification evidence

On 2026-12-26, `DestinationCatalogControllerTests` passed with JDK 25.0.4 and PostgreSQL 17 Testcontainers. The full
`bash ./gradlew testClasses test check` run also passed. Regression coverage verifies eligible region and country slug
routes, disambiguates a country slug shared across regions, rejects unknown, ineligible and wrong-region paths, and
retains UUID routes, UUID callback selections, slug cover paths and retired numeric URL 404s.

The #43 browser journeys had already been exercised during the #42 browser verification. The #43 change was a small
follow-up fix, with this issue serving as a double-check; its post-fix regression tests and full check passed. On
2026-12-26, the maintainer accepted the existing #42 browser evidence as sufficient for #43 and waived a second browser
pass. This records that acceptance decision and does not claim that the browser journey was rerun against the post-fix
revision. The development seeder redirect gap was resolved and verified in Issue #44 below.

## Issue #44 verification evidence

On 2026-12-26, the development seeder was exercised against a fresh PostgreSQL 17.12 database with Flyway V1 using
JDK 25.0.4. The verified working tree based on `fd4f4d5` passed `check` and the read-only `plan` before writes; `apply`
created 5 services, 7 blog articles, 6 questionnaire questions, 17 options, 14 mappings and 11 weights. A subsequent
plan reported all fixtures seeded with no identity conflicts, and a repeat `apply` completed with zero creations or
updates. `PYTHONPATH=tools/dev-seed python3 -m unittest test_uuid_redirects` passed all five tests, and
`bash ./gradlew testClasses test check` passed.

The external identifier milestone is accepted on 2026-12-26, including the explicit #43 browser-evidence acceptance
above. S1 is unblocked. The integrated media release evidence remains tracked
in [#19](https://github.com/starterset/43/issues/19).

## Issue #45 verification evidence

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

## Issue #46 verification evidence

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

Both findings were subsequently closed as completed. The observations above describe the original run at
`a9ae9f2`. Neither closure documents a post-fix browser run.
