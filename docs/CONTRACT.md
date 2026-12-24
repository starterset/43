# Product contract

Use this with the [PRD](PRD.md) and the active slice in the [delivery plan](PLAN.md). The accepted ADRs define
the [stack](adr/0001-stack.md), [scoring and seasonal pricing](adr/0002-personalization-scoring-and-pricing.md#decisions), [staff accounts](adr/0003-staff-accounts.md),
[submission, replay, attribution and notifications](adr/0004-inquiry-submission-and-notification.md),
and [external identifiers](adr/0005-external-identifiers.md).

## Database baseline

The [external identifier milestone](PLAN.md#external-identifiers) has a one-time approved reset for the
disposable development database. Consolidate `V1__baseline.sql` and `V2__media_body_order.sql` into a single
`V1__baseline.sql` with the final language edition schema and public UUIDs. Define the three deferrable,
initially deferred media ordering constraints directly in V1. Retire V2 in the same change.

Install that baseline on an empty PostgreSQL database with Flyway validation enabled. Discard previous
development data. Skip upgrades, backfills, numeric image marker conversion and compatibility with old forms
and links. Never repair an existing Flyway history to accept the replacement checksum. The exception is limited
to this development reset. Every subsequent schema change requires a new versioned migration.

Production starts without tours, editorial tags, or questionnaire content. V1 inserts six structural rows: three fixed
pace tags, the `about` and `contacts` identities, and the unavailable questionnaire singleton at revision 1. The default
questionnaire is a test-only fixture. Editors reopen entry after building a valid definition.

## External identifiers

At the [external identifier milestone](PLAN.md#external-identifiers), replace exposed database keys with stable
UUIDv4 public IDs on both public and staff surfaces. Keep intentional business keys and slugs. Numeric IDs
in storage, internal relationships, ranking and replay rules below remain internal. Preserve meaningful numbers
such as calendar dates, prices, quantities and questionnaire step positions.

Use external references in resource paths, query parameters, forms (including hidden fields), HTMX requests,
HTML attributes, client data, links, notifications and browser-visible token contents. Return 404 for retired
numeric resource URLs without redirecting to the UUID. Reject numeric database references for new writes.
Enforce role, assignment, ownership, publication and CSRF checks as applicable even when the UUID is known.

For inquiries created on the fresh baseline, keep immutable v5 snapshots and the replay comparisons in
[ADR 0004](adr/0004-inquiry-submission-and-notification.md). Render historical labels without exposing internal
references. Resolve committed submissions before live catalog lookup even after deletion. Use the submission
UUID for confirmation links and a separate public inquiry UUID for authenticated staff links. Never reuse a
resource UUID as a submission key or completion identifier.

## Publication and editing

Start each translation in DRAFT. Allow DRAFT → PUBLISHED, PUBLISHED → WITHDRAWN and WITHDRAWN → PUBLISHED. Reject other
transitions, including PUBLISHED → DRAFT, repeats and actions on missing translations. Require the active MVC language
(HY by default, EN and RU supported). Lists show only eligible published translations and return 200 when empty. Unknown
IDs and missing, draft or withdrawn translations return 404 on direct routes, with no fallback. Withdrawing the last
translation hides the item everywhere while preserving its identity for inquiries and republication. Public links and
available translation options follow publication eligibility.

At publish, republish and published save, check shared fields and the selected translation. Drafts and sibling
translations may be incomplete or absent. Reject shared edits that would invalidate any published translation.

- **Tours.** Require one pace (RELAXED, MODERATE or ACTIVE), at least one suitable month (1–12), one interest tag, one
  assigned country, and localized title, summary, audience, signature experience and itinerary. Rates, budget bands and
  group types are optional. Unassigned drafts are allowed. A subregion assignment requires its parent country. Reject
  removing the last country from a published tour or invalidating a subregion assignment. Country assignment is also
  required for public tours, price lookup, package callbacks and recommendations. Vahe Avetikyan signs off the 12
  specialist-supplied launch tours externally before publication, recording approval or requested changes against each
  template's external reference. Staff return revisions for approval.
- **Services.** Use an internal numeric ID, a unique nonblank key fixed on creation, and an integer display order.
  Require
  localized title, summary, description and call to action.
- **Blog.** Use an internal numeric ID and one editable shared calendar date. Require localized title, summary and body.
  Publication takes effect immediately regardless of date. Withdrawal and republication preserve the date.
- **About and Contacts.** Editors cannot add or delete the fixed pages. About requires a title and both text blocks.
  Contacts requires a title, intro and at least one valid shared channel. Validate every supplied channel: single email
  address, international phone or WhatsApp number beginning with `+` and country code, or Telegram username with
  optional `@`. Treat whitespace-only input as omitted. Localized address and hours are optional. Store page copy as
  plain text, normalize line endings, split at blank lines and escape paragraphs while retaining internal line breaks.

Serialize shared and translation edits, publication and deletes on the parent row. Under the lock, compare the submitted
original revision with stored values, including translation existence and status where applicable. On stale writes, keep
the winning change and redisplay input with a localized reload prompt. Return 409 for stale page submissions and delete
confirmations. A delete that commits first leaves subsequent edits with 404. Serialize tag edits on the tag row and lock
the questionnaire singleton before its children.

## Editorial media

Apply these rules as the [media milestones](PLAN.md#media-delivery) land. The [media design](media-images-plan.md)
defines processing limits, responsive variants and editor workflows. ADRs 0001–0004 continue to govern the stack and
Armenia residency, scoring and pricing, staff access and attribution, and inquiry replay and notifications.

- Apply the same inclusive limits to every new or replacement JPEG or PNG for articles, services, tours, regions
  and countries. Allow 5 MiB per file, 8192 px per side and 24,000,000 pixels total. Automatically resize during
  upload. Measure the 640 px minimum BODY width and all crop coordinates on the orientation-corrected original.
  Preserve full zoom to a 1280 × 720 original-pixel selection in cover guides, previews and saved variants.
- Store region and country [destination tiles](../GLOSSARY.md#language) up to 640 px on the longest side and
  512 KiB each. Generate country fallback variants directly from the upload. Discard uploaded originals after
  processing.
- An article, service or tour may have one optional shared cover and up to twelve shared BODY images. Each image has
  one owner. Country media is reserved for tour fallback derivatives.
  Store bytes and metadata in PostgreSQL using Spring Data JPA. Keep editor previews private and uncached.
- Use DETAIL for every public article, service and tour cover, including cards and questionnaire results.
  The selected 16:9 crop must contain at least 1280 × 720 pixels. The delivered JPEG may be smaller to meet
  the 180 KiB cap. Country fallbacks also require DETAIL from a qualifying centered crop. Skip countries
  without DETAIL when resolving tour covers. Keep destination grids and inline images unchanged.
- Drafts may reference BODY images without localized alt text and show a warning. Publish, republish and published
  saves require nonblank alt text in the active language for each placed image. Alt text is plain text up to 250
  characters. Captions are optional plain text up to 500 characters. Escape both and use only the active language's
  metadata. Reject shared media changes that would invalidate any published translation. Decorative cover cards use
  empty alt text. Missing detail-cover alt text triggers an editor warning.
- Preserve the image's internal and external IDs on replacement. Preview the final image and review stored
  alt text and captions in all published languages for a cover, or each published language referencing a BODY
  image. Require acknowledgment per
  affected language and explicit confirmation. Bind review to the proposed image and crop, metadata, references and
  revision. Commit reviewed metadata and variants atomically. Keep pending captions through replacement, cancellation
  and failure. Resolve conflicting pending and reviewed values before translation save. On a further stale caption
  change, retain the input and reopen only affected conflicts.
- Require editor authorization and CSRF for writes. Process images before taking the parent lock. Under the lock,
  compare revisions covering publication and media, including ordered IDs, roles, variant hashes and dimensions, and
  localized metadata. Recheck ownership, limits, references and publication. Return localized 409 with submitted input
  when stale, or 404 when deletion won. Commit pending captions with translation text, including captions for images
  whose placement was removed.
- Serve same-origin JPEG by image public ID, variant and current digest. Article and service media require an eligible
  published translation in any language. Tours also require a country assignment. Country derivatives require an
  assigned eligible published tour. BODY requires an exact reference in an eligible published translation of its
  owner. Page eligibility still follows the active language. Keep BODY delivery private until reference checks exist.
- Retain images on withdrawal for editing and republication. Recheck eligibility and digest before serving bytes or
  evaluating conditional requests. Missing, stale and ineligible URLs return 404 with `no-store`. Public media uses
  strong digest ETags and mandatory revalidation without transformations or stale-on-error delivery. Bypass the CDN
  for media if it cannot uphold that policy. Exclude HTML, private and authenticated flows, and session-specific
  responses from shared caching.

## Staff roles and deletion

[ADR 0003](adr/0003-staff-accounts.md) governs editor, agent and dual-role authorization, the shared landing page,
provisioning and creator attribution. Require the editor role on every editor read and write, returning 403 for
authenticated agent-only staff. Require the agent role for inquiries. An enabled agent claims a queued, unassigned
inquiry with one conditional update. A losing claim returns 409 and refreshes the view. Only the enabled assignee may
move claimed → contacted or declined, or contacted → booked or declined. Set `closed_at` once and preserve assignments
after account disablement. Daily cleanup deletes booked or declined inquiries after at least 90 elapsed days from
closure, cascading to contacts, consent, snapshots and notifications and releasing submission keys. Preserve open
inquiries.

Require a confirmation page and CSRF-protected POST for deletion. Compare a validated revision of the entire object,
including children, translations, assignments and publication state, under its parent lock. Translate concurrent
foreign-key restrictions after rollback.

| Item                       | Deletion behavior                                                                                                                                                                                                                                                                                                                                                                                                                                                           |
|----------------------------|-----------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|
| Tour                       | Hard-delete with translations, options, rates, seasons, joins and owned media when unreferenced. An inquiry FK restricts deletion. Offer withdrawal.                                                                                                                                                                                                                                                                                                                        |
| Service                    | Hard-delete with translations and owned media when unreferenced. An inquiry FK restricts deletion. Offer withdrawal.                                                                                                                                                                                                                                                                                                                                                        |
| Article                    | Hard-delete with translations and owned media.                                                                                                                                                                                                                                                                                                                                                                                                                              |
| Region, country, subregion | Block for child destinations, assigned tours or active questionnaire mappings. Otherwise hard-delete, including cover bytes and country derivatives. Restrict country-side tour assignments.                                                                                                                                                                                                                                                                                |
| Tag                        | Protect fixed pace tags. Block if linked to a template, option mapping or scoring weight. Show the blocking reference type.                                                                                                                                                                                                                                                                                                                                                 |
| Questionnaire              | Deleting a question deletes its options and mappings. Deleting an option deletes its mappings. Clearing the definition removes questions, options, mappings and geographic targets in one transaction. Preserve global weights, journeys, completion IDs, attributed inquiries and cohort outcomes. Invalid definitions stay unavailable until reopened. Reject stale sessions before accepting steps or starting assisted inquiries, after checking for committed replays. |

Block BODY deletion while the image appears in any saved translation, regardless of status, or in the current
submitted editor input. Report reference fields and languages and recheck at confirmation and final POST under the
parent lock. Warn about pending captions and discard only the deleted image's pending caption after commit. Cascading
owner deletion includes variants, payloads and localized media metadata and preserves existing owner restrictions.

## Rich text

Store canonical HTML and sanitize again at render. Allow only `p`, `br`, `strong`, `em`, `u`, `h2`, `h3`, `ul`, `ol`,
`li`, `a` and `blockquote`. Normalize bold and italic aliases. Permit absolute HTTP(S) links with a host and enforce
`rel="noopener noreferrer"`. Strip other attributes, scripts, styles and embeds. Retain visible text from rejected
links. Treat empty paragraphs, breaks, NBSP and other whitespace as blank after sanitizing.

Use rich text for blog bodies, tour summary, audience, signature experience and itinerary, and service summary,
description and CTA. Escape titles and other plain fields. Display service CTA copy above a separate localized callback
button. Use the local Quill editor with keyboard-operable controls, visible focus, wrapping and 44 px targets, including
clear formatting. Keep an escaped source textarea for no-JS editing, synchronize on standard or HTMX submit, and
initialize and redisplay from sanitized content. Use canonical revisions and CSRF protection.

Resolve explicit `[[key|label]]` activity markers in decoded logical lines across inline formatting. Allow ordinary
itinerary text, apply swaps as text and sanitize the result. Reject itinerary edits orphaning configured swaps.

Allow a standalone top-level plain paragraph of the form `[image:UUID]` in article body, service description, and
tour itinerary and signature experience. Trim surrounding whitespace. Use the public UUID of an owned BODY
image in both the rich-text editor and the no-JS source form. Reject numeric markers. Allow at most one
placement per image across fields in a language edition. Editions place the same image independently.
Reject malformed, split, formatted, nested, mis-cased, missing, foreign or disallowed references on any save,
including drafts. Report localized field errors, retain input
and commit no changes. A marker cannot satisfy a required text field. Use the same exact-ID parser for publication,
deletion and public eligibility. Keep the sanitizer allowlist and render figures from trusted metadata after final
sanitization. Omit unresolved historical figures.

## Level A and Level B

Use [ADR 0002's Level A formula, ranking, geographic filters and worked example](adr/0002-personalization-scoring-and-pricing.md#decisions).
Localize contributing keys for match reasons. Budget bands are editor-managed tag keys without AMD boundaries and can
match unpriced tours. Price after ranking.

Apply [ADR 0002's seasonal rate rules](adr/0002-personalization-scoring-and-pricing.md#decisions) using the requested
start date or preferred month as calendar values independent of the server time zone. The end date does not affect
price. Adjacent ranges are valid and two ranges sharing any day overlap. Reject overlap in the editor and enforce it
under concurrent writes in PostgreSQL. Redisplay submitted dates and amount with a localized range error on a constraint
violation. Show no estimate before choosing dates or month.

Level B uses signed whole-AMD deltas once per package. Compute whole-party total `max(0, base + sum(selected deltas))`.
Validate party size before pricing, then divide the floored total by party size and round half up once for per-person
AMD. Show both figures and recompute from the base and remaining choices when an option is removed. If the base is
unknown, preserve choices and allow a manual quote. For four travelers, a 100,000 AMD base, −15,000 AMD swap and +7,002
AMD extra give 92,002 AMD total and 23,001 AMD per person.

## Callback, snapshots and replay

Accept a date range or preferred month and ASCII decimal digits for 1–999 whole travelers. Normalize only the selected
contact. Accept one email address, a Telegram username of 5–32 ASCII letters, digits or underscores with optional
leading `@`, or a Telegram, WhatsApp or phone number with `+` and 2–15 digits starting with 1–9 after removing spaces,
hyphens and parentheses. Store Telegram usernames as `TELEGRAM` and phone numbers as `TELEGRAM_PHONE`. Require initially
unchecked follow-up consent and record server consent time.
Follow [ADR 0004's signed key, transaction and outbox rules](adr/0004-inquiry-submission-and-notification.md).

Use v5 as the only read and write format, with `schema_version` separate from immutable JSONB. Reject v1–v4 and
unsupported formats. Freeze the canonical destination as `country/<row-id>` or `discuss` and its displayed localized
label, including after rename or deletion. Country slugs are region-scoped. General, service and zero-match forms offer
“Destination to discuss,” including with an empty catalog. Country options may include destinations without published
tours. For direct and assisted package requests, prefill the sole assigned country or require a choice from assigned
countries. Tour and service IDs are mutually exclusive. Service inquiries are direct and reject assisted context. If a
selected service becomes unpublished before a new submission, return localized 400 with a link to Services, roll back
and leave Turnstile unused.

Direct package prices and localized titles resolve on the server at submission. Freeze tour ID, language and title, plus
the base estimate basis (DATE or MONTH) and, when priced, the amount and rate ID. Service inquiries freeze the service
ID, language and title. Assisted inquiries preserve the displayed profile (keys, prompts, answers, dates or month and
derived weights), ranked IDs and localized titles, reason keys and text, and base price or quote state. Recalculate
submitted choices against the displayed options and show a changed itinerary or estimate for confirmation. Freeze
readable final itinerary text and choices in display order, including stable keys, type, affected activity for swaps,
labels and signed deltas. Freeze both adjusted amounts or quote state with amounts omitted. Zero-match referrals keep
the profile and empty ranking and omit tour, itinerary and estimates.

Use [ADR 0004's replay comparison and exclusions](adr/0004-inquiry-submission-and-notification.md#submission-key),
including its [completion-ID exclusion](adr/0004-inquiry-submission-and-notification.md#questionnaire-attribution). Also
compare nullable service ID, ignoring its localized title and language. The selected contact method includes the
normalized Telegram subtype. Reordered extras return the original confirmation. Any change to a compared field
returns 409. Resolve committed attempts before live catalog or questionnaire lookup and Turnstile, including on a
concurrent insert conflict.

Strip image paragraphs from recommendation itineraries, assisted review and readable inquiry snapshot text. Preserve
ordinary copy, activity swaps, extras, rankings and prices. Immutable v5 snapshots, historical reads and committed
replay remain independent of image IDs, markers, captions, URLs and live bytes through replacement, withdrawal and
deletion.

## Measurement

On the first valid submission of question 1, count one start and create a journey with a random Opaque Completion
Identifier. Opening the form, invalid submissions, and home page or tour-filter views add no starts. Resubmitting
question 1 in the same journey reuses its ID.

On the first successful results render, persist one completion timestamp and whether the first shortlist was empty.
Enforce uniqueness so concurrent renders cannot double count or change the zero-match flag. Reloads, revisions and
language changes keep the same ID, first timestamp and flag. Keep contact details and individual answers out of metric
labels.

Use [ADR 0004's assisted inquiry attribution](adr/0004-inquiry-submission-and-notification.md#questionnaire-attribution).
Group by first completion timestamp and divide journeys with at least one attributed inquiry by all completed journeys
in that cohort, including zero matches. Multiple attributed inquiries contribute one conversion to the original cohort.
Use the same attribution for booked outcomes. Track starts, completion rate and zero-match rate.

## Recorded frontend test failures

Baseline release verification ran 787 tests and reported nine failures open for the redesign: public shell and language
markup in `ApplicationTests` and `SitePageControllerTests` (2), refresh-token and form markup in
`InquiryIntegrationTests` (6), and traveler-count markup in `QuestionnaireControllerTests` (1). A separate check run
excluding tests passed. The intermittent journey timestamp case passed in that run of the tests.

At revision `8489a16`, the JDK 25 run executed 834 tests. The nine historical frontend failures did not recur, and the
journey timestamp tests passed. The sole failure was the delivery-plan assertion because the temporary checkout omitted
`docs/PLAN.md`. The assertion passed on a focused rerun with the updated plan present. The separate Gradle
`check -x test` run passed.
