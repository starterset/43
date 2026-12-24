package am.mghon._43.catalog;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface SeasonalRateRepository extends JpaRepository<SeasonalRate, Long> {
    @Query("""
            select r from SeasonalRate r
            where r.template.id = :templateId and :date between r.startDate and r.endDate
            """)
    Optional<SeasonalRate> findCoveringDate(@Param("templateId") long templateId, @Param("date") LocalDate date);

    List<SeasonalRate> findByTemplateIdOrderByStartDateAsc(long templateId);

    Optional<SeasonalRate> findByTemplateIdAndId(long templateId, long id);

    Optional<SeasonalRate> findByPublicId(UUID publicId);

    Optional<SeasonalRate> findByTemplateIdAndPublicId(long templateId, UUID publicId);
}
