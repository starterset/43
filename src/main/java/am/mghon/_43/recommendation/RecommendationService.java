package am.mghon._43.recommendation;

import am.mghon._43.catalog.*;
import am.mghon._43.questionnaire.QuestionnaireScoringWeight;
import am.mghon._43.questionnaire.QuestionnaireScoringWeightRepository;
import am.mghon._43.recommendation.LevelAScoringEngine.Candidate;
import am.mghon._43.recommendation.LevelAScoringEngine.Score;
import am.mghon._43.recommendation.TravelerProfile.TagKey;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigInteger;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
@Transactional(readOnly = true)
public class RecommendationService {
    private final TourTranslationRepository translations;
    private final QuestionnaireScoringWeightRepository scoringWeights;
    private final TagRepository tags;
    private final CatalogPricing pricing;
    private final LevelAScoringEngine scoring = new LevelAScoringEngine();

    public RecommendationService(TourTranslationRepository translations,
                                 QuestionnaireScoringWeightRepository scoringWeights,
                                 TagRepository tags, CatalogPricing pricing) {
        this.translations = translations;
        this.scoringWeights = scoringWeights;
        this.tags = tags;
        this.pricing = pricing;
    }

    private static Candidate candidate(TourTranslation translation) {
        var template = translation.template();
        var keys = template.tags().stream()
                .filter(tag -> tag.category() != TagCategory.REGION)
                .map(tag -> new TagKey(tag.category(), tag.code()))
                .collect(Collectors.toSet());
        var countryIds = template.countries().stream().map(Country::id).collect(Collectors.toSet());
        var regionIds = template.countries().stream().map(country -> country.region().id()).collect(Collectors.toSet());
        var subregionIds = template.subregions().stream().map(Subregion::id).collect(Collectors.toSet());
        return new Candidate(template.id(), keys, template.pace(), regionIds, countryIds, subregionIds);
    }

    private static boolean matchesGeography(TourTemplate template,
                                            Optional<TravelerProfile.GeographicTarget> requestedTarget) {
        if (requestedTarget.isEmpty()) {
            return true;
        }
        return switch (requestedTarget.get()) {
            case TravelerProfile.RegionTarget(long regionId) ->
                    template.countries().stream().anyMatch(country -> country.region().id().equals(regionId));
            case TravelerProfile.CountryTarget(long countryId) ->
                    template.countries().stream().anyMatch(country -> country.id().equals(countryId));
            case TravelerProfile.SubregionTarget(long subregionId) ->
                    template.subregions().stream().anyMatch(subregion -> subregion.id().equals(subregionId));
        };
    }

    /**
     * Uses the MVC-resolved locale. A departure date takes precedence over a preferred month.
     */
    public List<Recommendation> recommend(TravelerProfile profile, Locale locale,
                                          LocalDate departureDate, YearMonth preferredMonth) {
        return match(profile, locale, departureDate, preferredMonth).tours();
    }

    public Match match(TravelerProfile profile, Locale locale, LocalDate departureDate, YearMonth preferredMonth) {
        var language = TourLanguage.fromLocale(locale);
        var published = translations.findByLanguageAndStatus(language, TranslationStatus.PUBLISHED).stream()
                .filter(translation -> matchesGeography(translation.template(), profile.requestedTarget()))
                .toList();
        var translationsById = published.stream()
                .collect(Collectors.toMap(tour -> tour.template().id(), Function.identity()));
        var candidates = published.stream().map(RecommendationService::candidate).toList();
        var weights = scoringWeights.findAll().stream()
                .collect(Collectors.toMap(weight -> new TagKey(weight.tagKey().category(), weight.tagKey().key()),
                        QuestionnaireScoringWeight::weight));
        var profileWeights = LevelAScoringEngine.fixedPointWeights(profile, weights);
        var ranked = scoring.rankWithProfileWeights(profile, candidates, profileWeights);
        if (ranked.isEmpty()) {
            return new Match(List.of(), profileWeights);
        }

        var reasonCodes = ranked.stream()
                .flatMap(result -> result.contributingKeys().stream())
                .map(TagKey::key)
                .collect(Collectors.toSet());
        var labels = tags.findByCodeIn(reasonCodes).stream()
                .collect(Collectors.toMap(Tag::code, tag -> tag.label(language)));

        var tours = ranked.stream().map(result -> {
            var translation = translationsById.get(result.templateId());
            var reasons = result.contributingKeys().stream()
                    .map(key -> new MatchReason(key, labels.get(key.key())))
                    .toList();
            return new Recommendation(result.templateId(), language, translation.title(), translation.itinerary(),
                    result.score(), reasons,
                    resolvePrice(result.templateId(), departureDate, preferredMonth));
        }).toList();
        return new Match(tours, profileWeights);
    }

    public record Match(List<Recommendation> tours, Map<TagKey, BigInteger> weights) {
        public Match {
            tours = List.copyOf(tours);
            weights = Map.copyOf(weights);
        }
    }

    public boolean remainEligible(TravelerProfile profile, TourLanguage language, List<Recommendation> shortlist) {
        return shortlist.stream().allMatch(result -> translations
                .findByTemplateIdAndLanguageAndStatus(result.templateId(), language, TranslationStatus.PUBLISHED)
                .filter(translation -> matchesGeography(translation.template(), profile.requestedTarget()))
                .isPresent());
    }

    private Optional<CatalogPricing.Result> resolvePrice(long id, LocalDate departureDate, YearMonth preferredMonth) {
        if (departureDate != null) {
            return Optional.of(pricing.resolveForDate(id, departureDate));
        }
        return Optional.ofNullable(preferredMonth).map(month -> pricing.resolveForMonth(id, month));
    }

    public record MatchReason(TagKey key, String label) {
    }

    /**
     * Holds the displayed recommendation values independently of the catalog entities.
     */
    public record Recommendation(long templateId, TourLanguage language, String title, String itinerary, Score score,
                                 List<MatchReason> reasons, Optional<CatalogPricing.Result> indicativePrice) {
        public Recommendation {
            reasons = List.copyOf(reasons);
        }
    }
}
