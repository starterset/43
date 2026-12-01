package am.mghon._43.inquiry;

import jakarta.persistence.*;
import org.hibernate.annotations.Immutable;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;
import tools.jackson.databind.json.JsonMapper;

import java.time.Instant;
import java.util.UUID;

@Entity
@Immutable
@Table(name = "inquiry")
@SecondaryTable(name = "inquiry_contact", pkJoinColumns = @PrimaryKeyJoinColumn(name = "inquiry_id"))
@SecondaryTable(name = "inquiry_consent", pkJoinColumns = @PrimaryKeyJoinColumn(name = "inquiry_id"))
@SecondaryTable(name = "inquiry_snapshot", pkJoinColumns = @PrimaryKeyJoinColumn(name = "inquiry_id"))
class Inquiry {
    @Id
    private long id;
    @Column(name = "submission_uuid")
    private UUID submissionUuid;
    @Column(name = "traveler_name")
    private String travelerName;
    @Enumerated(EnumType.STRING)
    @Column(table = "inquiry_contact", name = "method")
    private ContactMethod contactMethod;
    @Column(table = "inquiry_contact", name = "contact_value")
    private String contactValue;
    @Column(table = "inquiry_consent", name = "consented_at")
    private Instant consentedAt;
    @Column(table = "inquiry_consent", name = "notice_version")
    private int noticeVersion;
    @Column(table = "inquiry_snapshot", name = "schema_version")
    private int schemaVersion;
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(table = "inquiry_snapshot", name = "payload")
    private String snapshotJson;

    protected Inquiry() {
    }

    InquiryService.Detail detail(JsonMapper json) {
        if (schemaVersion != InquirySnapshot.SCHEMA_VERSION) {
            throw new IllegalStateException("Unsupported Inquiry Snapshot version " + schemaVersion);
        }
        return new InquiryService.Detail(id, travelerName, contactMethod, contactValue, consentedAt,
                noticeVersion, json.readValue(snapshotJson, InquirySnapshot.class));
    }
}
