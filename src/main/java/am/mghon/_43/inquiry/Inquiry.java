package am.mghon._43.inquiry;

import jakarta.persistence.*;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;
import tools.jackson.databind.json.JsonMapper;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "inquiry")
@SecondaryTable(name = "inquiry_contact", pkJoinColumns = @PrimaryKeyJoinColumn(name = "inquiry_id"))
@SecondaryTable(name = "inquiry_consent", pkJoinColumns = @PrimaryKeyJoinColumn(name = "inquiry_id"))
@SecondaryTable(name = "inquiry_snapshot", pkJoinColumns = @PrimaryKeyJoinColumn(name = "inquiry_id"))
public class Inquiry {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @Column(name = "public_id", nullable = false, unique = true, updatable = false)
    private UUID publicId;
    @Column(name = "submission_uuid")
    private UUID submissionUuid;
    @Column(name = "traveler_name")
    private String travelerName;
    @Column(name = "tour_template_id")
    private Long tourTemplateId;
    @Column(name = "service_id")
    private Long serviceId;
    @Column(name = "questionnaire_completion_id")
    private UUID questionnaireCompletionId;
    @Enumerated(EnumType.STRING)
    @Column(table = "inquiry_contact", name = "method")
    private ContactMethod contactMethod;
    @Column(table = "inquiry_contact", name = "contact_value")
    private String contactValue;
    @Column(table = "inquiry_consent", name = "consented_at")
    private Instant consentedAt;
    @Column(table = "inquiry_consent", name = "notice_version")
    private Integer noticeVersion;
    @Column(table = "inquiry_snapshot", name = "schema_version")
    private Integer schemaVersion;
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(table = "inquiry_snapshot", name = "payload")
    private String snapshotJson;

    protected Inquiry() {
    }

    Inquiry(UUID submissionUuid, String travelerName) {
        this.publicId = UUID.randomUUID();
        this.submissionUuid = submissionUuid;
        this.travelerName = travelerName;
    }

    long id() {
        return id;
    }

    public UUID publicId() {
        return publicId;
    }

    void completeSubmission(ContactMethod method, String contact, Instant recordedAt, int noticeVersion,
                            InquirySnapshot snapshot, JsonMapper json) {
        completeSubmission(method, contact, recordedAt, noticeVersion, snapshot, null, json);
    }

    void completeSubmission(ContactMethod method, String contact, Instant recordedAt, int noticeVersion,
                            InquirySnapshot snapshot, UUID completionId, JsonMapper json) {
        if (schemaVersion != null) {
            throw new IllegalStateException("Inquiry already submitted");
        }
        this.contactMethod = method;
        this.contactValue = contact;
        this.consentedAt = recordedAt;
        this.noticeVersion = noticeVersion;
        this.tourTemplateId = snapshot.tour() == null ? null : snapshot.tour().templateId();
        this.serviceId = snapshot.service() == null ? null : snapshot.service().serviceId();
        this.questionnaireCompletionId = completionId;
        this.schemaVersion = InquirySnapshot.SCHEMA_VERSION;
        this.snapshotJson = json.writeValueAsString(snapshot);
    }

    ContactMethod contactMethod() {
        return contactMethod;
    }

    InquiryService.Detail detail(JsonMapper json) {
        var snapshot = InquirySnapshot.decode(schemaVersion, snapshotJson, json);
        return new InquiryService.Detail(publicId, id, travelerName, contactMethod, contactValue, consentedAt,
                noticeVersion, tourTemplateId, serviceId, schemaVersion, snapshot);
    }
}
