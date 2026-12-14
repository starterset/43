package am.mghon._43.questionnaire;

import am.mghon._43.catalog.*;
import am.mghon._43.catalog.TagEditorService.TagLabels;
import org.springframework.core.io.ClassPathResource;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.math.BigDecimal;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

public final class QuestionnaireFixtureLoader {
    private final JsonMapper json;
    private final TransactionTemplate transaction;
    private final QuestionnaireDefinitionRepository definitions;
    private final QuestionnaireQuestionRepository questions;
    private final QuestionnaireService questionnaire;
    private final TagEditorService tagEditor;
    private final TagRepository tags;

    QuestionnaireFixtureLoader(JsonMapper json, PlatformTransactionManager transactions,
                               QuestionnaireDefinitionRepository definitions, QuestionnaireQuestionRepository questions,
                               QuestionnaireService questionnaire, TagEditorService tagEditor, TagRepository tags) {
        this.json = json;
        this.transaction = new TransactionTemplate(transactions);
        this.definitions = definitions;
        this.questions = questions;
        this.questionnaire = questionnaire;
        this.tagEditor = tagEditor;
        this.tags = tags;
    }

    public void load() {
        load(definition());
    }

    void load(Fixture fixture) {
        transaction.executeWithoutResult(status -> {
            lockDefinition();
            persist(fixture);
        });
    }

    public void loadIfEmpty() {
        transaction.executeWithoutResult(status -> {
            lockDefinition();
            if (questions.count() == 0) {
                persist(definition());
            }
        });
    }

    Fixture definition() {
        try (var input = new ClassPathResource("fixtures/questionnaire.json").getInputStream()) {
            return json.readValue(input, Fixture.class);
        } catch (IOException error) {
            throw new UncheckedIOException(error);
        }
    }

    private void lockDefinition() {
        definitions.findForUpdateById(QuestionnaireDefinition.SINGLETON_ID).orElseThrow();
    }

    private void persist(Fixture fixture) {
        Map<String, Tag> resolvedTags = new HashMap<>();
        for (var pace : TourPace.values()) {
            var tag = tags.findByCodeIn(Set.of(pace.tagCode())).getFirst();
            if (tag.category() != TagCategory.PACE) {
                throw new IllegalStateException("Expected a fixed pace tag for " + pace.tagCode());
            }
            resolvedTags.put(tag.code(), tag);
        }
        for (var tag : fixture.tags()) {
            long id = tagEditor.createTag(tag.code(), tag.category(), new TagLabels(tag.hy(), tag.en(), tag.ru()));
            resolvedTags.put(tag.code(), tags.findById(id).orElseThrow());
        }
        for (var question : fixture.questions()) {
            questionnaire.saveQuestion(0, question.form(false, null));
            long questionId = questions.findByKey(question.key()).orElseThrow().id();
            for (var option : question.options()) {
                Tag pace = question.category() == QuestionnaireQuestion.Category.PACE
                        ? resolvedTags.get(option.key()) : null;
                questionnaire.saveOption(questionId, 0, option.form(pace));
                long optionId = questions.findById(questionId).orElseThrow().options().stream()
                        .filter(saved -> saved.key().equals(option.key())).findFirst().orElseThrow().id();
                for (var mapping : option.mappings()) {
                    questionnaire.saveMapping(questionId, optionId, 0, new QuestionnaireEditorForms.Mapping(
                            resolvedTags.get(mapping.tag()).id(), mapping.weight(), false, null));
                }
            }
            var saved = questionnaire.questionForm(questionId);
            questionnaire.saveQuestion(questionId, question.form(question.active(), saved.revision()));
        }
        for (var weight : fixture.weights()) {
            long tagId = resolvedTags.get(weight.tag()).id();
            questionnaire.saveWeight(tagId, new QuestionnaireEditorForms.Weight(
                    weight.weight(), questionnaire.weightForm(tagId).revision()));
        }
        questionnaire.reopenDefinition(questionnaire.editorDefinitionStatus().revision());
    }

    record Fixture(List<FixtureTag> tags, List<FixtureQuestion> questions, List<TagWeight> weights) {
    }

    record FixtureTag(String code, TagCategory category, String hy, String en, String ru) {
    }

    record FixtureQuestion(String key, QuestionnaireQuestion.Category category, QuestionnaireAnswerType answerType,
                           int order, boolean active, boolean required, String hy, String en, String ru,
                           List<FixtureOption> options) {
        QuestionnaireEditorForms.Question form(boolean enabled, String revision) {
            return new QuestionnaireEditorForms.Question(key, category, answerType, order, enabled, required,
                    hy, en, ru, revision);
        }
    }

    record FixtureOption(String key, int order, boolean active, String hy, String en, String ru,
                         List<TagWeight> mappings) {
        QuestionnaireEditorForms.Option form(Tag pace) {
            return new QuestionnaireEditorForms.Option(key, order, active,
                    pace == null ? hy : pace.label(TourLanguage.HY),
                    pace == null ? en : pace.label(TourLanguage.EN),
                    pace == null ? ru : pace.label(TourLanguage.RU), "", null);
        }
    }

    record TagWeight(String tag, BigDecimal weight) {
    }
}
