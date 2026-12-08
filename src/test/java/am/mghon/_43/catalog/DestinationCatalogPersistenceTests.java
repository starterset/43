package am.mghon._43.catalog;

import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.annotation.Transactional;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import javax.sql.DataSource;
import java.sql.DatabaseMetaData;
import java.sql.SQLException;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import static am.mghon._43.catalog.CatalogFixtures.translation;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest(properties = {
        "spring.flyway.locations=classpath:db/migration,classpath:db/destination-upgrade",
        "inquiry.retention.cron=-",
        "inquiry.notifications.scheduled=false"
})
@Testcontainers
@Transactional
class DestinationCatalogPersistenceTests {
    @Container
    static final PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:17-alpine");
    private static final DestinationNames NAMES = new DestinationNames("Հայաստան", "Armenia", "Армения");
    @Autowired
    RegionRepository regions;
    @Autowired
    CountryRepository countries;
    @Autowired
    TourTemplateRepository templates;
    @Autowired
    TourTranslationRepository translations;
    @Autowired
    CatalogService catalog;
    @Autowired
    EntityManager entities;
    @Autowired
    DataSource dataSource;

    @DynamicPropertySource
    static void databaseProperties(DynamicPropertyRegistry properties) {
        properties.add("spring.datasource.url", postgres::getJdbcUrl);
        properties.add("spring.datasource.username", postgres::getUsername);
        properties.add("spring.datasource.password", postgres::getPassword);
    }

    private static void assertSqlState(String expected, Runnable write) {
        assertThatThrownBy(write::run).rootCause().isInstanceOfSatisfying(SQLException.class,
                error -> assertThat(error.getSQLState()).isEqualTo(expected));
    }

    @Test
    void shouldKeepTourFromBeforeUpgradeUnassignedAndVisibleInAllTours() {
        assertThat(templates.findAll()).singleElement().satisfies(template ->
                assertThat(template.countries()).isEmpty());
        assertThat(catalog.list(Locale.ENGLISH)).extracting(CatalogService.TourCard::title)
                .containsExactly("Legacy tour");
        assertThat(regions.findPublished(TourLanguage.EN)).isEmpty();
    }

    @Test
    void shouldShowEachAssignedBranchOnlyForPublishedTranslationsInTheActiveLanguage() {
        var domestic = region("domestic", 20);
        var outbound = region("outbound", 10);
        var empty = region("empty", 0);
        var armenia = country(domestic, "armenia", 20);
        var georgia = country(domestic, "georgia", 10);
        var italy = country(outbound, "italy", 10);
        country(domestic, "empty", 0);

        var regionalTour = tour(armenia, georgia);
        translations.save(translation(regionalTour, TourLanguage.HY, TranslationStatus.PUBLISHED, "Տուր"));
        translations.save(translation(regionalTour, TourLanguage.EN, TranslationStatus.PUBLISHED, "Regional tour"));
        translations.save(translation(tour(armenia), TourLanguage.EN, TranslationStatus.PUBLISHED, "Second tour"));
        var outboundTour = tour(italy);
        translations.save(translation(outboundTour, TourLanguage.EN, TranslationStatus.PUBLISHED, "Outbound tour"));
        translations.save(translation(outboundTour, TourLanguage.HY, TranslationStatus.DRAFT, "Սևագիր"));
        translations.save(translation(outboundTour, TourLanguage.RU, TranslationStatus.WITHDRAWN, "Тур"));
        entities.flush();
        entities.clear();

        assertThat(templates.findById(regionalTour.id()).orElseThrow().countries())
                .extracting(Country::id).containsExactlyInAnyOrder(armenia.id(), georgia.id());
        assertThat(regions.findPublished(TourLanguage.EN)).extracting(Region::id)
                .containsExactly(outbound.id(), domestic.id());
        assertThat(regions.findPublished(TourLanguage.HY)).extracting(Region::id).containsExactly(domestic.id());
        assertThat(regions.findPublished(TourLanguage.RU)).isEmpty();
        assertThat(countries.findPublished(domestic.id(), TourLanguage.HY)).extracting(Country::id)
                .containsExactly(georgia.id(), armenia.id());
        assertThat(countries.findPublished(outbound.id(), TourLanguage.EN)).extracting(Country::id)
                .containsExactly(italy.id());
        assertThat(countries.findPublished(outbound.id(), TourLanguage.HY)).isEmpty();
        assertThat(countries.findPublished(empty.id(), TourLanguage.EN)).isEmpty();
    }

    @Test
    void shouldRejectDuplicateRegionKeys() {
        region("caucasus", 10);
        assertSqlState("23505", () -> region("caucasus", 20));
    }

    @Test
    void shouldEnforceCountryKeyUniquenessWithinARegion() {
        var first = region("first", 10);
        var second = region("second", 20);
        country(first, "example", 10);
        country(second, "example", 10);
        assertSqlState("23505", () -> country(first, "example", 20));
    }

    @Test
    void shouldRejectBlankLocalizedNames() {
        assertSqlState("23514", () -> regions.saveAndFlush(new Region("blank",
                new DestinationNames(" \t\n", NAMES.en(), NAMES.ru()), 0, null)));
    }

    @Test
    void shouldRoundTripOptionalCoverAndLocalizedNames() {
        var region = regions.saveAndFlush(new Region("caucasus", NAMES, 10,
                new DestinationCover(new byte[]{1, 2, 3}, "image/png", 300, 200)));
        var country = country(region, "armenia", 20);
        entities.clear();

        var saved = regions.findById(region.id()).orElseThrow();
        assertThat(saved.names().in(TourLanguage.RU)).isEqualTo(NAMES.ru());
        assertThat(saved.cover().bytes()).containsExactly(1, 2, 3);
        assertThat(saved.cover().contentType()).isEqualTo("image/png");
        assertThat(saved.cover().width()).isEqualTo(300);
        assertThat(saved.cover().height()).isEqualTo(200);
        assertThat(countries.findById(country.id()).orElseThrow().cover()).isNull();
    }

    @Test
    void shouldRejectOversizedCoverBytes() {
        assertSqlState("23514", () -> regions.saveAndFlush(new Region("oversized", NAMES, 0,
                new DestinationCover(new byte[524_289], "image/png", 300, 200))));
    }

    @Test
    void shouldRejectPartialCoverMetadata() {
        var region = region("caucasus", 10);
        assertSqlState("23514", () -> countries.saveAndFlush(new Country(region, "armenia", NAMES, 0,
                new DestinationCover(new byte[]{1}, "image/jpeg", null, 200))));
    }

    @Test
    void shouldRestrictRegionDeletionWhileCountriesBelongToIt() {
        var region = region("caucasus", 10);
        country(region, "armenia", 10);
        entities.clear();

        regions.deleteById(region.id());
        assertSqlState("23503", regions::flush);
    }

    @Test
    void shouldCascadeAssignmentDeletionFromEitherParent() throws SQLException {
        assertThat(deleteRules("tour_template_country")).containsExactlyInAnyOrderEntriesOf(Map.of(
                "country", DatabaseMetaData.importedKeyCascade,
                "tour_template", DatabaseMetaData.importedKeyCascade));
        var region = region("caucasus", 10);
        var armenia = country(region, "armenia", 10);
        var georgia = country(region, "georgia", 20);
        var tour = tour(armenia, georgia);
        entities.flush();
        entities.clear();

        countries.deleteById(armenia.id());
        entities.flush();
        entities.clear();

        assertThat(templates.findById(tour.id()).orElseThrow().countries())
                .extracting(Country::id).containsExactly(georgia.id());
        templates.deleteById(tour.id());
        entities.flush();
        entities.clear();
        assertThat(countries.findById(georgia.id())).isPresent();
        assertThat(regions.findById(region.id())).isPresent();
    }

    private Map<String, Integer> deleteRules(String table) throws SQLException {
        var rules = new HashMap<String, Integer>();
        try (var connection = dataSource.getConnection();
             var keys = connection.getMetaData().getImportedKeys(null, "public", table)) {
            while (keys.next()) {
                rules.put(keys.getString("PKTABLE_NAME"), keys.getInt("DELETE_RULE"));
            }
        }
        return rules;
    }

    private Region region(String key, int order) {
        return regions.saveAndFlush(new Region(key, NAMES, order, null));
    }

    private Country country(Region region, String key, int order) {
        return countries.saveAndFlush(new Country(region, key, NAMES, order, null));
    }

    private TourTemplate tour(Country... destinations) {
        var template = new TourTemplate(TourPace.RELAXED, Set.of(), Set.of());
        template.assignCountries(Set.of(destinations));
        return templates.save(template);
    }
}
