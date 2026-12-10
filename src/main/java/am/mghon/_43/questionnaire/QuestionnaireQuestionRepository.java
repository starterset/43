package am.mghon._43.questionnaire;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;

import java.util.List;
import java.util.Optional;

public interface QuestionnaireQuestionRepository extends JpaRepository<QuestionnaireQuestion, Long> {
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    Optional<QuestionnaireQuestion> findForUpdateById(long id);

    @EntityGraph(attributePaths = {"options.mappings", "options.targetRegion",
            "options.targetCountry.region", "options.targetSubregion.country.region"})
    List<QuestionnaireQuestion> findAllByOrderByDisplayOrderAscIdAsc();

    @EntityGraph(attributePaths = {"options.mappings", "options.targetRegion",
            "options.targetCountry.region", "options.targetSubregion.country.region"})
    Optional<QuestionnaireQuestion> findByKey(String key);

    @EntityGraph(attributePaths = {"options.mappings", "options.targetRegion",
            "options.targetCountry.region", "options.targetSubregion.country.region"})
    List<QuestionnaireQuestion> findByActiveTrueOrderByDisplayOrderAscIdAsc();
}
