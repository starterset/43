package am.mghon._43.questionnaire;

import am.mghon._43.catalog.*;
import am.mghon._43.staff.StaffAccountRepository;
import jakarta.servlet.http.Cookie;
import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.FlywayException;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import javax.sql.DataSource;
import java.sql.DriverManager;
import java.util.List;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@Testcontainers
@AutoConfigureMockMvc
@SpringBootTest(properties = {
        "inquiry.retention.cron=-",
        "inquiry.notifications.scheduled=false",
        "inquiry.submission-secret=test-only-key-with-at-least-32-bytes"
})
class QuestionnaireSeedMigrationTests {
    private static final Pattern REVISION = Pattern.compile("name=\"revision\" value=\"([a-f0-9]{64})\"");
    @Container
    static final PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:17-alpine");
    @Autowired
    DataSource dataSource;
    @Autowired
    MockMvc mvc;
    @Autowired
    TransactionTemplate tx;
    @Autowired
    StaffAccountRepository accounts;
    @Autowired
    RegionRepository regions;
    @Autowired
    CountryRepository countries;
    @Autowired
    SubregionRepository subregions;
    @Autowired
    TagRepository tags;
    @Autowired
    TourTranslationRepository translations;
    @Autowired
    TourTemplateRepository templates;
    @Autowired
    QuestionnaireService service;
    @Autowired
    QuestionnaireQuestionRepository questions;
    @Autowired
    QuestionnaireScoringWeightRepository weights;
    @Autowired
    LegacyRegionMappingRepository legacyMappings;
    @Autowired
    JdbcClient jdbc;

    @DynamicPropertySource
    static void databaseProperties(DynamicPropertyRegistry properties) {
        properties.add("spring.datasource.url", postgres::getJdbcUrl);
        properties.add("spring.datasource.username", postgres::getUsername);
        properties.add("spring.datasource.password", postgres::getPassword);
    }

    @Test
    void shouldPreserveTagsBlockCutoverWhileUnresolvedAndActivateAfterReconciliation() throws Exception {
        String upgradeUrl = createDatabase("slice5_cutover_db");
        Flyway.configure()
                .dataSource(upgradeUrl, postgres.getUsername(), postgres.getPassword())
                .locations("classpath:db/migration", "classpath:db/slice5-upgrade")
                .target("17")
                .load()
                .migrate();

        try (var conn = DriverManager.getConnection(upgradeUrl, postgres.getUsername(), postgres.getPassword());
             var stmt = conn.createStatement()) {
            var assigned = new java.util.ArrayList<org.assertj.core.groups.Tuple>();
            try (var rs = stmt.executeQuery("""
                    SELECT t.id, t.code, t.category, t.label_en
                    FROM tour_template_tag tt
                    JOIN tag t ON t.id = tt.tag_id
                    WHERE tt.tour_template_id = 101
                    ORDER BY t.id
                    """)) {
                while (rs.next()) {
                    assigned.add(tuple(rs.getLong("id"), rs.getString("code"),
                            TagCategory.valueOf(rs.getString("category")), rs.getString("label_en")));
                }
            }
            assertThat(assigned).containsExactlyInAnyOrder(
                    tuple(101L, "cultural-heritage", TagCategory.REGION, "Existing region"),
                    tuple(102L, "natural-landscapes", TagCategory.REGION, "Existing region"),
                    tuple(103L, "local-cuisine", TagCategory.REGION, "Existing region"),
                    tuple(104L, "cultural-heritage-1", TagCategory.REGION, "Existing region"),
                    tuple(105L, "standard-budget", TagCategory.BUDGET_BAND, "Existing budget"));

            var firstOptions = new java.util.ArrayList<String>();
            try (var rs = stmt.executeQuery("""
                    SELECT o.option_key, pm.category, w.weight
                    FROM questionnaire_question q
                    JOIN questionnaire_option o ON o.question_id = q.id
                    JOIN questionnaire_profile_mapping pm ON pm.option_id = o.id
                    JOIN questionnaire_scoring_weight w ON w.category = pm.category AND w.tag_key = pm.tag_key
                    WHERE q.display_order = (SELECT min(display_order) FROM questionnaire_question)
                    ORDER BY o.display_order
                    """)) {
                while (rs.next()) {
                    firstOptions.add(rs.getString("option_key"));
                    assertThat(rs.getString("category")).isEqualTo("INTEREST");
                    assertThat(rs.getInt("weight")).isNotNull();
                }
            }
            assertThat(firstOptions).containsExactly("cultural-heritage", "natural-landscapes", "local-cuisine");
        }

        // Cutover must block while legacy region mappings remain unresolved.
        assertThatThrownBy(() -> upgradeToV18(upgradeUrl).migrate())
                .isInstanceOf(FlywayException.class)
                .hasMessageContaining("Unresolved legacy region mappings");

        long armeniaId;
        long loriId;
        long tavushId;
        try (var conn = DriverManager.getConnection(upgradeUrl, postgres.getUsername(), postgres.getPassword());
             var stmt = conn.createStatement()) {
            stmt.execute("""
                    INSERT INTO region (region_key, name_hy, name_en, name_ru, display_order)
                    VALUES ('caucasus', 'Կովկաս', 'Caucasus', 'Кавказ', 10);
                    INSERT INTO country (region_id, country_key, name_hy, name_en, name_ru, display_order)
                    SELECT id, 'armenia', 'Հայաստան', 'Armenia', 'Армения', 10 FROM region WHERE region_key = 'caucasus';
                    INSERT INTO subregion (country_id, subregion_key, name_hy, name_en, name_ru, display_order)
                    SELECT id, 'lori', 'Լոռի', 'Lori', 'Лори', 10 FROM country WHERE country_key = 'armenia';
                    INSERT INTO subregion (country_id, subregion_key, name_hy, name_en, name_ru, display_order)
                    SELECT id, 'tavush', 'Տավուշ', 'Tavush', 'Тавуш', 20 FROM country WHERE country_key = 'armenia';
                    """);
            try (var rs = stmt.executeQuery("SELECT id FROM country WHERE country_key = 'armenia'")) {
                rs.next();
                armeniaId = rs.getLong(1);
            }
            try (var rs = stmt.executeQuery("SELECT id FROM subregion WHERE subregion_key = 'lori'")) {
                rs.next();
                loriId = rs.getLong(1);
            }
            try (var rs = stmt.executeQuery("SELECT id FROM subregion WHERE subregion_key = 'tavush'")) {
                rs.next();
                tavushId = rs.getLong(1);
            }
            stmt.execute("""
                    UPDATE legacy_region_mapping SET resolved = true, too_broad = true WHERE tag_id = 101;
                    UPDATE legacy_region_mapping SET resolved = true,
                        target_subregion_id = (SELECT id FROM subregion WHERE subregion_key = 'tavush')
                    WHERE tag_id = 102;
                    UPDATE legacy_region_mapping SET resolved = true,
                        target_country_id = (SELECT id FROM country WHERE country_key = 'armenia')
                    WHERE tag_id = 103;
                    UPDATE legacy_region_mapping SET resolved = true, too_broad = true,
                        target_region_id = (SELECT id FROM region WHERE region_key = 'caucasus')
                    WHERE tag_id = 104;
                    UPDATE legacy_region_mapping m SET resolved = true,
                        target_subregion_id = (SELECT id FROM subregion WHERE subregion_key = 'lori')
                    FROM tag t WHERE t.id = m.tag_id AND t.code = 'lori-region';
                    UPDATE legacy_region_mapping m SET resolved = true,
                        target_subregion_id = (SELECT id FROM subregion WHERE subregion_key = 'tavush')
                    FROM tag t WHERE t.id = m.tag_id AND t.code = 'tavush-region';
                    """);
        }

        // Cutover must still block while broad-tag tour 101 has no assigned countries.
        assertThatThrownBy(() -> upgradeToV18(upgradeUrl).migrate())
                .isInstanceOf(FlywayException.class)
                .hasMessageContaining("Tours with broad legacy region tags require assigned countries");

        try (var conn = DriverManager.getConnection(upgradeUrl, postgres.getUsername(), postgres.getPassword());
             var stmt = conn.createStatement()) {
            stmt.execute("INSERT INTO tour_template_country (tour_template_id, country_id) VALUES (101, " + armeniaId + ")");
        }

        // All resolved + broad tour assigned country -> V18 succeeds, followed cleanly by V19 and V20.
        Flyway.configure()
                .dataSource(upgradeUrl, postgres.getUsername(), postgres.getPassword())
                .locations("classpath:db/migration", "classpath:db/slice5-upgrade")
                .load()
                .migrate();

        try (var conn = DriverManager.getConnection(upgradeUrl, postgres.getUsername(), postgres.getPassword());
             var stmt = conn.createStatement()) {
            var countryIds = new java.util.ArrayList<Long>();
            try (var rs = stmt.executeQuery("SELECT country_id FROM tour_template_country WHERE tour_template_id = 101")) {
                while (rs.next()) {
                    countryIds.add(rs.getLong(1));
                }
            }
            assertThat(countryIds).containsExactly(armeniaId);

            var subregionIds = new java.util.ArrayList<Long>();
            try (var rs = stmt.executeQuery("SELECT subregion_id FROM tour_template_subregion WHERE tour_template_id = 101")) {
                while (rs.next()) {
                    subregionIds.add(rs.getLong(1));
                }
            }
            assertThat(subregionIds).containsExactly(tavushId);

            var tagIds = new java.util.ArrayList<Long>();
            try (var rs = stmt.executeQuery("SELECT tag_id FROM tour_template_tag WHERE tour_template_id = 101")) {
                while (rs.next()) {
                    tagIds.add(rs.getLong(1));
                }
            }
            assertThat(tagIds).containsExactlyInAnyOrder(101L, 102L, 103L, 104L, 105L);

            try (var rs = stmt.executeQuery("SELECT count(*) FROM legacy_region_mapping")) {
                rs.next();
                assertThat(rs.getInt(1)).isEqualTo(6);
            }
            try (var rs = stmt.executeQuery("SELECT created_by FROM tour_template WHERE id = 101")) {
                rs.next();
                assertThat(rs.getObject(1)).isNull();
            }

            try (var rs = stmt.executeQuery("""
                    SELECT o.option_key, o.active, o.target_region_id, o.target_country_id, o.target_subregion_id,
                           (SELECT count(*) FROM questionnaire_profile_mapping pm WHERE pm.option_id = o.id) AS mapping_count
                    FROM questionnaire_option o
                    JOIN questionnaire_question q ON q.id = o.question_id
                    WHERE q.question_key = 'traveler-region'
                    ORDER BY o.option_key
                    """)) {
                int count = 0;
                while (rs.next()) {
                    count++;
                    String key = rs.getString("option_key");
                    assertThat(rs.getBoolean("active")).as(key).isTrue();
                    if ("lori-region".equals(key)) {
                        assertThat(rs.getLong("target_subregion_id")).isEqualTo(loriId);
                        assertThat(rs.getInt("mapping_count")).isPositive();
                    } else if ("tavush-region".equals(key)) {
                        assertThat(rs.getLong("target_subregion_id")).isEqualTo(tavushId);
                    } else if ("no-preference".equals(key)) {
                        assertThat(rs.getObject("target_region_id")).isNull();
                        assertThat(rs.getObject("target_country_id")).isNull();
                        assertThat(rs.getObject("target_subregion_id")).isNull();
                    }
                }
                assertThat(count).isEqualTo(3);
            }
        }
    }

    @Test
    void shouldCleanlyDeactivateUnmappedSeedsOnFreshDbAndResolveSuffixedSeedCodesOnUpgrade() throws Exception {
        // 1. Fresh DB (V1..V18) deactivates unmapped seed region options while leaving no-preference active.
        String freshUrl = createDatabase("fresh_cutover_db");
        Flyway.configure()
                .dataSource(freshUrl, postgres.getUsername(), postgres.getPassword())
                .locations("classpath:db/migration")
                .load()
                .migrate();
        try (var conn = DriverManager.getConnection(freshUrl, postgres.getUsername(), postgres.getPassword());
             var stmt = conn.createStatement();
             var rs = stmt.executeQuery("""
                     SELECT o.option_key, o.active,
                            num_nonnulls(o.target_region_id, o.target_country_id, o.target_subregion_id) AS targets
                     FROM questionnaire_option o
                     JOIN questionnaire_question q ON q.id = o.question_id
                     WHERE q.question_key = 'traveler-region'
                     ORDER BY o.option_key
                     """)) {
            var rows = new java.util.HashMap<String, Boolean>();
            while (rs.next()) {
                assertThat(rs.getInt("targets")).isZero();
                rows.put(rs.getString("option_key"), rs.getBoolean("active"));
            }
            assertThat(rows).containsExactlyInAnyOrderEntriesOf(java.util.Map.of(
                    "lori-region", false,
                    "tavush-region", false,
                    "no-preference", true));
        }

        // 2. Seed code collision on lori-region (existing INTEREST tag -> V7 suffixes lori-region-1 REGION).
        String collisionUrl = createDatabase("collision_cutover_db");
        Flyway.configure()
                .dataSource(collisionUrl, postgres.getUsername(), postgres.getPassword())
                .locations("classpath:db/migration")
                .target("6")
                .load()
                .migrate();
        try (var conn = DriverManager.getConnection(collisionUrl, postgres.getUsername(), postgres.getPassword());
             var stmt = conn.createStatement()) {
            stmt.execute("""
                    INSERT INTO tag (code, category, label_hy, label_en, label_ru)
                    VALUES ('lori-region', 'INTEREST', 'ՀՅ', 'Existing lori interest', 'РУ')
                    """);
        }
        Flyway.configure()
                .dataSource(collisionUrl, postgres.getUsername(), postgres.getPassword())
                .locations("classpath:db/migration")
                .target("17")
                .load()
                .migrate();

        try (var conn = DriverManager.getConnection(collisionUrl, postgres.getUsername(), postgres.getPassword());
             var stmt = conn.createStatement();
             var rs = stmt.executeQuery("""
                     SELECT t.code, pm.tag_key, o.option_key
                     FROM legacy_region_mapping m
                     JOIN tag t ON t.id = m.tag_id
                     JOIN questionnaire_profile_mapping pm ON pm.category = t.category AND pm.tag_key = t.code
                     JOIN questionnaire_option o ON o.id = pm.option_id
                     WHERE o.option_key = 'lori-region'
                     """)) {
            assertThat(rs.next()).isTrue();
            assertThat(rs.getString("code")).isEqualTo("lori-region-1");
            assertThat(rs.getString("tag_key")).isEqualTo("lori-region-1");
        }

        // V18 blocks until lori-region-1 and tavush-region are resolved.
        assertThatThrownBy(() -> Flyway.configure()
                .dataSource(collisionUrl, postgres.getUsername(), postgres.getPassword())
                .locations("classpath:db/migration")
                .target("18")
                .load()
                .migrate())
                .isInstanceOf(FlywayException.class)
                .hasMessageContaining("Unresolved legacy region mappings");

        try (var conn = DriverManager.getConnection(collisionUrl, postgres.getUsername(), postgres.getPassword());
             var stmt = conn.createStatement()) {
            stmt.execute("""
                    INSERT INTO region (region_key, name_hy, name_en, name_ru, display_order)
                    VALUES ('caucasus', 'Կովկաս', 'Caucasus', 'Кавказ', 10);
                    INSERT INTO country (region_id, country_key, name_hy, name_en, name_ru, display_order)
                    SELECT id, 'armenia', 'Հայաստան', 'Armenia', 'Армения', 10 FROM region WHERE region_key = 'caucasus';
                    INSERT INTO subregion (country_id, subregion_key, name_hy, name_en, name_ru, display_order)
                    SELECT id, 'lori', 'Լոռի', 'Lori', 'Лори', 10 FROM country WHERE country_key = 'armenia';
                    INSERT INTO subregion (country_id, subregion_key, name_hy, name_en, name_ru, display_order)
                    SELECT id, 'tavush', 'Տավուշ', 'Tavush', 'Тавуш', 20 FROM country WHERE country_key = 'armenia';
                    UPDATE legacy_region_mapping m
                    SET resolved = true,
                        target_subregion_id = (SELECT id FROM subregion WHERE subregion_key = 'lori')
                    FROM tag t
                    WHERE t.id = m.tag_id AND t.code = 'lori-region-1';
                    UPDATE legacy_region_mapping m
                    SET resolved = true,
                        target_subregion_id = (SELECT id FROM subregion WHERE subregion_key = 'tavush')
                    FROM tag t
                    WHERE t.id = m.tag_id AND t.code = 'tavush-region';
                    """);
        }

        Flyway.configure()
                .dataSource(collisionUrl, postgres.getUsername(), postgres.getPassword())
                .locations("classpath:db/migration")
                .target("18")
                .load()
                .migrate();

        try (var conn = DriverManager.getConnection(collisionUrl, postgres.getUsername(), postgres.getPassword());
             var stmt = conn.createStatement();
             var rs = stmt.executeQuery("""
                     SELECT s.subregion_key
                     FROM questionnaire_option o
                     JOIN questionnaire_question q ON q.id = o.question_id
                     JOIN subregion s ON s.id = o.target_subregion_id
                     WHERE q.question_key = 'traveler-region' AND o.option_key = 'lori-region'
                     """)) {
            assertThat(rs.next()).isTrue();
            assertThat(rs.getString("subregion_key")).isEqualTo("lori");
        }
    }

    private Flyway upgradeToV18(String dbUrl) {
        return Flyway.configure()
                .dataSource(dbUrl, postgres.getUsername(), postgres.getPassword())
                .locations("classpath:db/migration", "classpath:db/slice5-upgrade")
                .target("18")
                .load();
    }

    private long tagId(String code) {
        return tags.findByCodeIn(List.of(code)).stream()
                .filter(tag -> tag.category() == TagCategory.REGION)
                .findFirst().orElseThrow().id();
    }

    private void reconcile(long tagId, String target) throws Exception {
        String html = mvc.perform(get("/staff/editor/destinations/reconciliation")
                        .param("lang", "en").with(user("editor").roles("EDITOR")))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        String postPath = "/staff/editor/destinations/reconciliation/" + tagId;
        var formMatch = Pattern.compile(
                Pattern.quote(postPath) + "(?:\\?[^\"]*)?\".*?name=\"revision\"[^>]*value=\"([a-f0-9]{64})\"",
                Pattern.DOTALL).matcher(html);
        assertThat(formMatch.find()).as("revision for tag %s", tagId).isTrue();
        mvc.perform(post(postPath).param("revision", formMatch.group(1)).param("target", target)
                        .cookie(new Cookie("language", "en"))
                        .with(user("editor").roles("EDITOR")).with(csrf()))
                .andExpect(status().is3xxRedirection());
    }

    private String revision(String path) throws Exception {
        String html = mvc.perform(get(path).param("lang", "en").with(user("editor").roles("EDITOR")))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        var revision = REVISION.matcher(html);
        assertThat(revision.find()).isTrue();
        return revision.group(1);
    }

    private String createDatabase(String name) throws Exception {
        try (var conn = DriverManager.getConnection(postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword());
             var stmt = conn.createStatement()) {
            stmt.execute("CREATE DATABASE " + name);
        }
        return postgres.getJdbcUrl().replace("/" + postgres.getDatabaseName(), "/" + name);
    }
}
