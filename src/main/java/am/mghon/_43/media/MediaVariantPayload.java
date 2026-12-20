package am.mghon._43.media;

import jakarta.persistence.*;

@Entity
@Table(name = "media_variant_payload")
class MediaVariantPayload {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    Long id;
    long imageId;
    String contentType;
    int width;
    int height;
    int byteCount;
    String sha256;
    private byte[] bytes;

    protected MediaVariantPayload() {
    }

    MediaVariantPayload(long imageId, MediaUpload.Variant variant, byte[] bytes) {
        this.imageId = imageId;
        this.contentType = "image/jpeg";
        this.width = variant.width();
        this.height = variant.height();
        this.byteCount = bytes.length;
        this.sha256 = variant.digest();
        this.bytes = bytes.clone();
    }
}
