package am.mghon._43.inquiry;

import am.mghon._43.staff.StaffAccount;
import am.mghon._43.staff.StaffAccountService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.util.List;

@Service
class InquiryHandlingService {
    private final InquiryWorkflowRepository workflow;
    private final InquiryService inquiries;
    private final StaffAccountService staff;
    private final Clock clock;

    InquiryHandlingService(InquiryWorkflowRepository workflow, InquiryService inquiries,
                           StaffAccountService staff, Clock clock) {
        this.workflow = workflow;
        this.inquiries = inquiries;
        this.staff = staff;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    List<QueueEntry> queue(String login) {
        staff.findEnabledAgent(login).orElseThrow(() -> new Rejected(Result.FORBIDDEN));
        return workflow.findByStatusInOrderByIdAsc(List.of(InquiryStatus.QUEUED, InquiryStatus.CLAIMED,
                        InquiryStatus.CONTACTED)).stream()
                .map(row -> new QueueEntry(row.id(), row.travelerName(), row.status())).toList();
    }

    @Transactional(readOnly = true)
    Detail detail(long id, String login) {
        long staffId = staff.findEnabledAgent(login).orElseThrow(() -> new Rejected(Result.FORBIDDEN)).id();
        var row = workflow.findById(id).orElseThrow(() -> new Rejected(Result.MISSING));
        var inquiry = inquiries.detail(id).orElseThrow(() -> new Rejected(Result.MISSING));
        return new Detail(inquiry, row.status(), row.status() == InquiryStatus.QUEUED && row.unassigned(),
                row.assignedTo(staffId) ? row.status().nextStatuses() : List.of());
    }

    @Transactional
    Result claim(long id, String login) {
        StaffAccount actor = staff.lockEnabledAgent(login).orElse(null);
        if (actor != null && workflow.claim(id, InquiryStatus.QUEUED, InquiryStatus.CLAIMED, actor) == 1) {
            return Result.SUCCESS;
        }
        return classify(id, actor, false);
    }

    @Transactional
    Result transition(long id, String login, InquiryStatus from, InquiryStatus to) {
        StaffAccount actor = staff.lockEnabledAgent(login).orElse(null);
        if (actor != null && from.nextStatuses().contains(to)
                && workflow.transition(id, from, to, actor.id(), to.closed() ? clock.instant() : null) == 1) {
            return Result.SUCCESS;
        }
        return classify(id, actor, true);
    }

    private Result classify(long id, StaffAccount actor, boolean requiresAssignee) {
        var row = workflow.findById(id).orElse(null);
        if (row == null) {
            return Result.MISSING;
        }
        if (actor == null || (requiresAssignee && !row.assignedTo(actor.id()))) {
            return Result.FORBIDDEN;
        }
        return Result.CONFLICT;
    }

    enum Result {
        SUCCESS, MISSING, FORBIDDEN, CONFLICT
    }

    record QueueEntry(long id, String travelerName, InquiryStatus status) {
    }

    record Detail(InquiryService.Detail inquiry, InquiryStatus status, boolean claimable,
                  List<InquiryStatus> nextStatuses) {
    }

    static class Rejected extends RuntimeException {
        final Result result;

        Rejected(Result result) {
            this.result = result;
        }
    }
}
