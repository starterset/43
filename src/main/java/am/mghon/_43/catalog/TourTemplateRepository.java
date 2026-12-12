package am.mghon._43.catalog;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;

public interface TourTemplateRepository extends JpaRepository<TourTemplate, Long> {
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    Optional<TourTemplate> findForUpdateById(long id);

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("delete from TourTemplate t where t.id = :id")
    int deleteByIdReturningCount(@Param("id") long id);
}
