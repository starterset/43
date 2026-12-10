package am.mghon._43.catalog;

import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.MigrationVersion;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import java.time.LocalDate;
import java.util.*;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static am.mghon._43.catalog.CatalogEditException.Code.*;
import static am.mghon._43.catalog.SeasonalRateEditorService.RateValues;
import static am.mghon._43.catalog.TagEditorService.TagLabels;
import static am.mghon._43.catalog.TourEditorService.*;
import static am.mghon._43.catalog.TourLanguage.*;
import static am.mghon._43.catalog.TranslationStatus.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;

@SpringBootTest(properties = {
        "inquiry.retention.cron=-",
        "inquiry.notifications.scheduled=false"
})
@Testcontainers
class CatalogEditorTests {
    @Container
    static final PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:17-alpine");
    private static final TemplateDetails DETAILS = new TemplateDetails(TourPace.MODERATE, Set.of(5, 6));
    private static final TranslationCopy COPY = new TranslationCopy("Valley walk", "A guided walk",
            "Travelers who enjoy hiking", "A picnic at the summit", "Follow the trail to the summit.");
    private static final TagLabels LABELS = new TagLabels("Արշավներ", "Hiking", "Пешие походы");
    private static final LocalDate MAY = LocalDate.of(2027, 5, 1);
    @Autowired
    Flyway flyway;
    @Autowired
    TourEditorService editor;
    @Autowired
    TagEditorService tagEditor;
    @Autowired
    SeasonalRateEditorService rateEditor;
    @Autowired
    TourOptionEditorService optionEditor;
    @Autowired
    TourTranslationRepository translations;
    @Autowired
    TagRepository tags;
    @Autowired
    SeasonalRateRepository rates;
    @Autowired
    CatalogEditorQueries queries;
    @Autowired
    CatalogService catalog;
    @Autowired
    TourTemplateRepository templates;
    @Autowired
    RegionRepository regions;
    @Autowired
    CountryRepository countries;
    @Autowired
    org.springframework.transaction.support.TransactionTemplate tx;

    @DynamicPropertySource
    static void databaseProperties(DynamicPropertyRegistry properties) {
        properties.add("spring.datasource.url", postgres::getJdbcUrl);
        properties.add("spring.datasource.username", postgres::getUsername);
        properties.add("spring.datasource.password", postgres::getPassword);
    }

    private static void assertEditError(CatalogEditException.Code code, Runnable action, String... fields) {
        assertThatExceptionOfType(CatalogEditException.class).isThrownBy(action::run).satisfies(error -> {
            assertThat(error.code()).isEqualTo(code);
            assertThat(error.fields()).containsExactly(fields);
        });
    }

    @Test
    void shouldMigrateACleanDatabaseAndSeedLocalizedPaceKeys() {
        flyway.validate();
        assertThat(flyway.info().applied()).anySatisfy(migration ->
                assertThat(migration.getVersion()).isEqualTo(MigrationVersion.fromVersion("5")));
        assertThat(tags.findAll().stream().filter(tag -> tag.category() == TagCategory.PACE))
                .extracting(Tag::code)
                .containsExactlyInAnyOrder(TourPace.RELAXED.tagCode(), TourPace.MODERATE.tagCode(),
                        TourPace.ACTIVE.tagCode());
        assertThat(tags.findAll().stream().filter(tag -> tag.category() == TagCategory.PACE))
                .allSatisfy(tag -> {
                    assertThat(tag.label(HY)).isNotBlank();
                    assertThat(tag.label(EN)).isNotBlank();
                    assertThat(tag.label(RU)).isNotBlank();
                });
    }

    @Test
    void shouldRejectPublishingWhenSharedFieldsAreMissing() {
        long templateId = editor.createTemplate(new TemplateDetails(null, Set.of()));
        var draft = editor.saveTranslation(templateId, EN, Optional.empty(), COPY);

        assertEditError(REQUIRED_FOR_PUBLICATION, () -> editor.publishTranslation(templateId, EN, draft),
                "pace", "suitableMonths", "interestTags", "countries");
        assertTranslationStatus(templateId, EN, DRAFT);
        assertEditError(INVALID_VALUE,
                () -> editor.createTemplate(new TemplateDetails(TourPace.RELAXED, Set.of(0, 13))), "suitableMonths");
    }

    @Test
    void shouldRejectPublishingNullEmptyAndWhitespaceCopy() {
        long templateId = readyTemplate();
        var incomplete = new TranslationCopy(null, "", "  ", "\t\n", " \n ");
        var draft = editor.saveTranslation(templateId, EN, Optional.empty(), incomplete);

        assertEditError(REQUIRED_FOR_PUBLICATION, () -> editor.publishTranslation(templateId, EN, draft),
                "title", "summary", "whomItSuits", "signatureExperience", "itinerary");
        assertTranslationStatus(templateId, EN, DRAFT);
    }

    @Test
    void shouldPublishWithoutOptionsRatesOrCompleteSiblingTranslations() {
        long templateId = readyTemplate();
        editor.saveTranslation(templateId, HY, Optional.empty(), new TranslationCopy(null, null, null, null, null));

        assertThat(publish(templateId, EN).status()).isEqualTo(PUBLISHED);
        assertTranslationStatus(templateId, HY, DRAFT);
        assertThat(rates.findCoveringDate(templateId, MAY)).isEmpty();
        assertThat(optionEditor.list(templateId)).isEmpty();
        assertThat(catalog.publishedTour(templateId, Locale.ENGLISH)).isPresent();
    }

    @Test
    void shouldRejectStaleOptionUpdateAndRemovalAfterFirstSave() {
        long templateId = readyTemplate();
        var original = new TourOption.Values(TourOption.Kind.SUBSTITUTION, "summit-picnic",
                "Լճի էքսկուրսիա", "Lake excursion", "Экскурсия к озеру", -7002L);
        long id = optionEditor.create(templateId, "lake-excursion", original);
        var first = new TourOption.Values(original.kind(), original.activityKey(),
                original.hy(), "Guided lake excursion", original.ru(), -9000L);
        optionEditor.update(templateId, id, original, first);

        assertEditError(STALE_EDIT, () -> optionEditor.update(templateId, id, original, original));
        assertEditError(STALE_EDIT, () -> optionEditor.remove(templateId, id, original));
        assertThat(optionEditor.find(templateId, id)).hasValueSatisfying(option -> {
            assertThat(option.optionKey()).isEqualTo("lake-excursion");
            assertThat(option.values()).isEqualTo(first);
        });
        optionEditor.remove(templateId, id, first);
        assertThat(optionEditor.list(templateId)).isEmpty();
    }

    @Test
    void shouldWithdrawOnlyTheSelectedLanguageAndRepublishAtTheSameTemplateId() {
        long templateId = readyTemplate();
        var armenian = publish(templateId, HY);
        var english = publish(templateId, EN);
        Locale hy = Locale.forLanguageTag("hy");

        var withdrawn = editor.withdrawTranslation(templateId, HY, armenian);
        assertThat(withdrawn.status()).isEqualTo(WITHDRAWN);
        assertThat(catalog.publishedTour(templateId, hy)).isEmpty();
        assertThat(catalog.publishedTour(templateId, Locale.ENGLISH)).isPresent();
        editor.withdrawTranslation(templateId, EN, english);
        assertThat(catalog.publishedTour(templateId, Locale.ENGLISH)).isEmpty();

        editor.publishTranslation(templateId, HY, withdrawn);
        assertThat(catalog.publishedTour(templateId, hy)).hasValueSatisfying(
                tour -> assertThat(tour.templateId()).isEqualTo(templateId));
    }

    @Test
    void shouldRejectInvalidTransitionsAndRevalidateWithdrawnCopy() {
        long templateId = readyTemplate();
        var draft = editor.saveTranslation(templateId, EN, Optional.empty(), COPY);
        assertEditError(INVALID_TRANSITION, () -> editor.withdrawTranslation(templateId, EN, draft));

        var published = editor.publishTranslation(templateId, EN, draft);
        assertEditError(INVALID_TRANSITION, () -> editor.publishTranslation(templateId, EN, published));
        assertEditError(STALE_EDIT, () -> editor.saveTranslation(templateId, EN, Optional.empty(), COPY));
        assertTranslationStatus(templateId, EN, PUBLISHED);

        var withdrawn = editor.withdrawTranslation(templateId, EN, published);
        assertEditError(INVALID_TRANSITION, () -> editor.withdrawTranslation(templateId, EN, withdrawn));
        var incomplete = editor.saveTranslation(templateId, EN, Optional.of(withdrawn),
                new TranslationCopy("", COPY.summary(), COPY.whomItSuits(), COPY.signatureExperience(), COPY.itinerary()));
        assertEditError(REQUIRED_FOR_PUBLICATION, () -> editor.publishTranslation(templateId, EN, incomplete), "title");
        assertTranslationStatus(templateId, EN, WITHDRAWN);
    }

    @Test
    void shouldRejectInvalidatingPublishedCopyOrSharedFields() {
        long templateId = editor.createTemplate(DETAILS);
        var assigned = Set.of(createTag(TagCategory.INTEREST));
        editor.assignTags(templateId, new TemplateValues(DETAILS, Set.of()), assigned);
        assignAnyCountry(templateId);
        var original = new TemplateValues(DETAILS, assigned);
        var published = publish(templateId, EN);

        assertEditError(REQUIRED_FOR_PUBLICATION, () -> editor.saveTranslation(templateId, EN, Optional.of(published),
                        new TranslationCopy(COPY.title(), COPY.summary(), COPY.whomItSuits(), COPY.signatureExperience(), " ")),
                "itinerary");
        assertEditError(REQUIRED_FOR_PUBLICATION,
                () -> editor.updateTemplate(templateId, original, new TemplateDetails(null, Set.of())),
                "pace", "suitableMonths");
        assertEditError(REQUIRED_FOR_PUBLICATION, () -> editor.assignTags(templateId, original, Set.of()),
                "interestTags");
        assertTranslationStatus(templateId, EN, PUBLISHED);
        assertThat(catalog.publishedTour(templateId, Locale.ENGLISH)).isPresent();
    }

    @Test
    void shouldAllowUnassignedDraftsButRequireCountriesToPublishRepublishOrEditPublishedCopy() {
        long draftId = editor.createTemplate(DETAILS);
        long interestId = createTag(TagCategory.INTEREST);
        editor.assignTags(draftId, new TemplateValues(DETAILS, Set.of()), Set.of(interestId));
        var draft = editor.saveTranslation(draftId, EN, Optional.empty(), COPY);

        assertEditError(REQUIRED_FOR_PUBLICATION, () -> editor.publishTranslation(draftId, EN, draft), "countries");
        assertTranslationStatus(draftId, EN, DRAFT);

        // Grandfathered published unassigned tour allows withdrawal, but blocks editing published copy and republishing without a country.
        var grandfathered = templates.save(new TourTemplate(TourPace.MODERATE,
                Set.of(tags.findById(interestId).orElseThrow()), Set.of(5, 6)));
        var existingPublished = translations.save(CatalogFixtures.translation(
                grandfathered, EN, PUBLISHED, COPY.title()));
        var publishedValues = TranslationValues.from(existingPublished);

        assertEditError(REQUIRED_FOR_PUBLICATION,
                () -> editor.saveTranslation(grandfathered.id(), EN, Optional.of(publishedValues),
                        new TranslationCopy("Updated title", COPY.summary(), COPY.whomItSuits(),
                                COPY.signatureExperience(), COPY.itinerary())),
                "countries");

        var withdrawn = editor.withdrawTranslation(grandfathered.id(), EN, publishedValues);
        assertThat(withdrawn.status()).isEqualTo(WITHDRAWN);
        assertEditError(REQUIRED_FOR_PUBLICATION,
                () -> editor.publishTranslation(grandfathered.id(), EN, withdrawn),
                "countries");

        assignAnyCountry(grandfathered.id());
        var republished = editor.publishTranslation(grandfathered.id(), EN, withdrawn);
        assertThat(republished.status()).isEqualTo(PUBLISHED);
    }

    @Test
    void shouldPreserveTagKeyAndCategoryAndRejectBlankLabelsOrAnAssignedPace() {
        String code = UUID.randomUUID().toString();
        long tagId = tagEditor.createTag(code, TagCategory.GROUP_TYPE, LABELS);
        long interestId = createTag(TagCategory.INTEREST);
        long budgetId = createTag(TagCategory.BUDGET_BAND);
        long regionTagId = createTag(TagCategory.REGION);
        assertEditError(INVALID_VALUE,
                () -> editor.createTemplate(DETAILS, Set.of(regionTagId)), "tagIds");

        long templateId = editor.createTemplate(DETAILS, Set.of(tagId, interestId, budgetId));

        assertEditError(DUPLICATE_TAG_CODE, () -> tagEditor.createTag(code, TagCategory.INTEREST, LABELS), "code");
        assertEditError(INVALID_VALUE, () -> tagEditor.createTag("pace-custom", TagCategory.PACE, LABELS), "category");
        assertEditError(INVALID_VALUE, () -> tagEditor.createTag("missing-category", null, LABELS), "category");
        assertEditError(INVALID_VALUE,
                () -> tagEditor.createTag("missing-labels", TagCategory.INTEREST, new TagLabels("Հայ", " ", null)),
                "en", "ru");

        var revised = new TagLabels("Տավուշ", "Tavush", "Тавуш");
        tagEditor.updateTag(tagId, LABELS, revised);
        assertEditError(STALE_EDIT, () -> tagEditor.updateTag(tagId, LABELS, LABELS));
        assertEditError(INVALID_VALUE,
                () -> tagEditor.updateTag(tagId, revised, new TagLabels(null, "\t", "")), "hy", "en", "ru");

        Tag tag = tags.findById(tagId).orElseThrow();
        assertThat(tag.id()).isEqualTo(tagId);
        assertThat(tag.code()).isEqualTo(code);
        assertThat(tag.category()).isEqualTo(TagCategory.GROUP_TYPE);
        assertThat(TagLabels.from(tag)).isEqualTo(revised);
        assertThat(tag.label(HY)).isEqualTo("Տավուշ");
        assertThat(tag.label(EN)).isEqualTo("Tavush");
        assertThat(tag.label(RU)).isEqualTo("Тавуш");

        var savedTemplate = queries.template(templateId);
        assertThat(savedTemplate.details().pace()).isEqualTo(TourPace.MODERATE);
        assertThat(savedTemplate.tagIds()).containsExactlyInAnyOrder(tagId, interestId, budgetId);

        assertThat(queries.tagGroups())
                .allSatisfy(group -> {
                    assertThat(group.category()).isNotIn(TagCategory.PACE, TagCategory.REGION);
                    assertThat(group.tags()).allSatisfy(groupedTag ->
                            assertThat(groupedTag.category()).isEqualTo(group.category()));
                })
                .extracting(CatalogEditorQueries.TagGroup::category)
                .contains(TagCategory.INTEREST, TagCategory.BUDGET_BAND, TagCategory.GROUP_TYPE)
                .doesNotContain(TagCategory.PACE, TagCategory.REGION);

        long paceId = tags.findAll().stream().filter(candidate -> candidate.category() == TagCategory.PACE)
                .findFirst().orElseThrow().id();
        assertEditError(INVALID_VALUE,
                () -> editor.assignTags(templateId, savedTemplate, Set.of(paceId)), "tagIds");
        assertEditError(INVALID_VALUE,
                () -> editor.assignTags(templateId, savedTemplate, Set.of(regionTagId)), "tagIds");

        // Editing tags preserves historical REGION tags already stored on the tour.
        var historicalTour = templates.save(new TourTemplate(TourPace.MODERATE,
                Set.of(tags.findById(regionTagId).orElseThrow(), tags.findById(interestId).orElseThrow()),
                Set.of(5)));
        var historicalValues = queries.template(historicalTour.id());
        assertThat(historicalValues.tagIds()).containsExactly(interestId);
        editor.assignTags(historicalTour.id(), historicalValues, Set.of(interestId, budgetId));
        tx.executeWithoutResult(status -> assertThat(templates.findById(historicalTour.id()).orElseThrow().tags())
                .extracting(Tag::id).containsExactlyInAnyOrder(regionTagId, interestId, budgetId));
    }

    @Test
    void shouldKeepTheFirstTemplateAndTranslationEditsWhenOriginalValuesAreStale() {
        long templateId = editor.createTemplate(DETAILS);
        var original = new TemplateValues(DETAILS, Set.of());
        var first = new TemplateDetails(TourPace.ACTIVE, Set.of(7));
        editor.updateTemplate(templateId, original, first);
        assertEditError(STALE_EDIT, () -> editor.updateTemplate(templateId, original, DETAILS));
        editor.assignTags(templateId, new TemplateValues(first, Set.of()), Set.of());

        var draft = editor.saveTranslation(templateId, EN, Optional.empty(), COPY);
        var changedCopy = new TranslationCopy("New title", COPY.summary(), COPY.whomItSuits(),
                COPY.signatureExperience(), COPY.itinerary());
        editor.saveTranslation(templateId, EN, Optional.of(draft), changedCopy);
        assertEditError(STALE_EDIT, () -> editor.saveTranslation(templateId, EN, Optional.of(draft), COPY));
        assertThat(translations.findByTemplateIdAndLanguage(templateId, EN).orElseThrow().title()).isEqualTo("New title");
    }

    @Test
    void shouldRejectAnOverlapOnCreateAndUpdateAndAcceptAdjacentRates() {
        long templateId = editor.createTemplate(DETAILS);
        var first = new RateValues(MAY, MAY.plusDays(1), 100_000L);
        var adjacent = new RateValues(MAY.plusDays(2), MAY.plusDays(2), 150_000L);
        var overlapping = new RateValues(MAY.plusDays(1), MAY.plusDays(2), 200_000L);
        rateEditor.createRate(templateId, first);
        assertEditError(RATE_OVERLAP, () -> rateEditor.createRate(templateId, overlapping), "startDate", "endDate");
        long rateId = rateEditor.createRate(templateId, adjacent);
        assertEditError(RATE_OVERLAP, () -> rateEditor.updateRate(templateId, rateId, adjacent, overlapping),
                "startDate", "endDate");
        assertEditError(INVALID_VALUE, () -> rateEditor.createRate(templateId, new RateValues(MAY.plusDays(1), MAY, 0L)),
                "startDate", "endDate");

        var repriced = new RateValues(adjacent.startDate(), adjacent.endDate(), 175_000L);
        rateEditor.updateRate(templateId, rateId, adjacent, repriced);
        assertEditError(STALE_EDIT, () -> rateEditor.deleteRate(templateId, rateId, adjacent));
        assertThat(RateValues.from(rates.findById(rateId).orElseThrow())).isEqualTo(repriced);
        rateEditor.deleteRate(templateId, rateId, repriced);
        assertThat(rates.findById(rateId)).isEmpty();
        assertEditError(STALE_EDIT, () -> rateEditor.updateRate(templateId, rateId, repriced, repriced));
    }

    @Test
    void shouldSaveOnlyOneOfTwoConcurrentOverlappingRates() throws Exception {
        long templateId = editor.createTemplate(DETAILS);
        var values = new RateValues(MAY, MAY.plusDays(2), 100_000L);
        var ready = new CountDownLatch(2);
        var start = new CountDownLatch(1);
        try (var executor = Executors.newFixedThreadPool(2)) {
            var first = executor.submit(() -> raceRate(templateId, values, ready, start));
            var second = executor.submit(() -> raceRate(templateId, values, ready, start));
            boolean bothReady = ready.await(10, TimeUnit.SECONDS);
            start.countDown();
            assertThat(bothReady).isTrue();
            assertThat(List.of(first.get(15, TimeUnit.SECONDS), second.get(15, TimeUnit.SECONDS)))
                    .containsExactlyInAnyOrder(Optional.empty(), Optional.of(RATE_OVERLAP));
        }
        assertThat(rates.findCoveringDate(templateId, MAY)).isPresent();
    }

    private Optional<CatalogEditException.Code> raceRate(long templateId, RateValues values,
                                                         CountDownLatch ready, CountDownLatch start)
            throws InterruptedException {
        ready.countDown();
        start.await();
        try {
            rateEditor.createRate(templateId, values);
            return Optional.empty();
        } catch (CatalogEditException error) {
            return Optional.of(error.code());
        }
    }

    private long readyTemplate() {
        long templateId = editor.createTemplate(DETAILS);
        editor.assignTags(templateId, new TemplateValues(DETAILS, Set.of()),
                Set.of(createTag(TagCategory.INTEREST)));
        assignAnyCountry(templateId);
        return templateId;
    }

    private void assignAnyCountry(long templateId) {
        tx.executeWithoutResult(status -> {
            var region = regions.saveAndFlush(new Region(UUID.randomUUID().toString(),
                    new DestinationNames("Կովկաս", "Caucasus", "Кавказ"), 10, null));
            var country = countries.saveAndFlush(new Country(region, UUID.randomUUID().toString(),
                    new DestinationNames("Հայաստան", "Armenia", "Армения"), 10, null));
            var template = templates.findById(templateId).orElseThrow();
            template.assignCountries(Set.of(country));
            templates.saveAndFlush(template);
        });
    }

    private long createTag(TagCategory category) {
        return tagEditor.createTag(UUID.randomUUID().toString(), category, LABELS);
    }

    private TranslationValues publish(long templateId, TourLanguage language) {
        var draft = editor.saveTranslation(templateId, language, Optional.empty(), COPY);
        return editor.publishTranslation(templateId, language, draft);
    }

    private void assertTranslationStatus(long templateId, TourLanguage language, TranslationStatus status) {
        assertThat(translations.findByTemplateIdAndLanguage(templateId, language))
                .hasValueSatisfying(translation -> assertThat(translation.status()).isEqualTo(status));
    }
}
