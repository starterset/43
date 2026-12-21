package am.mghon._43.questionnaire;

import am.mghon._43.PostgresIntegrationTest;
import am.mghon._43.catalog.*;
import jakarta.servlet.http.Cookie;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.postgresql.PostgreSQLContainer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@PostgresIntegrationTest
@AutoConfigureMockMvc
@SpringBootTest(properties = {
        "inquiry.retention.cron=-",
        "inquiry.notifications.scheduled=false",
        "inquiry.submission-secret=test-only-key-with-at-least-32-bytes"
})
class BaselineStartupTests {
    @Container
    static final PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:17-alpine") {
        @Override
        public void stop() {
            boolean contextWasActive = runningContext != null && runningContext.isActive();
            super.stop();
            assertThat(contextWasActive)
                    .as("Spring context should close before PostgreSQL stops")
                    .isFalse();
        }
    };
    private static ConfigurableApplicationContext runningContext;
    @Autowired
    ConfigurableApplicationContext context;
    @Autowired
    MockMvc mvc;
    @Autowired
    Flyway flyway;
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
    JdbcClient jdbc;

    @DynamicPropertySource
    static void databaseProperties(DynamicPropertyRegistry properties) {
        properties.add("spring.datasource.url", postgres::getJdbcUrl);
        properties.add("spring.datasource.username", postgres::getUsername);
        properties.add("spring.datasource.password", postgres::getPassword);
    }

    @Test
    void shouldStartWithAnUnavailableQuestionnaireAndAnEmptyEditorialCatalog() throws Exception {
        runningContext = context;
        flyway.validate();
        assertThat(flyway.info().applied())
                .extracting(migration -> migration.getVersion().getVersion())
                .containsExactly("1", "2");
        assertThat(questions.count()).isZero();
        assertThat(weights.count()).isZero();
        assertThat(templates.count()).isZero();
        assertThat(translations.count()).isZero();
        assertThat(regions.count()).isZero();
        assertThat(countries.count()).isZero();
        assertThat(subregions.count()).isZero();
        assertThat(tags.findAll())
                .allSatisfy(tag -> assertThat(tag.category()).isEqualTo(TagCategory.PACE))
                .extracting(Tag::code).containsExactlyInAnyOrder("relaxed", "moderate", "active");
        assertThat(jdbc.sql("""
                SELECT page_key FROM site_page
                WHERE email IS NULL AND phone IS NULL AND telegram IS NULL AND whatsapp IS NULL
                """).query(String.class).list()).containsExactlyInAnyOrder("about", "contacts");
        assertThat(jdbc.sql("SELECT count(*) FROM site_page_translation").query(Long.class).single()).isZero();
        assertThat(jdbc.sql("SELECT count(*) FROM service_template").query(Long.class).single()).isZero();
        assertThat(jdbc.sql("SELECT count(*) FROM blog_article").query(Long.class).single()).isZero();
        assertThat(service.definition().revision()).isEqualTo(1);
        assertThat(service.definition().available()).isFalse();
        var page = mvc.perform(get("/").cookie(new Cookie("language", "en")))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        assertThat(page).contains("Browse destinations", "Request a callback");
    }
}
