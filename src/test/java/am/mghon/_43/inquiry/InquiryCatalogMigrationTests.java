package am.mghon._43.inquiry;

import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;
import tools.jackson.databind.json.JsonMapper;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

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
        assertThat(detail.snapshot()).isEqualTo(new InquirySnapshot("Armenia", 2, null, null, "2027-05"));
        var stored = entities.createQuery("select i.schemaVersion, i.snapshotJson from Inquiry i where i.id = :id",
                Object[].class).setParameter("id", detail.id()).getSingleResult();
        assertThat(stored[0]).isEqualTo(1);
        assertThat(json.readTree((String) stored[1])).isEqualTo(json.readTree("""
                {"destination":"Armenia","partySize":2,"preferredMonth":"2027-05"}
                """));
    }
}
