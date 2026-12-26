package am.mghon._43.questionnaire;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface QuestionnaireQuestionRepository extends JpaRepository<QuestionnaireQuestion, Long> {
    @EntityGraph(attributePaths = {"options.mappings", "options.targetRegion",
            "options.targetCountry.region", "options.targetSubregion.country.region"})
    Optional<QuestionnaireQuestion> findByPublicId(UUID publicId);

    @Query("select o from QuestionnaireOption o where o.publicId = :publicId")
    Optional<QuestionnaireOption> findOptionByPublicId(@Param("publicId") UUID publicId);

    @Query("select m from QuestionnaireProfileMapping m where m.publicId = :publicId")
    Optional<QuestionnaireProfileMapping> findMappingByPublicId(@Param("publicId") UUID publicId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    Optional<QuestionnaireQuestion> findForUpdateById(long id);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    Optional<QuestionnaireQuestion> findForUpdateByPublicId(UUID publicId);

    @EntityGraph(attributePaths = {"options.mappings", "options.targetRegion",
            "options.targetCountry.region", "options.targetSubregion.country.region"})
    List<QuestionnaireQuestion> findAllByOrderByDisplayOrderAscIdAsc();

    @EntityGraph(attributePaths = {"options.mappings", "options.targetRegion",
            "options.targetCountry.region", "options.targetSubregion.country.region"})
    Optional<QuestionnaireQuestion> findByKey(String key);

    @EntityGraph(attributePaths = {"options.mappings", "options.targetRegion",
            "options.targetCountry.region", "options.targetSubregion.country.region"})
    List<QuestionnaireQuestion> findByActiveTrueOrderByDisplayOrderAscIdAsc();

    @Query("select o.id from QuestionnaireOption o where o.targetRegion.id = :regionId order by o.id")
    List<Long> findOptionIdsTargetingRegion(@Param("regionId") long regionId);

    @Query("select o.id from QuestionnaireOption o where o.targetCountry.id = :countryId order by o.id")
    List<Long> findOptionIdsTargetingCountry(@Param("countryId") long countryId);

    @Query("select o.id from QuestionnaireOption o where o.targetSubregion.id = :subregionId order by o.id")
    List<Long> findOptionIdsTargetingSubregion(@Param("subregionId") long subregionId);
}
