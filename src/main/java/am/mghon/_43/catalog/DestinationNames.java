package am.mghon._43.catalog;

import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;

@Embeddable
public record DestinationNames(
        @Column(name = "name_hy", nullable = false) String hy,
        @Column(name = "name_en", nullable = false) String en,
        @Column(name = "name_ru", nullable = false) String ru) {

    public String in(TourLanguage language) {
        return switch (language) {
            case HY -> hy;
            case EN -> en;
            case RU -> ru;
        };
    }
}
