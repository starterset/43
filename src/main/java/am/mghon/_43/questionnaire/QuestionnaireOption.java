package am.mghon._43.questionnaire;

import am.mghon._43.catalog.TourLanguage;
import jakarta.persistence.*;

import java.math.BigDecimal;
import java.util.HashSet;
import java.util.Set;

@Entity
@Table(name = "questionnaire_option")
public class QuestionnaireOption {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "question_id", nullable = false)
    private QuestionnaireQuestion question;

    @Column(name = "option_key", nullable = false, length = 100, updatable = false)
    private String key;

    @Column(nullable = false)
    private int displayOrder;

    @Column(nullable = false)
    private String labelHy;

    @Column(nullable = false)
    private String labelEn;

    @Column(nullable = false)
    private String labelRu;

    @OneToMany(mappedBy = "option", cascade = CascadeType.ALL, orphanRemoval = true)
    private Set<QuestionnaireProfileMapping> mappings = new HashSet<>();

    protected QuestionnaireOption() {
    }

    QuestionnaireOption(QuestionnaireQuestion question, String key, int displayOrder,
                        String labelHy, String labelEn, String labelRu) {
        this.question = question;
        this.key = key;
        update(displayOrder, labelHy, labelEn, labelRu);
    }

    void update(int displayOrder, String labelHy, String labelEn, String labelRu) {
        this.displayOrder = displayOrder;
        this.labelHy = labelHy;
        this.labelEn = labelEn;
        this.labelRu = labelRu;
    }

    public Long id() {
        return id;
    }

    void removeMapping(QuestionnaireProfileMapping mapping) {
        mappings.remove(mapping);
    }

    public String key() {
        return key;
    }

    public int displayOrder() {
        return displayOrder;
    }

    public String label(TourLanguage language) {
        return switch (language) {
            case HY -> labelHy;
            case EN -> labelEn;
            case RU -> labelRu;
        };
    }

    public Set<QuestionnaireProfileMapping> mappings() {
        return Set.copyOf(mappings);
    }

    public void addMapping(QuestionnaireTagKey tagKey, BigDecimal weight) {
        mappings.add(new QuestionnaireProfileMapping(this, tagKey, weight));
    }
}
