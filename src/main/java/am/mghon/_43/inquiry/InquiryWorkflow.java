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

    @Column(name = "traveler_name")
    private String travelerName;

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

    String travelerName() {
        return travelerName;
    }

    InquiryStatus status() {
        return status;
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
