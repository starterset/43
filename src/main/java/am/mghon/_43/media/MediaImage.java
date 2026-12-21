package am.mghon._43.media;

import jakarta.persistence.*;

import java.time.Instant;

@Entity
@Table(name = "media_image")
class MediaImage {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    Long id;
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
        blogArticleId = articleId;
        role = Role.COVER;
        createdAt = now;
        recordUpload(cover, now);
    }

    void recordUpload(MediaUpload.PreparedImage cover, Instant now) {
        uploadByteCount = cover.uploadBytes();
        sourceSha256 = cover.sourceDigest();
        modifiedAt = now;
    }

    enum Role {
        COVER, BODY
    }
}
