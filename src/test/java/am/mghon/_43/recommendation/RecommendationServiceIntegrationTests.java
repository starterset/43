package am.mghon._43.recommendation;

import am.mghon._43.catalog.*;
import am.mghon._43.catalog.TagEditorService.TagLabels;
import am.mghon._43.questionnaire.QuestionnaireScoringWeight;
import am.mghon._43.questionnaire.QuestionnaireScoringWeightRepository;
import am.mghon._43.questionnaire.QuestionnaireTagKey;
import am.mghon._43.recommendation.RecommendationService.MatchReason;
import am.mghon._43.recommendation.RecommendationService.Recommendation;
import am.mghon._43.recommendation.TravelerProfile.AnswerMapping;
import am.mghon._43.recommendation.TravelerProfile.TagKey;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.annotation.Transactional;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import java.math.BigDecimal;
import java.time.YearMonth;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;

import static am.mghon._43.catalog.TagCategory.*;
import static am.mghon._43.catalog.TourLanguage.*;
import static am.mghon._43.catalog.TranslationStatus.*;
import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(properties = {"inquiry.retention.cron=-", "inquiry.notifications.scheduled=false"})
@Testcontainers
@Transactional
class RecommendationServiceIntegrationTests {
    @Container
    static final PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:17-alpine");
    private static final TagKey HISTORY = new TagKey(INTEREST, "history");
    private static final TagKey RELAXED = new TagKey(PACE, "relaxed");
    private static final TagKey MIDRANGE = new TagKey(BUDGET_BAND, "midrange");
    private static final Locale ARMENIAN = Locale.forLanguageTag("hy-AM");
    private static final YearMonth MAY = YearMonth.of(2027, 5);
    @Autowired
    RecommendationService service;
    @Autowired
    TourTemplateRepository templates;
    @Autowired
    TourTranslationRepository translations;
    @Autowired
    TagRepository tags;
    @Autowired
    TagEditorService tagEditor;
    @Autowired
    QuestionnaireScoringWeightRepository weights;
    @Autowired
    SeasonalRateRepository rates;

    @DynamicPropertySource
    static void databaseProperties(DynamicPropertyRegistry properties) {
        properties.add("spring.datasource.url", postgres::getJdbcUrl);
        properties.add("spring.datasource.username", postgres::getUsername);
        properties.add("spring.datasource.password", postgres::getPassword);
    }

    @Test
    void shouldFilterByActivePublicationLanguageBeforeApplyingTheRequestedRegion() {
        var history = historyTag();
        var lori = tag("lori", REGION, new TagLabels("Լոռի", "Lori", "Лори"));
        var tavush = tag("tavush", REGION, new TagLabels("Տավուշ", "Tavush", "Тавуш"));
        var bothRegions = template(history, lori, tavush);
        translate(bothRegions, HY, PUBLISHED, "Լոռի և Տավուշ");
        var tavushOnly = template(history, tavush);
        translate(tavushOnly, HY, PUBLISHED, "Տավուշ");
        var englishOnly = template(history, lori);
        translate(englishOnly, EN, PUBLISHED, "Lori");
        var draft = template(history, lori);
        translate(draft, HY, DRAFT, "Սևագիր");
        translate(draft, RU, PUBLISHED, "Лори");
        var withdrawn = template(history, lori);
        translate(withdrawn, HY, WITHDRAWN, "Հեռացված");
        translate(withdrawn, EN, PUBLISHED, "Lori in English");

        assertThat(service.recommend(profile("lori", HISTORY), ARMENIAN, null, null))
                .extracting(Recommendation::templateId).containsExactly(bothRegions.id());
        assertThat(service.recommend(profile(null, HISTORY), ARMENIAN, null, null))
                .extracting(Recommendation::templateId).containsExactly(bothRegions.id(), tavushOnly.id());
        assertThat(service.recommend(profile("lori", HISTORY), Locale.ENGLISH, null, null))
                .extracting(Recommendation::templateId).containsExactly(englishOnly.id(), withdrawn.id());
    }

    @ParameterizedTest
    @CsvSource({
            "hy, HY, Պատմական շրջագայություն, Պատմություն, Հանգիստ",
            "en, EN, History tour, History, Relaxed",
            "ru, RU, Исторический тур, История, Спокойный"
    })
    void shouldReturnLocalizedReasonsIncludingPaceWithoutAnAssignedPaceTag(
            String locale, TourLanguage language, String title, String historyLabel, String paceLabel) {
        var tour = template(historyTag());
        translate(tour, language, PUBLISHED, title);

        assertThat(service.recommend(profile(null, HISTORY, RELAXED), Locale.forLanguageTag(locale), null, null))
                .singleElement().satisfies(result -> {
                    assertThat(result.language()).isEqualTo(language);
                    assertThat(result.title()).isEqualTo(title);
                    assertThat(result.reasons()).containsExactly(
                            new MatchReason(HISTORY, historyLabel), new MatchReason(RELAXED, paceLabel));
                    assertThat(result.indicativePrice()).isEmpty();
                });
    }

    @Test
    void shouldKeepUnpricedBudgetMatchesAndUseDateAndMonthCoverageForPrices() {
        var band = tag("midrange", BUDGET_BAND, new TagLabels("Միջին", "Midrange", "Средний"));
        var noBand = template();
        var full = template(band);
        var split = template(band);
        var unrated = template(band);
        for (var tour : List.of(full, split, unrated, noBand)) {
            translate(tour, EN, PUBLISHED, "Tour");
        }
        var fullRate = rates.save(new SeasonalRate(full, MAY.atDay(1), MAY.atEndOfMonth(), 150_000L));
        var splitRate = rates.save(new SeasonalRate(split, MAY.atDay(1), MAY.atDay(15), 150_000L));
        rates.save(new SeasonalRate(split, MAY.atDay(16), MAY.atEndOfMonth(), 150_000L));
        rates.save(new SeasonalRate(noBand, MAY.atDay(1), MAY.atEndOfMonth(), 150_000L));
        var profile = profile(null, MIDRANGE);

        assertThat(service.recommend(profile, Locale.ENGLISH, null, null))
                .extracting(Recommendation::indicativePrice)
                .containsExactly(Optional.empty(), Optional.empty(), Optional.empty());
        assertThat(service.recommend(profile, Locale.ENGLISH, MAY.atDay(15), null))
                .extracting(Recommendation::indicativePrice)
                .containsExactly(Optional.of(new CatalogPricing.Price(150_000L, fullRate.id())),
                        Optional.of(new CatalogPricing.Price(150_000L, splitRate.id())),
                        Optional.of(CatalogPricing.RequestQuote.INSTANCE));
        assertThat(service.recommend(profile, Locale.ENGLISH, null, MAY))
                .extracting(Recommendation::indicativePrice)
                .containsExactly(Optional.of(new CatalogPricing.Price(150_000L, fullRate.id())),
                        Optional.of(CatalogPricing.RequestQuote.INSTANCE),
                        Optional.of(CatalogPricing.RequestQuote.INSTANCE));
    }

    private Tag historyTag() {
        return tag("history", INTEREST, new TagLabels("Պատմություն", "History", "История"));
    }

    private Tag tag(String code, TagCategory category, TagLabels labels) {
        return tags.findById(tagEditor.createTag(code, category, labels)).orElseThrow();
    }

    private TourTemplate template(Tag... tags) {
        return templates.save(new TourTemplate(TourPace.RELAXED, Set.of(tags), Set.of(5)));
    }

    private void translate(TourTemplate template, TourLanguage language, TranslationStatus status, String title) {
        translations.save(new TourTranslation(template, language, status, title, "Summary",
                "Who it suits", "Signature experience", "Itinerary"));
    }

    private TravelerProfile profile(String region, TagKey... keys) {
        var mappings = List.of(keys).stream().map(key -> {
            weights.save(new QuestionnaireScoringWeight(new QuestionnaireTagKey(key.category(), key.key()),
                    BigDecimal.ONE));
            return new AnswerMapping(key, BigDecimal.ONE);
        }).toList();
        return new TravelerProfile(mappings, Optional.ofNullable(region));
    }
}
