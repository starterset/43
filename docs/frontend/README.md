# Frontend launch design · for review

Help couples, families and small groups discover trips in Armenia and abroad on a phone. **Find my tour** submits the
first questionnaire answer. Browsing tours and requesting a callback remain direct alternatives. Follow
the [page sequence and verification plan](DELIVERY.md), [PRD](../PRD.md), [delivery slices](../PLAN.md)
and [binding ADRs](../adr/).

## Existing interface

- The 37 Thymeleaf templates cover the traveler journey, editorial content, staff screens and errors. The shared layout
  supplies the head, language switch, header and footer. Both landmarks currently disappear when neither About nor
  Contacts is published. Most pages repeat a narrow stone-colored layout, with the language switch inside the content.
- The editor has shared layout and error fragments. The tour price panel, questionnaire content, itinerary previews and
  agent detail have HTMX swap targets. Button and field styles repeat across pages. The generic error page gives the
  same guidance for different failures.
- The Armenian default, English and Russian bundles each contain 332 entries. Existing tests check key parity. The
  callback month placeholder is literal, and some price displays give an AMD amount without its package basis. Keep
  interface copy in bundles and editor-authored translations in the database.
- The pinned build scans templates using a temporary Tailwind input. Assets include compiled Tailwind 4.3.5, HTMX 2.0.11
  and the inquiry date helper. Local photography and type assets still need
  sourcing. [Asset build](../FOUNDATION.md#local-frontend-assets)

## Design system

| Element               | Proposed specification                                                                                                                                                                                                                                                                                              |
|-----------------------|---------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|
| Palette               | Basalt `#202B30` text on cool mist `#F4F7F6`. Sevan blue `#075B78` for links and standard actions. Tuff pink `#F1DAD4` for secondary surfaces. Reserve pomegranate `#A12641` for **Find my tour**. Use white text on filled blue or red buttons.                                                                    |
| Type                  | Proof Noto Serif headlines and Noto Sans body with their Armenian companions. Check actual HY, RU and EN headings, mixed-script names, numerals and punctuation. Self-host approved WOFF2 files with licenses. Use a rem scale equivalent to 14/16/20/28/36/48 px and body line-height 1.55.                        |
| Layout                | Use 16 px mobile gutters, a 72 rem outer width and 65-character reading measure. Use 4/8/12/16/24/32/48/64 px spacing and 8/16 px control/panel radii. Left-align sentence-case copy. Let controls wrap and sections grow with translations.                                                                        |
| Navigation and forms  | Provide a skip link, linked wordmark, wrapping navigation and language names with the current language identified. Preserve each page’s eligible languages and context links. Put staff access in the footer. Give controls visible focus, persistent labels and linked field errors. Announce refreshed estimates. |
| Photography and price | Use an agency landscape with a mobile crop and an opaque reading panel. Serve sized WebP images locally, reserve dimensions and lazy-load below the fold. Lead with whole-package AMD, then per-person AMD wherever calculated. An unknown rate shows **Request a quote** and keeps inquiry available.              |

## Decisions and assets

For Frontend Increment 1, use the localized home title as the linked home label while the agency reviews the wordmark.
Keep the language switch in its current page-level placement and preserve its context URLs, eligible languages and
current-language indicator. Use the existing system fonts and pinned local assets.

**Selected during planning:** embed the live first question, resume existing journeys, proof a type pairing and use
agency photography. Preserve routes, server-side rules, publication visibility, CSRF and existing JavaScript-optional
flows.

**Needed from the agency:** approve wordmark spelling or supply the logo, provide rights-cleared Armenia and outbound
photographs with location and credit requirements, and review mobile crops and translated CTA copy. Approve the
three-script specimen and licenses before adding fonts. Any new dependency or tool requires separate approval.
