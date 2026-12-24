package am.mghon._43.inquiry;

import am.mghon._43.staff.StaffAccount;
import jakarta.persistence.*;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "inquiry")
class InquiryWorkflow {
    @Id
    private long id;

    @Column(name = "public_id", insertable = false, updatable = false)
    private UUID publicId;

    @Column(name = "questionnaire_completion_id", insertable = false, updatable = false)
    private UUID questionnaireCompletionId;

    @Convert(converter = InquiryStatus.DatabaseConverter.class)
    private InquiryStatus status;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "assigned_staff_id")
    private StaffAccount assignee;

    @Column(name = "closed_at")
    private Instant closedAt;

    protected InquiryWorkflow() {
    }

    long id() {
        return id;
    }

    UUID publicId() {
        return publicId;
    }

    InquiryStatus status() {
        return status;
    }

    String assigneeLogin() {
        return assignee == null ? null : assignee.login();
    }

    boolean unassigned() {
        return assignee == null;
    }

    boolean assignedTo(long staffId) {
        return assignee != null && assignee.id() == staffId;
    }

    Instant closedAt() {
        return closedAt;
    }
}
