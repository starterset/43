package am.mghon._43.questionnaire;

import am.mghon._43.catalog.*;
import am.mghon._43.recommendation.TravelerProfile;
import am.mghon._43.staff.StaffAccountFixtures;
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
import static org.hamcrest.Matchers.containsString;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@Testcontainers
@AutoConfigureMockMvc
@SpringBootTest(properties = {
        "spring.flyway.locations=classpath:db/migration,classpath:db/slice5-upgrade",
        "spring.flyway.target=17",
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
        tx.executeWithoutResult(status -> {
            var assigned = templates.findById(101L).orElseThrow().tags();
            assertThat(assigned).extracting(Tag::id, Tag::code, Tag::category, tag -> tag.label(TourLanguage.EN))
                    .containsExactlyInAnyOrder(
                            tuple(101L, "cultural-heritage", TagCategory.REGION, "Existing region"),
                            tuple(102L, "natural-landscapes", TagCategory.REGION, "Existing region"),
                            tuple(103L, "local-cuisine", TagCategory.REGION, "Existing region"),
                            tuple(104L, "cultural-heritage-1", TagCategory.REGION, "Existing region"),
                            tuple(105L, "standard-budget", TagCategory.BUDGET_BAND, "Existing budget"));
            var first = service.questions().getFirst();
            assertThat(first.options()).extracting(QuestionnaireOption::key)
                    .containsExactly("cultural-heritage", "natural-landscapes", "local-cuisine");
            for (var option : first.options()) {
                assertThat(service.errors(first, new QuestionnaireForm(first.key(), List.of(option.key()), "", "")))
                        .isEmpty();
                assertThat(option.mappings()).singleElement().satisfies(mapping -> {
                    assertThat(mapping.tagKey().category()).isEqualTo(TagCategory.INTEREST);
                    assertThat(weights.findById(mapping.tagKey())).isPresent();
                });
            }
        });

        accounts.save(StaffAccountFixtures.editor());
        var tour101 = templates.findById(101L).orElseThrow();
        translations.save(new TourTranslation(tour101, TourLanguage.EN, TranslationStatus.DRAFT,
                "Legacy Seeded Tour", "Summary", "Travelers", "Experience", "Itinerary"));

        mvc.perform(get("/staff/editor/destinations/reconciliation")
                        .param("lang", "en").with(user("editor").roles("EDITOR")))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("cultural-heritage")))
                .andExpect(content().string(containsString("cultural-heritage-1")))
                .andExpect(content().string(containsString("lori-region")))
                .andExpect(content().string(containsString("tavush-region")))
                .andExpect(content().string(containsString("Legacy Seeded Tour")));

        // Cutover must block while legacy region mappings remain unresolved.
        assertThatThrownBy(() -> upgradeToV18().migrate())
                .isInstanceOf(FlywayException.class)
                .hasMessageContaining("Unresolved legacy region mappings");

        var caucasus = regions.saveAndFlush(new Region("caucasus",
                new DestinationNames("Կովկաս", "Caucasus", "Кавказ"), 10, null));
        var armenia = countries.saveAndFlush(new Country(caucasus, "armenia",
                new DestinationNames("Հայաստան", "Armenia", "Армения"), 10, null));
        var lori = subregions.saveAndFlush(new Subregion(armenia, "lori",
                new DestinationNames("Լոռի", "Lori", "Лори"), 10));
        var tavush = subregions.saveAndFlush(new Subregion(armenia, "tavush",
                new DestinationNames("Տավուշ", "Tavush", "Тавуш"), 20));

        reconcile(101L, "broad");
        reconcile(102L, "subregion:" + tavush.id());
        reconcile(103L, "country:" + armenia.id());
        reconcile(104L, "region:" + caucasus.id());
        reconcile(tagId("lori-region"), "subregion:" + lori.id());
        reconcile(tagId("tavush-region"), "subregion:" + tavush.id());

        // Cutover must still block while broad-tag tour 101 has no assigned countries.
        assertThatThrownBy(() -> upgradeToV18().migrate())
                .isInstanceOf(FlywayException.class)
                .hasMessageContaining("Tours with broad legacy region tags require assigned countries");

        String assignPath = "/staff/editor/tours/101/countries";
        mvc.perform(post(assignPath).param("revision", revision(assignPath))
                        .param("countryIds", Long.toString(armenia.id()))
                        .with(user("editor").roles("EDITOR")).with(csrf()))
                .andExpect(status().is3xxRedirection());

        // All resolved + broad tour assigned country -> V18 succeeds.
        upgradeToV18().migrate();

        tx.executeWithoutResult(status -> {
            var migratedTour = templates.findById(101L).orElseThrow();
            assertThat(migratedTour.countries()).extracting(Country::id).containsExactly(armenia.id());
            assertThat(migratedTour.subregions()).extracting(Subregion::id).containsExactly(tavush.id());
            // Historical tags and legacy mappings remain read-only history.
            assertThat(migratedTour.tags()).extracting(Tag::id)
                    .containsExactlyInAnyOrder(101L, 102L, 103L, 104L, 105L);
            assertThat(legacyMappings.findAll()).hasSize(6);

            var regionQuestion = questions.findByKey("traveler-region").orElseThrow();
            var loriOption = regionQuestion.options().stream()
                    .filter(o -> "lori-region".equals(o.key())).findFirst().orElseThrow();
            var tavushOption = regionQuestion.options().stream()
                    .filter(o -> "tavush-region".equals(o.key())).findFirst().orElseThrow();
            var noPrefOption = regionQuestion.options().stream()
                    .filter(o -> "no-preference".equals(o.key())).findFirst().orElseThrow();

            assertThat(loriOption.active()).isTrue();
            assertThat(loriOption.geographicTarget()).contains(new TravelerProfile.SubregionTarget(lori.id()));
            assertThat(loriOption.mappings()).isNotEmpty();

            assertThat(tavushOption.active()).isTrue();
            assertThat(tavushOption.geographicTarget()).contains(new TravelerProfile.SubregionTarget(tavush.id()));

            assertThat(noPrefOption.active()).isTrue();
            assertThat(noPrefOption.geographicTarget()).isEmpty();
        });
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

    private Flyway upgradeToV18() {
        return Flyway.configure()
                .dataSource(dataSource)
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
