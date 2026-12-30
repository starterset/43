package am.mghon._43.media;

import am.mghon._43.catalog.TourLanguage;
import jakarta.persistence.*;

@Entity
@Table(name = "media_translation")
class MediaLanguageEdition {
    @EmbeddedId
    Id id;
    @MapsId("imageId")
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "image_id")
    MediaImage image;
    String altText;
    String caption;

    protected MediaLanguageEdition() {
    }

    MediaLanguageEdition(MediaImage image, TourLanguage language, String altText, String caption) {
        this.id = new Id(image.id, language);
        this.image = image;
        this.altText = altText;
        this.caption = caption;
    }

    @Embeddable
    record Id(Long imageId, @Enumerated(EnumType.STRING) TourLanguage language) {
    }
}
