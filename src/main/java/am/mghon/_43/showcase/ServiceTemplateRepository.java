package am.mghon._43.showcase;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

interface ServiceTemplateRepository extends JpaRepository<ServiceTemplate, Long> {
    Optional<ServiceTemplate> findByPublicId(UUID publicId);

    List<ServiceTemplate> findAllByOrderByDisplayOrderAscIdAsc();

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    Optional<ServiceTemplate> findForUpdateById(long id);

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("delete from ServiceTemplate s where s.id = :id")
    int deleteByIdReturningCount(@Param("id") long id);
}
