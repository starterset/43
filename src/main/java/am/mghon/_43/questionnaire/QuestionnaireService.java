package am.mghon._43.questionnaire;

import am.mghon._43.catalog.*;
import am.mghon._43.questionnaire.QuestionnaireEditorForms.Mapping;
import am.mghon._43.questionnaire.QuestionnaireEditorForms.Option;
import am.mghon._43.questionnaire.QuestionnaireEditorForms.Question;
import am.mghon._43.questionnaire.QuestionnaireEditorForms.Weight;
import am.mghon._43.recommendation.RecommendationService;
import am.mghon._43.recommendation.TravelerProfile;
import am.mghon._43.recommendation.TravelerProfile.AnswerMapping;
import am.mghon._43.recommendation.TravelerProfile.TagKey;
import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validator;
import jakarta.validation.groups.Default;
import org.hibernate.exception.ConstraintViolationException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.*;
import java.util.stream.Collectors;

import static am.mghon._43.questionnaire.QuestionnaireEditorForms.revision;

@Service
class QuestionnaireService {
    private final QuestionnaireQuestionRepository questions;
    private final QuestionnaireJourneyRepository journeys;
    private final RecommendationService recommendations;
    private final Validator validator;
    private final Clock clock;
    private final TagRepository tags;
    private final QuestionnaireScoringWeightRepository weights;
    private final TourOptionRepository tourOptions;

    QuestionnaireService(QuestionnaireQuestionRepository questions, QuestionnaireJourneyRepository journeys,
                         RecommendationService recommendations, Validator validator, Clock clock,
                         TagRepository tags, QuestionnaireScoringWeightRepository weights, TourOptionRepository tourOptions) {
        this.questions = questions;
        this.journeys = journeys;
        this.recommendations = recommendations;
        this.validator = validator;
        this.clock = clock;
        this.tags = tags;
        this.weights = weights;
        this.tourOptions = tourOptions;
    }

    private static Question questionForm(QuestionnaireQuestion question) {
        String hy = question.prompt(TourLanguage.HY);
        String en = question.prompt(TourLanguage.EN);
        String ru = question.prompt(TourLanguage.RU);
        return new Question(question.key(), question.category(), question.answerType(), question.displayOrder(),
                question.active(), question.required(), hy, en, ru,
                revision(question.id(), question.key(), question.category(), question.answerType(), question.displayOrder(),
                        question.active(), question.required(), hy, en, ru));
    }

    private static QuestionnaireTagKey tagKey(Tag tag) {
        return new QuestionnaireTagKey(tag.category(), tag.code());
    }

    private static QuestionnaireOption option(QuestionnaireQuestion question, long id) {
        return question.options().stream().filter(candidate -> candidate.id() == id).findFirst()
                .orElseThrow(EditorError::missing);
    }

    private static QuestionnaireProfileMapping mapping(QuestionnaireOption option, long id) {
        return option.mappings().stream().filter(candidate -> candidate.id() == id).findFirst()
                .orElseThrow(EditorError::missing);
    }

    private static QuestionnaireProfileMapping regionMapping(QuestionnaireOption option) {
        return option.mappings().stream().filter(mapping -> mapping.tagKey().category() == TagCategory.REGION)
                .findFirst().orElse(null);
    }

    private static String mappingRevision(QuestionnaireProfileMapping mapping) {
        return revision(mapping.id(), mapping.tagKey().category(), mapping.tagKey().key(), decimal(mapping.weight()));
    }

    private static BigDecimal decimal(BigDecimal value) {
        return value == null ? null : value.stripTrailingZeros();
    }

    private static void requireRevision(String submitted, String stored) {
        if (!stored.equals(submitted)) {
            throw new EditorError("stale");
        }
    }

    List<QuestionnaireQuestion> questions() {
        return questions.findByActiveTrueOrderByDisplayOrderAscIdAsc();
    }

    int firstPending(List<QuestionnaireQuestion> questions, QuestionnaireSession state, boolean requiredOnly) {
        for (int index = 0; index < questions.size(); index++) {
            var question = questions.get(index);
            if (requiredOnly && !question.required()) {
                continue;
            }
            var answer = state.answers.get(question.key());
            if (answer == null || !errors(question, answer).isEmpty()) {
                return index + 1;
            }
        }
        return questions.size() + 1;
    }

    List<String> errors(QuestionnaireQuestion question, QuestionnaireForm form) {
        if (!question.key().equals(form.questionKey())) {
            return List.of("questionnaire.error.changed");
        }
        boolean dates = question.answerType() == QuestionnaireAnswerType.DATE_OR_MONTH;
        var requiredGroup = dates ? QuestionnaireForm.RequiredDate.class : QuestionnaireForm.RequiredChoice.class;
        var groups = question.required() ? new Class<?>[]{Default.class, requiredGroup}
                : new Class<?>[]{Default.class};
        var violations = validator.validate(form, groups).stream()
                .map(ConstraintViolation::getMessageTemplate)
                .map(template -> template.substring(1, template.length() - 1))
                .distinct().sorted().toList();
        if (!violations.isEmpty()) {
            return violations;
        }
        if (dates) {
            return form.choices().isEmpty() ? List.of() : List.of("questionnaire.error.choice");
        }
        var allowed = question.options().stream().map(QuestionnaireOption::key).toList();
        if (form.isDateSelected() || !allowed.containsAll(form.choices())
                || form.choices().stream().distinct().count() != form.choices().size()
                || question.answerType() == QuestionnaireAnswerType.SINGLE_CHOICE && form.choices().size() > 1) {
            return List.of("questionnaire.error.choice");
        }
        return List.of();
    }

    void saveAnswer(QuestionnaireSession state, int step, QuestionnaireForm form) {
        if (step == 1 && state.opaqueId == null) {
            var id = UUID.randomUUID();
            journeys.save(new QuestionnaireJourney(id, clock.instant()));
            state.opaqueId = id;
        }
        if (!Objects.equals(state.answers.put(form.questionKey(), form), form)) {
            state.selections.clear();
            state.shortlist = null;
            state.displayed = null;
        }
    }

    QuestionnaireSession.Shortlist shortlist(List<QuestionnaireQuestion> questions,
                                             QuestionnaireSession state, Locale locale) {
        var language = TourLanguage.fromLocale(locale);
        var stored = state.shortlist;
        if (stored != null && stored.language() == language
                && recommendations.remainEligible(stored.profile(), language, stored.tours())) {
            return stored;
        }

        var mappings = new ArrayList<AnswerMapping>();
        var answers = new ArrayList<QuestionnaireSession.Answer>();
        String region = null;
        LocalDate date = null;
        YearMonth month = null;
        for (var question : questions) {
            var answer = state.answers.get(question.key());
            if (answer == null || !errors(question, answer).isEmpty()) {
                continue;
            }
            if (question.answerType() == QuestionnaireAnswerType.DATE_OR_MONTH && answer.isDateSelected()) {
                date = answer.date();
                month = answer.month();
            }
            var selections = new ArrayList<QuestionnaireSession.Selection>();
            boolean regionQuestion = question.isRegionChoice();
            for (var option : question.options()) {
                if (!answer.choices().contains(option.key())) {
                    continue;
                }
                selections.add(new QuestionnaireSession.Selection(option.key(), option.label(language)));
                for (var mapping : option.mappings()) {
                    var key = mapping.tagKey();
                    if (key.category() != TagCategory.REGION) {
                        mappings.add(new AnswerMapping(new TagKey(key.category(), key.key()), mapping.weight()));
                    } else if (regionQuestion && !option.key().equals("no-preference")) {
                        region = key.key();
                    }
                }
            }
            answers.add(new QuestionnaireSession.Answer(question.key(), question.prompt(language), List.copyOf(selections)));
        }
        var profile = new TravelerProfile(mappings, Optional.ofNullable(region));
        var match = recommendations.match(profile, locale, date, month);
        var options = match.tours().stream().collect(Collectors.toUnmodifiableMap(
                RecommendationService.Recommendation::templateId, tour -> {
                    var activities = TourItinerary.activities(tour.itinerary());
                    return tourOptions.findAllByTemplateIdOrderById(tour.templateId()).stream().map(option -> {
                        var values = option.values();
                        return new QuestionnaireSession.ItineraryOption(option.optionKey(), values.kind(),
                                values.activityKey(), activities.get(values.activityKey()), option.label(language),
                                values.deltaAmd());
                    }).filter(option -> option.activityKey() == null || option.activityLabel() != null).toList();
                }));
        state.shortlist = new QuestionnaireSession.Shortlist(UUID.randomUUID(), language, profile, date, month,
                List.copyOf(answers), match.weights(), match.tours(), options);
        return state.shortlist;
    }

    void lockJourney(UUID opaqueId) {
        journeys.findForUpdateByOpaqueId(opaqueId).orElseThrow();
    }

    boolean recordCompletion(UUID opaqueId, boolean zeroMatch) {
        return journeys.complete(opaqueId, clock.instant(), zeroMatch) == 1;
    }

    JourneyCounts journeyCounts() {
        long starts = 0;
        long completions = 0;
        long zeroMatches = 0;
        for (var outcome : journeys.countByOutcome()) {
            Boolean zeroMatch = outcome.getZeroMatch();
            long total = outcome.getTotal();
            starts += total;
            if (zeroMatch != null) {
                completions += total;
            }
            if (Boolean.TRUE.equals(zeroMatch)) {
                zeroMatches += total;
            }
        }
        return new JourneyCounts(starts, completions, zeroMatches);
    }

    List<QuestionnaireQuestion> editorQuestions() {
        return questions.findAllByOrderByDisplayOrderAscIdAsc();
    }

    List<Tag> editorTags() {
        return tags.findAll().stream().sorted(Comparator.comparing(Tag::category).thenComparing(Tag::code)).toList();
    }

    Map<QuestionnaireTagKey, BigDecimal> editorWeights() {
        return weights.findAll().stream().collect(Collectors.toMap(
                QuestionnaireScoringWeight::tagKey, QuestionnaireScoringWeight::weight));
    }

    @Transactional(readOnly = true)
    Question questionForm(long id) {
        if (id == 0) {
            return new Question("", null, null, 0, false, false, "", "", "", null);
        }
        return questionForm(questions.findById(id).orElseThrow(EditorError::missing));
    }

    @Transactional
    void saveQuestion(long id, Question form) {
        var current = id == 0 ? null : lockQuestion(id);
        if (current != null) {
            requireRevision(form.revision(), questionForm(current).revision());
        }
        String key = current == null ? form.key() : current.key();
        boolean region = key.equals("traveler-region");
        if (region != (form.category() == QuestionnaireQuestion.Category.REGION)
                || region && form.answerType() != QuestionnaireAnswerType.SINGLE_CHOICE) {
            throw new EditorError("region");
        }
        if (current != null && form.answerType() == QuestionnaireAnswerType.DATE_OR_MONTH
                && !current.options().isEmpty()) {
            throw new EditorError("dateOptions");
        }
        if (form.active() && form.required() && form.answerType() != QuestionnaireAnswerType.DATE_OR_MONTH
                && (current == null || current.options().isEmpty())) {
            throw new EditorError("requiredChoiceOptions");
        }
        if (current != null) {
            current.update(form.category(), form.answerType(), form.order(), form.active(), form.required(),
                    form.hy(), form.en(), form.ru());
            return;
        }
        try {
            questions.saveAndFlush(new QuestionnaireQuestion(key, form.category(), form.answerType(), form.order(),
                    form.active(), form.required(), form.hy(), form.en(), form.ru()));
        } catch (DataIntegrityViolationException error) {
            if (error.getCause() instanceof ConstraintViolationException violation
                    && "questionnaire_question_question_key_key".equals(violation.getConstraintName())) {
                throw new EditorError("duplicateKey");
            }
            throw error;
        }
    }

    @Transactional(readOnly = true)
    Option optionForm(long questionId, long id) {
        var question = questions.findById(questionId).orElseThrow(EditorError::missing);
        if (id == 0) {
            return new Option("", 0, "", "", "", null, BigDecimal.ONE, null);
        }
        return optionForm(option(question, id));
    }

    @Transactional(readOnly = true)
    boolean isRegionQuestion(long id) {
        return questions.findById(id).orElseThrow(EditorError::missing).isRegionChoice();
    }

    private Option optionForm(QuestionnaireOption option) {
        var region = regionMapping(option);
        Long tagId = region == null ? null : tags.findByCodeIn(List.of(region.tagKey().key())).getFirst().id();
        String hy = option.label(TourLanguage.HY);
        String en = option.label(TourLanguage.EN);
        String ru = option.label(TourLanguage.RU);
        BigDecimal weight = region == null ? null : region.weight();
        return new Option(option.key(), option.displayOrder(), hy, en, ru, tagId, weight,
                revision(option.id(), option.key(), option.displayOrder(), hy, en, ru, tagId, decimal(weight)));
    }

    @Transactional
    void saveOption(long questionId, long id, Option form) {
        var question = lockQuestion(questionId);
        var current = id == 0 ? null : option(question, id);
        if (current != null) {
            requireRevision(form.revision(), optionForm(current).revision());
        }
        if (question.answerType() == QuestionnaireAnswerType.DATE_OR_MONTH) {
            throw new EditorError("dateOptions");
        }
        String key = current == null ? form.key() : current.key();
        if (current == null && question.options().stream().anyMatch(option -> option.key().equals(key))) {
            throw new EditorError("duplicateKey");
        }
        boolean needsRegion = question.isRegionChoice() && !key.equals("no-preference");
        Tag region = form.regionTagId() == null ? null : selectedTag(form.regionTagId());
        if (needsRegion != (region != null) || region != null && region.category() != TagCategory.REGION) {
            throw new EditorError("region");
        }
        var option = current == null
                ? question.addOption(key, form.order(), form.hy(), form.en(), form.ru()) : current;
        if (current != null) {
            current.update(form.order(), form.hy(), form.en(), form.ru());
        }
        if (question.isRegionChoice()) {
            var mapping = regionMapping(option);
            if (mapping != null && region == null) {
                option.removeMapping(mapping);
            } else if (mapping == null && region != null) {
                option.addMapping(tagKey(region), form.regionWeight());
            } else if (mapping != null) {
                mapping.update(tagKey(region), form.regionWeight());
            }
        }
    }

    @Transactional(readOnly = true)
    Mapping mappingForm(long questionId, long optionId, long id) {
        var option = option(questions.findById(questionId).orElseThrow(EditorError::missing), optionId);
        if (id == 0) {
            return new Mapping(null, null, false, null);
        }
        var mapping = mapping(option, id);
        var tag = tags.findByCodeIn(List.of(mapping.tagKey().key())).getFirst();
        return new Mapping(tag.id(), mapping.weight(), false, mappingRevision(mapping));
    }

    @Transactional
    void saveMapping(long questionId, long optionId, long id, Mapping form) {
        var question = lockQuestion(questionId);
        var option = option(question, optionId);
        var current = id == 0 ? null : mapping(option, id);
        if (current != null) {
            requireRevision(form.revision(), mappingRevision(current));
        }
        // A designated region option is edited together with its required region tag.
        if (question.isRegionChoice()) {
            throw new EditorError("region");
        }
        if (form.remove() && current != null) {
            option.removeMapping(current);
            return;
        }
        var key = tagKey(selectedTag(form.tagId()));
        if (key.category() == TagCategory.REGION) {
            throw new EditorError("region");
        }
        if (option.mappings().stream().anyMatch(other -> other != current && other.tagKey().equals(key))) {
            throw new EditorError("duplicateKey");
        }
        if (current == null) {
            option.addMapping(key, form.weight());
        } else {
            current.update(key, form.weight());
        }
    }

    Weight weightForm(long tagId) {
        return weightForm(selectedTag(tagId));
    }

    private Weight weightForm(Tag tag) {
        var weight = weights.findById(tagKey(tag)).map(QuestionnaireScoringWeight::weight).orElse(null);
        return new Weight(weight, revision(tag.id(), decimal(weight)));
    }

    @Transactional
    void saveWeight(long tagId, Weight form) {
        // The tag exists even when the scoring weight has never been configured.
        var tag = tags.findForUpdateById(tagId).orElseThrow(EditorError::missing);
        if (tag.category() == TagCategory.REGION) {
            throw new EditorError("region");
        }
        requireRevision(form.revision(), weightForm(tag).revision());
        weights.save(new QuestionnaireScoringWeight(tagKey(tag), form.weight()));
    }

    private Tag selectedTag(Long id) {
        if (id == null) {
            throw new EditorError("tag");
        }
        return tags.findById(id).orElseThrow(() -> new EditorError("tag"));
    }

    private QuestionnaireQuestion lockQuestion(long id) {
        return questions.findForUpdateById(id).orElseThrow(EditorError::missing);
    }

    static final class EditorError extends RuntimeException {
        EditorError(String code) {
            super(code);
        }

        static EditorError missing() {
            return new EditorError("missing");
        }
    }

    record JourneyCounts(long starts, long completions, long zeroMatches) {
    }
}
