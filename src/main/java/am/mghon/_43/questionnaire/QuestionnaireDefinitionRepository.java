package am.mghon._43.questionnaire;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;

import java.util.Optional;

public interface QuestionnaireDefinitionRepository extends JpaRepository<QuestionnaireDefinition, Short> {
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    Optional<QuestionnaireDefinition> findForUpdateById(short id);
}
