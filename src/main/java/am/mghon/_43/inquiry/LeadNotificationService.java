package am.mghon._43.inquiry;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static am.mghon._43.inquiry.LeadNotification.State.*;

@Service
class LeadNotificationService {
    static final Duration LEASE_DURATION = Duration.ofMinutes(1);

    private static final List<Duration> RETRY_DELAYS = List.of(
            Duration.ofMinutes(1), Duration.ofMinutes(5), Duration.ofMinutes(30), Duration.ofHours(2));

    private final LeadNotificationRepository repository;
    private final InquiryWorkflowRepository inquiries;

    LeadNotificationService(LeadNotificationRepository repository, InquiryWorkflowRepository inquiries) {
        this.repository = repository;
        this.inquiries = inquiries;
    }

    @Transactional
    public Optional<Lease> lease(Instant now) {
        return repository.findFirstByStateAndNextAttemptAtLessThanEqualOrderByNextAttemptAtAscInquiryIdAsc(PENDING, now)
                .flatMap(notification -> {
                    long id = notification.inquiryId();
                    UUID token = UUID.randomUUID();
                    int updated = repository.claim(id, PENDING, IN_FLIGHT, now, token, now.plus(LEASE_DURATION));
                    return updated == 1 ? inquiries.findById(id)
                            .map(inquiry -> new Lease(id, inquiry.publicId(), token)) : Optional.empty();
                });
    }

    @Transactional
    public boolean markSent(Lease lease, Instant now) {
        return repository.markSent(lease.inquiryId(), IN_FLIGHT, SENT, lease.token(), now) == 1;
    }

    @Transactional
    public List<Long> recordFailure(Lease lease, Instant now) {
        return repository.findByInquiryIdAndStateAndLeaseTokenAndLeaseExpiresAtGreaterThan(
                        lease.inquiryId(), IN_FLIGHT, lease.token(), now)
                .filter(notification -> recordFailure(notification, now))
                .map(notification -> List.of(notification.inquiryId()))
                .orElseGet(List::of);
    }

    @Transactional
    public List<Long> recoverExpired(Instant now) {
        return repository.findByStateAndLeaseExpiresAtLessThanEqualOrderByInquiryId(IN_FLIGHT, now).stream()
                .filter(notification -> recordFailure(notification, now))
                .map(LeadNotification::inquiryId)
                .toList();
    }

    private boolean recordFailure(LeadNotification notification, Instant now) {
        int attempt = notification.attemptCount();
        boolean terminal = attempt > RETRY_DELAYS.size();
        Instant nextAttempt = terminal ? null : now.plus(RETRY_DELAYS.get(attempt - 1));
        int updated = repository.markFailed(notification.inquiryId(), IN_FLIGHT, notification.leaseToken(),
                notification.leaseExpiresAt(), terminal ? TERMINAL_FAILURE : PENDING, nextAttempt);
        return updated == 1 && terminal;
    }

    record Lease(long inquiryId, UUID inquiryPublicId, UUID token) {
    }
}
