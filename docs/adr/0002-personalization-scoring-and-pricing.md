# ADR 0002 — Deterministic Scoring, Seasonal Pricing Resolution, and Immutable Snapshot Decoupling

**Status.** Accepted.

## Context
The personalization domain requires robust, deterministic behavior for ranking tour templates (Level A), resolving seasonal pricing across date boundaries and month-only selections, calculating Level B itinerary adjustments, and freezing submitted inquiries into immutable agent snapshots.

## Decisions

1. **Scoring Model (Level A):**
    - Match eligible templates by a normalized dot-product over interests, pace, budget bands, and
      group types. Only templates published in the active language with an assigned country are
      eligible. Apply one requested geographic target as a hard eligibility filter before scoring.
      Match against live catalog assignments. A country target matches an assigned country. A region
      target matches the parent region of any assigned country. A subregion target requires an explicit
      subregion assignment. “No preference” skips the geographic filter. Exclude geography from the
      numerator, denominator, and reasons.
    - For each scoring `(category, key)`, sum the nonnegative weights on the selected answer
      mappings. Missing mapping weights contribute zero and are flagged in the editor. Skipped
      optional answers supply no mappings. Explicit zero weights are valid.
    - Multiply that sum once by the configured `questionnaire_scoring_weight` value `W[c,k]`
      to get `P[c,k]`. A missing `W[c,k]` makes `P[c,k] = 0`.
    - Template membership is binary. Derive the single pace membership from template pace and use
      the same scoring weight lookup for pace as for every other scoring category.
    - If `sum(P) = 0`, return an empty shortlist. Otherwise, the score is the sum of `P[c,k]`
      for template memberships divided by `sum(P)`. The score is in `[0, 1]`. Reasons are the
      matching template keys with strictly positive `P[c,k]`.
    - Represent the resulting profile weights as exact fixed-point integers on a shared scale.
      Rank templates with positive numerators by descending numerator (the denominator is shared),
      then by ascending template ID (database creation order). Return up to three results.
      Rank before any display rounding.
    - For selected mapping weights history 1.0, nature 0.5, and relaxed pace 1.0, with scoring
      weights history 3, nature 2, and relaxed pace 2, the profile weights are history 3,
      nature 1, and relaxed pace 2, totaling 6. Template A (history, relaxed) scores 5/6.
      Template B (nature, relaxed) scores 3/6. Template C has no matching scoring keys and
      scores zero, so the shortlist contains A followed by B.

2. **Seasonal Pricing Resolution:**
   - Departure-date matching uses whole-package rates where the departure date falls inclusive within the seasonal rate date range (`start_date <= departure_date <= end_date`).
   - For month-only selections, a single price is displayed *only* if a single seasonal rate covers 100% of the calendar days in that month. If multiple rates apply or days fall outside defined rates, the system displays "Request a quote".

3. **Level B Adjustments and Snapshot Decoupling:**
    - Swappable itinerary activities require explicit `[[key|label]]` markers.
   - Level B adjustments apply editor-configured AMD deltas to the base seasonal package price. Negative net adjustments cannot reduce package price below zero.
   - Upon inquiry submission, the complete state (profile answers, ranked recommendations with match reasons, base/adjusted prices, and selected Level B options) is serialized into an immutable PostgreSQL `JSONB` snapshot column (`inquiry_snapshot`).
   - Subsequent editorial updates to tour templates, pricing, or scoring weights will never mutate historical snapshots viewed by agents.

## Consequences
- Guarantees reproducible recommendations and audit-safe inquiry records.
- Eliminates ambiguity in seasonal rate boundaries and edge-case pricing displays.
