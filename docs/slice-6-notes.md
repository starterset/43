# Slice 6 notes (decisions for this slice)

> Snapshot v1–v4 write instructions below describe the original slices. Once the
> [keyed destination increment](admin-callback-plan.md#4-select-a-callback-destination)
> ships, new writes use v5 and prior versions remain readable and replayable.

## Itinerary adjustments and pricing

- Use the whole-package seasonal base from Level A. Apply each selected delta once per package,
  regardless of party size. Show both the estimated total for the whole party and the estimated
  price per person, with an explicit label and AMD unit for each.
- Use integer AMD for rates, signed option deltas, and estimates. Sum all selected deltas exactly,
  add the displayed base, then apply the ADR 0002 floor once: `max(0, base + sum of deltas)`.
  Validate new traveler counts from 1 to 999 before calculating an estimate.
  Divide the floored total by the positive party size and round half up to whole AMD once for
  the per-person display. Keep the exact whole-party total.
- For four travelers, a 100,000 AMD base, a −15,000 AMD swap, and a +7,002 AMD excursion
  give 92,002 AMD for the party. The exact share is 23,000.5 AMD, so display 23,001 AMD per
  person. Removing the swap restores the original activity and gives 107,002 AMD for the party
  and 26,751 AMD per person. Removing the excursion as well restores 100,000 AMD and 25,000 AMD
  respectively. Recompute from the displayed base and remaining choices each time.
- A 10,000 AMD base with a −15,000 AMD swap and a +3,000 AMD extra gives 0 AMD in either
  selection order. Use the rate covering the departure date inclusively, or one rate covering
  the entire preferred month. If the month spans two rates or coverage is missing, keep the
  itinerary, labels, and deltas, show “Request a quote,” and allow submission.

## Displayed itinerary and inquiry snapshot

- Slice 3 prices direct package inquiries at submission. For a results inquiry, slice 5 and
  PLAN section 6 require the values the traveler saw. Use the server-held shortlist and
  recalculate choices against the selected template's displayed options. If the submitted
  selection differs from the last preview, show its itinerary and estimate for confirmation.
- Snapshot version 3 covers every questionnaire-assisted inquiry. Keep the version
  in the separate `schema_version` column. Carry forward the v2 fields `destination`, `partySize`,
  `startDate`, `endDate`, `preferredMonth`, `tour`, and `estimate`. For a selected package, keep
  its template ID, language, and displayed title in `tour` and its displayed base in `estimate`.
  A priced base carries the AMD amount, rate ID, and DATE or MONTH basis. A quote request
  carries the basis and omits the amount and rate ID.
- Freeze the profile with answer keys, localized prompts and answer labels, dates or month, and
  derived profile weights. Store the ranked results in display order, each with its template ID,
  language, title, reason keys and displayed reason text, and displayed base price or quote state.
- Freeze the final itinerary text and the selected Level B choices in display order. For each
  choice keep its stable key, swap or extra type, affected activity for a swap, displayed label,
  and signed AMD delta. Store the final `adjustedEstimate` as PRICE with both displayed integer
  amounts (`partyTotalAmd`, `perPersonAmd`) or REQUEST_QUOTE with both amounts omitted.
- If four travelers saw a 100,000 AMD base and “Lake excursion” at +7,002 AMD, editing the extra
  to +9,000 AMD before submission still gives the agent the displayed label, +7,002 AMD delta,
  107,002 AMD party total, and 26,751 AMD per person. For a zero-match referral, store the profile
  and an empty ranked list and omit the tour, itinerary, and estimates.
- Continue writing v1 for direct destination inquiries and v2 for direct package inquiries.
  Dispatch agent rendering by stored version: v1 shows the original inquiry fields, v2 adds
  its frozen tour and estimate, and v3 includes the displayed journey. Read historical JSON
  as stored, without a backfill or live catalog lookup. Reject unsupported versions explicitly.

## Submission replay

- Follow ADR 0004 when comparing normalized submission fields. Compare destination,
  party size, date mode and dates, traveler name, selected contact method and value, consent
  notice version, and nullable template ID. Include selected swap keys by activity
  and the set of extra keys. Exclude display order, labels, rankings, rates, deltas, estimates,
  and the server-owned completion identifier. Preserve the original attribution on replay.
- With the same valid submission UUID, sending extras A and B in reverse order returns the
  original confirmation even if their prices changed. Removing B or replacing a swap returns
  HTTP 409. Compare against the committed inquiry before consulting the current session or
  catalog or consuming Turnstile. Concurrent retries yield one inquiry and one notification.

## Measurement

- Store attribution in a nullable, non-unique `inquiry.questionnaire_completion_id` UUID referencing
  `questionnaire_journey.opaque_id`. For each new assisted inquiry, take the completed journey's
  identifier from the server session and persist it in the submission transaction. Include
  zero-match referrals. Direct inquiries leave it null. The ADR 0004 submission UUID remains
  unique per submission.
- Assign the cohort from the journey's first `completed_at`. Count completed journeys with at
  least one attributed inquiry and divide by all completed journeys in that cohort. Suppose
  March has three completions: one generates two April inquiries, one sends a zero-match
  referral, and one sends none. A separate direct inquiry arrives in April. March conversion is
  2/3. Attribute later booked outcomes through the same journey link.

## Acceptance

- Exercise answers through agent view, including adding, replacing, and removing a choice.
  Check both displayed amounts, half-up rounding, the floor in both selection orders, and an
  unpriced submission.
- Edit a tour title, scoring weight, and option delta between preview and submission. Verify
  the agent sees the original ranking, reasons, itinerary, and prices. Render stored v1, v2,
  v3 selected-tour, and v3 zero-match examples.
- Exercise concurrent identical and changed-choice replays. Check the confirmation or 409,
  original snapshot and attribution, and single notification. Verify the March cohort example,
  including the direct inquiry and a later booking.
