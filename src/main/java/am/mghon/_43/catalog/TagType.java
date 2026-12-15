package am.mghon._43.catalog;

import jakarta.persistence.*;

@Entity
@Table(name = "tag_type")
class TagType {
    static final String CODE_PATTERN = "[A-Z][A-Z0-9]*(_[A-Z0-9]+)*";

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, unique = true, length = 100, updatable = false)
    private String code;

    private String labelHy;
    private String labelEn;
    private String labelRu;

    protected TagType() {
    }

    TagType(String code, String labelHy, String labelEn, String labelRu) {
        this.code = code;
        this.labelHy = labelHy;
        this.labelEn = labelEn;
        this.labelRu = labelRu;
    }

    String code() {
        return code;
    }

    String label(TourLanguage language) {
        return switch (language) {
            case HY -> labelHy;
            case EN -> labelEn;
            case RU -> labelRu;
        };
    }
}
