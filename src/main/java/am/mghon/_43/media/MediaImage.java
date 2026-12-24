package am.mghon._43.media;

import jakarta.persistence.*;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "media_image")
class MediaImage {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    Long id;
    @Column(name = "public_id", nullable = false, unique = true, updatable = false)
    UUID publicId;
    Long blogArticleId;
    Long serviceTemplateId;
    Long tourTemplateId;
    Long countryId;
    @Enumerated(EnumType.STRING)
    Role role;
    int displayOrder;
    int uploadByteCount;
    String sourceSha256;
    Instant createdAt;
    Instant modifiedAt;

    protected MediaImage() {
    }

    MediaImage(long articleId, MediaUpload.PreparedImage cover, Instant now) {
        this(MediaService.CoverOwner.ARTICLE, articleId, cover, now);
    }

    MediaImage(MediaService.CoverOwner owner, long ownerId, int order, MediaUpload.PreparedImage body, Instant now) {
        this.publicId = UUID.randomUUID();
        switch (owner) {
            case ARTICLE -> blogArticleId = ownerId;
            case SERVICE -> serviceTemplateId = ownerId;
            case TOUR -> tourTemplateId = ownerId;
            case COUNTRY -> throw new IllegalArgumentException("Country media is reserved for covers");
        }
        role = Role.BODY;
        displayOrder = order;
        createdAt = now;
        recordUpload(body, now);
    }

    MediaImage(MediaService.CoverOwner owner, long ownerId, MediaUpload.PreparedImage cover, Instant now) {
        this.publicId = UUID.randomUUID();
        switch (owner) {
            case ARTICLE -> blogArticleId = ownerId;
            case SERVICE -> serviceTemplateId = ownerId;
            case TOUR -> tourTemplateId = ownerId;
            case COUNTRY -> countryId = ownerId;
        }
        role = Role.COVER;
        createdAt = now;
        recordUpload(cover, now);
    }

    void recordUpload(MediaUpload.PreparedImage cover, Instant now) {
        uploadByteCount = cover.uploadBytes();
        sourceSha256 = cover.sourceDigest();
        modifiedAt = now;
    }

    UUID publicId() {
        return publicId;
    }

    enum Role {
        COVER, BODY
    }
}
