package am.mghon._43.inquiry;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import tools.jackson.databind.json.JsonMapper;

import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.UUID;

@Repository
class InquiryRepository {
    private final JdbcClient jdbc;
    private final JsonMapper json;

    InquiryRepository(JdbcClient jdbc, JsonMapper json) {
        this.jdbc = jdbc;
        this.json = json;
    }

    Optional<Long> insertInquiry(UUID submissionUuid, String travelerName) {
        return jdbc.sql("""
                INSERT INTO inquiry (submission_uuid, traveler_name) VALUES (?, ?)
                ON CONFLICT (submission_uuid) DO NOTHING
                RETURNING id
                """).params(submissionUuid, travelerName).query(Long.class).optional();
    }

    void completeSubmission(long id, ContactMethod method, String contact, Instant consentedAt,
                            int noticeVersion, InquirySnapshot snapshot) {
        var recordedAt = consentedAt.atOffset(ZoneOffset.UTC);
        jdbc.sql("INSERT INTO inquiry_contact (inquiry_id, method, contact_value) VALUES (?, ?, ?)")
                .params(id, method.name(), contact).update();
        jdbc.sql("INSERT INTO inquiry_consent (inquiry_id, consented_at, notice_version) VALUES (?, ?, ?)")
                .params(id, recordedAt, noticeVersion).update();
        jdbc.sql("INSERT INTO inquiry_snapshot (inquiry_id, schema_version, payload) VALUES (?, ?, CAST(? AS jsonb))")
                .params(id, InquirySnapshot.SCHEMA_VERSION, json.writeValueAsString(snapshot)).update();
    }
}
