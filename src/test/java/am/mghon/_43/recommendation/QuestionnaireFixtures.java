package am.mghon._43.recommendation;

import am.mghon._43.catalog.TagCategory;
import am.mghon._43.catalog.TourPace;
import am.mghon._43.questionnaire.QuestionnaireAnswerType;
import am.mghon._43.questionnaire.QuestionnaireQuestion;
import am.mghon._43.questionnaire.QuestionnaireTagKey;
import am.mghon._43.recommendation.LevelAScoringEngine.Candidate;
import am.mghon._43.recommendation.TravelerProfile.AnswerMapping;
import am.mghon._43.recommendation.TravelerProfile.TagKey;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

final class QuestionnaireFixtures {
    static final TagKey HISTORY = new TagKey(TagCategory.INTEREST, "history");
    static final TagKey NATURE = new TagKey(TagCategory.INTEREST, "nature");
    static final TagKey RELAXED = new TagKey(TagCategory.PACE, "relaxed");
    static final Map<TagKey, BigDecimal> WORKED_WEIGHTS = Map.of(
            HISTORY, new BigDecimal("3"), NATURE, new BigDecimal("2"), RELAXED, new BigDecimal("2"));
    static final Candidate TEMPLATE_A = new Candidate(3, Set.of(HISTORY), TourPace.RELAXED);
    static final Candidate TEMPLATE_B = new Candidate(2, Set.of(NATURE), TourPace.RELAXED);
    static final Candidate TEMPLATE_C = new Candidate(1, Set.of(), TourPace.ACTIVE);

    private QuestionnaireFixtures() {
    }

    static List<QuestionnaireQuestion> workedQuestions() {
        var interests = new QuestionnaireQuestion("interests", QuestionnaireQuestion.Category.INTEREST,
                QuestionnaireAnswerType.MULTIPLE_CHOICE, 1, true, true, "Հետաքրքրություններ", "Interests", "Интересы");
        interests.addOption("history", 1, "Պատմություն", "History", "История")
                .addMapping(new QuestionnaireTagKey(TagCategory.INTEREST, "history"), new BigDecimal("1.0"));
        interests.addOption("nature", 2, "Բնություն", "Nature", "Природа")
                .addMapping(new QuestionnaireTagKey(TagCategory.INTEREST, "nature"), new BigDecimal("0.5"));
        var pace = new QuestionnaireQuestion("pace", QuestionnaireQuestion.Category.PACE,
                QuestionnaireAnswerType.SINGLE_CHOICE, 2, true, false, "Տեմպ", "Pace", "Темп");
        pace.addOption("relaxed", 1, "Հանգիստ", "Relaxed", "Спокойный")
                .addMapping(new QuestionnaireTagKey(TagCategory.PACE, "relaxed"), new BigDecimal("1.0"));
        return List.of(interests, pace);
    }

    static TravelerProfile workedProfile() {
        var mappings = workedQuestions().stream()
                .flatMap(question -> question.options().stream())
                .flatMap(option -> option.mappings().stream())
                .map(mapping -> new AnswerMapping(
                        new TagKey(mapping.tagKey().category(), mapping.tagKey().key()), mapping.weight()))
                .toList();
        return new TravelerProfile(mappings, Optional.empty());
    }
}
