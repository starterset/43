package am.mghon._43.questionnaire;

import am.mghon._43.PostgresIntegrationTest;
import am.mghon._43.catalog.Tag;
import am.mghon._43.catalog.TagCategory;
import am.mghon._43.catalog.TagRepository;
import am.mghon._43.catalog.TourLanguage;
import jakarta.persistence.EntityManager;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.postgresql.PostgreSQLContainer;

import javax.sql.DataSource;
import java.math.BigDecimal;
import java.sql.SQLException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.UUID;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest(properties = {
        "inquiry.retention.cron=-",
        "inquiry.notifications.scheduled=false"
})
@PostgresIntegrationTest
@Import(QuestionnaireFixtureLoader.class)
@Transactional
class QuestionnairePersistenceTests {
    @Container
    static final PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:17-alpine");
    private static final QuestionnaireTagKey RELAXED = new QuestionnaireTagKey(TagCategory.PACE, "relaxed");
    private static final QuestionnaireTagKey ACTIVE = new QuestionnaireTagKey(TagCategory.PACE, "active");
    private static final Instant START = Instant.parse("2027-05-01T10:00:00Z");
    @Autowired
    QuestionnaireFixtureLoader fixture;
    @Autowired
    Flyway flyway;
    @Autowired
    TagRepository tags;
    @Autowired
    QuestionnaireQuestionRepository questions;
    @Autowired
    QuestionnaireScoringWeightRepository weights;
    @Autowired
    QuestionnaireJourneyRepository journeys;
    @Autowired
    QuestionnaireDefinitionRepository definitions;
    @Autowired
    QuestionnaireService service;
    @Autowired
    DataSource dataSource;
    @Autowired
    EntityManager entities;
    @Autowired
    PlatformTransactionManager transactionManager;

    @DynamicPropertySource
    static void databaseProperties(DynamicPropertyRegistry properties) {
        properties.add("spring.datasource.url", postgres::getJdbcUrl);
        properties.add("spring.datasource.username", postgres::getUsername);
        properties.add("spring.datasource.password", postgres::getPassword);
    }

    private static QuestionnaireQuestion question(String key, int order, boolean active) {
        return new QuestionnaireQuestion(key, QuestionnaireQuestion.Category.PACE,
                QuestionnaireAnswerType.SINGLE_CHOICE, order, active, true, "Տեմպ", "Pace", "Темп");
    }

    private static void assertSqlState(String expected, Runnable write) {
        assertThatThrownBy(write::run).rootCause().isInstanceOfSatisfying(SQLException.class,
                error -> assertThat(error.getSQLState()).isEqualTo(expected));
    }

    @Test
    void shouldLoadAndReopenTheLocalizedFixtureWithBaselinePaceTags() {
        var fixedTags = tags.findAll();
        fixture.load();
        entities.flush();
        entities.clear();

        assertThat(service.definition().available()).isTrue();
        assertThat(tags.findAll()).filteredOn(tag -> tag.category() != TagCategory.PACE).hasSize(10);
        assertThat(tags.findAll()).filteredOn(tag -> tag.category() == TagCategory.PACE)
                .extracting(Tag::id).containsExactlyInAnyOrderElementsOf(fixedTags.stream().map(Tag::id).toList());
        var active = questions.findByActiveTrueOrderByDisplayOrderAscIdAsc();
        assertThat(active.stream().flatMap(question -> question.options().stream())).hasSize(15);
        assertThat(active.stream().flatMap(question -> question.options().stream())
                .flatMap(option -> option.mappings().stream())).hasSize(13);
        assertThat(active.get(4).options()).extracting(QuestionnaireOption::key).containsExactly("no-preference");
        assertThat(active.get(4).options().getFirst().geographicTarget()).isEmpty();
        assertThat(active.get(0).prompt(TourLanguage.HY)).isEqualTo("Ի՞նչ եք սիրում անել ճանապարհորդելիս։");
        assertThat(active.get(0).prompt(TourLanguage.EN)).isEqualTo("What do you enjoy when you travel?");
        assertThat(active.get(0).prompt(TourLanguage.RU)).isEqualTo("Что вам нравится делать в путешествиях?");
        assertThat(weights.count()).isEqualTo(13);
        assertThat(questions.findByActiveTrueOrderByDisplayOrderAscIdAsc())
                .extracting(QuestionnaireQuestion::key)
                .containsExactly("traveler-interests", "traveler-pace", "traveler-budget",
                        "traveler-group", "traveler-region", "traveler-dates");
        assertThat(weights.findById(RELAXED).orElseThrow().weight()).isEqualByComparingTo(BigDecimal.ONE);
    }

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void shouldRollBackFixtureWritesWhenReopeningFailsAndPreserveExistingDefinitionData() {
        var transaction = new TransactionTemplate(transactionManager);
        long draftId = transaction.execute(status -> questions.save(question("existing-draft", 5, false)).id());
        try {
            var definition = fixture.definition();
            var incomplete = new QuestionnaireFixtureLoader.Fixture(
                    definition.tags(), definition.questions().subList(0, 5), definition.weights());

            assertThatThrownBy(() -> fixture.load(incomplete))
                    .isInstanceOf(QuestionnaireService.EditorError.class)
                    .hasMessage("cannotReopen");
            transaction.executeWithoutResult(status -> {
                assertThat(questions.findAll()).singleElement().satisfies(draft -> {
                    assertThat(draft.id()).isEqualTo(draftId);
                    assertThat(draft.key()).isEqualTo("existing-draft");
                    assertThat(draft.active()).isFalse();
                });
                assertThat(entities.createQuery("select count(o) from QuestionnaireOption o", Long.class)
                        .getSingleResult()).isZero();
                assertThat(entities.createQuery("select count(m) from QuestionnaireProfileMapping m", Long.class)
                        .getSingleResult()).isZero();
                assertThat(weights.count()).isZero();
                assertThat(tags.findAll()).extracting(Tag::code)
                        .containsExactlyInAnyOrder("relaxed", "moderate", "active");
                assertThat(service.definition().available()).isFalse();
                assertThat(service.definition().revision()).isEqualTo(1L);
            });
        } finally {
            questions.deleteById(draftId);
        }
    }

    @Test
    void shouldLoadActiveQuestionsAndOptionsInOrderWithLocalizedTextAndMappings() {
        var pace = question("pace", 2, true);
        pace.addOption("no-preference", 2, "Նախապատվություն չկա", "No preference", "Без предпочтений");
        var relaxed = pace.addOption("relaxed", 1, "Հանգիստ", "Relaxed", "Спокойный");
        relaxed.addMapping(RELAXED, BigDecimal.ZERO);
        relaxed.addMapping(ACTIVE, null);
        questions.save(pace);
        questions.save(question("inactive", 0, false));
        questions.save(question("first", 1, true));
        entities.flush();
        entities.clear();

        var active = questions.findByActiveTrueOrderByDisplayOrderAscIdAsc();
        entities.clear();

        assertThat(active).extracting(QuestionnaireQuestion::key).startsWith("first", "pace");
        var stored = active.get(1);
        assertThat(stored.prompt(TourLanguage.HY)).isEqualTo("Տեմպ");
        assertThat(stored.prompt(TourLanguage.EN)).isEqualTo("Pace");
        assertThat(stored.prompt(TourLanguage.RU)).isEqualTo("Темп");
        assertThat(stored.category()).isEqualTo(QuestionnaireQuestion.Category.PACE);
        assertThat(stored.answerType()).isEqualTo(QuestionnaireAnswerType.SINGLE_CHOICE);
        assertThat(stored.required()).isTrue();
        assertThat(stored.options()).extracting(QuestionnaireOption::key).containsExactly("relaxed", "no-preference");
        var option = stored.options().getFirst();
        assertThat(option.label(TourLanguage.HY)).isEqualTo("Հանգիստ");
        assertThat(option.label(TourLanguage.EN)).isEqualTo("Relaxed");
        assertThat(option.label(TourLanguage.RU)).isEqualTo("Спокойный");
        assertThat(option.mappings()).anySatisfy(mapping -> {
            assertThat(mapping.tagKey()).isEqualTo(RELAXED);
            assertThat(mapping.weight()).isEqualByComparingTo(BigDecimal.ZERO);
        }).anySatisfy(mapping -> {
            assertThat(mapping.tagKey()).isEqualTo(ACTIVE);
            assertThat(mapping.weight()).isNull();
        });
        assertThat(stored.options().getLast().mappings()).isEmpty();
        assertThat(questions.findByKey("inactive").orElseThrow().active()).isFalse();
    }

    @Test
    void shouldRetrieveScoringWeightsByCategoryAndKeyAndDistinguishAbsenceFromZero() {
        weights.saveAndFlush(new QuestionnaireScoringWeight(RELAXED, BigDecimal.ZERO));
        entities.clear();

        assertThat(weights.findById(RELAXED).orElseThrow().weight()).isEqualByComparingTo(BigDecimal.ZERO);
        assertThat(weights.findById(new QuestionnaireTagKey(TagCategory.INTEREST, "unweighted"))).isEmpty();
    }

    @Test
    void shouldRejectDuplicateQuestionKeys() {
        questions.saveAndFlush(question("pace", 1, true));
        assertSqlState("23505", () -> questions.saveAndFlush(question("pace", 2, true)));
    }

    @Test
    void shouldRejectDuplicateOptionKeysWithinOneQuestion() {
        var question = question("pace", 1, true);
        question.addOption("relaxed", 1, "Հանգիստ", "Relaxed", "Спокойный");
        question.addOption("relaxed", 2, "Հանգիստ", "Relaxed", "Спокойный");
        assertSqlState("23505", () -> questions.saveAndFlush(question));
    }

    @Test
    void shouldRejectBlankLocalizedPrompts() {
        var question = new QuestionnaireQuestion("pace", QuestionnaireQuestion.Category.PACE,
                QuestionnaireAnswerType.SINGLE_CHOICE, 1, true, true, "Տեմպ", "Pace", " \t\n");
        assertSqlState("23514", () -> questions.saveAndFlush(question));
    }

    @Test
    void shouldRejectNegativeMappingWeights() {
        var question = question("pace", 1, true);
        question.addOption("relaxed", 1, "Հանգիստ", "Relaxed", "Спокойный")
                .addMapping(RELAXED, BigDecimal.ONE.negate());
        assertSqlState("23514", () -> questions.saveAndFlush(question));
    }

    @Test
    void shouldRejectNegativeScoringWeights() {
        assertSqlState("23514", () -> weights.saveAndFlush(
                new QuestionnaireScoringWeight(RELAXED, BigDecimal.ONE.negate())));
    }

    @Test
    void shouldRejectUnknownMappingTagKeys() {
        var question = question("pace", 1, true);
        question.addOption("relaxed", 1, "Հանգիստ", "Relaxed", "Спокойный")
                .addMapping(new QuestionnaireTagKey(TagCategory.PACE, "unknown-pace"), BigDecimal.ONE);
        assertSqlState("23503", () -> questions.saveAndFlush(question));
    }

    @Test
    void shouldRejectScoringKeyInWrongCategory() {
        assertSqlState("23503", () -> weights.saveAndFlush(
                new QuestionnaireScoringWeight(new QuestionnaireTagKey(TagCategory.INTEREST, "relaxed"), BigDecimal.ONE)));
    }

    @Test
    void shouldRejectDuplicateJourneyIdentifiers() {
        var opaqueId = UUID.randomUUID();
        journeys.save(new QuestionnaireJourney(opaqueId, START));
        assertSqlState("23505", () -> {
            journeys.save(new QuestionnaireJourney(opaqueId, START.plusSeconds(1)));
            entities.flush();
        });
    }

    @Test
    void shouldStoreOnlyOpaqueIdentifiersAndMeasurementFields() throws SQLException {
        try (var connection = dataSource.getConnection();
             var columns = connection.getMetaData().getColumns(null, "public", "questionnaire_journey", null)) {
            var columnNames = new ArrayList<String>();
            while (columns.next()) {
                columnNames.add(columns.getString("COLUMN_NAME"));
            }
            assertThat(columnNames).containsExactlyInAnyOrder(
                    "id", "opaque_id", "started_at", "completed_at", "zero_match",
                    "archived_conversion", "archived_booking");
        }
    }

    @Test
    void shouldRecordCompletionWhenTheClockMovesBehindTheStart() {
        var opaqueId = UUID.randomUUID();
        var start = Instant.parse("2099-01-01T00:00:00Z");
        journeys.save(new QuestionnaireJourney(opaqueId, start));

        assertThat(service.recordCompletion(opaqueId, false)).isTrue();
        assertThat(journeys.findByOpaqueId(opaqueId).orElseThrow().completedAt()).isEqualTo(start);
    }

    @Test
    void shouldRejectCompletionBeforeJourneyStart() {
        var opaqueId = UUID.randomUUID();
        journeys.save(new QuestionnaireJourney(opaqueId, START));
        assertSqlState("23514", () -> journeys.complete(opaqueId, START.minusSeconds(1), false));
    }

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void shouldPreserveTheFirstCompletionWhenRequestsRace() throws Exception {
        var tx = new TransactionTemplate(transactionManager);
        var opaqueId = UUID.randomUUID();
        var start = Instant.parse("2020-05-01T10:00:00Z");
        tx.executeWithoutResult(status -> journeys.save(new QuestionnaireJourney(opaqueId, start)));
        try (var executor = Executors.newFixedThreadPool(2)) {
            var started = journeys.findByOpaqueId(opaqueId).orElseThrow();
            assertThat(started.startedAt()).isEqualTo(start);
            assertThat(started.completedAt()).isNull();
            assertThat(started.zeroMatch()).isNull();

            var barrier = new CyclicBarrier(2);
            var first = executor.submit(() -> {
                barrier.await(10, TimeUnit.SECONDS);
                return service.recordCompletion(opaqueId, true);
            });
            var second = executor.submit(() -> {
                barrier.await(10, TimeUnit.SECONDS);
                return service.recordCompletion(opaqueId, false);
            });

            boolean firstWon = first.get(15, TimeUnit.SECONDS);
            assertThat(firstWon).isNotEqualTo(second.get(15, TimeUnit.SECONDS));

            var completed = journeys.findByOpaqueId(opaqueId).orElseThrow();
            assertThat(completed.completedAt()).isAfter(start);
            assertThat(completed.zeroMatch()).isEqualTo(firstWon);
            assertThat(service.recordCompletion(opaqueId, !firstWon)).isFalse();
            assertThat(journeys.findByOpaqueId(opaqueId).orElseThrow().completedAt())
                    .isEqualTo(completed.completedAt());
            assertThat(service.journeyCounts())
                    .isEqualTo(new QuestionnaireService.JourneyCounts(1, 1, firstWon ? 1 : 0));
        } finally {
            tx.executeWithoutResult(status -> entities.remove(journeys.findByOpaqueId(opaqueId).orElseThrow()));
        }
    }

    @Test
    void shouldInstallAnUnavailableSingletonDefinitionAndEnforceConstraints() {
        flyway.validate();
        assertThat(flyway.info().applied()).singleElement().satisfies(migration ->
                assertThat(migration.getVersion().getVersion()).isEqualTo("1"));
        var definition = definitions.findById(QuestionnaireDefinition.SINGLETON_ID).orElseThrow();
        assertThat(definition.available()).isFalse();
        assertThat(definition.revision()).isEqualTo(1L);

        var requiresNew = new TransactionTemplate(transactionManager);
        requiresNew.setPropagationBehavior(TransactionTemplate.PROPAGATION_REQUIRES_NEW);
        assertSqlState("23514", () -> requiresNew.executeWithoutResult(status -> {
            entities.createNativeQuery("INSERT INTO questionnaire_definition (id, available, revision) VALUES (2, true, 1)")
                    .executeUpdate();
            entities.flush();
        }));
        assertSqlState("23514", () -> requiresNew.executeWithoutResult(status -> {
            entities.createNativeQuery("UPDATE questionnaire_definition SET revision = 0 WHERE id = 1")
                    .executeUpdate();
            entities.flush();
        }));
    }

    @Test
    void shouldCascadeDeletesWhilePreservingScoringWeightsAndJourneys() {
        fixture.load();
        long initialRevision = service.definition().revision();
        var opaqueId = UUID.randomUUID();
        journeys.save(new QuestionnaireJourney(opaqueId, START));
        entities.flush();
        long weightCountBefore = weights.count();
        assertThat(weightCountBefore).isGreaterThan(0);

        // Option delete cascades its mappings
        var interests = questions.findByKey("traveler-interests").orElseThrow();
        var option = interests.options().getFirst();
        long optionId = option.id();
        assertThat(option.mappings()).isNotEmpty();
        var optionPreview = service.optionDeletePreview(interests.id(), optionId, TourLanguage.EN);
        service.deleteOption(interests.id(), optionId, optionPreview.revision());
        entities.flush();
        entities.clear();
        assertThat(questions.findByKey("traveler-interests").orElseThrow().options())
                .noneMatch(candidate -> candidate.id() == optionId);
        assertThat(entities.createQuery(
                        "select count(m) from QuestionnaireProfileMapping m where m.option.id = :id", Long.class)
                .setParameter("id", optionId).getSingleResult()).isZero();

        // Question delete cascades its options and mappings and marks definition unavailable (<6 active)
        var pace = questions.findByKey("traveler-pace").orElseThrow();
        long paceId = pace.id();
        var questionPreview = service.questionDeletePreview(paceId, TourLanguage.EN);
        service.deleteQuestion(paceId, questionPreview.revision());
        entities.flush();
        entities.clear();
        assertThat(questions.findByKey("traveler-pace")).isEmpty();
        assertThat(entities.createQuery(
                        "select count(o) from QuestionnaireOption o where o.question.id = :id", Long.class)
                .setParameter("id", paceId).getSingleResult()).isZero();
        var afterQuestionDelete = definitions.findById(QuestionnaireDefinition.SINGLETON_ID).orElseThrow();
        assertThat(afterQuestionDelete.available()).isFalse();
        assertThat(afterQuestionDelete.revision()).isEqualTo(initialRevision + 2);

        // Whole-definition delete clears remaining questions, options, mappings, and targets
        var defPreview = service.definitionDeletePreview();
        assertThat(defPreview.canDelete()).isTrue();
        service.deleteDefinition(defPreview.revision());
        entities.flush();
        entities.clear();
        assertThat(questions.count()).isZero();
        assertThat(entities.createQuery("select count(o) from QuestionnaireOption o", Long.class).getSingleResult())
                .isZero();
        assertThat(entities.createQuery("select count(m) from QuestionnaireProfileMapping m", Long.class).getSingleResult())
                .isZero();
        var afterDefinitionDelete = definitions.findById(QuestionnaireDefinition.SINGLETON_ID).orElseThrow();
        assertThat(afterDefinitionDelete.available()).isFalse();
        assertThat(afterDefinitionDelete.revision()).isEqualTo(initialRevision + 3);

        // Global scoring weights and journeys are preserved
        assertThat(weights.count()).isEqualTo(weightCountBefore);
        assertThat(journeys.findByOpaqueId(opaqueId)).isPresent();
    }
}
