package am.mghon._43.questionnaire;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface QuestionnaireJourneyRepository extends Repository<QuestionnaireJourney, Long> {
    <S extends QuestionnaireJourney> S save(S journey);

    Optional<QuestionnaireJourney> findByOpaqueId(UUID opaqueId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    Optional<QuestionnaireJourney> findForUpdateByOpaqueId(UUID opaqueId);

    @Query("""
            select j.zeroMatch as zeroMatch, count(j) as total
            from QuestionnaireJourney j
            group by j.zeroMatch
            """)
    List<OutcomeCount> countByOutcome();

    @Transactional
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("""
            update QuestionnaireJourney j
            set j.completedAt = :completedAt, j.zeroMatch = :zeroMatch
            where j.opaqueId = :opaqueId and j.completedAt is null
            """)
    int complete(@Param("opaqueId") UUID opaqueId, @Param("completedAt") Instant completedAt,
                 @Param("zeroMatch") boolean zeroMatch);

    interface OutcomeCount {
        Boolean getZeroMatch();

        long getTotal();
    }
}
