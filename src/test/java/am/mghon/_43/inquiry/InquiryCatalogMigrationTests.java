package am.mghon._43.inquiry;

import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;
import tools.jackson.databind.json.JsonMapper;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@Testcontainers
@SpringBootTest(properties = {
        "spring.flyway.locations=classpath:db/migration,classpath:db/slice3-upgrade",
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

    @Test
    void shouldKeepLegacyInquiryReadableAfterCatalogMigration(@Autowired InquiryDetailsRepository inquiries,
                                                              @Autowired JsonMapper json,
                                                              @Autowired EntityManager entities) {
        var uuid = UUID.fromString("ca131000-0000-4000-8000-000000000001");
        var detail = inquiries.findBySubmissionUuid(uuid).orElseThrow().detail(json);
        assertThat(detail.tourTemplateId()).isNull();
        assertThat(detail.serviceId()).isNull();
        assertThat(detail.snapshot()).isEqualTo(new InquirySnapshot("Armenia", 2, null, null, "2027-05"));
        var stored = entities.createQuery("select i.schemaVersion, i.snapshotJson from Inquiry i where i.id = :id",
                Object[].class).setParameter("id", detail.id()).getSingleResult();
        assertThat(stored[0]).isEqualTo(1);
        assertThat(json.readTree((String) stored[1])).isEqualTo(json.readTree("""
                {"destination":"Armenia","partySize":2,"preferredMonth":"2027-05"}
                """));
    }

    @Test
    void shouldEnforceServiceForeignKeyAndExcludeAnExistingTourLink(@Autowired JdbcClient jdbc) {
        long serviceId = jdbc.sql("""
                INSERT INTO service_template (service_key, display_order) VALUES ('migration-test', 1) RETURNING id
                """).query(Long.class).single();
        long tourId = jdbc.sql("INSERT INTO tour_template (pace) VALUES ('RELAXED') RETURNING id")
                .query(Long.class).single();
        long inquiryId = jdbc.sql("""
                INSERT INTO inquiry (submission_uuid, traveler_name, tour_template_id)
                VALUES (:uuid, 'Tour traveler', :tourId) RETURNING id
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
    void shouldAllowTelegramPhoneWhilePreservingLegacyContactMethodsAndRejectingUnknownOnes(@Autowired JdbcClient jdbc) {
        long legacyTelegramId = jdbc.sql("""
                INSERT INTO inquiry (submission_uuid, traveler_name)
                VALUES (:uuid, 'Legacy Telegram traveler') RETURNING id
                """).param("uuid", UUID.randomUUID()).query(Long.class).single();
        jdbc.sql("""
                INSERT INTO inquiry_contact (inquiry_id, method, contact_value)
                VALUES (:id, 'TELEGRAM', 'legacy_user')
                """).param("id", legacyTelegramId).update();

        long telegramPhoneId = jdbc.sql("""
                INSERT INTO inquiry (submission_uuid, traveler_name)
                VALUES (:uuid, 'Telegram phone traveler') RETURNING id
                """).param("uuid", UUID.randomUUID()).query(Long.class).single();
        jdbc.sql("""
                INSERT INTO inquiry_contact (inquiry_id, method, contact_value)
                VALUES (:id, 'TELEGRAM_PHONE', '+37499123456')
                """).param("id", telegramPhoneId).update();

        assertThat(jdbc.sql("SELECT method FROM inquiry_contact WHERE inquiry_id = :id")
                .param("id", telegramPhoneId).query(String.class).single()).isEqualTo("TELEGRAM_PHONE");

        long invalidMethodId = jdbc.sql("""
                INSERT INTO inquiry (submission_uuid, traveler_name)
                VALUES (:uuid, 'Invalid method traveler') RETURNING id
                """).param("uuid", UUID.randomUUID()).query(Long.class).single();
        assertThatThrownBy(() -> jdbc.sql("""
                INSERT INTO inquiry_contact (inquiry_id, method, contact_value)
                VALUES (:id, 'SMS', '+37499123456')
                """).param("id", invalidMethodId).update())
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("inquiry_contact_method_check");
    }

    @Test
    void shouldDecodeVersionFiveSnapshotsAlongsideLegacyVersionsAndRejectInvalidPayloads(
            @Autowired InquiryDetailsRepository inquiries, @Autowired JsonMapper json, @Autowired JdbcClient jdbc) {
        UUID v5Uuid = UUID.randomUUID();
        long v5Id = jdbc.sql("""
                INSERT INTO inquiry (submission_uuid, traveler_name)
                VALUES (:uuid, 'V5 Traveler') RETURNING id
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
        assertThat(detail.snapshot().destination()).isEqualTo("Armenia");
        assertThat(detail.snapshot().destinationKey()).isEqualTo("country/17");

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
                    .isInstanceOf(IllegalStateException.class)
                    .hasMessage("Inquiry Snapshot version 5 requires a destination and canonical destination key");
        }
    }

}
