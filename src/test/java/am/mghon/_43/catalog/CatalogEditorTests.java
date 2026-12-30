package am.mghon._43.catalog;

import am.mghon._43.PostgresIntegrationTest;
import am.mghon._43.media.InlineImageService.GalleryAction;
import am.mghon._43.media.MediaService;
import am.mghon._43.media.MediaUpload;
import am.mghon._43.media.MediaVariantKind;
import am.mghon._43.questionnaire.QuestionnaireAnswerType;
import am.mghon._43.questionnaire.QuestionnaireQuestion;
import am.mghon._43.questionnaire.QuestionnaireQuestionRepository;
import am.mghon._43.questionnaire.QuestionnaireTagKey;
import am.mghon._43.staff.StaffAccountFixtures;
import am.mghon._43.staff.StaffAccountRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.postgresql.PostgreSQLContainer;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.*;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static am.mghon._43.catalog.CatalogEditException.Code.*;
import static am.mghon._43.catalog.SeasonalRateEditorService.RateValues;
import static am.mghon._43.catalog.TagEditorService.TagLabels;
import static am.mghon._43.catalog.TourEditorService.*;
import static am.mghon._43.catalog.TourLanguage.*;
import static am.mghon._43.catalog.LanguageEditionStatus.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;

@SpringBootTest(properties = {
        "inquiry.retention.cron=-",
        "inquiry.notifications.scheduled=false"
})
@PostgresIntegrationTest
class CatalogEditorTests {
    @Container
    static final PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:17-alpine");
    private static final TemplateDetails DETAILS = new TemplateDetails(TourPace.MODERATE, Set.of(5, 6));
    private static final LanguageEditionCopy COPY = new LanguageEditionCopy("Valley walk", "A guided walk",
            "Travelers who enjoy hiking", "A picnic at the summit", "Follow the trail to the summit.");
    private static final TagLabels LABELS = new TagLabels("Արշավներ", "Hiking", "Пешие походы");
    private static final LocalDate MAY = LocalDate.of(2027, 5, 1);
    @Autowired
    TourEditorService editor;
    @Autowired
    TagEditorService tagEditor;
    @Autowired
    SeasonalRateEditorService rateEditor;
    @Autowired
    TourOptionEditorService optionEditor;
    @Autowired
    TourLanguageEditionRepository translations;
    @Autowired
    TagRepository tags;
    @Autowired
    QuestionnaireQuestionRepository questions;
    @Autowired
    SeasonalRateRepository rates;
    @Autowired
    TourOptionRepository options;
    @Autowired
    CatalogEditorQueries queries;
    @Autowired
    CatalogService catalog;
    @Autowired
    TourTemplateRepository templates;
    @Autowired
    MediaService media;
    @Autowired
    RegionRepository regions;
    @Autowired
    CountryRepository countries;
    @Autowired
    SubregionRepository subregions;
    @Autowired
    StaffAccountRepository staffAccounts;
    @Autowired
    am.mghon._43.staff.StaffAccountService staffService;
    @Autowired
    JdbcClient jdbc;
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
    void shouldSeedLocalizedPaceKeys() {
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
        var draft = editor.saveLanguageEdition(templateId, EN, Optional.empty(), COPY);

        assertEditError(REQUIRED_FOR_PUBLICATION, () -> editor.publishLanguageEdition(templateId, EN, draft),
                "pace", "suitableMonths", "interestTags", "countries");
        assertTranslationStatus(templateId, EN, DRAFT);
        assertEditError(INVALID_VALUE,
                () -> editor.createTemplate(new TemplateDetails(TourPace.RELAXED, Set.of(0, 13))), "suitableMonths");
    }

    @Test
    void shouldSaveSubmittedTourCopyBeforePublishing() {
        long templateId = readyTemplate();
        var draft = editor.saveLanguageEdition(templateId, EN, Optional.empty(), COPY);
        var submitted = new LanguageEditionCopy("Submitted tour", "Submitted summary", "Families",
                "A lake picnic", "A two-day hiking trail");

        editor.saveAndPublishLanguageEdition(templateId, EN,
                editor.languageEditionRevision(templateId, Optional.of(draft)), submitted,
                Map.of(), Map.of(), null, Map.of());

        var published = translations.findByTemplateIdAndLanguage(templateId, EN)
                .map(LanguageEditionValues::from).orElseThrow();
        assertThat(published.status()).isEqualTo(PUBLISHED);
        assertThat(published.copy()).isEqualTo(submitted);
    }

    @Test
    void shouldKeepTourDraftUnchangedWhenSubmittedCopyCannotPublish() {
        long templateId = readyTemplate();
        var submitted = new LanguageEditionCopy("Saved tour", "Saved summary", "Families",
                "A lake picnic", "A two-day hiking trail");
        var draft = editor.saveLanguageEdition(templateId, EN, Optional.empty(), submitted);
        var incomplete = new LanguageEditionCopy("Unpublished replacement", "", "Families",
                "A lake picnic", "A two-day hiking trail");
        assertEditError(REQUIRED_FOR_PUBLICATION, () -> editor.saveAndPublishLanguageEdition(templateId, EN,
                editor.languageEditionRevision(templateId, Optional.of(draft)), incomplete,
                Map.of(), Map.of(), null, Map.of()), "summary");
        var unchanged = translations.findByTemplateIdAndLanguage(templateId, EN)
                .map(LanguageEditionValues::from).orElseThrow();
        assertThat(unchanged.status()).isEqualTo(DRAFT);
        assertThat(unchanged.copy()).isEqualTo(submitted);
    }

    @Test
    void shouldRejectPublishingNullEmptyAndWhitespaceCopy() {
        long templateId = readyTemplate();
        var incomplete = new LanguageEditionCopy(null, "", "  ", "\t\n", " \n ");
        var draft = editor.saveLanguageEdition(templateId, EN, Optional.empty(), incomplete);

        assertEditError(REQUIRED_FOR_PUBLICATION, () -> editor.publishLanguageEdition(templateId, EN, draft),
                "title", "summary", "whomItSuits", "signatureExperience", "itinerary");
        assertTranslationStatus(templateId, EN, DRAFT);
    }

    @Test
    void shouldSanitizeTourCopyAndKeepConfiguredActivityKeysAcrossEdits() {
        long templateId = readyTemplate();
        var initial = new LanguageEditionCopy("Forest tour", "<b>Summary</b><script>hidden()</script>",
                "<p>Travelers</p>", "<p>Picnic</p>", "<p>[[forest-trail|Forest trail]]</p>");
        var draft = editor.saveLanguageEdition(templateId, EN, Optional.empty(), initial);
        assertThat(draft.copy().summary()).isEqualTo("<strong>Summary</strong>");
        long optionId = optionEditor.create(templateId, "village",
                new TourOption.Values(TourOption.Kind.SUBSTITUTION, "forest-trail",
                        "Գյուղ", "Village walk", "Деревня", -15000L));
        UUID optionPublicId = options.findByTemplateIdAndId(templateId, optionId).orElseThrow().publicId();

        var formatted = new LanguageEditionCopy(initial.title(), initial.summary(), initial.whomItSuits(),
                initial.signatureExperience(), "<p>[[forest-trail|<em>Forest</em>&nbsp;trail]]</p>");
        var updated = editor.saveLanguageEdition(templateId, EN, Optional.of(draft), formatted);
        assertEditError(STALE_EDIT, () -> editor.saveLanguageEdition(templateId, EN, Optional.of(draft), initial));
        assertEditError(ITINERARY_REFERENCE,
                () -> editor.saveLanguageEdition(templateId, EN, Optional.of(updated),
                        new LanguageEditionCopy(initial.title(), initial.summary(), initial.whomItSuits(),
                                initial.signatureExperience(), "<p>Forest trail</p>")), "itinerary");
        assertThat(optionEditor.find(templateId, optionPublicId)).hasValueSatisfying(option -> {
            assertThat(option.optionKey()).isEqualTo("village");
            assertThat(option.values().deltaAmd()).isEqualTo(-15000L);
        });

        var empty = editor.saveLanguageEdition(templateId, EN, Optional.of(updated),
                new LanguageEditionCopy(initial.title(), "<p>&nbsp;<br></p><script>hidden()</script>",
                        initial.whomItSuits(), initial.signatureExperience(), formatted.itinerary()));
        assertEditError(REQUIRED_FOR_PUBLICATION, () -> editor.publishLanguageEdition(templateId, EN, empty), "summary");
    }

    @Test
    void shouldRejectMalformedImageMarkersInAllowedTourFieldsAndDisallowedCopy() {
        long templateId = readyTemplate();
        var malformedItinerary = new LanguageEditionCopy("Forest tour", "Summary", "Travelers", "Picnic",
                "<p>Trail</p><p>[image:abc]</p>");

        assertEditError(INVALID_VALUE,
                () -> editor.saveLanguageEdition(templateId, EN, Optional.empty(), malformedItinerary), "itinerary");

        var disallowedSummary = new LanguageEditionCopy("Forest tour", "[image:12]", "Travelers", "Picnic", "Trail");
        assertEditError(INVALID_VALUE,
                () -> editor.saveLanguageEdition(templateId, EN, Optional.empty(), disallowedSummary), "summary");
    }

    @Test
    void shouldRequireLocalizedAltTextAndAllowMovingOneImageBetweenFieldsAndLanguages() {
        long templateId = readyTemplate();
        long imageId = tx.execute(status -> media.addBodyImage(MediaService.CoverOwner.TOUR, templateId, EN,
                inlineImage(), "", null));
        UUID publicId = media.bodyImages(MediaService.CoverOwner.TOUR, templateId, EN).getFirst().publicId();
        var itineraryImage = new LanguageEditionCopy("Forest tour", "Summary", "Travelers", "Ridge views",
                "<p>Forest walk</p><p>[image:" + publicId + "]</p>");
        var draft = editor.saveLanguageEdition(templateId, EN, Optional.empty(), itineraryImage);

        assertEditError(REQUIRED_FOR_PUBLICATION, () -> editor.publishLanguageEdition(templateId, EN, draft), "itinerary");

        var duplicate = new LanguageEditionCopy(itineraryImage.title(), itineraryImage.summary(), itineraryImage.whomItSuits(),
                "<p>Ridge views</p><p>[image:" + publicId + "]</p>", itineraryImage.itinerary());
        assertEditError(INVALID_VALUE,
                () -> editor.saveLanguageEdition(templateId, EN, Optional.of(draft), duplicate),
                "signatureExperience", "itinerary");

        var moved = new LanguageEditionCopy(itineraryImage.title(), itineraryImage.summary(), itineraryImage.whomItSuits(),
                "<p>Ridge views</p><p>[image:" + publicId + "]</p>", "<p>Forest walk</p>");
        var english = editor.saveLanguageEdition(templateId, EN, Optional.of(draft), moved,
                Map.of(publicId, "A winding forest path"), Map.of());
        editor.publishLanguageEdition(templateId, EN, english);

        var armenian = new LanguageEditionCopy("Անտառային շրջայց", "Ամփոփում", "Ճանապարհորդներ",
                "<p>Լեռնաշղթայի տեսարան</p><p>[image:" + publicId + "]</p>", "<p>Անտառային արահետ</p>");
        var localized = editor.saveLanguageEdition(templateId, HY, Optional.empty(), armenian,
                Map.of(publicId, "Անտառային արահետ"), Map.of());
        editor.publishLanguageEdition(templateId, HY, localized);

        assertThat(media.bodyImages(MediaService.CoverOwner.TOUR, templateId, EN).getFirst().altText())
                .isEqualTo("A winding forest path");
        assertThat(media.bodyImages(MediaService.CoverOwner.TOUR, templateId, EN).getFirst().imageId())
                .isEqualTo(imageId);
        assertThat(media.bodyImages(MediaService.CoverOwner.TOUR, templateId, HY).getFirst().altText())
                .isEqualTo("Անտառային արահետ");
    }

    @Test
    void shouldBlockGalleryDeletionWhenAnotherLanguagePlacesTheImageInItsItinerary() {
        long tourId = readyTemplate();
        long imageId = tx.execute(status -> media.addBodyImage(MediaService.CoverOwner.TOUR, tourId, EN,
                inlineImage(), "", null));
        UUID publicId = media.bodyImages(MediaService.CoverOwner.TOUR, tourId, EN).getFirst().publicId();
        var draft = new LanguageEditionCopy("Tour", "Summary", "Travelers", "",
                "<p>[image:" + publicId + "]</p>");
        editor.saveLanguageEdition(tourId, HY, Optional.empty(), draft);
        String original = editor.languageEditionRevision(tourId, Optional.empty());

        var result = editor.manageGallery(tourId, EN, original, GalleryAction.DELETE, publicId, null,
                Map.of(), Map.of());

        assertThat(result.confirmation()).isNull();
        assertThat(result.references()).singleElement().satisfies(reference -> {
            assertThat(reference.language()).isEqualTo(HY);
            assertThat(reference.name()).isEqualTo("itinerary");
            assertThat(reference.submitted()).isFalse();
        });
        assertThat(media.ownsBodyImage(MediaService.CoverOwner.TOUR, tourId, imageId)).isTrue();
    }

    @Test
    void shouldPublishWithoutOptionsRatesOrCompleteSiblingTranslations() {
        long templateId = readyTemplate();
        editor.saveLanguageEdition(templateId, HY, Optional.empty(), new LanguageEditionCopy(null, null, null, null, null));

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
        UUID publicId = options.findByTemplateIdAndId(templateId, id).orElseThrow().publicId();
        var first = new TourOption.Values(original.kind(), original.activityKey(),
                original.hy(), "Guided lake excursion", original.ru(), -9000L);
        optionEditor.update(templateId, publicId, original, first);

        assertEditError(STALE_EDIT, () -> optionEditor.update(templateId, publicId, original, original));
        assertEditError(STALE_EDIT, () -> optionEditor.remove(templateId, publicId, original));
        assertThat(optionEditor.find(templateId, publicId)).hasValueSatisfying(option -> {
            assertThat(option.optionKey()).isEqualTo("lake-excursion");
            assertThat(option.values()).isEqualTo(first);
        });
        optionEditor.remove(templateId, publicId, first);
        assertThat(optionEditor.list(templateId)).isEmpty();
    }

    @Test
    void shouldScopeNestedRecordUuidsToTheirTour() {
        long ownerTemplateId = editor.createTemplate(DETAILS);
        long otherTemplateId = editor.createTemplate(DETAILS);
        var rateValues = new RateValues(MAY, MAY.plusDays(2), 100_000L);
        long rateId = rateEditor.createRate(ownerTemplateId, rateValues);
        UUID ratePublicId = rates.findById(rateId).orElseThrow().publicId();
        var optionValues = new TourOption.Values(TourOption.Kind.EXTRA, null,
                "Հավելյալ", "Extra", "Дополнительная", 5_000L);
        long optionId = optionEditor.create(ownerTemplateId, "cross-tour", optionValues);
        UUID optionPublicId = options.findById(optionId).orElseThrow().publicId();

        assertThat(queries.rate(otherTemplateId, ratePublicId)).isEmpty();
        assertThat(optionEditor.find(otherTemplateId, optionPublicId)).isEmpty();
        assertEditError(NOT_FOUND,
                () -> rateEditor.updateRate(otherTemplateId, ratePublicId, rateValues, rateValues));
        assertEditError(NOT_FOUND,
                () -> optionEditor.update(otherTemplateId, optionPublicId, optionValues, optionValues));
        assertThat(rates.findById(rateId)).isPresent();
        assertThat(options.findById(optionId)).isPresent();
    }

    @Test
    void shouldWithdrawOnlyTheSelectedLanguageAndRepublishAtTheSameTemplateId() {
        long templateId = readyTemplate();
        var armenian = publish(templateId, HY);
        var english = publish(templateId, EN);
        Locale hy = Locale.forLanguageTag("hy");

        var withdrawn = editor.withdrawLanguageEdition(templateId, HY, armenian);
        assertThat(withdrawn.status()).isEqualTo(WITHDRAWN);
        assertThat(catalog.publishedTour(templateId, hy)).isEmpty();
        assertThat(catalog.publishedTour(templateId, Locale.ENGLISH)).isPresent();
        editor.withdrawLanguageEdition(templateId, EN, english);
        assertThat(catalog.publishedTour(templateId, Locale.ENGLISH)).isEmpty();

        editor.publishLanguageEdition(templateId, HY, withdrawn);
        assertThat(catalog.publishedTour(templateId, hy)).hasValueSatisfying(
                tour -> assertThat(tour.templateId()).isEqualTo(templateId));
    }

    @Test
    void shouldRejectInvalidTransitionsAndRevalidateWithdrawnCopy() {
        long templateId = readyTemplate();
        var draft = editor.saveLanguageEdition(templateId, EN, Optional.empty(), COPY);
        assertEditError(INVALID_TRANSITION, () -> editor.withdrawLanguageEdition(templateId, EN, draft));

        var published = editor.publishLanguageEdition(templateId, EN, draft);
        assertEditError(INVALID_TRANSITION, () -> editor.publishLanguageEdition(templateId, EN, published));
        assertEditError(STALE_EDIT, () -> editor.saveLanguageEdition(templateId, EN, Optional.empty(), COPY));
        assertTranslationStatus(templateId, EN, PUBLISHED);

        var withdrawn = editor.withdrawLanguageEdition(templateId, EN, published);
        assertEditError(INVALID_TRANSITION, () -> editor.withdrawLanguageEdition(templateId, EN, withdrawn));
        var incomplete = editor.saveLanguageEdition(templateId, EN, Optional.of(withdrawn),
                new LanguageEditionCopy("", COPY.summary(), COPY.whomItSuits(), COPY.signatureExperience(), COPY.itinerary()));
        assertEditError(REQUIRED_FOR_PUBLICATION, () -> editor.publishLanguageEdition(templateId, EN, incomplete), "title");
        assertTranslationStatus(templateId, EN, WITHDRAWN);
    }

    @Test
    void shouldRejectInvalidatingPublishedCopyOrSharedFields() {
        long templateId = editor.createTemplate(DETAILS);
        var assigned = Set.of(tagPublicId(createTag(TagCategory.INTEREST)));
        editor.assignTags(templateId, new TemplateValues(DETAILS, Set.of()), assigned);
        assignAnyCountry(templateId);
        var original = new TemplateValues(DETAILS, assigned);
        var published = publish(templateId, EN);

        assertEditError(REQUIRED_FOR_PUBLICATION, () -> editor.saveLanguageEdition(templateId, EN, Optional.of(published),
                        new LanguageEditionCopy(COPY.title(), COPY.summary(), COPY.whomItSuits(), COPY.signatureExperience(), " ")),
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
        editor.assignTags(draftId, new TemplateValues(DETAILS, Set.of()), Set.of(tagPublicId(interestId)));
        var draft = editor.saveLanguageEdition(draftId, EN, Optional.empty(), COPY);

        assertEditError(REQUIRED_FOR_PUBLICATION, () -> editor.publishLanguageEdition(draftId, EN, draft), "countries");
        assertTranslationStatus(draftId, EN, DRAFT);

        // Grandfathered published unassigned tour allows withdrawal, but blocks editing published copy and republishing without a country.
        var grandfathered = templates.save(new TourTemplate(TourPace.MODERATE,
                Set.of(tags.findById(interestId).orElseThrow()), Set.of(5, 6)));
        var existingPublished = translations.save(CatalogFixtures.languageEdition(
                grandfathered, EN, PUBLISHED, COPY.title()));
        var publishedValues = LanguageEditionValues.from(existingPublished);

        assertEditError(REQUIRED_FOR_PUBLICATION,
                () -> editor.saveLanguageEdition(grandfathered.id(), EN, Optional.of(publishedValues),
                        new LanguageEditionCopy("Updated title", COPY.summary(), COPY.whomItSuits(),
                                COPY.signatureExperience(), COPY.itinerary())),
                "countries");

        var withdrawn = editor.withdrawLanguageEdition(grandfathered.id(), EN, publishedValues);
        assertThat(withdrawn.status()).isEqualTo(WITHDRAWN);
        assertEditError(REQUIRED_FOR_PUBLICATION,
                () -> editor.publishLanguageEdition(grandfathered.id(), EN, withdrawn),
                "countries");

        assignAnyCountry(grandfathered.id());
        var republished = editor.publishLanguageEdition(grandfathered.id(), EN, withdrawn);
        assertThat(republished.status()).isEqualTo(PUBLISHED);
    }

    @Test
    void shouldPreserveTagKeyAndCategoryAndRejectBlankLabelsOrAnAssignedPace() {
        String code = UUID.randomUUID().toString();
        long tagId = tagEditor.createTag(code, TagCategory.GROUP_TYPE, LABELS);
        long interestId = createTag(TagCategory.INTEREST);
        long budgetId = createTag(TagCategory.BUDGET_BAND);
        UUID tagPublicId = tagPublicId(tagId);
        UUID interestPublicId = tagPublicId(interestId);
        UUID budgetPublicId = tagPublicId(budgetId);

        long templateId = editor.createTemplate(DETAILS, Set.of(tagPublicId, interestPublicId, budgetPublicId));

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
        assertThat(savedTemplate.tagIds()).containsExactlyInAnyOrder(tagPublicId, interestPublicId, budgetPublicId);

        assertThat(queries.tagGroups())
                .allSatisfy(group -> {
                    assertThat(group.category()).isNotEqualTo(TagCategory.PACE.name());
                    assertThat(group.tags()).allSatisfy(groupedTag ->
                            assertThat(groupedTag.categoryCode()).isEqualTo(group.category()));
                })
                .extracting(CatalogEditorQueries.TagGroup::category)
                .contains("INTEREST", "BUDGET_BAND", "GROUP_TYPE")
                .doesNotContain("PACE");

        long paceId = tags.findAll().stream().filter(candidate -> candidate.category() == TagCategory.PACE)
                .findFirst().orElseThrow().id();
        UUID pacePublicId = tags.findById(paceId).orElseThrow().publicId();
        assertEditError(INVALID_VALUE,
                () -> editor.assignTags(templateId, savedTemplate, Set.of(pacePublicId)), "tagIds");
    }

    @Test
    void shouldPersistLocalizedCustomTagTypeAndGroupAssignedTags() {
        String category = "ACCESSIBILITY_" + UUID.randomUUID().toString().replace("-", "").toUpperCase(Locale.ROOT);
        var labels = new TagLabels("Մատչելիություն", "Accessibility", "Доступность");
        tagEditor.createTagType(category, labels);
        assertEditError(DUPLICATE_TAG_TYPE_CODE, () -> tagEditor.createTagType(category, LABELS), "code");
        assertEditError(DUPLICATE_TAG_TYPE_CODE, () -> tagEditor.createTagType("INTEREST", LABELS), "code");
        assertEditError(INVALID_VALUE,
                () -> tagEditor.createTagInCategory("unlisted-type", "UNLISTED_TYPE", LABELS), "category");

        assertThat(queries.customTagTypeLabels(HY)).containsEntry(category, labels.hy());
        assertThat(queries.customTagTypeLabels(EN)).containsEntry(category, labels.en());
        assertThat(queries.customTagTypeLabels(RU)).containsEntry(category, labels.ru());

        long tagId = tagEditor.createTagInCategory(UUID.randomUUID().toString(), category, LABELS);
        UUID tagPublicId = tagPublicId(tagId);
        long templateId = editor.createTemplate(DETAILS, Set.of(tagPublicId));
        assertThat(queries.template(templateId).tagIds()).containsExactly(tagPublicId);
        assertThat(queries.tagGroups()).filteredOn(group -> group.category().equals(category))
                .singleElement().satisfies(group -> assertThat(group.tags())
                        .extracting(Tag::id).containsExactly(tagId));
        assertThat(tags.findById(tagId).orElseThrow().category()).isNull();
    }

    @Test
    void shouldKeepTheFirstTemplateAndTranslationEditsWhenOriginalValuesAreStale() {
        long templateId = editor.createTemplate(DETAILS);
        var original = new TemplateValues(DETAILS, Set.of());
        var first = new TemplateDetails(TourPace.ACTIVE, Set.of(7));
        editor.updateTemplate(templateId, original, first);
        assertEditError(STALE_EDIT, () -> editor.updateTemplate(templateId, original, DETAILS));
        editor.assignTags(templateId, new TemplateValues(first, Set.of()), Set.of());

        var draft = editor.saveLanguageEdition(templateId, EN, Optional.empty(), COPY);
        var changedCopy = new LanguageEditionCopy("New title", COPY.summary(), COPY.whomItSuits(),
                COPY.signatureExperience(), COPY.itinerary());
        editor.saveLanguageEdition(templateId, EN, Optional.of(draft), changedCopy);
        assertEditError(STALE_EDIT, () -> editor.saveLanguageEdition(templateId, EN, Optional.of(draft), COPY));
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
        UUID ratePublicId = rates.findById(rateId).orElseThrow().publicId();
        assertEditError(RATE_OVERLAP, () -> rateEditor.updateRate(templateId, ratePublicId, adjacent, overlapping),
                "startDate", "endDate");
        assertEditError(INVALID_VALUE, () -> rateEditor.createRate(templateId, new RateValues(MAY.plusDays(1), MAY, 0L)),
                "startDate", "endDate");

        var repriced = new RateValues(adjacent.startDate(), adjacent.endDate(), 175_000L);
        rateEditor.updateRate(templateId, ratePublicId, adjacent, repriced);
        assertEditError(STALE_EDIT, () -> rateEditor.deleteRate(templateId, ratePublicId, adjacent));
        assertThat(RateValues.from(rates.findById(rateId).orElseThrow())).isEqualTo(repriced);
        rateEditor.deleteRate(templateId, ratePublicId, repriced);
        assertThat(rates.findById(rateId)).isEmpty();
        assertEditError(NOT_FOUND, () -> rateEditor.updateRate(templateId, ratePublicId, repriced, repriced));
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

    @Test
    void shouldRecordCreatorPreserveAfterDisablementAndHandleHistoricalNullCreator() {
        String login = "tour-creator-" + UUID.randomUUID().toString().substring(0, 8);
        staffAccounts.save(StaffAccountFixtures.editor(login));
        long createdId = editor.createTemplate(DETAILS, Set.of(), login);
        assertThat(queries.creatorLogin(createdId)).isEqualTo(login);
        assertThat(editor.deletePreview(createdId, EN).creatorLogin()).isEqualTo(login);

        staffService.disable(login);
        assertThat(queries.creatorLogin(createdId)).isEqualTo(login);
        assertThat(editor.deletePreview(createdId, EN).creatorLogin()).isEqualTo(login);

        long historicalId = editor.createTemplate(DETAILS);
        assertThat(queries.creatorLogin(historicalId)).isNull();
        assertThat(editor.deletePreview(historicalId, EN).creatorLogin()).isNull();
    }

    @Test
    void shouldHardDeleteUnreferencedTourWithOwnedChildrenWhilePreservingSharedTagsAndDestinations() {
        long interestId = createTag(TagCategory.INTEREST);
        long templateId = editor.createTemplate(DETAILS, Set.of(tagPublicId(interestId)));
        long[] destinationIds = tx.execute(status -> {
            var region = regions.saveAndFlush(new Region(UUID.randomUUID().toString(),
                    new DestinationNames("Կովկաս", "Caucasus", "Кавказ"), 1, null));
            var country = countries.saveAndFlush(new Country(region, UUID.randomUUID().toString(),
                    new DestinationNames("Հայաստան", "Armenia", "Армения"), 1, null));
            var subregion = subregions.saveAndFlush(new Subregion(country, UUID.randomUUID().toString(),
                    new DestinationNames("Լոռի", "Lori", "Лори"), 1));
            var template = templates.findById(templateId).orElseThrow();
            template.assignCountries(Set.of(country));
            template.assignSubregions(Set.of(subregion));
            templates.saveAndFlush(template);
            return new long[]{country.id(), subregion.id()};
        });
        publish(templateId, EN);
        rateEditor.createRate(templateId, new RateValues(MAY, MAY.plusDays(3), 120_000L));
        optionEditor.create(templateId, "opt-delete", new TourOption.Values(TourOption.Kind.EXTRA, null,
                "Հ", "Extra", "Доп", 5_000L));

        var preview = editor.deletePreview(templateId, EN);
        assertThat(preview.dependencies()).isEmpty();
        assertThat(preview.publishedLanguages()).containsExactly(EN);

        editor.deleteTemplate(templateId, preview.revision());

        assertThat(templates.findById(templateId)).isEmpty();
        assertThat(translations.findByTemplateIdOrderByLanguage(templateId)).isEmpty();
        assertThat(rates.findCoveringDate(templateId, MAY)).isEmpty();
        assertThat(options.findAllByTemplateIdOrderById(templateId)).isEmpty();
        assertThat(tags.findById(interestId)).isPresent();
        assertThat(countries.findById(destinationIds[0])).isPresent();
        assertThat(subregions.findById(destinationIds[1])).isPresent();
    }

    @Test
    void shouldBlockTourDeleteWhenReferencedByInquiryAndExposeWithdrawalLanguages() {
        long templateId = readyTemplate();
        publish(templateId, EN);
        jdbc.sql("""
                INSERT INTO inquiry (public_id, submission_uuid, traveler_name, tour_template_id)
                VALUES (gen_random_uuid(), :uuid, 'Referenced traveler', :tourId)
                """).param("uuid", UUID.randomUUID()).param("tourId", templateId).update();

        var preview = editor.deletePreview(templateId, EN);
        assertThat(preview.dependencies()).containsExactly("inquiries");
        assertThat(preview.publishedLanguages()).containsExactly(EN);

        assertEditError(DELETE_BLOCKED, () -> editor.deleteTemplate(templateId, preview.revision()), "inquiries");
        assertThat(templates.findById(templateId)).isPresent();
        assertThat(catalog.publishedTour(templateId, Locale.ENGLISH)).isPresent();
    }

    @Test
    void shouldInvalidateDeleteRevisionWhenAnyOwnedChildOrPublicationStateChanges() {
        long templateId = readyTemplate();
        String rev0 = editor.deletePreview(templateId, EN).revision();

        var draft = editor.saveLanguageEdition(templateId, EN, Optional.empty(), COPY);
        assertEditError(STALE_EDIT, () -> editor.deleteTemplate(templateId, rev0));

        String rev1 = editor.deletePreview(templateId, EN).revision();
        editor.publishLanguageEdition(templateId, EN, draft);
        assertEditError(STALE_EDIT, () -> editor.deleteTemplate(templateId, rev1));

        String rev2 = editor.deletePreview(templateId, EN).revision();
        rateEditor.createRate(templateId, new RateValues(MAY, MAY.plusDays(2), 90_000L));
        assertEditError(STALE_EDIT, () -> editor.deleteTemplate(templateId, rev2));

        String rev3 = editor.deletePreview(templateId, EN).revision();
        optionEditor.create(templateId, "opt-rev", new TourOption.Values(TourOption.Kind.EXTRA, null,
                "Հ", "Option", "Опция", 1_000L));
        assertEditError(STALE_EDIT, () -> editor.deleteTemplate(templateId, rev3));

        String rev4 = editor.deletePreview(templateId, EN).revision();
        editor.deleteTemplate(templateId, rev4);
        assertThat(templates.findById(templateId)).isEmpty();
    }

    @Test
    void shouldSerializeConcurrentTourPublishAndDeleteWithConflictOrNotFound() throws Exception {
        long templateId = readyTemplate();
        var draft = editor.saveLanguageEdition(templateId, EN, Optional.empty(), COPY);
        String deleteRev = editor.deletePreview(templateId, EN).revision();
        var start = new CyclicBarrier(2);

        try (var executor = Executors.newFixedThreadPool(2)) {
            var publishCall = executor.submit(() -> {
                start.await(5, TimeUnit.SECONDS);
                try {
                    editor.publishLanguageEdition(templateId, EN, draft);
                    return "PUBLISHED";
                } catch (CatalogEditException error) {
                    return error.code().name();
                }
            });
            var deleteCall = executor.submit(() -> {
                start.await(5, TimeUnit.SECONDS);
                try {
                    editor.deleteTemplate(templateId, deleteRev);
                    return "DELETED";
                } catch (CatalogEditException error) {
                    return error.code().name();
                }
            });
            String publishOutcome = publishCall.get(15, TimeUnit.SECONDS);
            String deleteOutcome = deleteCall.get(15, TimeUnit.SECONDS);

            if ("PUBLISHED".equals(publishOutcome)) {
                assertThat(deleteOutcome).isEqualTo("STALE_EDIT");
                assertTranslationStatus(templateId, EN, PUBLISHED);
            } else {
                assertThat(deleteOutcome).isEqualTo("DELETED");
                assertThat(publishOutcome).isEqualTo("NOT_FOUND");
                assertThat(templates.findById(templateId)).isEmpty();
            }
        }
    }

    @Test
    void shouldSerializeConcurrentInquiryInsertRacingTourDelete() throws Exception {
        long templateId = readyTemplate();
        publish(templateId, EN);
        String deleteRev = editor.deletePreview(templateId, EN).revision();
        var start = new CyclicBarrier(2);

        try (var executor = Executors.newFixedThreadPool(2)) {
            var deleteCall = executor.submit(() -> {
                start.await(5, TimeUnit.SECONDS);
                try {
                    editor.deleteTemplate(templateId, deleteRev);
                    return "DELETED";
                } catch (CatalogEditException error) {
                    return error.code().name();
                }
            });
            var inquiryCall = executor.submit(() -> {
                start.await(5, TimeUnit.SECONDS);
                try {
                    jdbc.sql("""
                            INSERT INTO inquiry (public_id, submission_uuid, traveler_name, tour_template_id)
                            VALUES (gen_random_uuid(), :uuid, 'Racing traveler', :tourId)
                            """).param("uuid", UUID.randomUUID()).param("tourId", templateId).update();
                    return "CREATED";
                } catch (DataIntegrityViolationException error) {
                    return "FK_REJECTED";
                }
            });

            String deleteOutcome = deleteCall.get(15, TimeUnit.SECONDS);
            String inquiryOutcome = inquiryCall.get(15, TimeUnit.SECONDS);
            if ("CREATED".equals(inquiryOutcome)) {
                assertThat(deleteOutcome).isEqualTo("DELETE_BLOCKED");
                assertThat(templates.findById(templateId)).isPresent();
            } else {
                assertThat(deleteOutcome).isEqualTo("DELETED");
                assertThat(inquiryOutcome).isEqualTo("FK_REJECTED");
                assertThat(templates.findById(templateId)).isEmpty();
            }
        }
    }

    @Test
    void shouldDeleteUnusedTagAndRejectFixedPaceOrReferencedTags() {
        // Unused tag deletes cleanly
        long unusedId = createTag(TagCategory.INTEREST);
        var unusedPreview = tagEditor.deletePreview(unusedId, EN);
        assertThat(unusedPreview.fixedPace()).isFalse();
        assertThat(unusedPreview.dependencies()).isEmpty();
        tagEditor.deleteTag(unusedId, unusedPreview.revision());
        assertThat(tags.findById(unusedId)).isEmpty();

        // Fixed pace tag is protected
        Tag relaxed = tags.findByCodeIn(Set.of(TourPace.RELAXED.tagCode())).getFirst();
        var pacePreview = tagEditor.deletePreview(relaxed.id(), EN);
        assertThat(pacePreview.fixedPace()).isTrue();
        assertEditError(DELETE_BLOCKED, () -> tagEditor.deleteTag(relaxed.id(), pacePreview.revision()), "fixedTag");
        assertThat(tags.findById(relaxed.id())).isPresent();

        // Stale revision after concurrent tag edit is rejected
        long editedTagId = createTag(TagCategory.INTEREST);
        String staleRev = tagEditor.deletePreview(editedTagId, EN).revision();
        tagEditor.updateTag(editedTagId, LABELS, new TagLabels("Արշավ", "Trekking", "Треккинг"));
        assertEditError(STALE_EDIT, () -> tagEditor.deleteTag(editedTagId, staleRev));
        assertThat(tags.findById(editedTagId)).isPresent();

        // Tag linked to a tour template is blocked
        long templateTagId = createTag(TagCategory.INTEREST);
        long templateId = editor.createTemplate(DETAILS);
        editor.assignTags(templateId, new TemplateValues(DETAILS, Set.of()), Set.of(tagPublicId(templateTagId)));
        var templatePreview = tagEditor.deletePreview(templateTagId, EN);
        assertThat(templatePreview.dependencies()).containsExactly("tourTemplates");
        assertEditError(DELETE_BLOCKED, () -> tagEditor.deleteTag(templateTagId, templatePreview.revision()),
                "tourTemplates");

        // Tag linked to a questionnaire option mapping is blocked
        long mappingTagId = createTag(TagCategory.INTEREST);
        Tag mappingTag = tags.findById(mappingTagId).orElseThrow();
        var question = new QuestionnaireQuestion("delete-test-interest", QuestionnaireQuestion.Category.INTEREST,
                QuestionnaireAnswerType.SINGLE_CHOICE, 1, false, false, "Հ", "Interest?", "И");
        question.addOption("test-option", 1, "Հ", "Hike", "П")
                .addMapping(new QuestionnaireTagKey(mappingTag.category(), mappingTag.code()), BigDecimal.ONE);
        questions.saveAndFlush(question);
        var mappingPreview = tagEditor.deletePreview(mappingTagId, EN);
        assertThat(mappingPreview.dependencies()).containsExactly("optionMappings");
        assertEditError(DELETE_BLOCKED, () -> tagEditor.deleteTag(mappingTagId, mappingPreview.revision()),
                "optionMappings");

        // Tag linked to a questionnaire scoring weight is blocked
        long weightTagId = createTag(TagCategory.INTEREST);
        Tag weightTag = tags.findById(weightTagId).orElseThrow();
        jdbc.sql("""
                INSERT INTO questionnaire_scoring_weight (category, tag_key, weight)
                VALUES (:category, :code, 1.5)
                """).param("category", weightTag.category().name()).param("code", weightTag.code()).update();
        var weightPreview = tagEditor.deletePreview(weightTagId, EN);
        assertThat(weightPreview.dependencies()).containsExactly("scoringWeights");
        assertEditError(DELETE_BLOCKED, () -> tagEditor.deleteTag(weightTagId, weightPreview.revision()),
                "scoringWeights");
    }

    @Test
    void shouldSerializeConcurrentTagReferenceAdditionRacingTagDelete() throws Exception {
        long tagId = createTag(TagCategory.INTEREST);
        Tag tag = tags.findById(tagId).orElseThrow();
        String deleteRev = tagEditor.deletePreview(tagId, EN).revision();
        var start = new CyclicBarrier(2);

        try (var executor = Executors.newFixedThreadPool(2)) {
            var deleteCall = executor.submit(() -> {
                start.await(5, TimeUnit.SECONDS);
                try {
                    tagEditor.deleteTag(tagId, deleteRev);
                    return "DELETED";
                } catch (CatalogEditException error) {
                    return error.code().name();
                }
            });
            var weightCall = executor.submit(() -> {
                start.await(5, TimeUnit.SECONDS);
                try {
                    jdbc.sql("""
                            INSERT INTO questionnaire_scoring_weight (category, tag_key, weight)
                            VALUES (:category, :code, 2.0)
                            """).param("category", tag.category().name()).param("code", tag.code()).update();
                    return "WEIGHT_ADDED";
                } catch (DataIntegrityViolationException error) {
                    return "FK_REJECTED";
                }
            });

            String deleteOutcome = deleteCall.get(15, TimeUnit.SECONDS);
            String weightOutcome = weightCall.get(15, TimeUnit.SECONDS);
            if ("WEIGHT_ADDED".equals(weightOutcome)) {
                assertThat(deleteOutcome).isIn("STALE_EDIT", "DELETE_BLOCKED");
                assertThat(tags.findById(tagId)).isPresent();
            } else {
                assertThat(deleteOutcome).isEqualTo("DELETED");
                assertThat(weightOutcome).isEqualTo("FK_REJECTED");
                assertThat(tags.findById(tagId)).isEmpty();
            }
        }
    }

    @Test
    void shouldSetAndClearFeaturedAcrossTranslationsAndDetectStaleFeaturedToggle() {
        long templateId = readyTemplate();
        publish(templateId, EN);
        publish(templateId, HY);

        var initial = queries.template(templateId);
        assertThat(initial.details().featured()).isFalse();
        assertThat(catalog.homeTours(Locale.ENGLISH, null).cards()).isEmpty();
        assertThat(catalog.homeTours(Locale.forLanguageTag("hy"), null).cards()).isEmpty();

        var featuredDetails = new TemplateDetails(initial.details().pace(), initial.details().suitableMonths(), true);
        editor.updateTemplate(templateId, initial, new TemplateValues(featuredDetails, initial.tagIds()));
        var reloaded = queries.template(templateId);
        assertThat(reloaded.details().featured()).isTrue();
        var publicId = templates.findById(templateId).orElseThrow().publicId();
        assertThat(catalog.homeTours(Locale.ENGLISH, null).cards()).extracting(CatalogService.HomeTourCard::publicId)
                .containsExactly(publicId);
        assertThat(catalog.homeTours(Locale.forLanguageTag("hy"), null).cards())
                .extracting(CatalogService.HomeTourCard::publicId).containsExactly(publicId);

        assertEditError(STALE_EDIT, () -> editor.updateTemplate(templateId, initial,
                new TemplateValues(DETAILS, initial.tagIds())));

        editor.updateTemplate(templateId, reloaded, new TemplateValues(DETAILS, reloaded.tagIds()));
        assertThat(queries.template(templateId).details().featured()).isFalse();
        assertThat(catalog.homeTours(Locale.ENGLISH, null).cards()).isEmpty();
        assertThat(catalog.homeTours(Locale.forLanguageTag("hy"), null).cards()).isEmpty();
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
                Set.of(tagPublicId(createTag(TagCategory.INTEREST))));
        assignAnyCountry(templateId);
        return templateId;
    }

    private static MediaUpload.PreparedImage inlineImage() {
        byte[] bytes = {1, 2, 3, 4};
        return new MediaUpload.PreparedImage(bytes.length, "a".repeat(64), false, List.of(
                new MediaUpload.Variant(MediaVariantKind.INLINE_SMALL, 640, 800, 80, bytes),
                new MediaUpload.Variant(MediaVariantKind.INLINE, 1280, 1600, 80, bytes)), null);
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

    private UUID tagPublicId(long tagId) {
        return tags.findById(tagId).orElseThrow().publicId();
    }

    private LanguageEditionValues publish(long templateId, TourLanguage language) {
        var draft = editor.saveLanguageEdition(templateId, language, Optional.empty(), COPY);
        return editor.publishLanguageEdition(templateId, language, draft);
    }

    private void assertTranslationStatus(long templateId, TourLanguage language, LanguageEditionStatus status) {
        assertThat(translations.findByTemplateIdAndLanguage(templateId, language))
                .hasValueSatisfying(translation -> assertThat(translation.status()).isEqualTo(status));
    }
}
