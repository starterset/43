# Slice 5 notes (decisions for this slice)

## Eligibility and pricing

- Use the MVC-resolved language. Consider only templates with a PUBLISHED translation in that
  language. After geographic cutover, a Lori answer requires explicit membership in Lori under
  Armenia. A tour assigned to both Lori and Tavush qualifies, a Tavush-only tour is excluded,
  and a Lori tour published only in EN is excluded when browsing in HY. “No preference” skips
  the geographic filter.
- Apply the region filter as a hard eligibility check. Exclude region keys from the score and
  its reasons. Explain positive contributions with localized tag labels.
- Budget bands are editor-managed tag keys without AMD boundaries. A midrange answer maps to
  the midrange key and matches any eligible tour with that tag, including a
  tour without a seasonal rate. A tour without that tag contributes zero for that preference,
  regardless of its price.
- The Slice 5 pricing decision is to label the Level A estimate as a whole-package AMD rate.
  This supersedes the PRD's per-person display wording for the shortlist. Follow Slice 3's
  date and month rules. Show “Request a quote” when the selected date or month lacks coverage
  under those rules. Omit the price before date selection. Apply price lookup after ranking.
  Slice 6 covers Level B adjustments and estimate precision.

## Questions and mappings

- Keep the mobile flow to 6–8 ordered questions. Each question has a stable key, an answer type,
  a required or optional setting, and localized prompts in HY, EN, and RU. Choice options belong
  to a question and have stable keys and localized labels in the same languages. Editors manage
  questions, options, mappings, and weights.
- An option can map to multiple existing tag keys, with a nonnegative weight on each mapping.
  Store selections by stable keys and derive the weighted profile from the current answers.
  Replacing an answer removes its prior contributions. An optional skip has no mappings.
- Use one typed region, country, or subregion target per geographic choice, or “No preference”
  with no target. Use destination assignments for eligibility and weighted tag mappings for scoring.
- Editors can clear the definition and rebuild it while questionnaire entry is unavailable.
  Preserve journeys, completion attribution, and cohort outcomes. Reopening requires a valid flow.
  Capture the dates or preferred month as structured profile fields for pricing.

## Level A scoring

- For each scoring category and key, sum the weights from selected answer mappings, then
  multiply that sum once by the matching `questionnaire_scoring_weight` value. Missing mapping
  weights contribute zero. A missing scoring weight makes the key's profile weight zero.
- Divide the sum of profile weights for template memberships by the total profile weight.
  Derive the single pace membership from template pace and use the same weight lookup for
  pace. Return an empty shortlist when the total profile weight is zero.
- Use exact fixed-point integer weights to rank positive numerators in descending order, then
  use ascending template ID to break ties. Return up to three templates with the matching
  keys whose profile weights are positive.
- For selected mapping weights history 1.0, nature 0.5, and relaxed pace 1.0, with scoring
  weights history 3, nature 2, and relaxed pace 2, the profile weights are history 3,
  nature 1, and relaxed pace 2, totaling 6. Template A (history, relaxed) scores 5/6.
  Template B (nature, relaxed) scores 3/6. Template C scores zero and is excluded.

## Routes and private shortlist

- Use `GET /questionnaire` to enter or resume, and `GET` and `POST /questionnaire/steps/{n}`
  to view and submit steps. Link back to answered steps for revisions. After validation, advance
  to the next step or to `GET /questionnaire/results` when the flow is complete.
- Use `/staff/editor/questionnaire` for questionnaire editing. Require the editor role for its
  forms and submissions. Use the same server-side validation and scoring with standard forms
  and HTMX.
- Keep answers, the Opaque Completion Identifier, and the displayed shortlist in the server
  session. Reuse the displayed shortlist on reload in the same language. Revising an answer
  invalidates it. A language change requires a fresh result in the active language. Check current
  publication before serving a stored shortlist and refresh it if a result has lost eligibility.
- Serve private results with `Cache-Control: no-store`. Keep the identifier out of URLs. Redirect
  expired sessions to the questionnaire entry and incomplete journeys to the first unanswered
  required step. Individual public tour pages remain shareable.
- For an empty shortlist, offer to revise answers or send preferences to an agent. Slice 6 carries
  the displayed profile, ranked results, match reasons, and prices from the session into the
  immutable inquiry snapshot. Use the displayed values when freezing a submitted inquiry.

## Measurement

- Count a start on the first valid submission of question 1. Create the journey and issue its
  random Opaque Completion Identifier then. Revisiting or resubmitting question 1 in that journey
  reuses the identifier. Opening the questionnaire or submitting an invalid answer adds no start.
- Count a completion when the server first successfully renders results for the journey.
  Record the completion timestamp and whether that first shortlist was empty. Enforce one start
  and at most one completion per identifier in persistent measurement data. Use a unique
  constraint so concurrent results requests cannot record a second completion or change its flag.
- Reloads, answer revisions, and language changes reuse the same identifier and preserve the first
  completion timestamp and zero-match flag. Keep contact details and individual answers out of
  metric labels.
- Slice 6 associates questionnaire-assisted inquiries with the identifier, including zero-match
  referrals. Keep this identifier distinct from the ADR 0004 submission key. Count a completion
  with at least one attributed inquiry once in its original completion cohort. Direct inquiries
  are excluded. Use the same attribution for booked outcomes.

## Acceptance

- Verify the worked scores, an explicit zero, a missing mapping weight, a missing scoring
  weight, a zero-vector profile, all eligible templates scoring zero, and exactly one positive
  match. Cover tied scores, the three-result limit, changed weights, and revised answers.
- Exercise region filtering in different publication languages and budget matching with missing
  rates. Check that the whole-package rate and “Request a quote” follow the selected date or month.
- Verify that a valid first answer counts one start, the first results render counts one
  completion, and concurrent renders, reloads, and revisions preserve the first zero-match flag.
  Check that a separate or expired session cannot retrieve the shortlist.
