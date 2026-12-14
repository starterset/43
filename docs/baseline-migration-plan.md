# New-database baseline and legacy retirement

This release installs into new PostgreSQL databases. No environment holds real data, so V1–V24 are retired rather than
migrated. Developers recreate their own local databases, and Git history keeps the old migrations. This plan does not
authorize the agent to reset, drop or delete any database, or to deploy.

Production starts with an empty editorial catalog and no default questionnaire. The questionnaire stays unavailable
until editors build a valid definition and reopen it.

Work through the steps in order. Record each step's verification before moving on.

## 1. Update the binding decisions

- [x] Amend ADR 0004 to retire v1–v4 snapshot decoding and free-text replay. Preserve v5 immutable snapshots and replay
  by canonical destination identity.
  Verified in ADR 0004 and admin plan section 4: immutable v5 and canonical replay before catalog lookup and Turnstile.
- [x] Update the geography decision and product requirements to retire reconciliation, published unassigned tours, and
  implicit itinerary activity keys. Preserve live geographic matching through catalog destinations.
  Verified in ADR 0002, the PRD, and admin plan sections 6 and 10: live geography, country eligibility, and explicit
  swap markers.
- [x] Document that V1–V24 are retired with no data migration, and that production ships no default questionnaire, tags
  or tours. Remove the optional bootstrap from the deployment documentation.
  Verified in Foundation and the delivery plan: fresh install, no data migration, and editor-led setup with test-only
  default content.

Files: `docs/adr/0004-inquiry-submission-and-notification.md`, `docs/adr/0002-personalization-scoring-and-pricing.md`,
`docs/PRD.md`, `docs/PLAN.md`, `docs/admin-callback-plan.md`, and `docs/FOUNDATION.md`.

## 2. Squash the install schema

- [x] Replace V1–V24 with `V1__baseline.sql`, derived from the final schema. Preserve live constraints, indexes,
  triggers, and deletion rules.
- [x] Insert exactly six required rows: three fixed pace tags, the About and Contacts identities, and the unavailable
  questionnaire definition singleton at revision 1.
- [x] Remove the legacy region crosswalk, legacy region tag category, editorial seed rows, and old data conversions.
  Reject snapshot versions below 5. Keep Flyway validation enabled.
- [x] Compare the baseline schema with a disposable PostgreSQL database migrated through V24 and account for every
  difference.
- [x] Verify that the baseline installs on an empty database. A database carrying V1–V24 history fails Flyway
  validation. Do not add repair, clean or reset handling for it.

Verification used disposable PostgreSQL 17.12 with Flyway 12.11.0.

- Schema dumps differed only by removal of `legacy_region_mapping` (all columns, two checks, primary key and index, and
  four foreign keys), removal of `REGION` from `tag_category_values` and of `questionnaire_option_single_region`, and
  the snapshot minimum of 5. Inserts of versions 1–4 failed the version check and version 5 passed.
- The application tables contained exactly six rows. The `relaxed`, `moderate`, and `active` tags retained category
  `PACE` and their original localized labels. The `about` and `contacts` identities had empty contact fields, and the
  questionnaire definition was `(1, false, 1)`.
- Flyway applied only `V1__baseline.sql` to an empty database with validation enabled and passed a separate validation
  afterward.
- Flyway rejected the V1–V24 history with a V1 checksum mismatch against the new migration set. Before and after data
  dumps matched, including Flyway history.

Files: `src/main/resources/db/migration/`.

## 3. Replace the bootstrap with test fixtures

Production ships no questionnaire content, so there is no operator bootstrap command and no bundled definition file.

- [x] Move the default definition to `src/test/resources/fixtures/questionnaire.json`. It holds six localized questions,
  15 options, 13 profile mappings, 13 scoring weights, and 10 non-pace tags. “No preference” is the only geographic
  option. The three pace tags come from the baseline.
- [x] Add a test-only loader that persists the fixture through the same JPA services and under the same questionnaire
  definition lock the editor uses, then reopens the definition through normal validation. Change
  `QuestionnaireService.java` only if the loader needs a seam.
- [x] Do not change `Application.java`. Regular startup never seeds editorial content.
- [x] Confirm that editors can build a definition from empty: create tags, then questions, options, mappings and
  weights, then reopen once a valid 6–8-question flow exists. Fix gaps in the editor rather than restoring a default.

The 20-test verification run passed with JDK 25 and disposable PostgreSQL 17 Testcontainers.

- The fixture preserves the Armenian, English, and Russian copy and loads 6 questions, 15 options, 13 mappings, 13
  weights, and 10 non-pace tags. It uses the three existing pace tags and has one untargeted geographic option.
- A load with five active questions reaches normal reopen validation and rolls back all writes. The existing draft,
  fixed tags, and unavailable revision-1 singleton survive.
- Fresh startup exposes Browse destinations and Request a callback. The editor test creates scoring tags, all six
  question categories, choice options, mappings, and weights through HTTP and explicitly reopens the definition.

The full `bash ./gradlew testClasses test check` rerun with isolated test reports compiled and ran 780 tests. The test
task failed with 75 failures, so Gradle did not reach `check`.

- **Step 2 test follow-up (40).** Retired Flyway version assertions and upgrade fixtures in `BlogPersistenceTests`,
  `CatalogEditorTests`, `CatalogPersistenceTests`, `InquiryCatalogMigrationTests`, `ServiceShowcaseTests`, and
  `SitePagePersistenceTests`.
- **Step 4 (20).** Legacy region tags, crosswalk access, and cutover fixtures in `CatalogEditorTests`,
  `DestinationCatalogPersistenceTests`, `DestinationEditorTests`, `GeographicCutoverStartupTests`,
  `QuestionnaireSeedMigrationTests`, `RecommendationServiceIntegrationTests`, and `StaffIntegrationTests`.
- **Step 5 (6).** `InquiryIntegrationTests` still writes v1–v4 snapshots that the baseline rejects.
- **Outside the plan (9).** Public-shell markup assertions in `ApplicationTests` and `SitePageControllerTests`, callback
  refresh-token and form markup assertions in `InquiryIntegrationTests`, and the traveler-count markup assertion in
  `QuestionnaireControllerTests`. Other runs also saw an intermittent journey constraint failure when the recorded
  completion time preceded the start time. The affected journey cases passed in the isolated full rerun.

All 17 questionnaire persistence cases and all four questionnaire concurrency cases passed. The baseline startup and
editor-build cases also passed. The mixed expired-token inquiry test stops at its direct-form refresh-token assertion
before reaching its assisted section.

Files: new `src/test/resources/fixtures/questionnaire.json` and a test-only fixture loader. Drop
`src/main/resources/bootstrap/` and `questionnaire/QuestionnaireBootstrap.java` from scope.

## 4. Remove legacy geography and tour paths

- [x] Delete the startup cutover strategy, crosswalk entity and lookup, and reconciliation routes, template, and
  messages. Remove historical region tag handling from tour editing, questionnaire mappings, and scoring.
- [x] Keep the questionnaire `REGION` question type and typed region, country, and subregion targets. Require an
  assigned country for public tour listings, detail, package callbacks, and recommendations. Keep unassigned drafts and
  the general “Discuss destination” callback.

Delete `GeographicCutoverMigrationStrategy.java`, `LegacyRegionMapping.java`, `LegacyRegionMappingRepository.java`,
`LegacyRegionQuestionLookup.java`, `QuestionnaireRegionTagLookup.java`, and
`templates/editor/destination-reconciliation.html`.

Update `DestinationEditorController.java`, `DestinationEditorForms.java`, `DestinationEditorService.java`,
`TagCategory.java`, `TagEditorService.java`, `TagRepository.java`, `CatalogEditorQueries.java`,
`TourEditorService.java`, `TourTranslationRepository.java`, `CatalogService.java`, `QuestionnaireService.java`,
`LevelAScoringEngine.java`, `RecommendationService.java`, `templates/editor/destinations.html`,
`templates/questionnaire/editor*.html`, and the three message bundles.

**Step 4 verification.** The focused run covered 250 tests with JDK 25.0.4 and disposable PostgreSQL 17.12
Testcontainers. The tag-deletion case still assumed a seeded questionnaire option. It passed on a fresh database after
the test began creating the option and its mapping explicitly. The other 249 cases passed.

- `BaselineStartupTests` validates Flyway V1, the six baseline rows, the empty editorial catalog, the unavailable
  questionnaire, and the two home-page alternatives. The Step 3 fixture, rollback, and editor-from-empty tests passed.
- Catalog and callback tests verify that unassigned tours are omitted from all tours and that their detail and callback
  URLs return 404. An unassigned package POST is rejected before Turnstile. Assigned packages preserve single-country
  prefill and multi-country choices, and general callbacks accept “Destination to discuss” in all three languages with
  an empty catalog.
- Destination deletion tests retain child, tour, and questionnaire dependencies. Questionnaire and recommendation tests
  cover typed region, country, and subregion targets, untargeted “No preference,” active-language publication, and
  changes to live assignments. The ADR 0002 worked scores and reasons are preserved.

The pinned `bash ./gradlew testClasses test check` run compiled the test classes and ran 776 tests. The `test` task
reported 56 failures. The remaining `check` tasks passed in a separate `check -x test` run.

- **Step 2 test follow-up (40).** Retired migration assertions and upgrade setup in `BlogPersistenceTests` (2),
  `CatalogEditorTests` (1), `CatalogPersistenceTests` (2), `InquiryCatalogMigrationTests` (6), `ServiceShowcaseTests`
  (1), and `SitePagePersistenceTests` (28).
- **Step 5 (6).** Historical snapshot cases in `InquiryIntegrationTests` still insert v1–v4 payloads rejected by the
  baseline.
- **Outside the plan (10).** The language selector and public shell assertions in `ApplicationTests` and
  `SitePageControllerTests` (2), refresh-token and form markup assertions in `InquiryIntegrationTests` (6), and the
  traveler-count markup assertion in `QuestionnaireControllerTests` (1). The intermittent journey constraint failure
  also recurred in `QuestionnaireControllerTests.shouldStartFromHomeAndResumeThroughCompletion` (1), where the
  completion timestamp preceded the start timestamp.

## 5. Remove legacy inquiry and itinerary paths

- [x] Delete v1–v4 decoders, free-text replay comparison, historical party-size parsing, and the missing Telegram
  subtype fallback.
- [x] Keep v5 replay ahead of live catalog and Turnstile checks, including the concurrent-insert path. Preserve the
  frozen destination label after destination rename or deletion.
- [x] Require explicit `[[key|label]]` markers for swappable activities. Keep ordinary itinerary text renderable and
  preserve rich-text sanitization.

Files: `inquiry/InquirySnapshot.java`, `inquiry/Inquiry.java`, `inquiry/InquiryService.java`,
`inquiry/InquiryForm.java`, `inquiry/InquirySubmissionWriter.java`, and `catalog/TourItinerary.java`.

**Step 5 verification.** All 52 focused tests passed with JDK 25.0.4 and disposable PostgreSQL 17.12 Testcontainers.

- Replays preserved the original confirmation, localized label, stored payload, and single notification across
  destination rename and deletion. Concurrent destination retries exercised the shared match and conflict outcomes.
  Assisted replays survived clearing the questionnaire definition.
- V5 agent detail covered direct, package, service, assisted, zero-match, and unpriced snapshots. Party sizes 1 and 999
  round-tripped through submission and replay. Invalid counts and missing Telegram subtypes were rejected, and changing
  the selected Telegram subtype or value returned HTTP 409.
- Itinerary and editor tests covered ordinary text, sanitized markup, and explicit keys across inline formatting. The
  assisted callback froze the selected swap and extras, a 110,002 AMD party total, and 27,501 AMD per person.

The pinned `bash ./gradlew testClasses test check` run compiled the test classes and ran 784 tests. The `test` task
reported 49 failures. The six Step 5 failures from the prior run are resolved. A separate `check -x test` run passed.

- **Step 2 test follow-up (40).** Retired migration assertions and upgrade setup in `BlogPersistenceTests` (2),
  `CatalogEditorTests` (1), `CatalogPersistenceTests` (2), `InquiryCatalogMigrationTests` (6), `ServiceShowcaseTests`
  (1), and `SitePagePersistenceTests` (28).
- **Outside the plan (9).** Public-shell and language markup in `ApplicationTests` and `SitePageControllerTests` (2),
  refresh-token and form markup in `InquiryIntegrationTests` (6), and traveler-count markup in
  `QuestionnaireControllerTests` (1). The case that intermittently failed on journey timestamp ordering passed in this
  run.

## Test impact and release verification

- [x] Replace `GeographicCutoverStartupTests` and `QuestionnaireSeedMigrationTests` with PostgreSQL Testcontainers
  coverage for fresh startup, the six required rows, an empty editorial catalog, and an unavailable questionnaire.
  Verify that the home page still offers **Browse destinations** and **Request a callback** in that state.
- [x] Load the questionnaire fixture explicitly in `QuestionnairePersistenceTests`, `QuestionnaireControllerTests`,
  `QuestionnaireConcurrencyTests`, and assisted cases in `InquiryIntegrationTests`. Verify the fixture counts and that a
  failed load leaves data intact.
- [x] Add one editor-driven test that builds a minimal valid questionnaire from empty and reopens it, with no fixture
  loader.
- [x] Remove the three old upgrade fixtures under `src/test/resources/db/`. Replace version-targeted cases in
  `InquiryCatalogMigrationTests`, `DestinationCatalogPersistenceTests`, `CatalogPersistenceTests`,
  `BlogPersistenceTests`, and `SitePagePersistenceTests` with baseline constraint or current-format coverage.
- [x] Update `CatalogControllerTests`, `CatalogEditorTests`, `CatalogEditorControllerTests`, `DestinationEditorTests`,
  `RecommendationServiceIntegrationTests`, `LevelAScoringEngineTests`, `TourItineraryTests`, and
  `InquiryIntegrationTests` for the retired paths. Retain coverage for deletion constraints, geographic matching by
  active publication language, explicit swaps and pricing, and v5 agent detail and replay across catalog changes.
- [x] Run `bash ./gradlew testClasses test check` from the repo root with JDK 25.
- [x] Smoke-test a new database. With no content, verify that a direct callback works with no destinations and that the
  questionnaire is unavailable. Then create a destination, tags and a minimal questionnaire through the editor, reopen
  it, and complete the questionnaire.

### Migration-test follow-up

`V14_1__existing_tour.sql` and `V5_1__existing_catalog_tags.sql` were already deleted. This follow-up removed
`V3_1__existing_destination_inquiry.sql`, the last upgrade fixture. `DestinationCatalogPersistenceTests` already
exercised the baseline and retained its coverage for localized names, active-language publication, typed targets, and
deletion dependencies.

The other affected classes now use the normal baseline startup. They cover localized pace keys and current HTML,
explicit activity keys and pricing deltas, unpublished page identities, an empty service showcase, creator and deletion
constraints, and v5 snapshots. PostgreSQL rejects schema versions 1–4, and v5 decoding requires a destination label and
canonical key. `BaselineStartupTests` owns the Flyway V1 assertion.

Commands ran from the repository root with JDK 25.0.4, pinned Gradle 9.9.2, and disposable PostgreSQL 17.12
Testcontainers. The temporary Gradle init script kept build output and reports under `/tmp`. The fallback datasource URL
pointed to an unused loopback port so database tests had to supply a container URL.

```bash
bash ./gradlew --offline -I /tmp/43-release.gradle test \
  --tests '*BlogPersistenceTests' --tests '*CatalogEditorTests' \
  --tests '*CatalogPersistenceTests' --tests '*InquiryCatalogMigrationTests' \
  --tests '*ServiceShowcaseTests' --tests '*SitePagePersistenceTests'
bash ./gradlew --offline -I /tmp/43-release.gradle test --tests '*InquiryCatalogMigrationTests'
```

The first run passed 107 of 108 cases, including all 14 destination persistence cases. The remaining assertion expected
the old decoder exception. After changing it to check the current root cause, all nine inquiry persistence cases passed
on rerun.

### Fresh-database smoke test

`bash ./gradlew --offline -I /tmp/43-release.gradle test --tests '*FreshDatabaseSmokeTests'` passed. The test used
MockMvc with a test editor identity, a stubbed Turnstile response, and a fresh PostgreSQL container. Scheduled inquiry
jobs were disabled.

- With no destinations or tours, the questionnaire showed its unavailable message. The callback selector offered
  “Destination to discuss” with zero country options. The POST returned HTTP 303, the confirmation page returned HTTP
  200, and PostgreSQL held a v5 snapshot with key `discuss` and label “Destination to discuss”.
- Editor requests created Caucasus and Armenia, three localized scoring tags, and six localized questions with five
  choice options, four mappings, and four scoring weights. The geographic option targeted the new country. The
  questionnaire stayed unavailable until the editor explicitly reopened it.
- A separate traveler session answered all six questions, including the Armenia option and a preferred month. The
  results page returned HTTP 200, offered to send preferences to an agent, and recorded one completed zero-match
  journey.

### Full release verification

```bash
bash ./gradlew --offline -I /tmp/43-release.gradle testClasses test check
bash ./gradlew --offline -I /tmp/43-release.gradle check -x test
```

The full run compiled the test classes and ran 787 tests. The nine failures stopped Gradle at `test`. The separate
`check -x test` run passed.

- **Step 2 test follow-up.** All 40 failures listed in Step 5 are resolved. The new smoke test also passed in the full
  run.
- **Steps 4 and 5.** All cases in these steps passed.
- **Outside the plan (9).** The same public-shell and language assertions failed in `ApplicationTests` and
  `SitePageControllerTests` (2), along with the callback refresh-token and form markup assertions in
  `InquiryIntegrationTests` (6) and the traveler-count markup assertion in `QuestionnaireControllerTests` (1). The
  intermittent journey timestamp case passed in this run.
