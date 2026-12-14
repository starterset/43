# Admin and callback improvements

This plan records the admin and callback requirements in delivery order. [PRD](PRD.md)
describes the product outcomes and [PLAN](PLAN.md) tracks the slice order. The release installs
the [new-database baseline](baseline-migration-plan.md) in an empty PostgreSQL database.

For all form changes, validate submitted records on the server. JavaScript may improve feedback.
Add interface and validation keys to all three bundles under `src/main/resources`
(`messages.properties` for HY, `messages_en.properties`, and `messages_ru.properties`) and verify
parity through `foundation/MessageBundleTests.java`. Use Spring Data JPA, derived queries or
parameterized JPQL, and new Flyway migrations for schema changes. Java paths below are relative
to `src/main/java/am/mghon/_43`, tests use the corresponding package under `src/test/java`,
and templates are relative to `src/main/resources/templates`.

## 1. Place the footer in normal flow

Use a flex-column body with `min-height: 100vh` followed by `100dvh` and a growing direct-child
`main`. Reuse the shared footer in staff shells. Keep it outside HTMX swap targets.

- **Files.** `layout.html`, `editor/layout.html`, `staff.html`, `staff-login.html`,
  `inquiry-queue.html`, `inquiry-detail.html`, `src/main/frontend/tailwind.input.css`, and
  `src/main/resources/static/assets/tailwind.css`. Reuse existing bundle keys. No migration.
- **Done when.** `ApplicationTests` and `staff/StaffIntegrationTests` cover shell rendering.
  Check short and long public, staff, and error pages, including HTMX swaps, 320 CSS px reflow,
  200% text, and dynamic mobile toolbars. Compile twice and compare bytes per [FOUNDATION](FOUNDATION.md).

## 2. Validate traveler count

Require ASCII decimal digits representing 1–999 whole travelers on new callback submissions and
itinerary previews. Validate before pricing. Use a labeled number input with `inputmode="numeric"`
and `min="1" max="999" step="1"`.
Progressively enhance with 44 px minus/plus buttons. Preserve rejected raw input in a text input
on validation redisplay and associate the field error.

- **Files.** `inquiry/{InquiryForm,InquiryController,InquiryService}.java`,
  `questionnaire/{QuestionnaireItinerary,QuestionnaireController}.java`, new
  `foundation/PartySize.java`, `inquiry-form.html`, `questionnaire/results.html`, and new
  `static/assets/party-size.js`. Add `inquiry.partySize.{help,increase,decrease}` and update
  `inquiry.error.partySize`. No migration.
- **Done when.** `InquiryIntegrationTests` and `QuestionnaireControllerTests` cover 1, 999, 1000,
  empty, zero, negative, decimal, nonnumeric, exponent, and overflow cases on both flows.
  `LevelBEstimateCalculatorTests` confirm existing per-person rounding.

## 3. Select a contact method

Show a labeled email, Telegram, WhatsApp, or phone radio group. Telegram adds a username/phone
choice. Reveal only the selected field with local JS and announce changes. Provide 44 px targets
and link errors to fields. A no-JS, CSRF-protected “Update contact fields” POST only redisplays
the form, focuses the chosen field, and preserves the signed token. Use a non-committing POST
for token refresh, carry forward the selected inputs, and require renewed consent if the notice
changes. Keep personal information out of URLs. Preserve the signed assisted context and the
existing conflict restart.

- **Validation.** Persist Telegram usernames as `TELEGRAM` and Telegram phone numbers as
  `TELEGRAM_PHONE`. Require a Telegram subtype. Validate one email address, or 5–32 ASCII
  letters, digits, and underscores with an optional leading `@` for usernames. For all phone
  variants, remove spaces, hyphens, and parentheses, then require `+` and 2–15 digits starting
  with 1–9. Ignore all unselected
  values. Replay compares normalized method and value, including Telegram subtype.
- **Files.**
  `inquiry/{ContactMethod,InquiryForm,InquiryController,InquiryService,InquirySubmissionWriter,SubmissionKeys}.java`,
  `inquiry-{form,refresh,detail}.html`, and new `static/assets/inquiry-contact.js`. Add
  `inquiry.contact.{subtype,username,telegramPhone,update,changed}`, subtype errors, and an agent
  display label for the phone subtype.
- **Done when.** `InquiryIntegrationTests` and `InquiryCatalogMigrationTests` cover each method
  and subtype, missing subtype, hidden-field forgery, refresh, no-JS selection, and agent display.
  Identical normalized submissions keep one inquiry and one notification. Changing the subtype
  or contact value produces HTTP 409.

## 4. Select a callback destination

Use a native single-select with localized region optgroups and country options. This supports
native mobile and keyboard interaction without maintaining a searchable combobox. Include catalog
countries with no published tours. General, service, and zero-match flows offer “Destination to
discuss”. Package callbacks require an assigned country. A package with one assigned country
prefills it. Multi-country packages require a choice from the assigned countries. Apply that
rule on both direct and assisted packages. Validate eligibility on new writes. Use the non-committing form POST to
switch language
while preserving the submitted country and other entered values.

- **Snapshot and replay.** Write an immutable v5 snapshot for every inquiry, freezing the submitted
  country identity (`country/<row-id>`) or `discuss` and its server-resolved display name. Country
  slugs are region-scoped. The row ID keeps replay independent of localized names and region keys.
  After signature verification, look up the committed UUID and compare canonical destination identity
  before live catalog lookup and Turnstile. Apply the same comparison after a concurrent insert
  conflict. Follow [ADR 0004](adr/0004-inquiry-submission-and-notification.md) for the other fields.
- **Files.** `catalog/{CountryRepository,CatalogService}.java`,
  `inquiry/{InquiryForm,InquiryController,InquiryService,InquirySubmissionWriter,InquirySnapshot,AssistedInquiry}.java`,
  `inquiry-{form,detail,refresh}.html`, and `layout.html`. Add
  `inquiry.destination.{choose,discuss,invalid,unavailable}`. Reuse the package link in `tour-detail.html`.
- **Done when.** `InquiryIntegrationTests`, `InquiryCatalogMigrationTests`, and
  `DestinationCatalogControllerTests` cover single and multi-country prefill, duplicate slugs,
  forged options, an empty catalog, language changes, service and assisted flows, v5 snapshot detail
  and replay after catalog changes, and a changed-key 409.

## 5. Separate tag name and type

Label name, type, and code separately. Show the active-language name in the list and edit translated
names separately. Group the tour tag picker by type. Preserve immutable code, fixed type, required
HY/EN/RU labels, and the single derived pace. Validate all fields and picker assignments server-side.

- **Files.** `editor/{tags,tag,tour}.html`, `catalog/{CatalogEditorQueries,CatalogEditorController}.java`.
  Add `editor.tag.{name,type,nameHy,nameEn,nameRu}`. No migration.
- **Done when.** `CatalogEditorControllerTests` and `CatalogEditorTests` cover localized names,
  groups, stable IDs and codes, forged categories, and missing translations.

<a id="6-migrate-geographic-eligibility"></a>

## 6. Match geographic eligibility

Use live catalog regions, countries, and localized subregions for geographic matching. A tour's
subregion assignment requires an assignment to its parent country. A geographic option has at
most one typed target. “No preference” has none. Match a country directly, a region through the
parent region of an assigned country, and a subregion through an explicit subregion assignment.
Filter by active publication language and geographic eligibility before scoring. Invalidate stale
results and keep geography out of scoring inputs and reasons.

Allow unassigned drafts. Require country assignment on publish, republish, and edits to published
copy. Require an assigned country for public listing, detail, package callbacks, and recommendations.
Reject removal of the last published-tour country or edits that invalidate subregion membership.

- **Files.**
  `catalog/{Region,Country,Subregion,SubregionRepository,TourTemplate,TourTemplateRepository,TourEditorService,DestinationEditorForms,DestinationEditorService,DestinationEditorController}.java`,
  `questionnaire/{QuestionnaireOption,QuestionnaireEditorForms,QuestionnaireService,QuestionnaireSession}.java`,
  `recommendation/{TravelerProfile,RecommendationService}.java`,
  `editor/{tour,tour-countries,destination,destinations}.html`, and `questionnaire/editor-form.html`.
  Add subregion and target labels and `editor.error.countryRequired`.
- **Done when.** `DestinationCatalogPersistenceTests`, `CatalogEditorTests`,
  `QuestionnaireControllerTests`, and `RecommendationServiceIntegrationTests` verify assignment
  constraints, multi-country matches, region and country targets, distinct Lori/Tavush matches,
  no preference, publication language, and scoring.

## 7. Record creators and delete content

Use indexed `created_by` foreign keys to `staff_account` on tours, destinations, services, and
articles, including subregions. Record the authenticated creator and preserve attribution after disablement.
Any enabled editor may delete. Agent-only accounts receive 403, including former editors who
created the content.

For each delete, show a confirmation page and require a CSRF-protected POST with a validated
revision. Compare the whole object under its existing parent write lock. Include children, translations,
assignments and publication state in the confirmation revision, and require their writers to take
the same lock. An intervening edit or publish yields 409 on confirmation. Deletion that commits
first yields 404 on later edits. Translate concurrent FK restrictions after rollback.

| Item                       | Deletion behavior                                                                                                                             |
|----------------------------|-----------------------------------------------------------------------------------------------------------------------------------------------|
| Tour                       | Hard-delete when unreferenced, with owned translations, options, rates, seasons, and joins. An inquiry FK blocks deletion. Offer withdrawal.  |
| Service                    | Hard-delete when unreferenced, with its translations. An inquiry FK blocks deletion. Offer withdrawal.                                        |
| Article                    | Hard-delete with its translations.                                                                                                            |
| Region, country, subregion | Block if there are child destinations, assigned tours, or active questionnaire mappings. Otherwise hard-delete, including in-row cover bytes. |

Cascade owned-child deletion where needed. Use `RESTRICT` on country-side tour assignment
references and preserve the inquiry FKs.

- **Files.**
  `catalog/{TourTemplate,Region,Country,Subregion,TourEditorService,DestinationEditorService,CatalogEditorController,DestinationEditorController,TourTemplateRepository,RegionRepository,CountryRepository,SubregionRepository}.java`,
  `showcase/{ServiceTemplate,ServiceEditorService,ServiceEditorController,ServiceTemplateRepository}.java`,
  `blog/{BlogArticle,BlogEditorService,BlogEditorController,BlogArticleRepository}.java`,
  `inquiry/InquiryRepository.java`, `foundation/EditorRevision.java`, new
  `foundation/DeleteConfirmationForm.java`, new `editor/delete-confirmation.html`,
  and `editor/{tour,destination,service,blog-article}.html`. Add `editor.delete.*` keys for
  confirmation, dependencies, stale revisions, withdrawal, and unknown attribution.
- **Done when.** `CatalogEditorTests`, `DestinationEditorTests`, `ServiceEditorTests`,
  `BlogEditorTests`, `StaffIntegrationTests`, and `InquiryCatalogMigrationTests` cover roles,
  disabled creators, CSRF, GET safety, concurrent edit/publish and inquiry creation,
  dependent cleanup, restricted deletion, and committed inquiry detail.

## 8. Delete tags and questionnaire definitions

Allow editor-only confirmed deletion. Protect fixed pace tags. Block any tag linked to a template,
option mapping, or scoring weight. Show the blocking reference type.

The baseline installs a singleton questionnaire definition row with availability set to unavailable
and revision set to 1. Definition writers lock it before child rows. Option deletion removes
its mappings. Question deletion removes its options and mappings. Whole-definition deletion clears
the questions, options, mappings, and geographic targets in one transaction. Preserve global scoring
weights, journeys, completion identifiers, attributed inquiries, and cohort outcomes. Mark an invalid
definition unavailable until editors can reopen a valid 6–8-question flow. Keep catalog and direct
callback entry available. Reject stale session definitions before accepting steps or starting new
assisted inquiries. Resolve committed replays first.

- **Files.** `catalog/{TagEditorService,TagRepository,CatalogEditorController}.java`,
  `questionnaire/{QuestionnaireService,QuestionnaireController,QuestionnaireEditorForms,QuestionnaireSession,QuestionnaireQuestionRepository}.java`,
  new `questionnaire/{QuestionnaireDefinition,QuestionnaireDefinitionRepository}.java`,
  `editor/{tag,delete-confirmation}.html`, `questionnaire/{editor,editor-form}.html`, and
  `home.html`. Add `editor.delete.{fixedTag,inUse,option,question,questionnaire}` and
  `questionnaire.definition.{unavailable,reopen,changed}`.
- **Done when.** `CatalogEditorTests`, `QuestionnaireControllerTests`,
  `QuestionnaireConcurrencyTests`, `QuestionnairePersistenceTests`, and `InquiryIntegrationTests`
  cover dependency blocks, cascades, edit/delete races, reopening, and preserved attribution and replay.

## 9. Add rich text for blog bodies

Use approved, locally vendored Quill 2.0.3 (BSD-3-Clause, approximately 228 KiB of minified JS and
CSS before compression) and approved jsoup. Use a localized keyboard-operable toolbar with
mobile wrapping, 44 px targets and visible focus. Support bold, italic, underline, H2/H3,
paragraphs, soft breaks, both list types, links, blockquotes, and clear formatting. Keep an
escaped HTML-source textarea for no-JS workflows and synchronize it before standard or HTMX
submission. Preserve CSRF and compare the original revision against canonical stored values
under the existing lock. Use sanitized data for editor initialization and error redisplay.
[Quill toolbar](https://quilljs.com/docs/modules/toolbar) ·
[Quill distribution sizes](https://cdn.jsdelivr.net/npm/quill@2.0.3/dist/)

Store canonical HTML and sanitize again on render. Allow `p`, `br`, `strong`, `em`, `u`,
`h2`, `h3`, `ul`, `ol`, `li`, `a`, and `blockquote`. Normalize bold and italic aliases.
Permit absolute HTTP(S) links with a host, enforce `rel="noopener noreferrer"`, and remove
other attributes, scripts, styles, and embedded content. Retain visible text from rejected links.
Treat HTML with only empty paragraphs, breaks, NBSP, or other whitespace as blank after sanitizing.
[jsoup safelist sanitizer](https://jsoup.org/cookbook/cleaning-html/safelist-sanitizer)

Titles and summaries use escaped output.
- **Files.** `build.gradle`, new `foundation/RichText.java`,
  `blog/{BlogEditorController,BlogEditorService,BlogService,BlogController}.java`,
  `editor/translation.html`, `blog-detail.html`, Tailwind input and output, and
  `static/assets/{quill.js,quill.snow.css,quill.LICENSE,quill.js.LICENSE.txt,rich-text.js}`.
  Add `editor.richText.*` keys for controls, source help, link dialog, and errors.
- **Done when.** New `foundation/RichTextTests`, `BlogEditorTests`, `BlogPersistenceTests`,
  and `BlogControllerTests` cover server-side sanitization, invalid links, formatting and line-break
  round trips, blank publication, and stale saves.
  Check keyboard, touch, JS-disabled, and HTMX editing before extending the component.

## 10. Extend rich text to tours and services

1. Store safe HTML for tour summary, whom it suits, signature experience, and itinerary.
   Require explicit `[[key|label]]` markers for swappable activities and resolve them in decoded
   logical lines across inline formatting. Keep ordinary itinerary text renderable. Apply
   substitutions as text and sanitize the result. Reject edits that orphan configured swaps.
   Freeze readable itinerary text and stable choice keys in v5 agent snapshots.
2. Store safe HTML for service summary, description, and CTA. Render formatted CTA as a block
   followed by a localized callback button carrying service ID and locale. Enable the shared
   editor by field so site-page copy stays plain text. Use the blog sanitization and
   meaningful-text rules for both features.

- **Files.**
  `catalog/{CatalogEditorController,TourEditorService,CatalogService,TourItinerary,TourOptionEditorService}.java`,
  `questionnaire/QuestionnaireItinerary.java`, `recommendation/RecommendationService.java`,
  `inquiry/{AssistedInquiry,InquirySnapshot}.java`,
  `showcase/{ServiceEditorController,ServiceEditorService,ServiceShowcaseController,ServiceShowcaseService}.java`,
  `editor/translation.html`, `catalog.html`, `tour-detail.html`, `services.html`,
  `service-detail.html`, `questionnaire/results.html`, and `inquiry-form.html`.
  Reuse rich-text keys and add `services.requestCallback` and an itinerary-reference error.
- **Done when.** `TourItineraryTests`, `CatalogEditorTests`, `CatalogControllerTests`,
  `ServiceEditorTests`, `ServiceShowcaseTests`, `InquiryIntegrationTests`, and persistence
  tests cover formatted fields, blank publication, stale saves, activity keys, unchanged
  price adjustments, service callback routing, and safe v5 agent detail rendering.

## Release checks

Use JDK 25 and `bash ./gradlew testClasses test check` for Java increments. Verify the Flyway
baseline and its constraints on fresh PostgreSQL Testcontainers. Start bug fixes with a failing
regression test.
