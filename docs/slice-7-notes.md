# Slice 7 notes (decisions for this slice)

> Snapshot v1–v4 write instructions below describe the original slices. Once the
> [keyed destination increment](admin-callback-plan.md#4-select-a-callback-destination)
> ships, new writes use v5 and prior versions remain readable and replayable.

## Publishing

- Use one shared template per service, with a stable numeric ID, a unique nonblank key fixed
  at creation, and an integer display order. The three launch services are visa assistance,
  guided tours, and personalized roadmaps. Order the showcase by display order, then by ID.
- Keep one translation per template and language (HY, EN, RU). Publish and republish only when
  the shared fields are valid and the selected translation has a title, summary, description,
  and call to action text. Null, empty, and whitespace-only text (including tabs and line
  breaks) is blank. A draft can be incomplete and siblings can be missing or incomplete.
- After [rich-text conversion](admin-callback-plan.md#10-extend-rich-text-to-tours-and-services),
  validate decoded visible text in the sanitized summary, description, and CTA. Render the CTA
  block separately above a localized callback button that carries the service ID.
- Apply the publish checks when saving published copy. Reject shared edits that would invalidate
  a published translation.

## Status and visibility

- Each new translation starts in DRAFT. Allow DRAFT → PUBLISHED, PUBLISHED → WITHDRAWN, and
  WITHDRAWN → PUBLISHED. Reject other transitions, including PUBLISHED → DRAFT.
- Use the MVC-resolved language, with Armenian as the default. `/services` lists the title and
  summary of each PUBLISHED translation in that language. An empty list returns HTTP 200.
  `/services/{id}` shows the localized description and inquiry action. Return HTTP 404 for an
  unknown ID or a missing, DRAFT, or WITHDRAWN translation, even if a sibling is published.
- Withdrawing HY leaves published EN and RU accessible. Withdrawing the last published
  translation hides the service in every language. Withdrawal preserves its ID for inquiries and
  republication. Any enabled editor can confirm deletion of an unreferenced service.

## Inquiry link

- Link the service callback button to `/callback?serviceId={id}&lang={lang}`, using the
  active language code (`hy`, `en`, or `ru`). The form GET resolves that published translation
  or returns 404. Show its title alongside the existing destination field. Keep the service ID
  in the locale-change action and a hidden form field. Carry the form's language explicitly
  on POST and retain it, the ID, and the signed submission key on validation redisplay.
- Query-param prefill alone gives the traveler context without a migration. The service
  selection disappears at submission, so the agent cannot recover it reliably and a retry
  with a different selection is indistinguishable if the submitted inquiry fields match.
- Recommend persisting the selection. Add a nullable `inquiry.service_id` foreign key to the
  shared template with `ON DELETE RESTRICT` in a new Flyway migration. Enforce at most one of
  `service_id` and `tour_template_id` in form validation and with a database check. Both may be
  null. Service inquiries use the direct callback flow and have null questionnaire attribution.
  Reject service selections on assisted submissions, including zero-match referrals.
- For a new UUID, reserve it through the existing `InquiryRepository.saveAndFlush` flow.
  In the submission transaction, resolve the published translation for the submitted service
  ID and resolved form language. Take the title and language from that row. If withdrawal
  committed between the page view and submission, return HTTP 400 with a localized message
  and a link back to the services list. Roll back the reservation before consuming Turnstile.
- On success, commit the foreign key, selected contact, consent time and signed notice version,
  immutable snapshot, and one pending Lead Notification together. Apply the existing 90-day
  closed-inquiry cleanup to service inquiries and their snapshots.

## Snapshot and replay

- Write v4 for a direct service inquiry. Keep the separate `inquiry_snapshot.schema_version`
  column. The payload contains the v1 destination, party size, and dates or preferred month,
  plus a required `service` object with `serviceId`, `language`, and `title`. The frozen ID must
  match the inquiry foreign key. Agent detail shows all three values from the snapshot even
  after a rename or withdrawal.
- Continue writing and rendering v1 for destination inquiries, v2 for direct packages with
  frozen tour and estimate, and v3 for assisted journeys (selected tour or zero matches).
  Decode by stored version without backfilling history or consulting live content. Reject null
  and unsupported versions explicitly.
- Extend the ADR 0004 replay comparison in `InquiryService` with nullable service ID. Historical
  v1/v2/v3 inquiries compare as null. Keep the existing comparison of normalized destination,
  party size, date mode and dates, traveler name, selected contact method and value, consent
  notice version, nullable tour template ID, swap keys by activity, and the set of extra keys.
  Exclude localized title, language, and snapshot version along with the existing derived fields.
- After validating the signed key and inputs, resolve a committed UUID before catalog or
  questionnaire lookup and before Turnstile. A concurrent loser compares against the winner
  after its reservation rolls back. Identical input returns the original confirmation even
  after a language change or withdrawal. Changing, adding, or removing a service on a valid
  replay returns HTTP 409. Both outcomes preserve the original snapshot and single notification.

## Staff editing

- List and create templates at `/staff/editor/services`. Edit shared fields at
  `/staff/editor/services/{id}` and copy at `/staff/editor/services/{id}/translations/{language}`.
  Use POST actions at `/publish` and `/withdraw` beneath the translation URL.
- Require the editor role on every form and action. Editor-only and dual-role accounts have
  access. Authenticated agent-only accounts receive HTTP 403 (ADR 0003).
- Serialize shared edits, translation saves, and status changes on the shared template row.
  In the save transaction, take a write lock, compare the form's original values and status
  with current values, then run the relevant checks and save. On a stale save, preserve the
  submitted values and show a localized reload prompt. This follows slice 4 without a version column.

## Acceptance

- An editor publishes one translation and a visitor follows its localized action into the
  callback form. After submission the agent sees the chosen service and language. Exercise
  each launch service, Armenian default, explicit EN/RU, language switching, and validation redisplay.
- Test each allowed and rejected transition, each missing shared or localized requirement,
  whitespace-only text, incomplete siblings, and invalid edits to published content. Check
  list ordering, empty 200, unknown ID and unpublished-language 404s, withdrawal of one and
  then all translations, and republication at the original ID.
- Exercise role checks on reads and writes. Race two saves from the same original form and
  race a stale publish against a copy edit. Verify the winning change and the reload prompt.
- Use PostgreSQL Testcontainers for Flyway upgrade coverage, nullable historical rows,
  restricted deletion, unique template/language pairs, and exclusion of simultaneous service
  and tour IDs. Submit after a withdrawal and check the localized error, zero committed
  inquiries and notifications for the UUID, and zero Turnstile calls.
- Render stored v1, v2, both v3 shapes, and v4 after a service edit. Exercise explicit rejection
  of an unsupported version. Retry after renaming, changing language, and withdrawing the
  service. Test null-to-ID, ID-to-null, and ID-to-other-ID conflicts and concurrent identical
  and changed submissions. Verify one inquiry, one notification, the original snapshot, and
  no live lookup or second challenge consumption on replay.
