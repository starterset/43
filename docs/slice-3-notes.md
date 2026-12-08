# Slice 3 notes (decisions for this slice)

> Snapshot v1–v4 write instructions below describe the original slices. Once the
> [keyed destination increment](admin-callback-plan.md#4-select-a-callback-destination)
> ships, new writes use v5 and prior versions remain readable and replayable.

## Pricing

- Rates are whole-package amounts in whole AMD (bigint), one row per template and date range, both
  ends inclusive, as required by ADR 0002. Store and display the rate amount directly. Party size does
  not multiply the rate.
- Departure date is the inquiry `startDate`. `endDate` never affects price.
- Date price: the rate with start_date <= date <= end_date. None means "Request a quote".
- Month price: a single price only if exactly one rate covers every day of the month. Partial, split (even adjacent
  rates with equal amounts) or missing coverage means "Request a quote".
- Use LocalDate and YearMonth end to end. No LocalDate.now(), no system default zone. If "today" is ever
  needed, inject a Clock set to Asia/Yerevan.
- Overlap: PostgreSQL exclusion constraint per template (btree_gist, daterange(start_date, end_date, '[]')
  WITH &&) plus CHECK start_date <= end_date. Adjacent ranges are allowed.
- No date or month chosen: show no price. The inquiry link carries no estimate.

## Visibility

- Translation status is DRAFT, PUBLISHED or WITHDRAWN, one row per template and language (HY, EN, RU).
- Lists and detail pages show only PUBLISHED rows in the active language. Any other direct URL gives
  HTTP 404. A template with no published translation in the active language is omitted from the list.
- Reuse slice 1's language resolution through the MVC-resolved request Locale. The inquiry controller
  currently passes no language to InquiryService, while templates use #locale.language. Pass the resolved
  locale to catalog lookup and new package submission, mapping its language to HY, EN or RU through
  the existing supported-language policy. Freeze the selected translation's language and title.
- URLs are /tours and /tours/{id}. No slugs.

## Data

- Template-level: pace (enum), tags, suitable months, seasonal rates.
- Translation-level: title, summary, whom it suits, signature experience, itinerary text.
- Slice 4 may adjust fields through new migrations.
- Tour catalog fixtures live in src/test only. Slice 5 seeds the launch questionnaire and its mapped tags and weights in
  Flyway.

## Fixtures (src/test)

Templates covering: exact-date gap, partial month, month split across two adjacent rates, month fully
covered by one rate, rate boundary days, no rates; translations in HY/EN/RU as published, draft and
withdrawn; tags and suitable months.

Vahe Avetikyan is the editorial approver for the 12 specialist-supplied launch tours.
Vahe confirmed the sign-off process. After staff entry in slice 4, Vahe reviews each tour and records approval
or requested changes against its template ID. Staff return revised tours to Vahe for approval.

## Inquiry link

- Add nullable inquiry.tour_template_id with an ON DELETE RESTRICT foreign key through a new versioned
  migration after V3__add_inquiry_closed_at.sql. Withdraw templates referenced by inquiries.
  The [deletion increment](admin-callback-plan.md#7-record-creators-and-delete-content)
  permits confirmed deletion of an unreferenced template.
- The server computes the estimate at submission from template plus startDate or preferredMonth.
  The client supplies the template id alongside the existing inquiry fields. The server owns the
  translation and estimate fields. Catalog prices are previews that can change before submission.
  Store the package and estimate resolved at submission, and render that frozen state for agents.
- The catalog may omit dates and show no price. Submission retains the existing requirement for either
  startDate and endDate or preferredMonth.
- Keep schema_version in its separate inquiry_snapshot column, as required by PLAN section 2a.
  Continue writing version 1 for destination-only inquiries. Write version 2 for package inquiries with
  version 1 fields plus `tour` {templateId, language, title} and
  `estimate` {kind PRICE|REQUEST_QUOTE, amd, rateId, basis DATE|MONTH}.
  PRICE stores the whole-package AMD amount and matched rate id. REQUEST_QUOTE omits amd and rateId.
- Inquiry.java currently accepts only InquirySnapshot.SCHEMA_VERSION, and InquiryRepository writes that
  single constant. Introduce explicit version 1 and 2 decoding and write the version for each payload.
  Preserve stored version 1 rows. Keep rejection of unsupported versions explicit.
- Extend inquiry-detail.html to render frozen tour and estimate fields when present. Version 1 detail
  pages continue to render their original fields. Later catalog edits never rewrite stored snapshots.
- InquiryService currently compares snapshot record equality. For replay, compare only normalized
  destination, party size, date mode and dates, traveler name, selected contact method and value,
  consent notice version, and nullable template id, as required by ADR 0004. Historical version 1
  submissions have a null template id. Ignore unselected contacts, consent timestamp, snapshot version,
  resolved language, title, rate and computed estimate when comparing.
- After validating the signed key and submission inputs, resolve the existing UUID through the current
  concurrency-safe reservation flow. An identical replay returns the original confirmation before
  current catalog publication or pricing lookup and before consuming Turnstile. A changed submission
  returns HTTP 409. Replays preserve the original snapshot and create no additional notification.
- For a new package inquiry, reject a template without a published translation in the active language,
  then compute and freeze its title and estimate in the existing submission transaction.

## Compatibility acceptance

- Verify version 1 and version 2 agent rendering and separate schema_version persistence.
- Verify identical retries after price edits, title edits, translation withdrawal and request-language
  changes return the original confirmation and frozen snapshot.
- Verify changed template ids and normalized submission fields return HTTP 409, including concurrent
  retries, with one inquiry and one notification.
- Verify the submission-time estimate is retained when a catalog preview price changes before submission.
