package am.mghon._43.questionnaire;

import am.mghon._43.PostgresIntegrationTest;
import am.mghon._43.PublicIdentifierFixtures;
import am.mghon._43.catalog.*;
import am.mghon._43.inquiry.InquiryDetailsRepository;
import am.mghon._43.inquiry.InquiryWorkflowRepository;
import jakarta.servlet.http.Cookie;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.postgresql.PostgreSQLContainer;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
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
    TourLanguageEditionRepository translations;
    @Autowired
    TourTemplateRepository templates;
    @Autowired
    SeasonalRateRepository rates;
    @Autowired
    TourOptionRepository options;
    @Autowired
    QuestionnaireService service;
    @Autowired
    QuestionnaireQuestionRepository questions;
    @Autowired
    QuestionnaireScoringWeightRepository weights;
    @Autowired
    InquiryDetailsRepository inquiries;
    @Autowired
    InquiryWorkflowRepository inquiryWorkflows;
    @Autowired
    PlatformTransactionManager transactionManager;
    @Autowired
    JdbcClient jdbc;

    @DynamicPropertySource
    static void databaseProperties(DynamicPropertyRegistry properties) {
        properties.add("spring.datasource.url", postgres::getJdbcUrl);
        properties.add("spring.datasource.username", postgres::getUsername);
        properties.add("spring.datasource.password", postgres::getPassword);
    }

    private static void assertUuidV4(UUID value) {
        assertThat(value).isNotNull();
        assertThat(value.version()).isEqualTo(4);
        assertThat(value.variant()).isEqualTo(2);
    }

    @Test
    void shouldStartWithOnlyV1SixStructuralRowsAndEmptyEditorialCatalog() throws Exception {
        runningContext = context;
        flyway.validate();
        assertThat(flyway.info().applied())
                .extracting(migration -> migration.getVersion().getVersion())
                .containsExactly("1");
        assertThat(questions.count()).isZero();
        assertThat(weights.count()).isZero();
        assertThat(templates.count()).isZero();
        assertThat(translations.count()).isZero();
        assertThat(regions.count()).isZero();
        assertThat(countries.count()).isZero();
        assertThat(subregions.count()).isZero();

        var paceTags = tags.findAll();
        assertThat(paceTags)
                .hasSize(3)
                .allSatisfy(tag -> {
                    assertThat(tag.category()).isEqualTo(TagCategory.PACE);
                    assertUuidV4(tag.publicId());
                    assertThat(tags.findByPublicId(tag.publicId())).isPresent()
                            .get().extracting(Tag::id).isEqualTo(tag.id());
                })
                .extracting(Tag::code).containsExactlyInAnyOrder("relaxed", "moderate", "active");
        assertThat(paceTags.stream().map(Tag::publicId).distinct().count()).isEqualTo(3);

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

    @Test
    void shouldSupportDeferredBodyMediaReorderingForArticlesServicesAndTours() {
        runningContext = context;
        var tx = new TransactionTemplate(transactionManager);
        String digest = "0".repeat(64);

        long articleId = jdbc.sql("""
                INSERT INTO blog_article (public_id, article_date)
                VALUES (:publicId, :date) RETURNING id
                """).param("publicId", UUID.randomUUID()).param("date", LocalDate.of(2027, 5, 1))
                .query(Long.class).single();
        long serviceId = jdbc.sql("""
                INSERT INTO service_template (public_id, service_key, display_order)
                VALUES (:publicId, :key, 1) RETURNING id
                """).param("publicId", UUID.randomUUID()).param("key", "reorder-service-" + UUID.randomUUID())
                .query(Long.class).single();
        long tourId = jdbc.sql("""
                INSERT INTO tour_template (public_id, pace)
                VALUES (:publicId, 'RELAXED') RETURNING id
                """).param("publicId", UUID.randomUUID()).query(Long.class).single();

        try {
            for (var owner : List.of(
                    new OwnerColumn("blog_article_id", articleId),
                    new OwnerColumn("service_template_id", serviceId),
                    new OwnerColumn("tour_template_id", tourId))) {
                long firstId = jdbc.sql("""
                        INSERT INTO media_image (public_id, %s, role, display_order, upload_byte_count, source_sha256, created_at, modified_at)
                        VALUES (:publicId, :ownerId, 'BODY', 0, 128, :digest, now(), now()) RETURNING id
                        """.formatted(owner.column()))
                        .param("publicId", UUID.randomUUID()).param("ownerId", owner.id()).param("digest", digest)
                        .query(Long.class).single();
                long secondId = jdbc.sql("""
                        INSERT INTO media_image (public_id, %s, role, display_order, upload_byte_count, source_sha256, created_at, modified_at)
                        VALUES (:publicId, :ownerId, 'BODY', 1, 128, :digest, now(), now()) RETURNING id
                        """.formatted(owner.column()))
                        .param("publicId", UUID.randomUUID()).param("ownerId", owner.id()).param("digest", digest)
                        .query(Long.class).single();

                // Swapping display_order in two statements succeeds because the unique constraint is DEFERRABLE INITIALLY DEFERRED.
                tx.executeWithoutResult(_ -> {
                    jdbc.sql("UPDATE media_image SET display_order = 1 WHERE id = :id").param("id", firstId).update();
                    jdbc.sql("UPDATE media_image SET display_order = 0 WHERE id = :id").param("id", secondId).update();
                });

                assertThat(jdbc.sql("""
                        SELECT id FROM media_image WHERE %s = :ownerId AND role = 'BODY' ORDER BY display_order
                        """.formatted(owner.column())).param("ownerId", owner.id()).query(Long.class).list())
                        .containsExactly(secondId, firstId);

                // Committing a duplicate display_order still fails at commit time.
                assertThatThrownBy(() -> tx.executeWithoutResult(_ ->
                        jdbc.sql("UPDATE media_image SET display_order = 0 WHERE id = :id").param("id", firstId).update()))
                        .isInstanceOf(DataIntegrityViolationException.class);
            }
        } finally {
            jdbc.sql("DELETE FROM blog_article WHERE id = :id").param("id", articleId).update();
            jdbc.sql("DELETE FROM service_template WHERE id = :id").param("id", serviceId).update();
            jdbc.sql("DELETE FROM tour_template WHERE id = :id").param("id", tourId).update();
        }
    }

    @Test
    void shouldEnforceNonNullUniqueAndImmutablePublicIdsAcrossEntities() {
        runningContext = context;
        var names = new DestinationNames("Կովկաս", "Caucasus", "Кавказ");
        Region region = null;
        Country country = null;
        Subregion subregion = null;
        Tag tag = null;
        TourTemplate tour = null;
        SeasonalRate rate = null;
        QuestionnaireQuestion savedQuestion = null;
        PublicIdentifierFixtures.Fixture fixture = null;
        try {
            region = regions.saveAndFlush(new Region("uuid-region", names, 1, null));
            assertUuidV4(region.publicId());
            assertThat(regions.findByPublicId(region.publicId())).isPresent()
                    .get().extracting(Region::id).isEqualTo(region.id());

            country = countries.saveAndFlush(new Country(region, "uuid-country", names, 1, null));
            assertUuidV4(country.publicId());
            assertThat(countries.findByPublicId(country.publicId())).isPresent()
                    .get().extracting(Country::id).isEqualTo(country.id());

            subregion = subregions.saveAndFlush(new Subregion(country, "uuid-subregion", names, 1));
            assertUuidV4(subregion.publicId());
            assertThat(subregions.findByPublicId(subregion.publicId())).isPresent()
                    .get().extracting(Subregion::id).isEqualTo(subregion.id());

            tag = tags.saveAndFlush(new Tag("uuid-tag"));
            assertUuidV4(tag.publicId());
            assertThat(tags.findByPublicId(tag.publicId())).isPresent()
                    .get().extracting(Tag::id).isEqualTo(tag.id());

            tour = templates.saveAndFlush(new TourTemplate(TourPace.MODERATE, Set.of(tag), Set.of(5)));
            UUID originalTourPublicId = tour.publicId();
            assertUuidV4(originalTourPublicId);
            tour.assignCountries(Set.of(country));
            templates.saveAndFlush(tour);
            var reloadedTour = templates.findByPublicId(originalTourPublicId).orElseThrow();
            assertThat(reloadedTour.id()).isEqualTo(tour.id());
            assertThat(reloadedTour.publicId()).isEqualTo(originalTourPublicId);

            rate = rates.saveAndFlush(new SeasonalRate(tour, LocalDate.of(2027, 5, 1), LocalDate.of(2027, 5, 10), 100_000L));
            assertUuidV4(rate.publicId());
            assertThat(rates.findByTemplateIdAndPublicId(tour.id(), rate.publicId())).isPresent()
                    .get().extracting(SeasonalRate::id).isEqualTo(rate.id());

            var question = new QuestionnaireQuestion("uuid-question", QuestionnaireQuestion.Category.INTEREST,
                    QuestionnaireAnswerType.SINGLE_CHOICE, 1, true, true, "Հարց", "Question", "Вопрос");
            var option = question.addOption("uuid-option", 1, "Տարբերակ", "Option", "Вариант");
            option.addMapping(new QuestionnaireTagKey(TagCategory.INTEREST, tag.code()), BigDecimal.ONE);
            savedQuestion = questions.saveAndFlush(question);
            var savedOption = savedQuestion.options().getFirst();
            var savedMapping = savedOption.mappings().iterator().next();
            assertUuidV4(savedQuestion.publicId());
            assertUuidV4(savedOption.publicId());
            assertUuidV4(savedMapping.publicId());
            assertThat(questions.findByPublicId(savedQuestion.publicId())).isPresent()
                    .get().extracting(QuestionnaireQuestion::id).isEqualTo(savedQuestion.id());
            assertThat(questions.findOptionByPublicId(savedOption.publicId())).isPresent()
                    .get().extracting(QuestionnaireOption::id).isEqualTo(savedOption.id());
            assertThat(questions.findMappingByPublicId(savedMapping.publicId())).isPresent()
                    .get().extracting(QuestionnaireProfileMapping::id).isEqualTo(savedMapping.id());

            // Fixture helper creates known internal IDs and distinct public UUIDs across all resource types.
            fixture = PublicIdentifierFixtures.seed(jdbc);
            assertThat(fixture.allPublicIds().stream().distinct().count()).isEqualTo(fixture.allPublicIds().size());
            assertThat(fixture.inquiry().publicId()).isNotEqualTo(fixture.inquirySubmissionUuid());
            assertThat(inquiries.findByPublicId(fixture.inquiry().publicId())).isPresent();
            assertThat(inquiryWorkflows.findByPublicId(fixture.inquiry().publicId())).isPresent();
            assertThat(options.findByTemplateIdAndPublicId(fixture.tour().id(), fixture.tourOption().publicId())).isPresent();

            // PostgreSQL enforces NOT NULL and UNIQUE on public_id.
            assertThatThrownBy(() -> jdbc.sql("INSERT INTO tour_template (pace) VALUES ('ACTIVE')").update())
                    .isInstanceOf(DataIntegrityViolationException.class);
            assertThatThrownBy(() -> jdbc.sql("INSERT INTO tour_template (public_id, pace) VALUES (:publicId, 'ACTIVE')")
                    .param("publicId", originalTourPublicId).update())
                    .isInstanceOf(DataIntegrityViolationException.class);
        } finally {
            if (fixture != null) {
                fixture.cleanup(jdbc);
            }
            if (savedQuestion != null) {
                questions.delete(savedQuestion);
            }
            if (rate != null) {
                rates.delete(rate);
            }
            if (tour != null) {
                templates.delete(tour);
            }
            if (tag != null) {
                tags.delete(tag);
            }
            if (subregion != null) {
                subregions.delete(subregion);
            }
            if (country != null) {
                countries.delete(country);
            }
            if (region != null) {
                regions.delete(region);
            }
        }
    }

    private record OwnerColumn(String column, long id) {
    }
}
