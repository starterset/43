package am.mghon._43.inquiry;

import am.mghon._43.PostgresIntegrationTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.postgresql.PostgreSQLContainer;
import tools.jackson.databind.json.JsonMapper;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@PostgresIntegrationTest
@SpringBootTest(properties = {
        "inquiry.retention.cron=-", "inquiry.notifications.scheduled=false"
})
class InquiryCatalogMigrationTests {
    @Container
    static final PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:17-alpine");

    @DynamicPropertySource
    static void databaseProperties(DynamicPropertyRegistry properties) {
        properties.add("spring.datasource.url", postgres::getJdbcUrl);
        properties.add("spring.datasource.username", postgres::getUsername);
        properties.add("spring.datasource.password", postgres::getPassword);
    }

    @ParameterizedTest
    @ValueSource(ints = {1, 2, 3, 4})
    void shouldRejectSnapshotVersionsBelowFive(int version, @Autowired JdbcClient jdbc) {
        long inquiryId = jdbc.sql("""
                INSERT INTO inquiry (public_id, submission_uuid, traveler_name)
                VALUES (gen_random_uuid(), :uuid, 'Snapshot traveler') RETURNING id
                """).param("uuid", UUID.randomUUID()).query(Long.class).single();

        assertThatThrownBy(() -> jdbc.sql("""
                INSERT INTO inquiry_snapshot (inquiry_id, schema_version, payload)
                VALUES (:id, :version, CAST(:payload AS jsonb))
                """).param("id", inquiryId).param("version", version).param("payload", "{}").update())
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("inquiry_snapshot_schema_version_check");
    }

    @Test
    void shouldEnforceServiceForeignKeyAndExcludeAnExistingTourLink(@Autowired JdbcClient jdbc) {
        long serviceId = jdbc.sql("""
                INSERT INTO service_template (public_id, service_key, display_order) VALUES (gen_random_uuid(), 'migration-test', 1) RETURNING id
                """).query(Long.class).single();
        long tourId = jdbc.sql("INSERT INTO tour_template (public_id, pace) VALUES (gen_random_uuid(), 'RELAXED') RETURNING id")
                .query(Long.class).single();
        long inquiryId = jdbc.sql("""
                INSERT INTO inquiry (public_id, submission_uuid, traveler_name, tour_template_id)
                VALUES (gen_random_uuid(), :uuid, 'Tour traveler', :tourId) RETURNING id
                """).param("uuid", UUID.randomUUID()).param("tourId", tourId).query(Long.class).single();

        assertThatThrownBy(() -> jdbc.sql("UPDATE inquiry SET service_id = :serviceId WHERE id = :id")
                .param("serviceId", serviceId).param("id", inquiryId).update())
                .isInstanceOf(DataIntegrityViolationException.class).hasMessageContaining("inquiry_service_or_tour");
        assertThatThrownBy(() -> jdbc.sql("UPDATE inquiry SET tour_template_id = NULL, service_id = -1 WHERE id = :id")
                .param("id", inquiryId).update()).isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("inquiry_service_id_fkey");
        jdbc.sql("UPDATE inquiry SET tour_template_id = NULL, service_id = :serviceId WHERE id = :id")
                .param("serviceId", serviceId).param("id", inquiryId).update();
        assertThatThrownBy(() -> jdbc.sql("DELETE FROM service_template WHERE id = :id")
                .param("id", serviceId).update()).isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("inquiry_service_id_fkey");
    }

    @Test
    void shouldAcceptBothTelegramContactMethodsAndRejectUnknownOnes(@Autowired JdbcClient jdbc) {
        long telegramUsernameId = jdbc.sql("""
                INSERT INTO inquiry (public_id, submission_uuid, traveler_name)
                VALUES (gen_random_uuid(), :uuid, 'Telegram username traveler') RETURNING id
                """).param("uuid", UUID.randomUUID()).query(Long.class).single();
        jdbc.sql("""
                INSERT INTO inquiry_contact (inquiry_id, method, contact_value)
                VALUES (:id, 'TELEGRAM', 'telegram_user')
                """).param("id", telegramUsernameId).update();

        assertThat(jdbc.sql("SELECT method FROM inquiry_contact WHERE inquiry_id = :id")
                .param("id", telegramUsernameId).query(String.class).single()).isEqualTo("TELEGRAM");

        long telegramPhoneId = jdbc.sql("""
                INSERT INTO inquiry (public_id, submission_uuid, traveler_name)
                VALUES (gen_random_uuid(), :uuid, 'Telegram phone traveler') RETURNING id
                """).param("uuid", UUID.randomUUID()).query(Long.class).single();
        jdbc.sql("""
                INSERT INTO inquiry_contact (inquiry_id, method, contact_value)
                VALUES (:id, 'TELEGRAM_PHONE', '+37499123456')
                """).param("id", telegramPhoneId).update();

        assertThat(jdbc.sql("SELECT method FROM inquiry_contact WHERE inquiry_id = :id")
                .param("id", telegramPhoneId).query(String.class).single()).isEqualTo("TELEGRAM_PHONE");

        long invalidMethodId = jdbc.sql("""
                INSERT INTO inquiry (public_id, submission_uuid, traveler_name)
                VALUES (gen_random_uuid(), :uuid, 'Invalid method traveler') RETURNING id
                """).param("uuid", UUID.randomUUID()).query(Long.class).single();
        assertThatThrownBy(() -> jdbc.sql("""
                INSERT INTO inquiry_contact (inquiry_id, method, contact_value)
                VALUES (:id, 'SMS', '+37499123456')
                """).param("id", invalidMethodId).update())
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("inquiry_contact_method_check");
    }

    @Test
    void shouldReadVersionFiveSnapshotAndRejectInvalidDestinationPayloads(
            @Autowired InquiryDetailsRepository inquiries, @Autowired JsonMapper json, @Autowired JdbcClient jdbc) {
        UUID v5Uuid = UUID.randomUUID();
        long v5Id = jdbc.sql("""
                INSERT INTO inquiry (public_id, submission_uuid, traveler_name)
                VALUES (gen_random_uuid(), :uuid, 'V5 Traveler') RETURNING id
                """).param("uuid", v5Uuid).query(Long.class).single();
        jdbc.sql("""
                INSERT INTO inquiry_snapshot (inquiry_id, schema_version, payload)
                VALUES (:id, 5, CAST(:payload AS jsonb))
                """).param("id", v5Id).param("payload", """
                {"destination":"Armenia","destinationKey":"country/17","partySize":2,"preferredMonth":"2027-05"}
                """).update();
        jdbc.sql("""
                INSERT INTO inquiry_contact (inquiry_id, method, contact_value)
                VALUES (:id, 'EMAIL', 'v5@example.com')
                """).param("id", v5Id).update();
        jdbc.sql("""
                INSERT INTO inquiry_consent (inquiry_id, consented_at, notice_version)
                VALUES (:id, now(), 1)
                """).param("id", v5Id).update();

        var detail = inquiries.findBySubmissionUuid(v5Uuid).orElseThrow().detail(json);
        assertThat(detail.schemaVersion()).isEqualTo(5);
        assertThat(detail.tourTemplateId()).isNull();
        assertThat(detail.serviceId()).isNull();
        assertThat(detail.snapshot())
                .extracting(InquirySnapshot::destination, InquirySnapshot::destinationKey, InquirySnapshot::partySize,
                        InquirySnapshot::startDate, InquirySnapshot::endDate, InquirySnapshot::preferredMonth)
                .containsExactly("Armenia", "country/17", 2, null, null, "2027-05");

        for (String invalidPayload : java.util.List.of(
                """
                        {"destinationKey":"discuss","partySize":2,"preferredMonth":"2027-05"}
                        """,
                """
                        {"destination":"   ","destinationKey":"discuss","partySize":2,"preferredMonth":"2027-05"}
                        """,
                """
                        {"destination":"Armenia","partySize":2,"preferredMonth":"2027-05"}
                        """,
                """
                        {"destination":"Armenia","destinationKey":"Armenia","partySize":2,"preferredMonth":"2027-05"}
                        """,
                """
                        {"destination":"Armenia","destinationKey":"country/0","partySize":2,"preferredMonth":"2027-05"}
                        """,
                """
                        {"destination":"Armenia","destinationKey":"country/abc","partySize":2,"preferredMonth":"2027-05"}
                        """
        )) {
            assertThatThrownBy(() -> InquirySnapshot.decode(5, invalidPayload, json))
                    .hasRootCauseExactlyInstanceOf(IllegalArgumentException.class)
                    .hasRootCauseMessage("Snapshot requires a destination label and canonical destination key");
        }
    }

    @Test
    void shouldRejectServiceSnapshotWithoutPublicId(@Autowired JsonMapper json) {
        String payload = """
                {"destination":"Armenia","destinationKey":"discuss","partySize":2,"preferredMonth":"2027-05",
                 "service":{"serviceId":1,"language":"EN","title":"Service"}}
                """;

        assertThatThrownBy(() -> InquirySnapshot.decode(5, payload, json))
                .hasRootCauseExactlyInstanceOf(IllegalArgumentException.class)
                .hasRootCauseMessage("A service snapshot requires an ID, public ID, language and title");
    }

    @Test
    void shouldRecordNullableIndexedCreatorsWithStaffAccountForeignKeysOnAllEditorialTables(@Autowired JdbcClient jdbc) {
        for (String table : java.util.List.of("tour_template", "region", "country", "subregion",
                "service_template", "blog_article")) {
            assertThat(jdbc.sql("""
                    SELECT count(*) FROM pg_indexes WHERE tablename = :table AND indexname = :index
                    """).param("table", table).param("index", table + "_created_by_idx").query(Long.class).single())
                    .as("index on %s.created_by", table)
                    .isEqualTo(1L);
        }

        long staffId = jdbc.sql("""
                INSERT INTO staff_account (login, password_hash, enabled)
                VALUES ('creator-creator', '{bcrypt}hash', true) RETURNING id
                """).query(Long.class).single();

        // A creator is optional. A staff account used as a creator cannot be deleted.
        long tourId = jdbc.sql("INSERT INTO tour_template (public_id, pace) VALUES (gen_random_uuid(), 'RELAXED') RETURNING id")
                .query(Long.class).single();
        assertThat(jdbc.sql("SELECT created_by FROM tour_template WHERE id = :id").param("id", tourId)
                .query(Long.class).optional()).isEmpty();
        jdbc.sql("UPDATE tour_template SET created_by = :staffId WHERE id = :id")
                .param("staffId", staffId).param("id", tourId).update();

        assertThatThrownBy(() -> jdbc.sql("UPDATE tour_template SET created_by = -1 WHERE id = :id")
                .param("id", tourId).update())
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("tour_template_created_by_fkey");

        long regionId = jdbc.sql("""
                INSERT INTO region (public_id, region_key, name_hy, name_en, name_ru, display_order, created_by)
                VALUES (gen_random_uuid(), 'creator-region', 'Ռ', 'Region', 'Регион', 1, :staffId) RETURNING id
                """).param("staffId", staffId).query(Long.class).single();
        long countryId = jdbc.sql("""
                INSERT INTO country (public_id, region_id, country_key, name_hy, name_en, name_ru, display_order, created_by)
                VALUES (gen_random_uuid(), :regionId, 'creator-country', 'Ե', 'Country', 'Страна', 1, :staffId) RETURNING id
                """).param("regionId", regionId).param("staffId", staffId).query(Long.class).single();
        jdbc.sql("""
                INSERT INTO subregion (public_id, country_id, subregion_key, name_hy, name_en, name_ru, display_order, created_by)
                VALUES (gen_random_uuid(), :countryId, 'creator-subregion', 'Ե', 'Subregion', 'Субрегион', 1, :staffId)
                """).param("countryId", countryId).param("staffId", staffId).update();
        jdbc.sql("""
                INSERT INTO service_template (public_id, service_key, display_order, created_by)
                VALUES (gen_random_uuid(), 'creator-service', 1, :staffId)
                """).param("staffId", staffId).update();
        jdbc.sql("""
                INSERT INTO blog_article (public_id, article_date, created_by)
                VALUES (gen_random_uuid(), DATE '2030-01-01', :staffId)
                """).param("staffId", staffId).update();

        assertThatThrownBy(() -> jdbc.sql("DELETE FROM staff_account WHERE id = :id").param("id", staffId).update())
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void shouldCascadeOwnedEditorialChildrenAndRestrictDependenciesOnDelete(@Autowired JdbcClient jdbc) {
        long regionId = jdbc.sql("""
                INSERT INTO region (public_id, region_key, name_hy, name_en, name_ru, display_order)
                VALUES (gen_random_uuid(), 'delete-region', 'Ռ', 'Region', 'Регион', 1) RETURNING id
                """).query(Long.class).single();
        long countryId = jdbc.sql("""
                INSERT INTO country (public_id, region_id, country_key, name_hy, name_en, name_ru, display_order)
                VALUES (gen_random_uuid(), :regionId, 'delete-country', 'Ե', 'Country', 'Страна', 1) RETURNING id
                """).param("regionId", regionId).query(Long.class).single();
        long subregionId = jdbc.sql("""
                INSERT INTO subregion (public_id, country_id, subregion_key, name_hy, name_en, name_ru, display_order)
                VALUES (gen_random_uuid(), :countryId, 'delete-subregion', 'Ե', 'Subregion', 'Субрегион', 1) RETURNING id
                """).param("countryId", countryId).query(Long.class).single();
        long tagId = jdbc.sql("""
                INSERT INTO tag (public_id, code, category, label_hy, label_en, label_ru)
                VALUES (gen_random_uuid(), 'delete-tag', 'INTEREST', 'Հ', 'Tag', 'Тег') RETURNING id
                """).query(Long.class).single();

        long tourId = jdbc.sql("INSERT INTO tour_template (public_id, pace) VALUES (gen_random_uuid(), 'MODERATE') RETURNING id")
                .query(Long.class).single();
        jdbc.sql("""
                INSERT INTO tour_translation
                    (tour_template_id, language, status, title, summary, whom_it_suits, signature_experience, itinerary)
                VALUES (:tourId, 'EN', 'DRAFT', 'T', 'S', 'W', 'E', 'I')
                """).param("tourId", tourId).update();
        jdbc.sql("""
                INSERT INTO tour_option (public_id, tour_template_id, option_key, kind, label_hy, label_en, label_ru, delta_amd)
                VALUES (gen_random_uuid(), :tourId, 'opt-1', 'EXTRA', 'Հ', 'Option', 'Опция', 1000)
                """).param("tourId", tourId).update();
        jdbc.sql("""
                INSERT INTO seasonal_rate (public_id, tour_template_id, start_date, end_date, amount_amd)
                VALUES (gen_random_uuid(), :tourId, DATE '2027-05-01', DATE '2027-05-10', 100000)
                """).param("tourId", tourId).update();
        jdbc.sql("INSERT INTO tour_template_season (tour_template_id, month_number) VALUES (:tourId, 5)")
                .param("tourId", tourId).update();
        jdbc.sql("INSERT INTO tour_template_tag (tour_template_id, tag_id) VALUES (:tourId, :tagId)")
                .param("tourId", tourId).param("tagId", tagId).update();
        jdbc.sql("INSERT INTO tour_template_country (tour_template_id, country_id) VALUES (:tourId, :countryId)")
                .param("tourId", tourId).param("countryId", countryId).update();
        jdbc.sql("""
                INSERT INTO tour_template_subregion (tour_template_id, country_id, subregion_id)
                VALUES (:tourId, :countryId, :subregionId)
                """).param("tourId", tourId).param("countryId", countryId).param("subregionId", subregionId).update();

        // Removing a country directly while a subregion assignment exists still fails.
        assertThatThrownBy(() -> jdbc.sql("""
                DELETE FROM tour_template_country WHERE tour_template_id = :tourId AND country_id = :countryId
                """).param("tourId", tourId).param("countryId", countryId).update())
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("tour_template_subregion_tour_template_id_country_id_fkey");

        // Assigned tours block country deletion.
        long assignedOnlyCountryId = jdbc.sql("""
                INSERT INTO country (public_id, region_id, country_key, name_hy, name_en, name_ru, display_order)
                VALUES (gen_random_uuid(), :regionId, 'delete-country-assigned', 'Ե', 'Assigned Country', 'Страна 2', 2) RETURNING id
                """).param("regionId", regionId).query(Long.class).single();
        jdbc.sql("INSERT INTO tour_template_country (tour_template_id, country_id) VALUES (:tourId, :countryId)")
                .param("tourId", tourId).param("countryId", assignedOnlyCountryId).update();
        assertThatThrownBy(() -> jdbc.sql("DELETE FROM country WHERE id = :countryId")
                .param("countryId", assignedOnlyCountryId).update())
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("tour_template_country_country_id_fkey");

        // Inquiry FK still blocks tour deletion.
        long inquiryId = jdbc.sql("""
                INSERT INTO inquiry (public_id, submission_uuid, traveler_name, tour_template_id)
                VALUES (gen_random_uuid(), :uuid, 'Blocked tour', :tourId) RETURNING id
                """).param("uuid", UUID.randomUUID()).param("tourId", tourId).query(Long.class).single();
        assertThatThrownBy(() -> jdbc.sql("DELETE FROM tour_template WHERE id = :tourId")
                .param("tourId", tourId).update())
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("inquiry_tour_template_id_fkey");

        // Unlinking the inquiry allows deleting the tour, cascading all owned children while preserving tag & destinations.
        jdbc.sql("DELETE FROM inquiry WHERE id = :id").param("id", inquiryId).update();
        assertThat(jdbc.sql("DELETE FROM tour_template WHERE id = :tourId").param("tourId", tourId).update())
                .isEqualTo(1);
        for (String childTable : java.util.List.of("tour_translation", "tour_option", "seasonal_rate",
                "tour_template_season", "tour_template_tag", "tour_template_country", "tour_template_subregion")) {
            assertThat(jdbc.sql("SELECT count(*) FROM " + childTable + " WHERE tour_template_id = :tourId")
                    .param("tourId", tourId).query(Long.class).single())
                    .as("cascaded rows in %s", childTable).isZero();
        }
        assertThat(jdbc.sql("SELECT count(*) FROM tag WHERE id = :id").param("id", tagId).query(Long.class).single())
                .isEqualTo(1L);
        assertThat(jdbc.sql("SELECT count(*) FROM country WHERE id = :id").param("id", countryId).query(Long.class).single())
                .isEqualTo(1L);

        // Service and blog translations cascade on parent delete.
        long serviceId = jdbc.sql("""
                INSERT INTO service_template (public_id, service_key, display_order) VALUES (gen_random_uuid(), 'delete-service', 1) RETURNING id
                """).query(Long.class).single();
        jdbc.sql("""
                INSERT INTO service_translation (service_template_id, language, status, title)
                VALUES (:id, 'EN', 'DRAFT', 'Service title')
                """).param("id", serviceId).update();
        assertThat(jdbc.sql("DELETE FROM service_template WHERE id = :id").param("id", serviceId).update()).isEqualTo(1);
        assertThat(jdbc.sql("SELECT count(*) FROM service_translation WHERE service_template_id = :id")
                .param("id", serviceId).query(Long.class).single()).isZero();

        long articleId = jdbc.sql("INSERT INTO blog_article (public_id, article_date) VALUES (gen_random_uuid(), DATE '2030-01-01') RETURNING id")
                .query(Long.class).single();
        jdbc.sql("""
                INSERT INTO blog_translation (blog_article_id, language, status, title, summary, body)
                VALUES (:id, 'EN', 'DRAFT', 'Title', 'Summary', 'Body')
                """).param("id", articleId).update();
        assertThat(jdbc.sql("DELETE FROM blog_article WHERE id = :id").param("id", articleId).update()).isEqualTo(1);
        assertThat(jdbc.sql("SELECT count(*) FROM blog_translation WHERE blog_article_id = :id")
                .param("id", articleId).query(Long.class).single()).isZero();
    }

}

