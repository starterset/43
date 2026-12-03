package am.mghon._43.questionnaire;

import org.springframework.data.jpa.repository.JpaRepository;

public interface QuestionnaireScoringWeightRepository
        extends JpaRepository<QuestionnaireScoringWeight, QuestionnaireTagKey> {
}
