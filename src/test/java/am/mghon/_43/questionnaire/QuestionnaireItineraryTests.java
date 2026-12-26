package am.mghon._43.questionnaire;

import am.mghon._43.catalog.LevelBEstimateCalculator;
import am.mghon._43.catalog.TourLanguage;
import am.mghon._43.recommendation.LevelAScoringEngine.Score;
import am.mghon._43.recommendation.RecommendationService.Recommendation;
import org.junit.jupiter.api.Test;
import org.springframework.context.support.StaticMessageSource;

import java.math.BigInteger;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class QuestionnaireItineraryTests {
    @Test
    void shouldKeepInlineImageMarkersOutOfCustomerItineraryCopy() {
        var messages = new StaticMessageSource();
        var itinerary = new QuestionnaireItinerary(new LevelBEstimateCalculator(), messages);
        var recommendation = new Recommendation(1, UUID.randomUUID(), TourLanguage.EN, "Forest tour",
                "<p>Morning walk</p><p>[image:" + UUID.randomUUID() + "]</p>",
                new Score(BigInteger.ONE, BigInteger.ONE), List.of(), Optional.empty());

        assertThat(itinerary.renderHtml(recommendation, List.of())).isEqualTo("<p>Morning walk</p>");
    }
}