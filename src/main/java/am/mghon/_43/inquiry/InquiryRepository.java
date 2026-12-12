package am.mghon._43.inquiry;

import org.springframework.data.repository.Repository;

public interface InquiryRepository extends Repository<Inquiry, Long> {
    Inquiry saveAndFlush(Inquiry inquiry);

    boolean existsByTourTemplateId(long tourTemplateId);

    boolean existsByServiceId(long serviceId);
}
