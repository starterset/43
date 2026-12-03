package am.mghon._43.questionnaire;

import am.mghon._43.catalog.TourLanguage;
import am.mghon._43.recommendation.RecommendationService.Recommendation;
import am.mghon._43.recommendation.TravelerProfile;

import java.time.LocalDate;
import java.time.YearMonth;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

final class QuestionnaireSession {
    static final String ATTRIBUTE = QuestionnaireSession.class.getName();

    final Map<String, QuestionnaireForm> answers = new HashMap<>();
    UUID opaqueId;
    Shortlist shortlist;

    record Shortlist(TourLanguage language, TravelerProfile profile, LocalDate date, YearMonth month,
                     List<Recommendation> tours) {
    }
}
