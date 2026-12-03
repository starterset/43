package am.mghon._43.questionnaire;

import jakarta.persistence.Column;
import jakarta.persistence.EmbeddedId;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;

import java.math.BigDecimal;

@Entity
@Table(name = "questionnaire_scoring_weight")
public class QuestionnaireScoringWeight {
    @EmbeddedId
    private QuestionnaireTagKey tagKey;

    @Column(nullable = false)
    private BigDecimal weight;

    protected QuestionnaireScoringWeight() {
    }

    public QuestionnaireScoringWeight(QuestionnaireTagKey tagKey, BigDecimal weight) {
        this.tagKey = tagKey;
        this.weight = weight;
    }

    public QuestionnaireTagKey tagKey() {
        return tagKey;
    }

    public BigDecimal weight() {
        return weight;
    }
}
