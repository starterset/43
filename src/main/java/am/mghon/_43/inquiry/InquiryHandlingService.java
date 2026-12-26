package am.mghon._43.inquiry;

import am.mghon._43.staff.StaffAccount;
import am.mghon._43.staff.StaffAccountService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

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
        var rows = workflow.findByStatusInOrderByIdAsc(List.of(InquiryStatus.QUEUED, InquiryStatus.CLAIMED,
                InquiryStatus.CONTACTED));
        if (rows.isEmpty()) {
            return List.of();
        }
        var details = inquiries.details(rows.stream().map(InquiryWorkflow::id).toList()).stream()
                .collect(Collectors.toMap(InquiryService.Detail::id, Function.identity()));
        return rows.stream()
                .filter(row -> details.containsKey(row.id()))
                .map(row -> QueueEntry.from(row, details.get(row.id())))
                .toList();
    }

    @Transactional(readOnly = true)
    Detail detail(UUID publicId, String login) {
        long staffId = staff.findEnabledAgent(login).orElseThrow(() -> new Rejected(Result.FORBIDDEN)).id();
        var row = workflow.findByPublicId(publicId).orElseThrow(() -> new Rejected(Result.MISSING));
        var inquiry = inquiries.detail(publicId).orElseThrow(() -> new Rejected(Result.MISSING));
        return new Detail(inquiry, row.status(), row.status() == InquiryStatus.QUEUED && row.unassigned(),
                row.assignedTo(staffId) ? row.status().nextStatuses() : List.of(), row.assigneeLogin());
    }

    @Transactional
    Result claim(UUID publicId, String login) {
        StaffAccount actor = staff.lockEnabledAgent(login).orElse(null);
        if (actor != null && workflow.claim(publicId, InquiryStatus.QUEUED, InquiryStatus.CLAIMED, actor) == 1) {
            return Result.SUCCESS;
        }
        return classify(publicId, actor, false);
    }

    @Transactional
    Result transition(UUID publicId, String login, InquiryStatus from, InquiryStatus to) {
        StaffAccount actor = staff.lockEnabledAgent(login).orElse(null);
        if (actor != null && from.nextStatuses().contains(to)
                && workflow.transition(publicId, from, to, actor.id(), to.closed() ? clock.instant() : null) == 1) {
            return Result.SUCCESS;
        }
        return classify(publicId, actor, true);
    }

    private Result classify(UUID publicId, StaffAccount actor, boolean requiresAssignee) {
        var row = workflow.findByPublicId(publicId).orElse(null);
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

    record QueueEntry(UUID publicId, String trip, int partySize, String startDate, String endDate,
                      String preferredMonth,
                      InquiryStatus status, String assignee, Instant submittedAt) {
        private static QueueEntry from(InquiryWorkflow row, InquiryService.Detail detail) {
            var snapshot = detail.snapshot();
            String trip = snapshot.tour() != null ? snapshot.tour().title() : snapshot.destination();
            if (snapshot.service() != null) {
                trip = snapshot.service().title();
            }
            return new QueueEntry(row.publicId(), trip, snapshot.partySize(), snapshot.startDate(), snapshot.endDate(),
                    snapshot.preferredMonth(), row.status(), row.assigneeLogin(), detail.consentedAt());
        }
    }

    record Detail(InquiryService.Detail inquiry, InquiryStatus status, boolean claimable,
                  List<InquiryStatus> nextStatuses, String assignee) {
    }

    static class Rejected extends RuntimeException {
        final Result result;

        Rejected(Result result) {
            this.result = result;
        }
    }
}
