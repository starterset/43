# Personalized tours for Armenia and abroad

Help travelers find a curated tour that fits, adjust it and reach an agent who understands their choices. **Find my
tour** is the primary homepage action when the questionnaire is available. Visitors can also browse tours or request a
callback directly. Couples, families, solo travelers and small groups explore trips. Agency specialists curate them and
prepare final quotes.

The [contract](CONTRACT.md) defines shared rules. The [frontend guide](frontend/README.md) specifies the homepage,
public and staff presentation, and shared navigation.

## Resource references

Under [ADR 0005](adr/0005-external-identifiers.md), every `{id}` in a route or link below
is the record's public UUID. Staff and visitors see meaningful titles. Staff can copy the full UUID or the
record URL and search by full UUID. Opening a copied link requires the usual permissions. Keep meaningful
destination slugs and other business keys. Use public UUIDs in place of numeric destination keys, including
callback selections. Internal IDs used for ordering stay on the server.

## Catalog

Visitors browse regions, countries and tours, including **All tours**. Tours can belong to multiple countries. Show only
branches with eligible tours. Public routes include `/tours`, shareable region and country URLs, `/tours/{id}`, and its
`/price` endpoint. Tour detail offers personalization and a package callback. Unknown or uncovered rates display
“Request a quote” with inquiry still available.

Editors manage tours, language editions, destination assignments, suitable seasons, rates and itinerary options.
Editors can flag tours for homepage promotion across languages. They manage destination covers and localized names
for regions, countries and subregions. Tags have stable, globally unique codes, fixed categories and nonblank labels
in HY, EN and RU. Show localized name, type and code separately and group the tour picker by type. Derive the
single pace tag from template pace using `relaxed`, `moderate` or `active`.

## Questionnaire and recommendations

Target a three-minute mobile flow of 6–8 ordered questions. Each question has a stable key, answer type, required or
optional setting and localized prompts. Choice options have stable keys and localized labels. Editors manage questions,
options, answer-to-tag mappings and weights. An option can map to multiple keys. Replacing an answer removes its prior
contributions. Collect weighted interests, pace, budget band and group type, optional geography, and structured dates or
a preferred month. Give each geographic choice at most one typed target. “No preference” carries none.

Enter or resume with GET `/questionnaire`. Use GET and POST `/questionnaire/steps/{n}`, advance after validation, and
link back to answered steps for revision. Show results at GET `/questionnaire/results`. Standard forms and HTMX use the
same server validation and scoring. Keep the catalog and direct callback available while entry is unavailable.

Keep answers, completion ID and displayed shortlist in the server session. Serve results with `Cache-Control: no-store`
and keep identifiers out of URLs. Redirect expired sessions to entry and incomplete journeys to the first unanswered
required step. Reuse results on reload in the same language. Refresh after revisions, language changes or a displayed
result losing eligibility. Individual public tour pages remain shareable.

Show localized match reasons and an indicative whole-package price where available. For zero matches, offer revision or
sending preferences to an agent. On a selected package, offer editor-defined activity swaps and optional excursions,
previewing the revised itinerary and estimate before submission.

## Callback and agent follow-up

Travelers can update form fields without JavaScript. Submitting a new callback requires JavaScript
and server-side Turnstile verification.

Use `/callback` for a direct request. Carry the public tour reference and selected pricing dates from a package detail.
Link
services with `/callback?serviceId={id}&lang={lang}` and Contacts with `/callback?lang={lang}` using `hy`, `en` or `ru`.
Resolve the published service edition in the selected language on GET or return 404. Show its title alongside the
destination. Preserve service ID, selected language, signed submission key and entered values across validation
redisplay and language changes.

Keep the submission UUID in traveler confirmation links. Staff inquiry links use the inquiry's separate public UUID.
Show an inquiry immediately in the agent queue once committed. Agents review the frozen snapshot, claim the inquiry and
track follow-up. The assigned agent verifies availability and supplier rates, prepares the final itinerary and quote
manually, and contacts the traveler through the selected channel. Email the shared inbox the authenticated agent detail
link using [ADR 0004's delivery rules](adr/0004-inquiry-submission-and-notification.md#notification-delivery).

## Editorial pages

Tours, services, articles and fixed pages can each have
independent [language editions](../GLOSSARY.md#multilingual-content)
in Armenian, English and Russian. Editors may start in any language. They can write for each audience from scratch
or copy another edition into a new draft. Each edition has its own content and publication status. Copying creates
no ongoing link between the texts. Shared business facts still apply to every edition.

- **Services.** Publish visa assistance, guided tours and personalized roadmaps. `/services` lists title and summary by
  display order, then ID. `/services/{id}` displays the description and relevant callback.
- **Blog.** `/blog` lists linked titles, summaries and dates, newest date then highest numeric ID first. `/blog/{id}`
  shows title, date and body. Articles have no tour or service relationship or inquiry link.
- **About.** `/about` explains who curates tours and how the agency chooses and adapts them.
- **Contacts.** `/contacts` publishes agency channels with a direct callback so visitors can reach the agency without a
  questionnaire.

## Editorial photographs

Editors can upload the same original photo for an article, service or tour cover, an inline image, or a region
or country cover. Accept JPEG and PNG files up to 5 MiB, 8192 pixels per side and 24 megapixels. Resize photos
automatically on upload and replacement. Explain limits and validation errors in Armenian, English and Russian.

For article, service and tour covers, let editors zoom down to a 1280 × 720 selection in the original photo and
preview the exact framing before saving. Preserve the full frame for inline images. Use a small tile for destination
grids and a centered cover from the country upload when a tour needs a fallback. Editors keep the original for
future recropping. See the [media rules](CONTRACT.md#editorial-media).

## Staff routes

Use a shared staff landing page and role-specific actions. Tour editing starts at `/staff/editor/tours` for listing and
creation and `/staff/editor/tours/{id}` for shared edits. Manage seasonal prices under `/{id}/rates` and tags at
`/staff/editor/tags`. Edit questionnaire definitions at `/staff/editor/questionnaire`.

List and create services at `/staff/editor/services`, with shared edits at `/staff/editor/services/{id}`. List and
create articles at `/staff/editor/blog` with a GET creation form at `/staff/editor/blog/new` and shared edits at
`/staff/editor/blog/{id}`. List fixed pages at `/staff/editor/pages`. Use GET and POST on
`/staff/editor/pages/contacts` for shared contact settings.

[Staff redesign S3](staff-ui-consistency-plan.md#slice-s3--multilingual-writing-and-inline-media) introduces
these GET and POST routes for editing language editions. The parent reference and language identify each edition.

- Blog articles use `/staff/editor/blog/{id}/article/{language}`.
- Tours use `/staff/editor/tours/{id}/editions/{language}`.
- Services use `/staff/editor/services/{id}/editions/{language}`.
- Fixed pages use `/staff/editor/pages/{key}/editions/{language}`.

Append `/publish` or `/withdraw` for the corresponding POST action. Keep existing edition-specific media actions
under the same edition URL. Retire previous staff edition routes without aliases. S3 leaves the public routes
established by the external identifier milestone unchanged.

Staff account commands are in [Foundation](FOUNDATION.md#staff-account-operations).

## Staff workflows

The [staff redesign](staff-ui-consistency-plan.md) adds an editor-only list at `/staff/editor/editions`.
Each dashboard status count opens that list with the matching filter. Show one row per saved edition across
tours, services, blog articles and fixed pages. Filter by content type, language and publication status.
Each row opens the corresponding edition editor directly.

Paginate frequently used lists on the server. Show 25 records by default and let staff choose 25, 50 or 100.
Use comfortable spacing by default and offer compact spacing on desktop while preserving accessible controls.

Organize the questionnaire editor into Questions, Scoring and Readiness. Show current availability in all three.
Questions contains the questions, options and mappings. Scoring contains weights and scoring configuration.
Readiness explains failed checks and provides availability controls.

Editors save explicitly. When a revision is stale, show the submitted and latest saved values together,
highlight differences and let the editor copy or reapply individual fields. Reapplying a value changes the
working form only. Check the revision again on save. Defer autosave.

## Privacy and success

Use follow-up consent for the selected channel and exclude marketing use.
See [hosting and first-party measurement](adr/0001-stack.md), [retention](CONTRACT.md#staff-roles-and-deletion)
and [success measures](CONTRACT.md#measurement).

## Non-goals

Automatic itinerary composition, live supplier availability, online checkout, automated final quotes, public shortlist
links and marketing outreach.
