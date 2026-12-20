package am.mghon._43.media;

import jakarta.persistence.*;

import java.time.Instant;

@Entity
@Table(name = "media_variant")
class MediaVariant {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    Long id;
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "image_id")
    MediaImage image;
    @Enumerated(EnumType.STRING)
    MediaVariantKind kind;
    int quality;
    Instant modifiedAt;
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "payload_id")
    MediaVariantPayload payload;

    protected MediaVariant() {
    }

    MediaVariant(MediaImage image, MediaVariantPayload payload, MediaUpload.Variant variant, Instant now) {
        this.image = image;
        this.payload = payload;
        this.kind = variant.kind();
        this.quality = variant.quality();
        this.modifiedAt = now;
    }
}
