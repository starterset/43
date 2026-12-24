package am.mghon._43.catalog;

import jakarta.persistence.*;

import java.util.UUID;

@Entity
@Table(name = "tour_option")
public class TourOption {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "public_id", nullable = false, unique = true, updatable = false)
    private UUID publicId;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "tour_template_id", nullable = false, updatable = false)
    private TourTemplate template;

    @Column(name = "option_key", length = 100, nullable = false, updatable = false)
    private String optionKey;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private Kind kind;

    @Column(name = "activity_key", length = 100)
    private String activityKey;

    @Column(name = "label_hy", nullable = false)
    private String labelHy;

    @Column(name = "label_en", nullable = false)
    private String labelEn;

    @Column(name = "label_ru", nullable = false)
    private String labelRu;

    @Column(name = "delta_amd", nullable = false)
    private long deltaAmd;

    protected TourOption() {
    }

    TourOption(TourTemplate template, String optionKey, Values values) {
        this.publicId = UUID.randomUUID();
        this.template = template;
        this.optionKey = optionKey;
        update(values);
    }

    void update(Values values) {
        kind = values.kind();
        activityKey = values.activityKey();
        labelHy = values.hy();
        labelEn = values.en();
        labelRu = values.ru();
        deltaAmd = values.deltaAmd();
    }

    public Long id() {
        return id;
    }

    public UUID publicId() {
        return publicId;
    }

    public String optionKey() {
        return optionKey;
    }

    public Values values() {
        return new Values(kind, activityKey, labelHy, labelEn, labelRu, deltaAmd);
    }

    public String label(TourLanguage language) {
        return switch (language) {
            case HY -> labelHy;
            case EN -> labelEn;
            case RU -> labelRu;
        };
    }

    public enum Kind {
        SUBSTITUTION, EXTRA
    }

    public record Values(Kind kind, String activityKey, String hy, String en, String ru, long deltaAmd) {
    }
}
