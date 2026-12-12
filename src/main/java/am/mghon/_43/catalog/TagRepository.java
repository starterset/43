package am.mghon._43.catalog;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface TagRepository extends JpaRepository<Tag, Long> {
    List<Tag> findByCodeIn(Collection<String> codes);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    Optional<Tag> findForUpdateById(long id);

    @Query("select t.id from TourTemplate t join t.tags tag where tag.id = :tagId order by t.id")
    List<Long> findReferencingTemplateIds(@Param("tagId") long tagId);

    @Query("select m.id from QuestionnaireProfileMapping m where m.tagKey.key = :code order by m.id")
    List<Long> findReferencingOptionMappingIds(@Param("code") String code);

    @Query("select case when count(w) > 0 then true else false end from QuestionnaireScoringWeight w where w.tagKey.key = :code")
    boolean hasScoringWeight(@Param("code") String code);

    @Query("select case when count(m) > 0 then true else false end from LegacyRegionMapping m where m.tagId = :tagId")
    boolean hasLegacyRegionMapping(@Param("tagId") long tagId);

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("delete from Tag t where t.id = :id")
    int deleteByIdReturningCount(@Param("id") long id);
}
