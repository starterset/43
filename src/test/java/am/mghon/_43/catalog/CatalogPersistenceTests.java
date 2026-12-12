package am.mghon._43.catalog;

import jakarta.persistence.EntityManager;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.annotation.Transactional;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import java.sql.DriverManager;
import java.sql.SQLException;
import java.util.Set;

import static am.mghon._43.catalog.CatalogFixtures.rate;
import static am.mghon._43.catalog.CatalogFixtures.translation;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest(properties = {
        "inquiry.retention.cron=-",
        "inquiry.notifications.scheduled=false"
})
@Testcontainers
@Transactional
class CatalogPersistenceTests {
    @Container
    static final PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:17-alpine");
    @Autowired
    Flyway flyway;
    @Autowired
    TourTemplateRepository templates;
    @Autowired
    TagRepository tags;
    @Autowired
    SeasonalRateRepository rates;
    @Autowired
    TourOptionRepository options;
    @Autowired
    TourTranslationRepository translations;
    @Autowired
    EntityManager entityManager;

    @DynamicPropertySource
    static void databaseProperties(DynamicPropertyRegistry properties) {
        properties.add("spring.datasource.url", postgres::getJdbcUrl);
        properties.add("spring.datasource.username", postgres::getUsername);
        properties.add("spring.datasource.password", postgres::getPassword);
    }

    private static void assertSqlState(String expected, Runnable insert) {
        assertThatThrownBy(insert::run).rootCause().isInstanceOfSatisfying(SQLException.class,
                error -> assertThat(error.getSQLState()).isEqualTo(expected));
    }

    @Test
    void shouldMigrateAnEmptyDatabaseAndRoundTripCatalogFixtures() {
        flyway.validate();
        assertThat(templates.count()).isZero();
        var fixtures = CatalogFixtures.persist(templates, translations, rates, tags);
        entityManager.flush();
        entityManager.clear();

        var template = templates.findById(fixtures.gap().id()).orElseThrow();
        assertThat(template.pace()).isEqualTo(TourPace.MODERATE);
        assertThat(template.tags()).extracting(Tag::code).containsExactly("hiking");
        assertThat(template.suitableMonths()).containsExactlyInAnyOrder(5, 6);
        assertThat(rates.findAll()).hasSize(6).allSatisfy(rate ->
                assertThat(rate.amountAmd()).isEqualTo(150_000L));
        assertThat(translations.findAll()).hasSize(7)
                .extracting(TourTranslation::status)
                .contains(TranslationStatus.DRAFT, TranslationStatus.PUBLISHED, TranslationStatus.WITHDRAWN);
    }

    @Test
    void shouldUpgradeTourThenServiceCopyWithoutChangingLevelBKeysOrDeltas() throws Exception {
        var setup = Flyway.configure()
                .dataSource(postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword())
                .schemas("rich_text_upgrade");
        setup.target("22").load().migrate();

        try (var connection = DriverManager.getConnection(
                postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword());
             var statement = connection.createStatement()) {
            statement.execute("SET search_path TO rich_text_upgrade");
            statement.execute("INSERT INTO tour_template (id, pace) OVERRIDING SYSTEM VALUE VALUES (500, 'RELAXED')");
            statement.execute("""
                    INSERT INTO tour_translation
                        (tour_template_id, language, status, title, summary, whom_it_suits, signature_experience, itinerary)
                    VALUES (500, 'EN', 'PUBLISHED', 'A & B', '<b>Literal</b>', 'Travelers', 'A & B',
                            E' Forest trail\\r\\nForest trail\\r\\n\\r\\nDay 2: [[picnic|Soup & bread]]')
                    """);
            statement.execute("""
                    INSERT INTO tour_option
                        (tour_template_id, option_key, kind, activity_key, label_hy, label_en, label_ru, delta_amd)
                    VALUES (500, 'village-walk', 'SUBSTITUTION', 'forest-trail', 'Գյուղ', 'Village walk', 'Деревня', -15000)
                    """);
            statement.execute("INSERT INTO service_template (id, service_key, display_order) VALUES (500, 'visa', 0)");
            statement.execute("""
                    INSERT INTO service_translation
                        (service_template_id, language, status, title, summary, description, call_to_action)
                    VALUES (500, 'EN', 'PUBLISHED', 'Visa', 'A & B', E'<b>First</b>\\r\\nSecond\\n\\nThird', '<Call>'),
                           (500, 'HY', 'DRAFT', 'Վիզա', NULL, ' ', NULL)
                    """);

            setup.target("23").load().migrate();
            try (var row = statement.executeQuery("SELECT * FROM tour_translation WHERE tour_template_id = 500")) {
                assertThat(row.next()).isTrue();
                assertThat(row.getString("title")).isEqualTo("A & B");
                assertThat(row.getString("summary")).isEqualTo("<p>&lt;b&gt;Literal&lt;/b&gt;</p>");
                assertThat(row.getString("whom_it_suits")).isEqualTo("<p>Travelers</p>");
                assertThat(row.getString("signature_experience")).isEqualTo("<p>A &amp; B</p>");
                assertThat(TourItinerary.activities(row.getString("itinerary")))
                        .containsEntry("forest-trail", "Forest trail").containsEntry("picnic", "Soup & bread");
            }
            try (var row = statement.executeQuery("SELECT call_to_action FROM service_translation WHERE language = 'EN'")) {
                assertThat(row.next()).isTrue();
                assertThat(row.getString(1)).isEqualTo("<Call>");
            }

            setup.target("24").load().migrate();
            try (var row = statement.executeQuery("SELECT * FROM service_translation WHERE language = 'EN'")) {
                assertThat(row.next()).isTrue();
                assertThat(row.getString("summary")).isEqualTo("<p>A &amp; B</p>");
                assertThat(row.getString("description")).isEqualTo("<p>&lt;b&gt;First&lt;/b&gt;<br>Second</p><p>Third</p>");
                assertThat(row.getString("call_to_action")).isEqualTo("<p>&lt;Call&gt;</p>");
            }
            try (var row = statement.executeQuery("SELECT * FROM service_translation WHERE language = 'HY'")) {
                assertThat(row.next()).isTrue();
                assertThat(row.getString("summary")).isNull();
                assertThat(row.getString("description")).isEmpty();
                assertThat(row.getString("call_to_action")).isNull();
            }
            try (var row = statement.executeQuery("SELECT * FROM tour_option WHERE tour_template_id = 500")) {
                assertThat(row.next()).isTrue();
                assertThat(row.getString("option_key")).isEqualTo("village-walk");
                assertThat(row.getString("activity_key")).isEqualTo("forest-trail");
                assertThat(row.getLong("delta_amd")).isEqualTo(-15000L);
            }
        }
    }

    @Test
    void shouldRejectRatesSharingAnInclusiveBoundaryForOneTemplate() {
        var template = newTemplate();
        rates.saveAndFlush(rate(template, 1, 15));
        assertSqlState("23P01", () -> rates.saveAndFlush(rate(template, 15, 31)));
    }

    @Test
    void shouldAcceptAdjacentRatesForOneTemplate() {
        var template = newTemplate();
        rates.saveAndFlush(rate(template, 1, 15));
        rates.saveAndFlush(rate(template, 16, 31));
        assertThat(rates.count()).isEqualTo(2);
    }

    @Test
    void shouldAcceptIdenticalRangesOnDifferentTemplates() {
        rates.saveAndFlush(rate(newTemplate(), 1, 1));
        rates.saveAndFlush(rate(newTemplate(), 1, 1));
        assertThat(rates.count()).isEqualTo(2);
    }

    @Test
    void shouldMigrateAndRoundTripLocalizedOptionsWithTemplateScopedKeys() {
        assertThat(flyway.info().applied()).anySatisfy(migration ->
                assertThat(migration.getVersion().getVersion()).isEqualTo("8"));
        var template = newTemplate();
        var other = newTemplate();
        var substitution = new TourOption.Values(TourOption.Kind.SUBSTITUTION, "summit-picnic",
                "Լճի էքսկուրսիա", "Lake excursion", "Экскурсия к озеру", -7002L);
        var extra = new TourOption.Values(TourOption.Kind.EXTRA, null,
                "Լճի էքսկուրսիա", "Lake excursion", "Экскурсия к озеру", 7002L);
        var saved = options.saveAndFlush(new TourOption(template, "lake-excursion", substitution));
        options.saveAndFlush(new TourOption(other, "lake-excursion", extra));
        entityManager.clear();

        assertThat(options.findByTemplateIdAndId(other.id(), saved.id())).isEmpty();
        assertThat(options.findAllByTemplateIdOrderById(template.id())).singleElement().satisfies(option -> {
            assertThat(option.optionKey()).isEqualTo("lake-excursion");
            assertThat(option.values()).isEqualTo(substitution);
            assertThat(option.label(TourLanguage.HY)).isEqualTo(substitution.hy());
            assertThat(option.label(TourLanguage.EN)).isEqualTo(substitution.en());
            assertThat(option.label(TourLanguage.RU)).isEqualTo(substitution.ru());
        });
        assertThat(options.findAllByTemplateIdOrderById(other.id())).singleElement()
                .extracting(TourOption::values).isEqualTo(extra);
        assertSqlState("23505", () -> options.saveAndFlush(new TourOption(template, "lake-excursion", extra)));
    }

    @Test
    void shouldRejectRateStartingAfterItsEnd() {
        var template = newTemplate();
        assertSqlState("23514", () -> rates.saveAndFlush(rate(template, 2, 1)));
    }

    @Test
    void shouldAllowOnlyOneTranslationPerTemplateAndLanguage() {
        var template = newTemplate();
        translations.saveAndFlush(translation(template, TourLanguage.EN, TranslationStatus.DRAFT, "First"));
        translations.saveAndFlush(translation(template, TourLanguage.HY, TranslationStatus.DRAFT, "Առաջին"));
        translations.saveAndFlush(translation(newTemplate(), TourLanguage.EN, TranslationStatus.DRAFT, "Second"));
        assertSqlState("23505", () -> translations.saveAndFlush(
                translation(template, TourLanguage.EN, TranslationStatus.PUBLISHED, "Duplicate")));
    }

    private TourTemplate newTemplate() {
        return templates.save(new TourTemplate(TourPace.RELAXED, Set.of(), Set.of()));
    }
}
