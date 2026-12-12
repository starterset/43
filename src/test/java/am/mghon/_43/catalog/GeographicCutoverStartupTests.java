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

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@Testcontainers
class GeographicCutoverStartupTests {
    @Container
    static final PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:17-alpine");

    @Test
    void shouldFailFastWithLaterMigrationsPendingAndCutOverThroughLatestOnceReconciledAtV17() throws Exception {
        String dbUrl = createLegacyV16Database("staged_upgrade_db");

        // Once V19+ exists, GeographicCutoverMigrationStrategy refuses to defer V18 and boot on a V17 schema.
        assertThatThrownBy(() -> {
            try (var ignored = startApp(dbUrl)) {
                // Expected to fail during Flyway cutover.
            }
        }).hasRootCauseMessage("ERROR: Unresolved legacy region mappings block geographic matching cutover\n"
                + "  Where: PL/pgSQL function inline_code_block line 45 at RAISE");

        // Stage at V17, reconcile mappings (marking italy-legacy broad), and confirm V18 still blocks until tour country is assigned.
        Flyway.configure()
                .dataSource(dbUrl, postgres.getUsername(), postgres.getPassword())
                .locations("classpath:db/migration")
                .target("17")
                .load()
                .migrate();
        try (var conn = DriverManager.getConnection(dbUrl, postgres.getUsername(), postgres.getPassword());
             var stmt = conn.createStatement()) {
            stmt.execute("""
                    INSERT INTO region (region_key, name_hy, name_en, name_ru, display_order)
                    VALUES ('caucasus', 'Կովկաս', 'Caucasus', 'Кавказ', 20);
                    INSERT INTO country (region_id, country_key, name_hy, name_en, name_ru, display_order)
                    SELECT id, 'armenia', 'Հայաստան', 'Armenia', 'Армения', 10
                    FROM region WHERE region_key = 'caucasus';
                    INSERT INTO subregion (country_id, subregion_key, name_hy, name_en, name_ru, display_order)
                    SELECT id, 'lori', 'Լոռի', 'Lori', 'Лори', 10
                    FROM country WHERE country_key = 'armenia';
                    INSERT INTO subregion (country_id, subregion_key, name_hy, name_en, name_ru, display_order)
                    SELECT id, 'tavush', 'Տավուշ', 'Tavush', 'Тавуш', 20
                    FROM country WHERE country_key = 'armenia';
                    UPDATE legacy_region_mapping m
                    SET resolved = true, too_broad = true, target_region_id = NULL, target_country_id = NULL, target_subregion_id = NULL
                    FROM tag t
                    WHERE t.id = m.tag_id AND t.code = 'italy-legacy';
                    UPDATE legacy_region_mapping m
                    SET resolved = true,
                        target_subregion_id = (SELECT id FROM subregion WHERE subregion_key = 'lori')
                    FROM tag t
                    WHERE t.id = m.tag_id AND t.code = 'lori-region';
                    UPDATE legacy_region_mapping m
                    SET resolved = true,
                        target_subregion_id = (SELECT id FROM subregion WHERE subregion_key = 'tavush')
                    FROM tag t
                    WHERE t.id = m.tag_id AND t.code = 'tavush-region';
                    """);
        }

        assertThatThrownBy(() -> {
            try (var ignored = startApp(dbUrl)) {
                // Broad-tag tour still lacks an assigned country.
            }
        }).rootCause().hasMessageContaining("Tours with broad legacy region tags require assigned countries before cutover");

        try (var conn = DriverManager.getConnection(dbUrl, postgres.getUsername(), postgres.getPassword());
             var stmt = conn.createStatement()) {
            stmt.execute("""
                    INSERT INTO tour_template_country (tour_template_id, country_id)
                    SELECT tt.id, c.id
                    FROM tour_template tt, country c
                    WHERE c.country_key = 'italy';
                    """);
        }

        // Once reconciled at V17, starting the app cuts over through V18, V19, and V20 cleanly.
        try (var restarted = startApp(dbUrl)) {
            var flyway = restarted.getBean(Flyway.class);
            assertThat(flyway.info().current().getVersion().isAtLeast("20")).isTrue();
            assertThat(flyway.info().applied()).anySatisfy(info -> {
                assertThat(info.getVersion().getVersion()).isEqualTo("18");
                assertThat(info.getState()).isEqualTo(MigrationState.SUCCESS);
            });
            assertThat(flyway.info().pending()).isEmpty();

            var tx = restarted.getBean(TransactionTemplate.class);
            var tours = restarted.getBean(TourTemplateRepository.class);
            tx.executeWithoutResult(status -> {
                var tour = tours.findAll().getFirst();
                assertThat(tour.countries()).extracting(Country::countryKey).containsExactly("italy");
                assertThat(tour.createdBy()).isNull();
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
            assertThat(flyway.info().current().getVersion().isAtLeast("18")).isTrue();
            assertThat(flyway.info().applied()).anySatisfy(info -> {
                assertThat(info.getVersion().getVersion()).isEqualTo("18");
                assertThat(info.getState()).isEqualTo(MigrationState.SUCCESS);
            });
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
