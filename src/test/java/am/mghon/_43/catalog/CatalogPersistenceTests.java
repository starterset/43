package am.mghon._43.catalog;

import am.mghon._43.PostgresIntegrationTest;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.annotation.Transactional;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.postgresql.PostgreSQLContainer;

import java.sql.SQLException;
import java.util.Set;

import static am.mghon._43.catalog.CatalogFixtures.languageEdition;
import static am.mghon._43.catalog.CatalogFixtures.rate;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest(properties = {
        "inquiry.retention.cron=-",
        "inquiry.notifications.scheduled=false"
})
@PostgresIntegrationTest
@Transactional
class CatalogPersistenceTests {
    @Container
    static final PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:17-alpine");
    @Autowired
    TourTemplateRepository templates;
    @Autowired
    TagRepository tags;
    @Autowired
    SeasonalRateRepository rates;
    @Autowired
    TourOptionRepository options;
    @Autowired
    TourLanguageEditionRepository translations;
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
    void shouldRoundTripCatalogFixturesFromAnEmptyBaseline() {
        assertThat(templates.count()).isZero();
        var fixtures = CatalogFixtures.persist(templates, translations, rates, tags);
        entityManager.flush();
        entityManager.clear();

        var template = templates.findById(fixtures.gap().id()).orElseThrow();
        assertThat(template.pace()).isEqualTo(TourPace.MODERATE);
        assertThat(template.featured()).isFalse();
        assertThat(template.tags()).extracting(Tag::code).containsExactly("hiking");
        assertThat(template.suitableMonths()).containsExactlyInAnyOrder(5, 6);
        assertThat(rates.findAll()).hasSize(6).allSatisfy(rate ->
                assertThat(rate.amountAmd()).isEqualTo(150_000L));
        assertThat(translations.findAll()).hasSize(7)
                .extracting(TourLanguageEdition::status)
                .contains(LanguageEditionStatus.DRAFT, LanguageEditionStatus.PUBLISHED, LanguageEditionStatus.WITHDRAWN);
    }

    @Test
    void shouldDefaultNewToursToUnfeaturedInBaseline(@Autowired JdbcClient jdbc) {
        long templateId = jdbc.sql("INSERT INTO tour_template (public_id, pace) VALUES (gen_random_uuid(), 'ACTIVE') RETURNING id")
                .query(Long.class).single();

        assertThat(jdbc.sql("SELECT featured FROM tour_template WHERE id = :id")
                .param("id", templateId).query(Boolean.class).single()).isFalse();
        assertSqlState("23502", () -> jdbc.sql("INSERT INTO tour_template (public_id, featured) VALUES (gen_random_uuid(), NULL)").update());
    }

    @Test
    void shouldRoundTripTourHtmlWithExplicitActivityKeysAndPricingDeltas() {
        var template = newTemplate();
        String summary = "<p>&lt;b&gt;Literal&lt;/b&gt;</p>";
        String signature = "<p>A &amp; B</p>";
        String itinerary = "<p>Forest trail</p><p>[[forest-trail|Forest trail]]</p>"
                + "<p>Day 2: [[picnic|Soup &amp; bread]]</p>";
        var copy = translations.save(new TourLanguageEdition(template, TourLanguage.EN, LanguageEditionStatus.PUBLISHED,
                "A & B", summary, "<p>Travelers</p>", signature, itinerary));
        var substitution = new TourOption.Values(TourOption.Kind.SUBSTITUTION, "forest-trail",
                "Գյուղ", "Village walk", "Деревня", -15_000L);
        var savedOption = options.save(new TourOption(template, "village-walk", substitution));
        var optionPublicId = savedOption.publicId();
        assertThat(optionPublicId).isNotNull();
        assertThat(optionPublicId.version()).isEqualTo(4);
        entityManager.flush();
        entityManager.clear();

        var reloadedOption = options.findByTemplateIdAndPublicId(template.id(), optionPublicId).orElseThrow();
        reloadedOption.update(new TourOption.Values(TourOption.Kind.SUBSTITUTION, "forest-trail",
                "Գյուղ", "Village walk updated", "Деревня", -15_000L));
        options.saveAndFlush(reloadedOption);
        entityManager.clear();
        assertThat(options.findByTemplateIdAndPublicId(template.id(), optionPublicId)).isPresent()
                .get().extracting(TourOption::publicId).isEqualTo(optionPublicId);
        // Restore original label for downstream assertions in this test.
        var restored = options.findByTemplateIdAndPublicId(template.id(), optionPublicId).orElseThrow();
        restored.update(substitution);
        options.saveAndFlush(restored);
        entityManager.clear();

        var stored = translations.findById(copy.id()).orElseThrow();
        assertThat(stored.title()).isEqualTo("A & B");
        assertThat(stored.summary()).isEqualTo(summary);
        assertThat(stored.whomItSuits()).isEqualTo("<p>Travelers</p>");
        assertThat(stored.signatureExperience()).isEqualTo(signature);
        assertThat(stored.itinerary()).isEqualTo(itinerary);
        assertThat(TourItinerary.activities(stored.itinerary()))
                .containsOnlyKeys("forest-trail", "picnic")
                .containsEntry("forest-trail", "Forest trail");
        assertThat(options.findAllByTemplateIdOrderById(template.id())).singleElement().satisfies(option -> {
            assertThat(option.optionKey()).isEqualTo("village-walk");
            assertThat(option.values()).isEqualTo(substitution);
        });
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
    void shouldRoundTripLocalizedOptionsWithTemplateScopedKeys() {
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
        translations.saveAndFlush(languageEdition(template, TourLanguage.EN, LanguageEditionStatus.DRAFT, "First"));
        translations.saveAndFlush(languageEdition(template, TourLanguage.HY, LanguageEditionStatus.DRAFT, "Առաջին"));
        translations.saveAndFlush(languageEdition(newTemplate(), TourLanguage.EN, LanguageEditionStatus.DRAFT, "Second"));
        assertSqlState("23505", () -> translations.saveAndFlush(
                languageEdition(template, TourLanguage.EN, LanguageEditionStatus.PUBLISHED, "Duplicate")));
    }

    private TourTemplate newTemplate() {
        return templates.save(new TourTemplate(TourPace.RELAXED, Set.of(), Set.of()));
    }
}
