# Product

<!-- impeccable:product-schema 1 -->

## Platform

web

## Users

- **Travelers:** Couples, families, solo travelers, and small groups exploring outbound and Armenia tours, browsing
  catalog/services/blog content, or completing the guided matcher to request a curated trip callback.
- **Agency staff:** Editors maintaining multilingual content, editorial photography, destinations, tags, and the
  questionnaire; agents claiming and tracking callback inquiries and preparing manual quotes; dual-role staff holding
  both grants.

## Product Purpose

Help travelers find a curated tour that fits, adjust package options, and reach a travel specialist who receives the
full request context to confirm availability and prepare the final quote.

## Positioning

A server-rendered multilingual travel catalog and three-minute guided matcher with deterministic seasonal pricing,
activity swaps and optional extras, and immutable v5 inquiry snapshots—without online checkout or automated supplier
booking.

## Operating Context

- Spring Boot 4.2, Java 25, PostgreSQL, Thymeleaf, HTMX, and compiled local Tailwind CSS.
- Supports Armenian (`hy`, default), English (`en`), and Russian (`ru`) audiences on public and staff surfaces.
- Staff editing and traveler form updates work without JavaScript; new callback submissions require JavaScript and
  server-side Turnstile verification.

## Capabilities and Constraints

- Independent language editions (`Not created`, `Draft`, `Published`, `Withdrawn`) for tours, services, blog articles,
  and fixed pages; shared localized names (no publication status) for destinations and tags.
- UUIDv4 external identifiers across public and staff routes ([ADR 0005](docs/adr/0005-external-identifiers.md)).
- Inclusive JPEG/PNG upload limits of 5 MiB, 8192 px per side, and 24 million pixels with automatic resizing and
  PostgreSQL storage; cover crops require at least 1280 × 720 original pixels.
- Armenia residency and 90-day closed-inquiry retention.
- Non-goals: online checkout, live supplier availability, automated final quotes, public shortlist links, and
  marketing outreach.

## Brand Commitments

- **43 Mghon Travel Agency** (`43mghon.am` in EN/RU, `43 Մղոն.am` in HY).
- Pinned self-hosted fonts (`Instrument Serif`, `Plus Jakarta Sans`, `Noto Serif` and `Noto Sans` for Armenian and
  Cyrillic) and existing assets (`43.webp`, `home-landscape.webp`).

## Evidence on Hand

- Existing brand and layout assets in `src/main/resources/static/assets/`.
- Product specifications in [docs/PRD.md](docs/PRD.md), [docs/CONTRACT.md](docs/CONTRACT.md),
  [docs/frontend/README.md](docs/frontend/README.md),
  [docs/staff-ui-consistency-plan.md](docs/staff-ui-consistency-plan.md), and [GLOSSARY.md](GLOSSARY.md).
- Do not fabricate testimonials, ratings, or unverified agency metrics.

## Product Principles

- Keep labels and workflows clear across Armenian, English, and Russian scripts.
- Favor explicit saves, validation, and stale-edit recovery over hidden automation.
- Keep server-enforced validation and no-JS fallbacks intact alongside HTMX enhancements.
- Separate public traveler surfaces from Operate-mode staff workbenches.

## Accessibility & Inclusion

Target WCAG 2.2 AA: 4.5:1 normal text contrast, 3:1 control boundaries, 44 × 44 CSS px primary targets, full keyboard
and screen-reader operability, and non-color-only publication status indicators across `hy`, `en`, and `ru`.
