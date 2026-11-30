# ADR 0002 — Deterministic Scoring, Seasonal Pricing Resolution, and Immutable Snapshot Decoupling

**Status.** Accepted.

## Context
The personalization domain requires robust, deterministic behavior for ranking tour templates (Level A), resolving seasonal pricing across date boundaries and month-only selections, calculating Level B itinerary adjustments, and freezing submitted inquiries into immutable agent snapshots.

## Decisions

1. **Scoring Model (Level A):**
   - Matching uses a normalized dot-product over weighted tags (interests, pace, budget band, group type, and region).
   - Missing or skipped optional answers contribute zero weight.
   - Tie-breaking is strictly deterministic: primary sort by descending score, secondary sort by ascending tour template ID (database creation order), ensuring identical results across requests.

2. **Seasonal Pricing Resolution:**
   - Departure-date matching uses whole-package rates where the departure date falls inclusive within the seasonal rate date range (`start_date <= departure_date <= end_date`).
   - For month-only selections, a single price is displayed *only* if a single seasonal rate covers 100% of the calendar days in that month. If multiple rates apply or days fall outside defined rates, the system displays "Request a quote".

3. **Level B Adjustments and Snapshot Decoupling:**
   - Level B adjustments apply editor-configured AMD deltas to the base seasonal package price. Negative net adjustments cannot reduce package price below zero.
   - Upon inquiry submission, the complete state (profile answers, ranked recommendations with match reasons, base/adjusted prices, and selected Level B options) is serialized into an immutable PostgreSQL `JSONB` snapshot column (`inquiry_snapshot`).
   - Subsequent editorial updates to tour templates, pricing, or scoring weights will never mutate historical snapshots viewed by agents.

## Consequences
- Guarantees reproducible recommendations and audit-safe inquiry records.
- Eliminates ambiguity in seasonal rate boundaries and edge-case pricing displays.
