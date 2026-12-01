package am.mghon._43.inquiry;

import org.springframework.data.repository.Repository;

import java.util.Optional;
import java.util.UUID;

public interface InquiryDetailsRepository extends Repository<Inquiry, Long> {
    Optional<Inquiry> findById(long id);

    Optional<Inquiry> findBySubmissionUuid(UUID submissionUuid);

    boolean existsBySubmissionUuid(UUID submissionUuid);
}
