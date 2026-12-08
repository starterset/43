# Frontend launch design

Help couples, families and small groups discover trips in Armenia and abroad on a phone. **Find my tour** submits the
first questionnaire answer. Browsing tours and requesting a callback remain direct alternatives. Follow
the [page sequence and verification plan](DELIVERY.md), [PRD](../PRD.md), [delivery slices](../PLAN.md)
and [binding ADRs](../adr/).

## Existing interface

- The 37 Thymeleaf templates cover the traveler journey, editorial content, staff screens and errors. The shared layout
  supplies the head, language switch, header and footer. About Us and Contacts already depend on publication in the
  active language. Most pages use a narrow layout,
  and the catalog lists tours without destination grouping.
- The editor has shared layout and error fragments. The tour price panel, questionnaire content, itinerary previews and
  agent detail have HTMX swap targets. Button and field styles repeat across pages. The generic error page gives the
  same guidance for different failures.
- The Armenian default, English and Russian bundles each contain 332 entries. Existing tests check key parity. The
  callback month placeholder is literal, and some price displays give an AMD amount without its package basis. Keep
  interface copy in bundles and editor-authored translations in the database.
- The pinned build scans templates using a temporary Tailwind input. Assets include compiled Tailwind 4.3.5, HTMX 2.0.11
  and the inquiry date helper. The repository includes the 43 Travel logo and the credited homepage
  landscape. [Asset build](../FOUNDATION.md#local-frontend-assets)

## Design system

| Element               | Proposed specification                                                                                                                                                                                                                                                                                                                                                                                                         |
|-----------------------|--------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|
| Palette               | Use navy and teal drawn from the 43 logo for navigation and standard actions. Use basalt `#202B30` text on cool mist `#F4F7F6` and tuff pink `#F1DAD4` for secondary surfaces. Reserve pomegranate `#A12641` for **Find my tour**. Use white text on filled action buttons.                                                                                                                                                    |
| Type                  | Proof Noto Serif headlines and Noto Sans body with their Armenian companions. Check actual HY, RU and EN headings, mixed-script names, numerals and punctuation. Self-host approved WOFF2 files with licenses. Use a rem scale equivalent to 14/16/20/28/36/48 px and body line-height 1.55.                                                                                                                                   |
| Layout                | Use 16 px mobile gutters, a 72 rem outer width and 65-character reading measure. Use 4/8/12/16/24/32/48/64 px spacing and 8/16 px control/panel radii. Left-align sentence-case copy. Let controls wrap and sections grow with translations.                                                                                                                                                                                   |
| Navigation and forms  | Provide a skip link, linked 43 logo, responsive navigation and language names with the current language identified. Preserve each page’s eligible languages and context links. Keep staff access visible in the header and link it from the footer. Give controls visible focus, persistent labels and linked field errors. Announce refreshed estimates.                                                                      |
| Photography and price | Use the credited landscape edge to edge with a dark overlay and a centered, readable questionnaire panel. Use closely spaced destination tiles with readable labels over cover photos and branded text tiles as fallbacks. Reserve image dimensions and lazy-load below the fold. Lead with whole-package AMD, then per-person AMD wherever calculated. An unknown rate shows **Request a quote** and keeps inquiry available. |

## Decisions and assets

Use [logo.jpg](../../src/main/resources/static/assets/logo.jpg) for the linked home mark. Keep the
current language switch's context URLs, eligible languages, and current-language indicator. Use the
existing system fonts and pinned local assets for these increments.

Use the existing [homepage landscape](../../src/main/resources/static/assets/home-landscape.webp) with its photo
credit. Follow the reference's photography-led hero and destination grids using 43 Travel's branding and copy.
[Design reference](https://uniquetours.com/)

Agency editors supply rights-cleared region and country photos through the destination editor. Review mobile
crops and translated CTA copy. Approve the three-script specimen and licenses before adding fonts. Any new
dependency or tool requires separate approval.
