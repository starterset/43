package am.mghon._43.questionnaire;

import jakarta.persistence.*;

import java.math.BigDecimal;

@Entity
@Table(name = "questionnaire_profile_mapping")
public class QuestionnaireProfileMapping {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "option_id", nullable = false)
    private QuestionnaireOption option;

    @Embedded
    private QuestionnaireTagKey tagKey;

    private BigDecimal weight;

    protected QuestionnaireProfileMapping() {
    }

    QuestionnaireProfileMapping(QuestionnaireOption option, QuestionnaireTagKey tagKey, BigDecimal weight) {
        this.option = option;
        update(tagKey, weight);
    }

    void update(QuestionnaireTagKey tagKey, BigDecimal weight) {
        this.tagKey = tagKey;
        this.weight = weight;
    }

    public Long id() {
        return id;
    }

    public QuestionnaireTagKey tagKey() {
        return tagKey;
    }

    public BigDecimal weight() {
        return weight;
    }
}
