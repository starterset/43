package am.mghon._43.catalog;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface TourOptionRepository extends JpaRepository<TourOption, Long> {
    List<TourOption> findAllByTemplateIdOrderById(long templateId);

    Optional<TourOption> findByTemplateIdAndId(long templateId, long id);

    boolean existsByTemplateIdAndOptionKey(long templateId, String optionKey);
}
