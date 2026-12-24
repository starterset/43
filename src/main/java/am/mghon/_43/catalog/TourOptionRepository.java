package am.mghon._43.catalog;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface TourOptionRepository extends JpaRepository<TourOption, Long> {
    List<TourOption> findAllByTemplateIdOrderById(long templateId);

    Optional<TourOption> findByTemplateIdAndId(long templateId, long id);

    Optional<TourOption> findByPublicId(UUID publicId);

    Optional<TourOption> findByTemplateIdAndPublicId(long templateId, UUID publicId);

    boolean existsByTemplateIdAndOptionKey(long templateId, String optionKey);
}
