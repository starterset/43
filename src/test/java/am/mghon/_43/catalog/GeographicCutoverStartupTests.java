package am.mghon._43.catalog;

import am.mghon._43.Application;
import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.MigrationState;
import org.junit.jupiter.api.Test;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import java.sql.DriverManager;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@Testcontainers
class GeographicCutoverStartupTests {
    @Container
    static final PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:17-alpine");

    @Test
    void shouldBootAtStageV17WhenUnresolvedLegacyMappingsExistAndCutOverOnRestartAfterReconciliation() throws Exception {
        String dbUrl = createLegacyV16Database("staged_upgrade_db");

        try (var context = startApp(dbUrl)) {
            var flyway = context.getBean(Flyway.class);
            assertThat(flyway.info().current().getVersion().getVersion()).isEqualTo("17");
            assertThat(flyway.info().current().getState()).isEqualTo(MigrationState.SUCCESS);
            assertThat(flyway.info().pending()).extracting(info -> info.getVersion().getVersion())
                    .containsExactly("18");

            reconcileAllLegacyMappings(context, true);
        }

        // Already at V17 with broad-tag tour missing an assigned country -> still boots at V17.
        try (var staged = startApp(dbUrl)) {
            var flyway = staged.getBean(Flyway.class);
            assertThat(flyway.info().current().getVersion().getVersion()).isEqualTo("17");
            assertThat(flyway.info().current().getState()).isEqualTo(MigrationState.SUCCESS);
            assertThat(flyway.info().pending()).extracting(info -> info.getVersion().getVersion())
                    .containsExactly("18");

            var editor = staged.getBean(DestinationEditorService.class);
            var countries = staged.getBean(CountryRepository.class);
            var tours = staged.getBean(TourTemplateRepository.class);
            var italy = countries.findAll().stream()
                    .filter(country -> "italy".equals(country.countryKey()))
                    .findFirst().orElseThrow();
            var tour = tours.findAll().getFirst();
            var current = editor.assignment(tour.id());
            editor.assign(tour.id(), new DestinationEditorForms.AssignmentForm(
                    Set.of(italy.id()), Set.of(), current.revision()));
        }

        try (var restarted = startApp(dbUrl)) {
            var flyway = restarted.getBean(Flyway.class);
            assertThat(flyway.info().current().getVersion().getVersion()).isEqualTo("18");
            assertThat(flyway.info().pending()).isEmpty();

            var tx = restarted.getBean(TransactionTemplate.class);
            var tours = restarted.getBean(TourTemplateRepository.class);
            tx.executeWithoutResult(status -> {
                var tour = tours.findAll().getFirst();
                assertThat(tour.countries()).extracting(Country::countryKey).containsExactly("italy");
            });
        }
    }

    @Test
    void shouldStillFailStartupWhenTarget18IsExplicitlyRequestedWithUnresolvedMappings() throws Exception {
        String dbUrl = createLegacyV16Database("strict_cutover_db");

        assertThatThrownBy(() -> {
            try (var ignored = startApp(dbUrl, "--spring.flyway.target=18")) {
                // Expected to fail during Flyway cutover.
            }
        }).hasRootCauseMessage("ERROR: Unresolved legacy region mappings block geographic matching cutover\n"
                + "  Where: PL/pgSQL function inline_code_block line 45 at RAISE");
    }

    @Test
    void shouldRunV18ImmediatelyOnFreshEmptyDatabase() throws Exception {
        String dbUrl = createDatabase("fresh_startup_db");

        try (var context = startApp(dbUrl)) {
            var flyway = context.getBean(Flyway.class);
            assertThat(flyway.info().current().getVersion().getVersion()).isEqualTo("18");
            assertThat(flyway.info().pending()).isEmpty();
        }
    }

    private ConfigurableApplicationContext startApp(String dbUrl, String... extraArgs) {
        var args = new ArrayList<String>(List.of(
                "--server.port=0",
                "--spring.datasource.url=" + dbUrl,
                "--spring.datasource.username=" + postgres.getUsername(),
                "--spring.datasource.password=" + postgres.getPassword(),
                "--inquiry.retention.cron=-",
                "--inquiry.notifications.scheduled=false",
                "--inquiry.submission-secret=test-only-key-with-at-least-32-bytes"));
        args.addAll(List.of(extraArgs));
        return new SpringApplicationBuilder(Application.class)
                .web(WebApplicationType.SERVLET)
                .run(args.toArray(String[]::new));
    }

    private void reconcileAllLegacyMappings(ConfigurableApplicationContext context, boolean markItalyBroad) {
        var editor = context.getBean(DestinationEditorService.class);
        var regions = context.getBean(RegionRepository.class);
        var countries = context.getBean(CountryRepository.class);
        var subregions = context.getBean(SubregionRepository.class);

        var italy = countries.findAll().stream()
                .filter(country -> "italy".equals(country.countryKey()))
                .findFirst().orElseThrow();
        var caucasus = regions.saveAndFlush(new Region("caucasus",
                new DestinationNames("Կովկաս", "Caucasus", "Кавказ"), 20, null));
        var armenia = countries.saveAndFlush(new Country(caucasus, "armenia",
                new DestinationNames("Հայաստան", "Armenia", "Армения"), 10, null));
        var lori = subregions.saveAndFlush(new Subregion(armenia, "lori",
                new DestinationNames("Լոռի", "Lori", "Лори"), 10));
        var tavush = subregions.saveAndFlush(new Subregion(armenia, "tavush",
                new DestinationNames("Տավուշ", "Tavush", "Тавуш"), 20));

        for (var row : editor.reconciliation(TourLanguage.EN).rows()) {
            String target = switch (row.tagCode()) {
                case "italy-legacy" -> markItalyBroad ? "broad" : "country:" + italy.id();
                case "lori-region" -> "subregion:" + lori.id();
                case "tavush-region" -> "subregion:" + tavush.id();
                default -> throw new IllegalStateException("Unexpected legacy tag: " + row.tagCode());
            };
            editor.reconcile(row.tagId(), new DestinationEditorForms.ReconciliationForm(target, row.revision()));
        }
    }

    private String createLegacyV16Database(String name) throws Exception {
        String dbUrl = createDatabase(name);
        Flyway.configure()
                .dataSource(dbUrl, postgres.getUsername(), postgres.getPassword())
                .locations("classpath:db/migration")
                .target("16")
                .load()
                .migrate();
        try (var conn = DriverManager.getConnection(dbUrl, postgres.getUsername(), postgres.getPassword());
             var stmt = conn.createStatement()) {
            stmt.execute("""
                    INSERT INTO region (region_key, name_hy, name_en, name_ru, display_order)
                    VALUES ('europe', 'Եվրոպա', 'Europe', 'Европа', 10);
                    INSERT INTO country (region_id, country_key, name_hy, name_en, name_ru, display_order)
                    SELECT id, 'italy', 'Իտալիա', 'Italy', 'Италия', 10
                    FROM region WHERE region_key = 'europe';
                    INSERT INTO tag (code, category, label_hy, label_en, label_ru)
                    VALUES ('italy-legacy', 'REGION', 'Իտալիա', 'Italy', 'Италия');
                    INSERT INTO tour_template (pace)
                    VALUES ('MODERATE');
                    INSERT INTO tour_template_tag (tour_template_id, tag_id)
                    SELECT tt.id, t.id
                    FROM tour_template tt, tag t
                    WHERE t.code = 'italy-legacy' AND t.category = 'REGION';
                    """);
        }
        return dbUrl;
    }

    private String createDatabase(String name) throws Exception {
        try (var conn = DriverManager.getConnection(postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword());
             var stmt = conn.createStatement()) {
            stmt.execute("CREATE DATABASE " + name);
        }
        return postgres.getJdbcUrl().replace("/" + postgres.getDatabaseName(), "/" + name);
    }
}
