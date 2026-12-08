# Slice 4 notes (decisions for this slice)

## Publishing

- Check the shared template and the selected translation together when publishing or republishing.
  Require one pace (RELAXED, MODERATE, or ACTIVE), at least one suitable month (1–12), at least
  one interest tag, and at least one assigned country after
  [geographic cutover](admin-callback-plan.md#6-migrate-geographic-eligibility). Budget band and group
  type tags are optional. Grandfather visibility for existing published tours awaiting assignment.
- Require title, summary, whom it suits, signature experience, and itinerary text in the selected
  language. Null, empty, and whitespace-only text (including spaces, tabs, and line breaks) is blank.
  A draft may contain empty text. Sibling translations may be incomplete or absent.
  Apply the [rich-text publication rules](admin-callback-plan.md#9-add-rich-text-for-blog-bodies) to
  summary, whom it suits, signature experience, and itinerary after their conversion.
- Apply the same checks to edits of published copy. While any translation is published, reject a
  shared edit that would take the template below a publication minimum.
- Seasonal rates are optional. A template with zero rates can publish. For an uncovered departure
  date or a preferred month without one rate covering every day, show “Request a quote” in the
  active language and keep the inquiry available. Before date selection, show no price.

## Tags and Slice 5 matching

- Keep the existing globally unique `tag.code` as the stable key and preserve tag IDs and
  template assignments. Each key has a fixed category (interest, pace, budget band, group type,
  or region) and one nonblank editor-managed label in each of HY, EN, and RU. Display the active
  language's label. Editors can correct a label without changing the key or its meaning.
- Keep template pace as the single editor input for pace. Map RELAXED, MODERATE, and ACTIVE to
  the pace keys `relaxed`, `moderate`, and `active` respectively. Derive that one membership
  for scoring so a second pace cannot be assigned through the tag picker.
- Show the active-language name, type, and code separately. Group the tour picker by type.
  After cutover, retain legacy region tags and assignments as migration history.
- Slice 5 derives geographic eligibility from destination assignments. Match weighted preferences by
  category and key and resolve contributing keys to localized labels for match reasons. Questionnaire mappings, scoring
  weights,
  and normalization belong to Slice 5 under ADR 0002.

## Status and visibility

- A new translation starts in DRAFT. Allow DRAFT → PUBLISHED, PUBLISHED → WITHDRAWN, and
  WITHDRAWN → PUBLISHED after the usual publish checks. Reject PUBLISHED → DRAFT.
- `/tours` lists only PUBLISHED rows in the active language and returns an empty list with HTTP 200
  if none qualify. `/tours/{id}` and `/tours/{id}/price` return HTTP 404 for an unknown ID or a
  missing, DRAFT, or WITHDRAWN translation, even when another language is published.
- Withdrawing HY leaves published EN and RU accessible. After the last published translation is
  withdrawn, every language omits the template from its list and returns 404 on its detail URL.
  Retain the template and ID for existing inquiries and future republication.

## Staff editing

- Use `/staff/editor/tours` for the list and creation, and `/staff/editor/tours/{id}` for shared
  fields. Under that template URL, use `/translations/{language}` for copy, with POST actions at
  `/publish` and `/withdraw` beneath the translation URL. Use `/rates` for seasonal prices.
  Manage tag definitions at `/staff/editor/tags`.
- Require the editor role for every form and submission under these routes. Editor-only and
  dual-role accounts have access. Authenticated agent-only accounts receive HTTP 403 (ADR 0003).
- Rate dates are inclusive. Two ranges on the same template that share a day overlap. A rate
  starting the day after another ends is valid. When editing, exclude the rate's own ID from the
  overlap check. PostgreSQL's `seasonal_rate_no_overlap` constraint also covers concurrent writes.
  On that violation, roll back and redisplay the submitted dates and amount with a message-bundle
  validation error on the date range. Handle other database errors separately.
- Reject stale saves. Compare the original form values with current stored values under a write
  lock in the save transaction. Serialize template edits, including publication checks, on the
  template row and tag definition edits on the tag row. On a conflict, preserve the submitted
  values and prompt the editor to reload. This policy requires no `@Version` field.

## Acceptance

- Exercise the editor flow from creation through publication without rates, rate editing,
  withdrawal in one language, withdrawal of the last translation, and republication at the same ID.
  Check list, detail, and price visibility at each transition.
- Check each missing required field and blank-text case, incomplete sibling drafts, label edits
  preserving matching keys, and shared edits that would invalidate a published tour.
- Cover editor-only, dual-role, and agent-only requests. With PostgreSQL, verify that racing
  overlapping rates yield one saved rate and one form error. Two edits from the same original
  form must retain the first saved change and show the second editor a conflict.

## Editorial approval

- Vahe Avetikyan reviews each of the 12 launch tours and records approval or requested changes
  against its template ID outside the app. Staff return revised tours to Vahe for approval.
  Editors confirm sign-off through this external process before publishing.
