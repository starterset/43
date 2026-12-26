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
    private static final int MIN_ACTIVE_QUESTIONS = 6;
    private static final int MAX_ACTIVE_QUESTIONS = 8;

    private final QuestionnaireQuestionRepository questions;
    private final QuestionnaireDefinitionRepository definitions;
    private final QuestionnaireJourneyRepository journeys;
    private final RecommendationService recommendations;
    private final Validator validator;
    private final Clock clock;
    private final TagRepository tags;
    private final QuestionnaireScoringWeightRepository weights;
    private final TourOptionRepository tourOptions;
    private final RegionRepository regions;
    private final CountryRepository countries;
    private final SubregionRepository subregions;

    QuestionnaireService(QuestionnaireQuestionRepository questions,
                         QuestionnaireDefinitionRepository definitions,
                         QuestionnaireJourneyRepository journeys,
                         RecommendationService recommendations, Validator validator, Clock clock,
                         TagRepository tags, QuestionnaireScoringWeightRepository weights,
                         TourOptionRepository tourOptions, RegionRepository regions,
                         CountryRepository countries, SubregionRepository subregions) {
        this.questions = questions;
        this.definitions = definitions;
        this.journeys = journeys;
        this.recommendations = recommendations;
        this.validator = validator;
        this.clock = clock;
        this.tags = tags;
        this.weights = weights;
        this.tourOptions = tourOptions;
        this.regions = regions;
        this.countries = countries;
        this.subregions = subregions;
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
        var category = tag.category();
        if (category == null) {
            throw new EditorError("tag");
        }
        return new QuestionnaireTagKey(category, tag.code());
    }

    private static QuestionnaireOption option(QuestionnaireQuestion question, UUID publicId) {
        return question.options().stream().filter(candidate -> candidate.publicId().equals(publicId)).findFirst()
                .orElseThrow(EditorError::missing);
    }

    private static QuestionnaireProfileMapping mapping(QuestionnaireOption option, UUID publicId) {
        return option.mappings().stream().filter(candidate -> candidate.publicId().equals(publicId)).findFirst()
                .orElseThrow(EditorError::missing);
    }

    private static String mappingRevision(QuestionnaireProfileMapping mapping) {
        return revision(mapping.id(), mapping.tagKey().category(), mapping.tagKey().key(), decimal(mapping.weight()));
    }

    private static String optionDeleteRevision(QuestionnaireQuestion question, QuestionnaireOption option) {
        var mappingRevisions = option.mappings().stream()
                .sorted(Comparator.comparing(QuestionnaireProfileMapping::id))
                .map(QuestionnaireService::mappingRevision)
                .toList();
        return revision(question.id(), question.active(), question.required(),
                option.id(), option.key(), option.displayOrder(), option.active(),
                option.label(TourLanguage.HY), option.label(TourLanguage.EN), option.label(TourLanguage.RU),
                option.targetKey(), mappingRevisions);
    }

    private static String questionDeleteRevision(QuestionnaireQuestion question) {
        var optionRevisions = question.options().stream()
                .sorted(Comparator.comparing(QuestionnaireOption::id))
                .map(opt -> optionDeleteRevision(question, opt))
                .toList();
        return revision(questionForm(question).revision(), optionRevisions);
    }

    private static String definitionRevision(QuestionnaireDefinition definition, List<QuestionnaireQuestion> all) {
        var questionRevisions = all.stream()
                .map(QuestionnaireService::questionDeleteRevision)
                .toList();
        return revision(definition.available(), definition.revision(), questionRevisions);
    }

    private static BigDecimal decimal(BigDecimal value) {
        return value == null ? null : value.stripTrailingZeros();
    }

    private static void requireRevision(String submitted, String stored) {
        if (!stored.equals(submitted)) {
            throw new EditorError("stale");
        }
    }

    QuestionnaireDefinition definition() {
        return definitions.findById(QuestionnaireDefinition.SINGLETON_ID)
                .orElseGet(QuestionnaireDefinition::unavailable);
    }

    boolean isDefinitionValid(List<QuestionnaireQuestion> activeQuestions) {
        int count = activeQuestions.size();
        if (count < MIN_ACTIVE_QUESTIONS || count > MAX_ACTIVE_QUESTIONS) {
            return false;
        }
        for (var question : activeQuestions) {
            if (question.answerType() == QuestionnaireAnswerType.DATE_OR_MONTH) {
                if (!question.options().isEmpty()) {
                    return false;
                }
            } else if (question.required() && question.activeOptions().isEmpty()) {
                return false;
            }
            if (question.isRegionChoice()) {
                for (var opt : question.activeOptions()) {
                    if (!"no-preference".equals(opt.key()) && opt.geographicTarget().isEmpty()) {
                        return false;
                    }
                }
            }
        }
        return true;
    }

    @Transactional(readOnly = true)
    DefinitionStatus editorDefinitionStatus() {
        var def = definition();
        var all = editorQuestions();
        var active = all.stream().filter(QuestionnaireQuestion::active).toList();
        return new DefinitionStatus(def.available(), isDefinitionValid(active), active.size(),
                definitionRevision(def, all));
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

    private static UUID parseTargetReference(String raw) {
        try {
            UUID publicId = UUID.fromString(raw);
            if (!publicId.toString().equalsIgnoreCase(raw)) {
                throw new EditorError("region");
            }
            return publicId;
        } catch (IllegalArgumentException error) {
            throw new EditorError("region");
        }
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
        var allowed = question.activeOptions().stream().map(QuestionnaireOption::key).toList();
        if (form.isDateSelected() || !allowed.containsAll(form.choices())
                || form.choices().stream().distinct().count() != form.choices().size()
                || question.answerType() == QuestionnaireAnswerType.SINGLE_CHOICE && form.choices().size() > 1) {
            return List.of("questionnaire.error.choice");
        }
        return List.of();
    }

    void lockJourney(UUID opaqueId) {
        journeys.findForUpdateByOpaqueId(opaqueId).orElseThrow();
    }

    boolean recordCompletion(UUID opaqueId, boolean zeroMatch) {
        var journey = journeys.findByOpaqueId(opaqueId);
        if (journey.isEmpty()) {
            return false;
        }
        var start = journey.get().startedAt();
        var now = clock.instant();
        return journeys.complete(opaqueId, now.isBefore(start) ? start : now, zeroMatch) == 1;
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

    QuestionnaireSession.Shortlist shortlist(List<QuestionnaireQuestion> questions,
                                             QuestionnaireSession state, long definitionRevision, Locale locale) {
        var language = TourLanguage.fromLocale(locale);
        var mappings = new ArrayList<AnswerMapping>();
        var answers = new ArrayList<QuestionnaireSession.Answer>();
        TravelerProfile.GeographicTarget target = null;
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
            for (var option : question.activeOptions()) {
                if (!answer.choices().contains(option.key())) {
                    continue;
                }
                selections.add(new QuestionnaireSession.Selection(option.key(), option.label(language)));
                if (regionQuestion) {
                    target = option.geographicTarget().orElse(null);
                } else {
                    for (var mapping : option.mappings()) {
                        var key = mapping.tagKey();
                        mappings.add(new AnswerMapping(new TagKey(key.category(), key.key()), mapping.weight()));
                    }
                }
            }
            answers.add(new QuestionnaireSession.Answer(question.key(), question.prompt(language), List.copyOf(selections)));
        }
        var answersSnapshot = List.copyOf(answers);
        var profile = new TravelerProfile(mappings, Optional.ofNullable(target));
        var stored = state.shortlist;
        if (stored != null && stored.definitionRevision() == definitionRevision
                && stored.language() == language
                && stored.profile().equals(profile)
                && stored.answers().equals(answersSnapshot)
                && Objects.equals(stored.date(), date)
                && Objects.equals(stored.month(), month)
                && recommendations.remainEligible(profile, language, stored.tours())) {
            return stored;
        }

        if (stored == null || stored.language() == language || !stored.profile().equals(profile)) {
            state.selections.clear();
        }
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
        state.selections.keySet().retainAll(options.keySet());
        state.shortlist = new QuestionnaireSession.Shortlist(UUID.randomUUID(), definitionRevision, language, profile,
                date, month, answersSnapshot, match.weights(), match.tours(), options);
        return state.shortlist;
    }

    List<DestinationEditorService.DestinationRow> editorRegions() {
        return regions.editorRegions();
    }

    List<DestinationEditorService.CountryChoice> editorCountries() {
        return countries.assignmentChoices();
    }

    List<Tag> editorTags() {
        return tags.findAll().stream()
                .filter(tag -> tag.category() != null)
                .sorted(Comparator.comparing(Tag::category).thenComparing(Tag::code))
                .toList();
    }

    Map<QuestionnaireTagKey, BigDecimal> editorWeights() {
        return weights.findAll().stream().collect(Collectors.toMap(
                QuestionnaireScoringWeight::tagKey, QuestionnaireScoringWeight::weight));
    }

    @Transactional(readOnly = true)
    Question questionForm(UUID publicId) {
        if (publicId == null) {
            return new Question("", null, null, 0, false, false, "", "", "", null);
        }
        return questionForm(questions.findByPublicId(publicId).orElseThrow(EditorError::missing));
    }

    List<DestinationEditorService.SubregionChoice> editorSubregions() {
        return subregions.assignmentChoices();
    }

    @Transactional
    void saveQuestion(UUID publicId, Question form) {
        var definition = lockDefinition();
        var current = publicId == null ? null : lockQuestion(publicId);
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
                && (current == null || current.activeOptions().isEmpty())) {
            throw new EditorError("requiredChoiceOptions");
        }
        if (current != null) {
            current.update(form.category(), form.answerType(), form.order(), form.active(), form.required(),
                    form.hy(), form.en(), form.ru());
            syncDefinition(definition);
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
        syncDefinition(definition);
    }

    @Transactional(readOnly = true)
    boolean isRegionQuestion(UUID publicId) {
        return questions.findByPublicId(publicId).orElseThrow(EditorError::missing).isRegionChoice();
    }

    @Transactional(readOnly = true)
    Option optionForm(UUID questionPublicId, UUID publicId) {
        var question = questions.findByPublicId(questionPublicId).orElseThrow(EditorError::missing);
        if (publicId == null) {
            return new Option("", 0, true, "", "", "", "", null);
        }
        return optionForm(option(question, publicId));
    }

    private Option optionForm(QuestionnaireOption option) {
        String hy = option.label(TourLanguage.HY);
        String en = option.label(TourLanguage.EN);
        String ru = option.label(TourLanguage.RU);
        String target = option.targetKey();
        return new Option(option.key(), option.displayOrder(), option.active(), hy, en, ru, target,
                revision(option.id(), option.key(), option.displayOrder(), option.active(), hy, en, ru, target));
    }

    @Transactional
    void saveOption(UUID questionPublicId, UUID publicId, Option form) {
        var definition = lockDefinition();
        var question = lockQuestion(questionPublicId);
        var current = publicId == null ? null : option(question, publicId);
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
        String rawTarget = form.target();
        if (!question.isRegionChoice() && !rawTarget.isEmpty()) {
            throw new EditorError("region");
        }
        if (question.isRegionChoice()) {
            if ("no-preference".equals(key) && !rawTarget.isEmpty()) {
                throw new EditorError("region");
            }
            if (form.active() && !"no-preference".equals(key) && rawTarget.isEmpty()) {
                throw new EditorError("region");
            }
        }
        Object resolvedTarget = rawTarget.isEmpty() ? null : resolveGeographicTarget(rawTarget);
        var option = current == null
                ? question.addOption(key, form.order(), form.active(), form.hy(), form.en(), form.ru())
                : current;
        if (current != null) {
            current.update(form.order(), form.active(), form.hy(), form.en(), form.ru());
        }
        switch (resolvedTarget) {
            case Region region -> option.assignRegionTarget(region);
            case Country country -> option.assignCountryTarget(country);
            case Subregion subregion -> option.assignSubregionTarget(subregion);
            case null -> option.clearTarget();
            default -> throw new IllegalStateException("Unexpected target type");
        }
        if (question.active() && question.required() && question.activeOptions().isEmpty()) {
            throw new EditorError("requiredChoiceOptions");
        }
        syncDefinition(definition);
    }

    private Object resolveGeographicTarget(String rawTarget) {
        if (rawTarget.startsWith("region:")) {
            return regions.findByPublicId(parseTargetReference(rawTarget.substring("region:".length())))
                    .orElseThrow(() -> new EditorError("region"));
        }
        if (rawTarget.startsWith("country:")) {
            return countries.findByPublicId(parseTargetReference(rawTarget.substring("country:".length())))
                    .orElseThrow(() -> new EditorError("region"));
        }
        if (rawTarget.startsWith("subregion:")) {
            return subregions.findByPublicId(parseTargetReference(rawTarget.substring("subregion:".length())))
                    .orElseThrow(() -> new EditorError("region"));
        }
        throw new EditorError("region");
    }

    @Transactional(readOnly = true)
    Mapping mappingForm(UUID questionPublicId, UUID optionPublicId, UUID publicId) {
        var question = questions.findByPublicId(questionPublicId).orElseThrow(EditorError::missing);
        var option = option(question, optionPublicId);
        if (publicId == null) {
            return new Mapping(null, null, false, null);
        }
        var mapping = mapping(option, publicId);
        var tag = tags.findByCodeIn(List.of(mapping.tagKey().key())).getFirst();
        return new Mapping(tag.publicId(), mapping.weight(), false, mappingRevision(mapping));
    }

    @Transactional
    void saveMapping(UUID questionPublicId, UUID optionPublicId, UUID publicId, Mapping form) {
        var definition = lockDefinition();
        var question = lockQuestion(questionPublicId);
        var option = option(question, optionPublicId);
        var current = publicId == null ? null : mapping(option, publicId);
        if (current != null) {
            requireRevision(form.revision(), mappingRevision(current));
        }
        // Geographic choices use destination targets.
        if (question.isRegionChoice()) {
            throw new EditorError("region");
        }
        if (form.remove() && current != null) {
            option.removeMapping(current);
            syncDefinition(definition);
            return;
        }
        var key = tagKey(selectedTag(form.tagId()));
        if (option.mappings().stream().anyMatch(other -> other != current && other.tagKey().equals(key))) {
            throw new EditorError("duplicateKey");
        }
        if (current == null) {
            option.addMapping(key, form.weight());
        } else {
            current.update(key, form.weight());
        }
        syncDefinition(definition);
    }

    @Transactional(readOnly = true)
    DeletePreview optionDeletePreview(UUID questionPublicId, UUID optionPublicId, TourLanguage language) {
        var question = questions.findByPublicId(questionPublicId).orElseThrow(EditorError::missing);
        var current = option(question, optionPublicId);
        return new DeletePreview(current.label(language), optionDeleteRevision(question, current));
    }

    @Transactional
    void deleteOption(UUID questionPublicId, UUID optionPublicId, String submittedRevision) {
        var definition = lockDefinition();
        var question = lockQuestion(questionPublicId);
        var current = option(question, optionPublicId);
        requireRevision(submittedRevision, optionDeleteRevision(question, current));
        question.removeOption(current);
        syncDefinition(definition);
    }

    @Transactional(readOnly = true)
    DeletePreview questionDeletePreview(UUID publicId, TourLanguage language) {
        var question = questions.findByPublicId(publicId).orElseThrow(EditorError::missing);
        return new DeletePreview(question.prompt(language), questionDeleteRevision(question));
    }

    @Transactional
    void deleteQuestion(UUID publicId, String submittedRevision) {
        var definition = lockDefinition();
        var question = lockQuestion(publicId);
        requireRevision(submittedRevision, questionDeleteRevision(question));
        questions.delete(question);
        syncDefinition(definition);
    }

    @Transactional(readOnly = true)
    DefinitionDeletePreview definitionDeletePreview() {
        var def = definition();
        var all = editorQuestions();
        return new DefinitionDeletePreview(!all.isEmpty(), definitionRevision(def, all));
    }

    @Transactional
    void deleteDefinition(String submittedRevision) {
        var definition = lockDefinition();
        var all = editorQuestions();
        requireRevision(submittedRevision, definitionRevision(definition, all));
        if (all.isEmpty()) {
            throw new EditorError("stale");
        }
        questions.deleteAll(all);
        questions.flush();
        definition.markUnavailable();
        definition.bumpRevision();
    }

    @Transactional
    void reopenDefinition(String submittedRevision) {
        var definition = lockDefinition();
        var all = editorQuestions();
        requireRevision(submittedRevision, definitionRevision(definition, all));
        var active = all.stream().filter(QuestionnaireQuestion::active).toList();
        if (!isDefinitionValid(active)) {
            throw new EditorError("cannotReopen");
        }
        definition.markAvailable();
        definition.bumpRevision();
    }

    Weight weightForm(UUID tagPublicId) {
        return weightForm(selectedTag(tagPublicId));
    }

    private Weight weightForm(Tag tag) {
        var weight = weights.findById(tagKey(tag)).map(QuestionnaireScoringWeight::weight).orElse(null);
        return new Weight(weight, revision(tag.id(), decimal(weight)));
    }

    @Transactional
    void saveWeight(UUID tagPublicId, Weight form) {
        // The tag exists even when the scoring weight has never been configured.
        var tag = tags.findForUpdateByPublicId(tagPublicId).orElseThrow(EditorError::missing);
        requireRevision(form.revision(), weightForm(tag).revision());
        weights.save(new QuestionnaireScoringWeight(tagKey(tag), form.weight()));
    }

    private Tag selectedTag(UUID publicId) {
        if (publicId == null) {
            throw new EditorError("tag");
        }
        return tags.findByPublicId(publicId).orElseThrow(() -> new EditorError("tag"));
    }

    private QuestionnaireDefinition lockDefinition() {
        return definitions.findForUpdateById(QuestionnaireDefinition.SINGLETON_ID)
                .orElseThrow(EditorError::missing);
    }

    private void syncDefinition(QuestionnaireDefinition definition) {
        questions.flush();
        if (!isDefinitionValid(questions())) {
            definition.markUnavailable();
        }
        definition.bumpRevision();
    }

    private QuestionnaireQuestion lockQuestion(UUID publicId) {
        return questions.findForUpdateByPublicId(publicId).orElseThrow(EditorError::missing);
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

    record DefinitionStatus(boolean available, boolean validToReopen, int activeQuestionCount, String revision) {
    }

    record DeletePreview(String title, String revision) {
    }

    record DefinitionDeletePreview(boolean canDelete, String revision) {
    }
}
