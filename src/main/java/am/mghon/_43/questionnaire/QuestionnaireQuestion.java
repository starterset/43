package am.mghon._43.questionnaire;

import am.mghon._43.catalog.TourLanguage;
import jakarta.persistence.*;

import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

@Entity
@Table(name = "questionnaire_question")
public class QuestionnaireQuestion {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @Column(name = "public_id", nullable = false, unique = true, updatable = false)
    private UUID publicId;
    @Column(name = "question_key", nullable = false, unique = true, length = 100, updatable = false)
    private String key;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 16)
    private Category category;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private QuestionnaireAnswerType answerType;
    @Column(nullable = false)
    private int displayOrder;
    @Column(nullable = false)
    private boolean active;
    @Column(nullable = false)
    private boolean required;
    @Column(nullable = false)
    private String promptHy;
    @Column(nullable = false)
    private String promptEn;
    @Column(nullable = false)
    private String promptRu;
    @OneToMany(mappedBy = "question", cascade = CascadeType.ALL, orphanRemoval = true)
    private Set<QuestionnaireOption> options = new HashSet<>();

    protected QuestionnaireQuestion() {
    }

    public QuestionnaireQuestion(String key, Category category, QuestionnaireAnswerType answerType,
                                 int displayOrder, boolean active, boolean required,
                                 String promptHy, String promptEn, String promptRu) {
        this.publicId = UUID.randomUUID();
        this.key = key;
        update(category, answerType, displayOrder, active, required, promptHy, promptEn, promptRu);
    }

    void update(Category category, QuestionnaireAnswerType answerType, int displayOrder, boolean active,
                boolean required, String promptHy, String promptEn, String promptRu) {
        this.category = category;
        this.answerType = answerType;
        this.displayOrder = displayOrder;
        this.active = active;
        this.required = required;
        this.promptHy = promptHy;
        this.promptEn = promptEn;
        this.promptRu = promptRu;
    }

    public Long id() {
        return id;
    }

    public UUID publicId() {
        return publicId;
    }

    public String key() {
        return key;
    }

    public Category category() {
        return category;
    }

    public QuestionnaireAnswerType answerType() {
        return answerType;
    }

    public int displayOrder() {
        return displayOrder;
    }

    public boolean active() {
        return active;
    }

    public boolean required() {
        return required;
    }

    public String prompt(TourLanguage language) {
        return switch (language) {
            case HY -> promptHy;
            case EN -> promptEn;
            case RU -> promptRu;
        };
    }

    boolean isRegionChoice() {
        return key.equals("traveler-region") && category == Category.REGION
                && answerType == QuestionnaireAnswerType.SINGLE_CHOICE;
    }

    public List<QuestionnaireOption> options() {
        return options.stream()
                .sorted(Comparator.comparingInt(QuestionnaireOption::displayOrder)
                        .thenComparing(QuestionnaireOption::key))
                .toList();
    }

    public List<QuestionnaireOption> activeOptions() {
        return options().stream().filter(QuestionnaireOption::active).toList();
    }

    public QuestionnaireOption addOption(String key, int displayOrder, String labelHy, String labelEn, String labelRu) {
        return addOption(key, displayOrder, true, labelHy, labelEn, labelRu);
    }

    public QuestionnaireOption addOption(String key, int displayOrder, boolean active,
                                         String labelHy, String labelEn, String labelRu) {
        var option = new QuestionnaireOption(this, key, displayOrder, active, labelHy, labelEn, labelRu);
        options.add(option);
        return option;
    }

    void removeOption(QuestionnaireOption option) {
        options.remove(option);
    }

    public enum Category {
        INTEREST, PACE, BUDGET_BAND, GROUP_TYPE, REGION, TRAVEL_DATES
    }
}
