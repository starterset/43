package am.mghon._43.recommendation;

import am.mghon._43.catalog.*;
import am.mghon._43.questionnaire.QuestionnaireScoringWeight;
import am.mghon._43.questionnaire.QuestionnaireScoringWeightRepository;
import am.mghon._43.questionnaire.QuestionnaireTagKey;
import am.mghon._43.recommendation.RecommendationService.Recommendation;
import am.mghon._43.recommendation.TravelerProfile.AnswerMapping;
import am.mghon._43.recommendation.TravelerProfile.TagKey;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;

import static am.mghon._43.catalog.TagCategory.PACE;
import static am.mghon._43.catalog.TourLanguage.EN;
import static am.mghon._43.catalog.TourPace.RELAXED;
import static am.mghon._43.catalog.TranslationStatus.PUBLISHED;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

class RecommendationServiceTests {
    private final TourTranslationRepository translations = mock(TourTranslationRepository.class);
    private final QuestionnaireScoringWeightRepository weights = mock(QuestionnaireScoringWeightRepository.class);
    private final TagRepository tags = mock(TagRepository.class);
    private final CatalogPricing pricing = mock(CatalogPricing.class);
    private final RecommendationService service = new RecommendationService(translations, weights, tags, pricing);

    private static TourTranslation translation(long id) {
        var template = mock(TourTemplate.class);
        when(template.id()).thenReturn(id);
        when(template.pace()).thenReturn(RELAXED);
        when(template.tags()).thenReturn(Set.of());
        return new TourTranslation(template, EN, PUBLISHED, "Title", "Summary", "Who it suits",
                "Signature experience", "Itinerary");
    }

    @Test
    void shouldResolveDepartureDatePricingOnlyForRankedTemplates() {
        var pace = new TagKey(PACE, "relaxed");
        var profile = new TravelerProfile(List.of(new AnswerMapping(pace, BigDecimal.ONE)), Optional.empty());
        var date = LocalDate.of(2027, 5, 10);
        var published = List.of(translation(4L), translation(3L), translation(2L), translation(1L));
        when(translations.findByLanguageAndStatusAndTemplateCountriesIsNotEmpty(EN, PUBLISHED)).thenReturn(published);
        when(weights.findAll()).thenReturn(List.of(
                new QuestionnaireScoringWeight(new QuestionnaireTagKey(PACE, "relaxed"), BigDecimal.ONE)));
        when(pricing.resolveForDate(anyLong(), eq(date))).thenReturn(CatalogPricing.RequestQuote.INSTANCE);

        assertThat(service.recommend(profile, Locale.ENGLISH, date, YearMonth.from(date)))
                .extracting(Recommendation::templateId).containsExactly(1L, 2L, 3L);
        verify(pricing).resolveForDate(1L, date);
        verify(pricing).resolveForDate(2L, date);
        verify(pricing).resolveForDate(3L, date);
        verifyNoMoreInteractions(pricing);
    }

    @Test
    void shouldSkipLabelAndPriceLookupWhenTheProfileHasNoMatches() {
        var profile = new TravelerProfile(List.of(), Optional.empty());

        assertThat(service.recommend(profile, Locale.ENGLISH, null, YearMonth.of(2027, 5))).isEmpty();
        verifyNoInteractions(tags, pricing);
    }
}
