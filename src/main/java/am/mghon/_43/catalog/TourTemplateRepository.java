package am.mghon._43.catalog;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;

import java.util.Optional;

public interface TourTemplateRepository extends JpaRepository<TourTemplate, Long> {
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    Optional<TourTemplate> findForUpdateById(long id);
}
