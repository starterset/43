package am.mghon._43.recommendation;

import am.mghon._43.PostgresIntegrationTest;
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
import org.testcontainers.postgresql.PostgreSQLContainer;

import java.math.BigDecimal;
import java.time.YearMonth;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;

import static am.mghon._43.catalog.TagCategory.*;
import static am.mghon._43.catalog.TourLanguage.*;
import static am.mghon._43.catalog.LanguageEditionStatus.*;
import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(properties = {"inquiry.retention.cron=-", "inquiry.notifications.scheduled=false"})
@PostgresIntegrationTest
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
    TourLanguageEditionRepository translations;
    @Autowired
    TagRepository tags;
    @Autowired
    TagEditorService tagEditor;
    @Autowired
    QuestionnaireScoringWeightRepository weights;
    @Autowired
    SeasonalRateRepository rates;
    @Autowired
    RegionRepository regions;
    @Autowired
    CountryRepository countries;
    @Autowired
    SubregionRepository subregions;

    @DynamicPropertySource
    static void databaseProperties(DynamicPropertyRegistry properties) {
        properties.add("spring.datasource.url", postgres::getJdbcUrl);
        properties.add("spring.datasource.username", postgres::getUsername);
        properties.add("spring.datasource.password", postgres::getPassword);
    }

    @Test
    void shouldFilterByActivePublicationLanguageBeforeApplyingGeographicTargets() {
        var history = historyTag();
        var caucs = region("caucasus", "Կովկաս", "Caucasus", "Кавказ");
        var outbound = region("outbound", "Եվրոպա", "Europe", "Европа");
        var armenia = country(caucs, "armenia", "Հայաստան", "Armenia", "Армения");
        var georgia = country(caucs, "georgia", "Վրաստան", "Georgia", "Грузия");
        var italy = country(outbound, "italy", "Իտալիա", "Italy", "Италия");
        var lori = subregion(armenia, "lori", "Լոռի", "Lori", "Лори");
        var tavush = subregion(armenia, "tavush", "Տավուշ", "Tavush", "Тавуш");

        var unassigned = templates.save(new TourTemplate(TourPace.RELAXED, Set.of(history), Set.of(5)));
        translate(unassigned, HY, PUBLISHED, "Unassigned");

        var bothSubregions = template(Set.of(armenia), Set.of(lori, tavush), history);
        translate(bothSubregions, HY, PUBLISHED, "Լոռի և Տավուշ");
        var loriOnly = template(Set.of(armenia), Set.of(lori), history);
        translate(loriOnly, EN, PUBLISHED, "Lori only");
        var tavushOnly = template(Set.of(armenia), Set.of(tavush), history);
        translate(tavushOnly, HY, PUBLISHED, "Տավուշ");
        var multiCountry = template(Set.of(armenia, georgia), Set.of(lori), history);
        translate(multiCountry, HY, PUBLISHED, "Հայաստան և Վրաստան");
        var outboundTour = template(Set.of(italy), Set.of(), history);
        translate(outboundTour, HY, PUBLISHED, "Իտալիա");
        var draft = template(Set.of(armenia), Set.of(lori), history);
        translate(draft, HY, DRAFT, "Սևագիր");
        translate(draft, RU, PUBLISHED, "Лори");
        var withdrawn = template(Set.of(armenia), Set.of(lori), history);
        translate(withdrawn, HY, WITHDRAWN, "Հեռացված");
        translate(withdrawn, EN, PUBLISHED, "Lori in English");

        // Subregion: Lori includes bothSubregions and multiCountry in HY, excludes tavushOnly, excludes EN/draft/withdrawn.
        assertThat(service.recommend(profile(new TravelerProfile.SubregionTarget(lori.id()), HISTORY),
                ARMENIAN, null, null))
                .extracting(Recommendation::templateId)
                .containsExactly(bothSubregions.id(), multiCountry.id());
        // Subregion: Tavush includes bothSubregions and tavushOnly, excludes multiCountry.
        assertThat(service.recommend(profile(new TravelerProfile.SubregionTarget(tavush.id()), HISTORY),
                ARMENIAN, null, null))
                .extracting(Recommendation::templateId)
                .containsExactly(bothSubregions.id(), tavushOnly.id());
        // Country: Georgia matches only multiCountry in HY.
        assertThat(service.recommend(profile(new TravelerProfile.CountryTarget(georgia.id()), HISTORY),
                ARMENIAN, null, null))
                .extracting(Recommendation::templateId)
                .containsExactly(multiCountry.id());
        // Region: Caucasus matches top 3 Caucasus tours in HY, excluding outboundTour.
        assertThat(service.recommend(profile(new TravelerProfile.RegionTarget(caucs.id()), HISTORY),
                ARMENIAN, null, null))
                .extracting(Recommendation::templateId)
                .containsExactly(bothSubregions.id(), tavushOnly.id(), multiCountry.id());
        assertThat(service.recommend(profile(new TravelerProfile.RegionTarget(outbound.id()), HISTORY),
                ARMENIAN, null, null))
                .extracting(Recommendation::templateId)
                .containsExactly(outboundTour.id());
        // No preference admits assigned tours in the active language.
        assertThat(service.recommend(profile(null, HISTORY), ARMENIAN, null, null))
                .extracting(Recommendation::templateId)
                .containsExactly(bothSubregions.id(), tavushOnly.id(), multiCountry.id());
        // EN filters to published EN translations before matching Lori.
        assertThat(service.recommend(profile(new TravelerProfile.SubregionTarget(lori.id()), HISTORY),
                Locale.ENGLISH, null, null))
                .extracting(Recommendation::templateId)
                .containsExactly(loriOnly.id(), withdrawn.id());

        var outboundProfile = profile(new TravelerProfile.RegionTarget(outbound.id()), HISTORY);
        var shortlist = service.recommend(outboundProfile, ARMENIAN, null, null);
        assertThat(service.remainEligible(outboundProfile, HY, shortlist)).isTrue();
        assertThat(service.remainEligible(outboundProfile, EN, shortlist)).isFalse();

        outboundTour.assignCountries(Set.of(georgia));
        templates.flush();
        assertThat(service.remainEligible(outboundProfile, HY, shortlist)).isFalse();
        assertThat(service.recommend(outboundProfile, ARMENIAN, null, null)).isEmpty();

        outboundTour.assignCountries(Set.of());
        templates.flush();
        assertThat(service.remainEligible(profile(null, HISTORY), HY, shortlist)).isFalse();
    }

    @Test
    void shouldKeepWorkedAdr0002ScoresUnchangedWithoutScoringGeography() {
        var history = historyTag();
        var nature = tag("nature", INTEREST, new TagLabels("Բնություն", "Nature", "Природа"));
        var caucs = region("caucasus", "Կովկաս", "Caucasus", "Кавказ");
        var armenia = country(caucs, "armenia", "Հայաստան", "Armenia", "Армения");
        var lori = subregion(armenia, "lori", "Լոռի", "Lori", "Лори");

        var tourA = templates.save(new TourTemplate(TourPace.RELAXED, Set.of(history), Set.of(5)));
        tourA.assignCountries(Set.of(armenia));
        tourA.assignSubregions(Set.of(lori));
        templates.save(tourA);
        translate(tourA, EN, PUBLISHED, "Template A");

        var tourB = templates.save(new TourTemplate(TourPace.RELAXED, Set.of(nature), Set.of(5)));
        tourB.assignCountries(Set.of(armenia));
        tourB.assignSubregions(Set.of(lori));
        templates.save(tourB);
        translate(tourB, EN, PUBLISHED, "Template B");

        var tourC = templates.save(new TourTemplate(TourPace.ACTIVE, Set.of(), Set.of(5)));
        tourC.assignCountries(Set.of(armenia));
        tourC.assignSubregions(Set.of(lori));
        templates.save(tourC);
        translate(tourC, EN, PUBLISHED, "Template C");

        weights.save(new QuestionnaireScoringWeight(new QuestionnaireTagKey(INTEREST, "history"), new BigDecimal("3")));
        weights.save(new QuestionnaireScoringWeight(new QuestionnaireTagKey(INTEREST, "nature"), new BigDecimal("2")));
        weights.save(new QuestionnaireScoringWeight(new QuestionnaireTagKey(PACE, "relaxed"), new BigDecimal("2")));

        var workedProfile = new TravelerProfile(List.of(
                new AnswerMapping(HISTORY, new BigDecimal("1.0")),
                new AnswerMapping(new TagKey(INTEREST, "nature"), new BigDecimal("0.5")),
                new AnswerMapping(RELAXED, new BigDecimal("1.0"))),
                Optional.of(new TravelerProfile.SubregionTarget(lori.id())));

        var results = service.recommend(workedProfile, Locale.ENGLISH, null, null);
        assertThat(results).hasSize(2);
        assertThat(results.get(0).templateId()).isEqualTo(tourA.id());
        assertThat(results.get(0).score().numerator()).isEqualTo(java.math.BigInteger.valueOf(5));
        assertThat(results.get(0).score().denominator()).isEqualTo(java.math.BigInteger.valueOf(6));
        assertThat(results.get(0).reasons()).extracting(MatchReason::key)
                .containsExactly(HISTORY, RELAXED);

        assertThat(results.get(1).templateId()).isEqualTo(tourB.id());
        assertThat(results.get(1).score().numerator()).isEqualTo(java.math.BigInteger.valueOf(3));
        assertThat(results.get(1).score().denominator()).isEqualTo(java.math.BigInteger.valueOf(6));
        assertThat(results.get(1).reasons()).extracting(MatchReason::key)
                .containsExactly(new TagKey(INTEREST, "nature"), RELAXED);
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
        var region = region("test-region", "Շրջան", "Region", "Регион");
        var country = country(region, "test-country", "Երկիր", "Country", "Страна");
        var noBand = template(Set.of(country), Set.of());
        var full = template(Set.of(country), Set.of(), band);
        var split = template(Set.of(country), Set.of(), band);
        var unrated = template(Set.of(country), Set.of(), band);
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

    private Region region(String key, String hy, String en, String ru) {
        return regions.saveAndFlush(new Region(key, new DestinationNames(hy, en, ru), 10, null));
    }

    private Country country(Region region, String key, String hy, String en, String ru) {
        return countries.saveAndFlush(new Country(region, key, new DestinationNames(hy, en, ru), 10, null));
    }

    private Subregion subregion(Country country, String key, String hy, String en, String ru) {
        return subregions.saveAndFlush(new Subregion(country, key, new DestinationNames(hy, en, ru), 10));
    }

    private TourTemplate template(Tag... tags) {
        var region = region("test-region", "Շրջան", "Region", "Регион");
        var country = country(region, "test-country", "Երկիր", "Country", "Страна");
        return template(Set.of(country), Set.of(), tags);
    }

    private TourTemplate template(Set<Country> assignedCountries, Set<Subregion> assignedSubregions, Tag... tags) {
        var tour = templates.save(new TourTemplate(TourPace.RELAXED, Set.of(tags), Set.of(5)));
        tour.assignCountries(assignedCountries);
        tour.assignSubregions(assignedSubregions);
        return templates.saveAndFlush(tour);
    }

    private void translate(TourTemplate template, TourLanguage language, LanguageEditionStatus status, String title) {
        translations.save(new TourLanguageEdition(template, language, status, title, "Summary",
                "Who it suits", "Signature experience", "Itinerary"));
    }

    private TravelerProfile profile(TravelerProfile.GeographicTarget target, TagKey... keys) {
        var mappings = List.of(keys).stream().map(key -> {
            weights.save(new QuestionnaireScoringWeight(new QuestionnaireTagKey(key.category(), key.key()),
                    BigDecimal.ONE));
            return new AnswerMapping(key, BigDecimal.ONE);
        }).toList();
        return new TravelerProfile(mappings, Optional.ofNullable(target));
    }
}
