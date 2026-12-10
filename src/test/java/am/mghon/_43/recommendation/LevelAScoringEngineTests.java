package am.mghon._43.recommendation;

import am.mghon._43.catalog.TagCategory;
import am.mghon._43.catalog.TourPace;
import am.mghon._43.recommendation.LevelAScoringEngine.Candidate;
import am.mghon._43.recommendation.LevelAScoringEngine.RankedResult;
import am.mghon._43.recommendation.LevelAScoringEngine.Score;
import am.mghon._43.recommendation.TravelerProfile.AnswerMapping;
import am.mghon._43.recommendation.TravelerProfile.TagKey;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import static am.mghon._43.recommendation.QuestionnaireFixtures.*;
import static org.assertj.core.api.Assertions.assertThat;

class LevelAScoringEngineTests {
    private static final TagKey LORI = new TagKey(TagCategory.REGION, "lori");
    private static final TagKey TAVUSH = new TagKey(TagCategory.REGION, "tavush");

    private final LevelAScoringEngine engine = new LevelAScoringEngine();

    private static TravelerProfile profile(AnswerMapping... mappings) {
        return new TravelerProfile(List.of(mappings), Optional.empty());
    }

    private static AnswerMapping mapping(TagKey tagKey, String value) {
        return new AnswerMapping(tagKey, weight(value));
    }

    private static Candidate candidate(long id, TourPace pace, TagKey... tagKeys) {
        return new Candidate(id, Set.of(tagKeys), pace);
    }

    private static BigDecimal weight(String value) {
        return new BigDecimal(value);
    }

    private static Score score(long numerator, long denominator) {
        return new Score(BigInteger.valueOf(numerator), BigInteger.valueOf(denominator));
    }

    @Test
    void shouldRankTheWorkedExampleAndReturnOnlyPositiveReasons() {
        assertThat(engine.rank(workedProfile(), List.of(TEMPLATE_C, TEMPLATE_B, TEMPLATE_A), WORKED_WEIGHTS))
                .containsExactly(
                        new RankedResult(3, score(5, 6), List.of(HISTORY, RELAXED)),
                        new RankedResult(2, score(3, 6), List.of(NATURE, RELAXED)));
    }

    @Test
    void shouldReproduceScoresAndReasonOrderWhenInputsAreReordered() {
        var profile = profile(mapping(NATURE, "0.5"), mapping(HISTORY, "1.00"), mapping(RELAXED, "1"));
        var a = candidate(3, TourPace.RELAXED, NATURE, HISTORY);
        var expected = engine.rank(workedProfile(), List.of(a, TEMPLATE_B), WORKED_WEIGHTS);

        assertThat(engine.rank(profile, List.of(TEMPLATE_B, a), WORKED_WEIGHTS)).isEqualTo(expected);
        assertThat(engine.rank(workedProfile(), List.of(a, TEMPLATE_B), WORKED_WEIGHTS)).isEqualTo(expected);
    }

    @Test
    void shouldChangeRankingWhenConfiguredWeightsChange() {
        var candidates = List.of(TEMPLATE_A, TEMPLATE_B);
        assertThat(engine.rank(workedProfile(), candidates, WORKED_WEIGHTS))
                .extracting(RankedResult::templateId).containsExactly(3L, 2L);

        var newWeights = Map.of(HISTORY, weight("3"), NATURE, weight("8"), RELAXED, weight("2"));
        assertThat(engine.rank(workedProfile(), candidates, newWeights))
                .extracting(RankedResult::templateId).containsExactly(2L, 3L);
    }

    @Test
    void shouldResolveTiesByAscendingTemplateIdAndKeepAtMostThreeResults() {
        var candidates = List.of(
                candidate(12, TourPace.ACTIVE, HISTORY),
                candidate(10, TourPace.ACTIVE, HISTORY),
                candidate(2, TourPace.ACTIVE, HISTORY),
                candidate(3, TourPace.ACTIVE, HISTORY));

        assertThat(engine.rank(workedProfile(), candidates, WORKED_WEIGHTS))
                .extracting(RankedResult::templateId).containsExactly(2L, 3L, 10L);
    }

    @Test
    void shouldPreserveArbitrarilySmallWeightDifferencesInRanking() {
        var profile = profile(mapping(HISTORY, "1"), mapping(NATURE, "1"));
        var weights = Map.of(HISTORY, weight("1"), NATURE, weight("1.000000000000000000001"));

        assertThat(engine.rank(profile, List.of(
                candidate(1, TourPace.ACTIVE, HISTORY), candidate(2, TourPace.ACTIVE, NATURE)), weights))
                .extracting(RankedResult::templateId).containsExactly(2L, 1L);
    }

    @Test
    void shouldReturnNoMatchesWhenThereAreNoCandidates() {
        assertThat(engine.rank(workedProfile(), List.of(), WORKED_WEIGHTS)).isEmpty();
    }

    @Test
    void shouldReturnNoMatchesWhenAllCandidatesScoreZero() {
        assertThat(engine.rank(workedProfile(), List.of(TEMPLATE_C, candidate(4, TourPace.MODERATE)),
                WORKED_WEIGHTS)).isEmpty();
    }

    @Test
    void shouldReturnOnlyTheCandidateWithAPositiveScore() {
        assertThat(engine.rank(workedProfile(), List.of(TEMPLATE_C, TEMPLATE_B), WORKED_WEIGHTS))
                .containsExactly(new RankedResult(2, score(3, 6), List.of(NATURE, RELAXED)));
    }

    @Test
    void shouldReturnNoMatchesWhenTheProfileVectorIsZero() {
        var profile = profile(mapping(HISTORY, "0"), new AnswerMapping(NATURE, null));
        assertThat(engine.rank(profile, List.of(TEMPLATE_A, TEMPLATE_B), WORKED_WEIGHTS)).isEmpty();
        assertThat(engine.rank(profile(), List.of(TEMPLATE_A, TEMPLATE_B), WORKED_WEIGHTS)).isEmpty();
    }

    @Test
    void shouldScoreOnlyAnsweredPreferencesAfterOptionalSkipsOrRevisions() {
        assertThat(engine.rank(profile(mapping(HISTORY, "1")), List.of(TEMPLATE_A, TEMPLATE_B), WORKED_WEIGHTS))
                .containsExactly(new RankedResult(3, score(3, 3), List.of(HISTORY)));

        assertThat(engine.rank(profile(mapping(NATURE, "1")), List.of(TEMPLATE_A, TEMPLATE_B), WORKED_WEIGHTS))
                .containsExactly(new RankedResult(2, score(2, 2), List.of(NATURE)));
    }

    @Test
    void shouldDropMissingAndZeroWeightsFromTheScoreAndReasons() {
        var profile = profile(mapping(HISTORY, "1"), mapping(NATURE, "1"), mapping(RELAXED, "1"),
                new AnswerMapping(new TagKey(TagCategory.GROUP_TYPE, "family"), null));
        var weights = Map.of(HISTORY, weight("3"), RELAXED, BigDecimal.ZERO);
        var a = candidate(3, TourPace.RELAXED, HISTORY, NATURE);

        assertThat(engine.rank(profile, List.of(a, TEMPLATE_B), weights))
                .containsExactly(new RankedResult(3, score(3, 3), List.of(HISTORY)));
    }

    @Test
    void shouldSumRepeatedMappingsBeforeMultiplyingByTheConfiguredWeight() {
        var profile = profile(mapping(HISTORY, "0.25"), mapping(HISTORY, "0.75"), mapping(NATURE, "0.5"));
        var weights = Map.of(HISTORY, weight("1.5"), NATURE, weight("3"));

        assertThat(engine.rank(profile, List.of(
                candidate(2, TourPace.ACTIVE, HISTORY), candidate(1, TourPace.ACTIVE, NATURE)), weights))
                .containsExactly(new RankedResult(1, score(15, 30), List.of(NATURE)),
                        new RankedResult(2, score(15, 30), List.of(HISTORY)));
    }

    @Test
    void shouldDeriveTheSinglePaceMembershipFromTemplatePace() {
        var profile = profile(mapping(RELAXED, "1"));
        var activeWithRelaxedTag = candidate(1, TourPace.ACTIVE, RELAXED);
        var relaxedWithRelaxedTag = candidate(2, TourPace.RELAXED, RELAXED);

        assertThat(engine.rank(profile, List.of(activeWithRelaxedTag, relaxedWithRelaxedTag), WORKED_WEIGHTS))
                .containsExactly(new RankedResult(2, score(2, 2), List.of(RELAXED)));
    }

    @Test
    void shouldUseRegionForEligibilityWithoutScoringIt() {
        long loriId = 10L;
        long tavushId = 20L;
        var regionAndHistory = new TravelerProfile(
                List.of(mapping(LORI, "100"), mapping(HISTORY, "1")),
                Optional.of(new TravelerProfile.SubregionTarget(loriId)));
        var weights = Map.of(LORI, weight("100"), HISTORY, weight("3"));
        var candidates = List.of(
                new Candidate(1, Set.of(TAVUSH, HISTORY), TourPace.ACTIVE, Set.of(1L), Set.of(2L), Set.of(tavushId)),
                new Candidate(2, Set.of(LORI), TourPace.ACTIVE, Set.of(1L), Set.of(2L), Set.of(loriId)),
                new Candidate(3, Set.of(LORI, TAVUSH, HISTORY), TourPace.ACTIVE,
                        Set.of(1L), Set.of(2L), Set.of(loriId, tavushId)));

        assertThat(engine.rank(regionAndHistory, candidates, weights))
                .containsExactly(new RankedResult(3, score(3, 3), List.of(HISTORY)));
        assertThat(engine.rank(regionAndHistory, candidates, Map.of(HISTORY, weight("3"))))
                .containsExactly(new RankedResult(3, score(3, 3), List.of(HISTORY)));
    }
}
