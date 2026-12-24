package am.mghon._43.catalog;

import jakarta.persistence.*;

import java.util.UUID;

@Entity
@Table(name = "tag")
public class Tag {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "public_id", nullable = false, unique = true, updatable = false)
    private UUID publicId;

    @Column(nullable = false, unique = true, length = 100, updatable = false)
    private String code;

    @Column(name = "category", nullable = false, length = 100, updatable = false)
    private String categoryCode;

    @Column(nullable = false)
    private String labelHy;

    @Column(nullable = false)
    private String labelEn;

    @Column(nullable = false)
    private String labelRu;

    protected Tag() {
    }

    public Tag(String code) {
        this(code, TagCategory.INTEREST, code, code, code);
    }

    Tag(String code, TagCategory category, String labelHy, String labelEn, String labelRu) {
        this(code, category.name(), labelHy, labelEn, labelRu);
    }

    Tag(String code, String categoryCode, String labelHy, String labelEn, String labelRu) {
        this.publicId = UUID.randomUUID();
        this.code = code;
        this.categoryCode = categoryCode;
        changeLabels(labelHy, labelEn, labelRu);
    }

    void changeLabels(String labelHy, String labelEn, String labelRu) {
        this.labelHy = labelHy;
        this.labelEn = labelEn;
        this.labelRu = labelRu;
    }

    public Long id() {
        return id;
    }

    public UUID publicId() {
        return publicId;
    }

    public String code() {
        return code;
    }

    public String categoryCode() {
        return categoryCode;
    }

    /**
     * Returns the scoring category, or null for a staff-created type.
     */
    public TagCategory category() {
        return TagCategory.fromCode(categoryCode);
    }

    public String label(TourLanguage language) {
        return switch (language) {
            case HY -> labelHy;
            case EN -> labelEn;
            case RU -> labelRu;
        };
    }
}
