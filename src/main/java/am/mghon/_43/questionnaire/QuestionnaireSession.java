package am.mghon._43.questionnaire;

import am.mghon._43.catalog.TourLanguage;
import am.mghon._43.catalog.TourOption;
import am.mghon._43.recommendation.RecommendationService.Recommendation;
import am.mghon._43.recommendation.TravelerProfile;
import jakarta.servlet.http.HttpSession;
import org.springframework.web.util.WebUtils;

import java.math.BigInteger;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

public final class QuestionnaireSession {
    static final String ATTRIBUTE = QuestionnaireSession.class.getName();

    final Map<String, QuestionnaireForm> answers = new HashMap<>();
    final Map<Long, ItinerarySelection> selections = new HashMap<>();
    UUID opaqueId;
    Long definitionRevision;
    Shortlist shortlist;
    Shortlist displayed;

    void reset(long definitionRevision) {
        answers.clear();
        selections.clear();
        opaqueId = null;
        shortlist = null;
        displayed = null;
        this.definitionRevision = definitionRevision;
    }

    public static DisplayedResult displayedResult(HttpSession session) {
        if (session == null) {
            return null;
        }
        synchronized (WebUtils.getSessionMutex(session)) {
            if (session.getAttribute(ATTRIBUTE) instanceof QuestionnaireSession state
                    && state.shortlist != null && state.shortlist == state.displayed) {
                return new DisplayedResult(state.opaqueId, state.displayed, Map.copyOf(state.selections));
            }
            return null;
        }
    }

    public record DisplayedResult(UUID completionId, Shortlist shortlist, Map<Long, ItinerarySelection> selections) {
        public ItinerarySelection selection(long templateId) {
            return selections.getOrDefault(templateId, ItinerarySelection.DEFAULT);
        }
    }

    public record ItinerarySelection(int partySize, List<String> optionKeys) {
        static final ItinerarySelection DEFAULT = new ItinerarySelection(1, List.of());

        public ItinerarySelection {
            optionKeys = List.copyOf(optionKeys);
        }

        public String revision() {
            return QuestionnaireEditorForms.revision(partySize, optionKeys.stream().sorted().toList());
        }
    }

    public record Shortlist(UUID revision, long definitionRevision, TourLanguage language, TravelerProfile profile,
                            LocalDate date, YearMonth month, List<Answer> answers,
                            Map<TravelerProfile.TagKey, BigInteger> weights, List<Recommendation> tours,
                            Map<Long, List<ItineraryOption>> options) {
    }

    public record Answer(String key, String prompt, List<Selection> selections) {
    }

    public record Selection(String key, String label) {
    }

    public record ItineraryOption(String key, TourOption.Kind kind, String activityKey, String activityLabel,
                                  String label, long deltaAmd) {
    }
}
