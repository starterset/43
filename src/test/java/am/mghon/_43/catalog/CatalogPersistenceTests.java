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
