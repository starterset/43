package am.mghon._43.questionnaire;

import am.mghon._43.catalog.TagCategory;
import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;

@Embeddable
public record QuestionnaireTagKey(
        @Enumerated(EnumType.STRING) @Column(nullable = false, length = 16) TagCategory category,
        @Column(name = "tag_key", nullable = false, length = 100) String key
) {
}
