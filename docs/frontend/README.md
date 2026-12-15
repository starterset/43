# Frontend launch design

Help couples, families and small groups discover trips in Armenia and abroad on a phone. **Find my tour** opens the
questionnaire from the header. The homepage matcher submits the first answer directly. Visitors can also
browse tours or request a callback. Follow
the [page sequence and verification plan](DELIVERY.md), [PRD](../PRD.md), [delivery slices](../PLAN.md)
and [binding ADRs](../adr/).

The [UI redesign plan](landing-page-plan.md) specifies the shared shell, homepage, featured-tour editor
control, and delivery order. Use these design conventions across public and staff pages.

## Existing interface

- Thymeleaf renders the public pages, traveler forms, staff screens, and errors. The shared layout supplies
  the head, header, language switch, and footer. About and Contacts footer links depend on publication in the active
  language.
- The destination catalog groups tours by region and country. The tour price panel, questionnaire, itinerary
  previews, and agent detail use HTMX. Keep interface copy in the three message bundles and editor-authored
  translations in the database.
- The pinned build scans templates from the checked-in Tailwind input. The site ships compiled Tailwind 4.3.5,
  HTMX 2.0.11, the 43 Travel logo, and the credited homepage
  landscape. [Asset build](../FOUNDATION.md#local-frontend-assets)

## Design system

| Element               | Proposed specification                                                                                                                                                                                                                                                                                                                                                                                                       |
|-----------------------|------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|
| Palette               | Use obsidian `#0B0D10` for the shell, charcoal `#161A20` for the matcher, and white and alabaster `#F8F9FA` for content. Use ember `#E85D3F` for accents and primary actions, with obsidian button text and `#E15638` hover to maintain contrast.                                                                                                                                                                            |
| Type                  | Self-host Instrument Serif for display and Plus Jakarta Sans for body and controls, with Noto Serif and Noto Sans coverage for Armenian and Cyrillic. Include the font licenses. Proof mixed-script labels and italic emphasis in HY/EN/RU. Use responsive headings and 1.6 body line height.                                                                                                                                |
| Layout                | Use an 80rem outer container, 24px gutters below 1024px and 48px above, with a 65-character reading measure where appropriate. Use rounded cards and pill actions. Allow localized text and controls to wrap.                                                                                                                                                                                                                |
| Navigation and forms  | Provide skip navigation, a linked logo and wordmark, responsive section links, and a language picker with the current language identified. Place staff access in the footer. Give controls visible focus, persistent labels, and linked field errors. Announce refreshed estimates.                                                                                                                                          |
| Photography and price | Use the credited landscape and questionnaire layout from the [landing-page plan](landing-page-plan.md). Use closely spaced destination tiles with readable labels over cover photos and branded text tiles as fallbacks. Reserve image dimensions and lazy-load below the fold. Lead with whole-package AMD, then per-person AMD wherever calculated. An unknown rate shows **Request a quote** and keeps inquiry available. |

## Decisions and assets

Use [logo.jpg](../../src/main/resources/static/assets/logo.jpg) for the linked home mark. Keep the
current language switch's context URLs, eligible languages, and current-language indicator. Package fonts and compiled
assets locally.

Use the existing [homepage landscape](../../src/main/resources/static/assets/home-landscape.webp) with its photo
credit. Follow the supplied sketch for the hero and use the shared card styles for destination grids.

Agency editors supply rights-cleared region and country photos through the destination editor. Review mobile
crops, three-script typography, and translated CTA copy.
