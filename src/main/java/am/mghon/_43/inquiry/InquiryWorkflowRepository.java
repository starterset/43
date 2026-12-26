package am.mghon._43.inquiry;

import am.mghon._43.staff.StaffAccount;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface InquiryWorkflowRepository extends Repository<InquiryWorkflow, Long> {
    Optional<InquiryWorkflow> findById(long id);

    Optional<InquiryWorkflow> findByPublicId(UUID publicId);

    @Query("""
            select i from InquiryWorkflow i left join fetch i.assignee
            where i.status in :statuses order by i.id
            """)
    List<InquiryWorkflow> findByStatusInOrderByIdAsc(@Param("statuses") Collection<InquiryStatus> statuses);

    @Query("""
            select count(distinct j.id) as completions,
                   count(distinct case when j.archivedConversion = true or i.id is not null then j.id end) as convertedCompletions,
                   count(distinct case when j.archivedBooking = true or i.status = :booked then j.id end) as bookedCompletions
            from QuestionnaireJourney j
            left join InquiryWorkflow i on i.questionnaireCompletionId = j.opaqueId
            where j.completedAt >= :fromInclusive and j.completedAt < :toExclusive
            """)
    ConversionCounts countCompletions(@Param("fromInclusive") Instant fromInclusive,
                                      @Param("toExclusive") Instant toExclusive,
                                      @Param("booked") InquiryStatus booked);

    @Modifying
    @Query("""
            update QuestionnaireJourney j set j.archivedConversion = true
            where j.archivedConversion = false and exists (
                select i.id from InquiryWorkflow i where i.questionnaireCompletionId = j.opaqueId
                and i.status in :closedStatuses and i.closedAt <= :cutoff)
            """)
    int archiveConversions(@Param("closedStatuses") Collection<InquiryStatus> closedStatuses,
                           @Param("cutoff") Instant cutoff);

    @Modifying(clearAutomatically = true)
    @Query("""
            update InquiryWorkflow i set i.status = :claimed, i.assignee = :staff
            where i.publicId = :publicId and i.status = :queued and i.assignee is null
            """)
    int claim(@Param("publicId") UUID publicId, @Param("queued") InquiryStatus queued,
              @Param("claimed") InquiryStatus claimed, @Param("staff") StaffAccount staff);

    @Modifying(clearAutomatically = true)
    @Query("""
            update InquiryWorkflow i set i.status = :to, i.closedAt = :closedAt
            where i.publicId = :publicId and i.status = :from and i.assignee.id = :staffId and i.closedAt is null
              and exists (select a.id from StaffAccount a where a.id = :staffId and a.enabled = true)
            """)
    int transition(@Param("publicId") UUID publicId, @Param("from") InquiryStatus from, @Param("to") InquiryStatus to,
                   @Param("staffId") long staffId, @Param("closedAt") Instant closedAt);

    @Modifying
    @Query("""
            update QuestionnaireJourney j set j.archivedBooking = true
            where j.archivedBooking = false and exists (
                select i.id from InquiryWorkflow i where i.questionnaireCompletionId = j.opaqueId
                and i.status = :booked and i.closedAt <= :cutoff)
            """)
    int archiveBookings(@Param("booked") InquiryStatus booked, @Param("cutoff") Instant cutoff);

    interface ConversionCounts {
        long getCompletions();

        long getConvertedCompletions();

        long getBookedCompletions();
    }

    @Modifying(clearAutomatically = true)
    @Query("""
            delete from InquiryWorkflow i where i.status in :closedStatuses and i.closedAt <= :cutoff
            """)
    int deleteClosedThrough(@Param("closedStatuses") Collection<InquiryStatus> closedStatuses,
                            @Param("cutoff") Instant cutoff);
}
