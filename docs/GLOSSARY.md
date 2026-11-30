# Glossary — Personalization and Inquiry Domain

This glossary defines core terminology used across the personalization, catalog, pricing, questionnaire, and inquiry snapshot domains for the Armenia and outbound tours platform.

| Term | Definition |
|---|---|
| **Tour Template** | A specialist-curated base itinerary (published in 1–3 languages) defining pace, signature experiences, suitable seasons, base metadata, and template-specific Level B options. |
| **Seasonal Rate** | A whole-package pricing record tied to specific date ranges for a tour template. Overlapping rates for the same template are prevented by database constraints. |
| **Preferred Month Rate** | A single price shown for a preferred month only if one seasonal rate covers every day of that calendar month. Otherwise, displays "Request a quote". |
| **Traveler Profile** | The transient state captured during the questionnaire flow, containing weighted interests, pace, budget band, group type, requested region, and dates or preferred month. |
| **Opaque Completion Identifier** | An anonymized, session-scoped completion token used exclusively to calculate conversion rates without associating metric counters with visitor PII. |
| **Scoring Weight** | Editor-maintained numerical weights assigned to questionnaire attributes and tour tags, determining relative importance during Level A recommendation ranking. |
| **Weighted Preference Fit (Level A)** | The algorithm score calculating how well a tour template's tags and metadata match a traveler's weighted questionnaire profile, used to rank up to three eligible recommendations. |
| **Level B Itinerary Adjustment** | Editor-defined activity swaps, optional excursions, and associated per-person AMD price adjustments selected by the traveler to customize a tour template. |
| **Inquiry Snapshot** | An immutable JSONB capture stored at submission time containing the traveler profile, ranked recommendations, match reasons, displayed prices, and Level B selections. |
| **Lead Notification** | An asynchronous email dispatched to the shared staff inbox upon successful inquiry submission, containing an authenticated admin link and retry resilience. |
| **Private Shortlist** | The traveler's temporary view of ranked recommendations generated from their questionnaire responses, kept in session without public permalinks. |
