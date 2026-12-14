# Delivery slices

Each slice delivers a working user or staff journey. Changes to persistence include a Flyway migration, JPA mapping, and PostgreSQL integration coverage. Carry behavior through the service, MVC controller, and rendered template. For every Java change, run `bash ./gradlew testClasses test check` with `JAVA_HOME` set to JDK 25.

## 1. Foundation

Use the existing application entry point. Configure PostgreSQL and Flyway for fresh installs, staff accounts and roles,
Thymeleaf, HTMX, compiled Tailwind assets, and HY/EN/RU message bundles. Deliver a localized home page and protected
staff landing page.

Obtain approval for the missing Gradle dependencies for Flyway with PostgreSQL support, Thymeleaf, Bean Validation, and PostgreSQL Testcontainers with JUnit Jupiter. Use the existing MVC test support. Package HTMX and the compiled Tailwind stylesheet as local static assets. Implement the staff schema and restricted operator command in [ADR 0003](adr/0003-staff-accounts.md).

Install the [new-database baseline](baseline-migration-plan.md) in an empty PostgreSQL database.
No environment holds real data. V1–V24 are retired with no data migration and remain in Git history.
Production ships without default tours, editorial tags, or questionnaire content.

**Done when.** A clean PostgreSQL container migrates and boots. The home page defaults to Armenian, the language switch works, and both local assets load. Test provisioning, password reset, and access for anonymous, disabled, editor-only, agent-only, and dual-role users against the ADR’s permission rules.

## 2. Callback request · depends on 1

Slice 2 is complete when both sub-slices meet their definitions of done.

### 2a. Submit and notify · depends on 1

- Issue a signed submission UUID valid for 24 hours. Enforce uniqueness until inquiry deletion. An identical
  replay gets the original confirmation, a changed payload gets HTTP 409, and an expired form prompts the
  traveler to refresh. Compare canonical destination identity and resolve replays before live catalog lookup
  and Turnstile. Concurrent retries create one inquiry and one pending Lead Notification.
- Validate and retain only the selected contact. Accept a single email address, a Telegram username of
  5–32 ASCII letters, digits, or underscores with an optional leading `@`, or a Telegram, WhatsApp, or
  phone number with a leading `+` and 2–15 digits starting with 1–9 after removing spaces, hyphens, and parentheses.
  Require a subtype when Telegram is selected. Require initially unchecked consent and record the server
  consent time and displayed notice version.
- Commit each inquiry with one contact, consent record, immutable snapshot, and notification in one
  transaction. Give each dependent row a unique, cascading inquiry foreign key. The staff assignment
  foreign key is null until claim. Accept destination-only requests and add the optional Tour Template
  foreign key in slice 3.
- Store `schema_version = 5` separately from snapshot JSONB. Freeze canonical destination identity, its
  localized label, party size, and the selected date range or preferred month. The general callback offers
  “Destination to discuss” even when the catalog is empty.
- Show committed inquiries immediately in the read-only agent queue and detail view. A scheduled worker
  emails the shared inbox an agent-authenticated detail link. Delivery moves through pending, in-flight,
  sent, or terminal failure independently of inquiry status. Retry after 1 minute, 5 minutes, 30 minutes,
  and 2 hours. The fifth failure alerts operators and ends automatic retries.
  See [ADR 0004](adr/0004-inquiry-submission-and-notification.md).

**Done when.** A traveler receives confirmation while mail is unavailable and the inquiry is immediately
visible to agents. The email link opens the detail after agent sign-in. JUnit and PostgreSQL Testcontainers
coverage verifies the migration, all four contacts, both date modes, missing consent, replay, expiry,
concurrent retries, and outbox recovery, successful retry, and terminal failure.

### 2b. Agent handling and retention cleanup · depends on 2a

- An enabled agent claims a queued, unassigned inquiry with one conditional database update. A competing
  claim that loses returns HTTP 409 and refreshes the view. Only the enabled assignee can move claimed to
  contacted or declined, or contacted to booked or declined. Closing sets `closed_at` once. Disabling an
  account preserves its assignment. Editor-only accounts cannot access inquiries.
- Daily cleanup deletes booked or declined inquiries and their contact, consent, snapshot, notification,
  and submission key once `closed_at` is at least 90 elapsed days old. Preserve all open inquiries.

**Done when.** JUnit and PostgreSQL Testcontainers coverage verifies authorized transitions, role and
assignee checks, exactly one winner under concurrent claims, and cleanup immediately before and exactly
at the 90-day threshold, including dependent deletion and open-inquiry retention.

## 3. Tour catalog · depends on 2

**Open before this slice**

- [ ] Use exact-date gaps and partial or split calendar months as “Request a quote” fixtures. Test that inquiry stays available and that date and month boundaries are independent of the server time zone.
- [ ] Require active-language publication and an assigned country for catalog lists, direct URLs, and package callbacks.
  Test omission from lists and HTTP 404 for an ineligible tour.
- [x] Identify the test fixtures needed for catalog development and agree on editorial sign-off for the 12 specialist-supplied launch tours after admin entry in slice 4.

Add curated templates, translations, tags, season suitability, and seasonal rates. Deliver catalog and detail pages with a package-linked version of the direct inquiry. Use test fixtures until staff author the launch collection.

**Done when.** Tests cover language visibility, rate boundaries, month-only and missing rates, and a package inquiry
that retains the package and server-computed estimate resolved at submission. Catalog previews may change before
submission. Identical retries preserve the original confirmation and v5 snapshot despite later catalog changes.

## 4. Admin for tours and tags · depends on 3

**Open before this slice**

- [x] Define the shared and localized publication requirements, including publication without seasonal rates.
  See [Curated catalog](PRD.md#curated-catalog) and [Staff workspace](PRD.md#staff-workspace).
- [x] Define the public list and direct URL behavior when a translation is missing, draft, published, or withdrawn.
  See [Curated catalog](PRD.md#curated-catalog).

Deliver editor forms and publishing services for templates, tags, translations, seasons, and prices. Allow drafts
without a country and require country assignment on publication. Specialists can enter and review the 12 launch
tours through admin.

**Done when.** An editor can create a tagged tour, publish one translation, update its rates, and withdraw it. Tests reject overlapping rates and agent-only access to editing.

## 5. Questionnaire and recommendations · depends on 4

**Open before this slice**

- [ ] Complete the normalized dot-product definition in [ADR 0002](adr/0002-personalization-scoring-and-pricing.md) with a worked score, score range, missing configured weights, and zero-vector handling. Test eligible templates that all score zero and a mix where only one scores above zero.
- [ ] Specify geographic filter examples and how budget bands contribute to fit, including unknown prices and band
  boundaries.
- [ ] Define the first event that counts a start, a completion, or a zero-match completion. Specify how revisions, reloads, and the Opaque Completion Identifier affect counting and later conversion.

Deliver editor controls for localized questions, options, answer-to-profile mappings, and configurable scoring
weights. Keep the questionnaire unavailable until editors build and reopen a valid definition. Keep default
questionnaire content in a test fixture. Deliver the mobile flow through to private Level A results. Require
active-language
publication and an assigned country. Filter by the requested live catalog region, country, or subregion, then rank
positive matches by weighted preference fit. Derive reasons from contributing matches and use a stable tie-breaker.

**Done when.** Fixed profiles produce reproducible rankings and explanations. Tests cover changed weights, tied scores, fewer than three matches, zero matches, and answer revisions. Count starts, completions, and zero-match outcomes once per journey.

## 6. Result page to inquiry · depends on 2 and 5

**Open before this slice**

- [x] Define both Level B price figures in whole AMD. Apply each package delta once, floor the net total at zero once,
  then divide by party size and round half up for the per-person figure.
  See [Itinerary adjustments and pricing](slice-6-notes.md#itinerary-adjustments-and-pricing).
- [x] Define the v5 snapshot fields for assisted inquiries, including zero-match referrals. Freeze the profile,
  displayed rankings,
  reasons and base prices, selected itinerary, option keys, labels, deltas, and final estimate with both displayed
  figures or the quote state.
  See [Inquiry snapshot](PRD.md#inquiry-snapshot).
- [x] Define attribution through a nullable, non-unique completion UUID foreign key on the inquiry. Count each converted
  completion once in its original cohort. See [Measurement](slice-6-notes.md#measurement).

Carry the displayed Level A result into the inquiry and show its immutable v5 snapshot to the agent. Level B adds
template-specific substitutions, extras, editor-managed price adjustments, and server-side recalculation. Require
explicit `[[key|label]]` markers for swappable activities. Include the traveler’s final choices in the same snapshot.

**Done when.** Test the full journey from answers to agent view, including editorial changes after preview and rendering
stored v5 snapshots. Verify both price figures with multiple deltas, option removal, the zero floor, half-up
rounding, and submission with an unknown base. Verify reordered extras replay successfully and changed selections return
HTTP 409 under [ADR 0004](adr/0004-inquiry-submission-and-notification.md). Cover multiple inquiries per completion, a
zero-match referral, and exclusion of direct inquiries.

## 7. Services · depends on 4 and 6

**Open before this slice**

- [x] Apply the per-translation publication rule to service lists and detail URLs. Specify how the inquiry link
  preserves the selected service and language. See [Slice 7 notes](slice-7-notes.md).

Add localized service records, editor controls, public showcase and detail pages, and inquiry links.

**Done when.** An editor publishes a service in one language and a visitor reaches the inquiry from it.

## 8. Blog · depends on 4, 6, and 7

**Open before this slice**

- [x] Define the direct-URL acceptance cases for HTTP 404 on draft and withdrawn article translations
  while a published sibling remains accessible. See [Slice 8 notes](slice-8-notes.md#acceptance).

Add localized articles, editorial forms, publication state, public index, and article pages.

**Done when.** Published articles appear in the correct language. Draft and withdrawn translations are inaccessible by direct URL.

## 9. About and Contacts · depends on 2, 4, and 6

- [ ] Verify independent publication by page and language, including direct HTTP 404 for
  missing, draft, and withdrawn translations and matching header and footer visibility.

Deliver the slice in three increments. See [Slice 9 notes](slice-9-notes.md) for the publishing rules and acceptance
cases.

1. Include the About and Contacts page identities in the baseline and implement persistence and publishing rules.
   Verify the baseline install and data constraints with PostgreSQL Testcontainers.
2. Add localized public pages, publication-aware navigation, and the direct callback link.
   Verify visibility, rendering, and callback language with MVC tests.
3. Add the staff editor, shared page locking, and stale-form handling. Verify role access,
   CSRF protection, and concurrent edits.

**Done when.** Editors can publish each page independently in Armenian, English, and Russian.
Visitors can read published copy in their active language and open the direct callback form
from Contacts.

## Admin and callback improvements

Follow the [increment plan](admin-callback-plan.md) for delivery order, file lists, and acceptance.

## Launch verification

After slice 9, deliver the first three [frontend increments](frontend/DELIVERY.md) in order. Update the shared header
and footer, then the homepage hero, then the destination catalog with editor assignments and cover uploads.
Use the [frontend design brief](frontend/README.md) for visual direction and complete each increment's
acceptance checks before starting the next.

Review all 12 tours with agency specialists. Exercise one direct request and one personalized request through agent follow-up. Verify metric counts, retention cleanup, notification retries, and backup restoration in the selected Armenia-hosted environment.
