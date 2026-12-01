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

public interface InquiryWorkflowRepository extends Repository<InquiryWorkflow, Long> {
    Optional<InquiryWorkflow> findById(long id);

    List<InquiryWorkflow> findByStatusInOrderByIdAsc(Collection<InquiryStatus> statuses);

    @Modifying(clearAutomatically = true)
    @Query("""
            update InquiryWorkflow i set i.status = :claimed, i.assignee = :staff
            where i.id = :id and i.status = :queued and i.assignee is null
            """)
    int claim(@Param("id") long id, @Param("queued") InquiryStatus queued,
              @Param("claimed") InquiryStatus claimed, @Param("staff") StaffAccount staff);

    @Modifying(clearAutomatically = true)
    @Query("""
            update InquiryWorkflow i set i.status = :to, i.closedAt = :closedAt
            where i.id = :id and i.status = :from and i.assignee.id = :staffId and i.closedAt is null
              and exists (select a.id from StaffAccount a where a.id = :staffId and a.enabled = true)
            """)
    int transition(@Param("id") long id, @Param("from") InquiryStatus from, @Param("to") InquiryStatus to,
                   @Param("staffId") long staffId, @Param("closedAt") Instant closedAt);

    @Modifying(clearAutomatically = true)
    @Query("""
            delete from InquiryWorkflow i where i.status in :closedStatuses and i.closedAt <= :cutoff
            """)
    int deleteClosedThrough(@Param("closedStatuses") Collection<InquiryStatus> closedStatuses,
                            @Param("cutoff") Instant cutoff);
}
