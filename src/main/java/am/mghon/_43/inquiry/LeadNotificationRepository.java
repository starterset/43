package am.mghon._43.inquiry;

import jakarta.persistence.LockModeType;
import jakarta.persistence.QueryHint;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.jpa.repository.QueryHints;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface LeadNotificationRepository extends Repository<LeadNotification, Long> {
    <S extends LeadNotification> S save(S notification);

    // Hibernate interprets -2 as SKIP LOCKED for the due-row selection.
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @QueryHints(@QueryHint(name = "jakarta.persistence.lock.timeout", value = "-2"))
    Optional<LeadNotification> findFirstByStateAndNextAttemptAtLessThanEqualOrderByNextAttemptAtAscInquiryIdAsc(
            LeadNotification.State state, Instant now);

    Optional<LeadNotification> findByInquiryIdAndStateAndLeaseTokenAndLeaseExpiresAtGreaterThan(
            long inquiryId, LeadNotification.State state, UUID token, Instant now);

    List<LeadNotification> findByStateAndLeaseExpiresAtLessThanEqualOrderByInquiryId(
            LeadNotification.State state, Instant now);

    @Modifying
    @Query("""
            update LeadNotification n
            set n.state = :inFlight, n.attemptCount = n.attemptCount + 1, n.nextAttemptAt = null,
                n.leaseToken = :token, n.leaseExpiresAt = :expires
            where n.inquiryId = :id and n.state = :pending and n.nextAttemptAt <= :now
            """)
    int claim(@Param("id") long id, @Param("pending") LeadNotification.State pending,
              @Param("inFlight") LeadNotification.State inFlight, @Param("now") Instant now,
              @Param("token") UUID token, @Param("expires") Instant expires);

    @Modifying
    @Query("""
            update LeadNotification n
            set n.state = :sent, n.leaseToken = null, n.leaseExpiresAt = null
            where n.inquiryId = :id and n.state = :inFlight
                and n.leaseToken = :token and n.leaseExpiresAt > :now
            """)
    int markSent(@Param("id") long id, @Param("inFlight") LeadNotification.State inFlight,
                 @Param("sent") LeadNotification.State sent, @Param("token") UUID token,
                 @Param("now") Instant now);

    @Modifying
    @Query("""
            update LeadNotification n
            set n.state = :state, n.nextAttemptAt = :nextAttempt, n.leaseToken = null, n.leaseExpiresAt = null
            where n.inquiryId = :id and n.state = :inFlight
                and n.leaseToken = :token and n.leaseExpiresAt = :expires
            """)
    int markFailed(@Param("id") long id, @Param("inFlight") LeadNotification.State inFlight,
                   @Param("token") UUID token, @Param("expires") Instant expires,
                   @Param("state") LeadNotification.State state, @Param("nextAttempt") Instant nextAttempt);
}
