package am.mghon._43.media;

import am.mghon._43.catalog.TourLanguage;
import am.mghon._43.catalog.TranslationStatus;
import am.mghon._43.foundation.EditorRevision;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.Optional;

@Service
public class MediaService {
    private final MediaImageRepository images;
    private final MediaVariantRepository variants;
    private final MediaStorage storage;

    MediaService(MediaImageRepository images, MediaVariantRepository variants, MediaStorage storage) {
        this.images = images;
        this.variants = variants;
        this.storage = storage;
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void addArticleCover(long articleId, MediaUpload.PreparedImage cover) {
        var image = images.save(new MediaImage(articleId, cover, Instant.now()));
        storage.store(image, cover);
    }

    public Optional<VariantMetadata> articleCover(long articleId) {
        return variants.findArticleCover(articleId, MediaImage.Role.COVER, MediaVariantKind.DETAIL);
    }

    public Optional<String> articleCoverRevision(long articleId) {
        var coverVariants = variants.findArticleVariants(articleId, MediaImage.Role.COVER);
        if (coverVariants.isEmpty()) {
            return Optional.empty();
        }
        var localized = variants.findArticleMetadata(articleId, MediaImage.Role.COVER).stream()
                .map(metadata -> EditorRevision.revision(metadata.id.language(), metadata.altText, metadata.caption))
                .toList();
        return Optional.of(EditorRevision.revision(coverVariants, localized));
    }

    public String altText(long imageId, TourLanguage language) {
        return variants.findAlt(imageId, language).orElse("");
    }

    Optional<VariantMetadata> publicVariant(long id, MediaVariantKind kind, String digest) {
        return variants.findPublic(id, kind, digest, MediaImage.Role.COVER, TranslationStatus.PUBLISHED);
    }

    Optional<VariantMetadata> preview(long id, MediaVariantKind kind) {
        return variants.findPreview(id, kind);
    }

    Optional<byte[]> read(VariantMetadata variant) {
        return storage.read(variant.imageId(), variant.kind(), variant.payloadId(), variant.digest());
    }

    public record VariantMetadata(long imageId, MediaVariantKind kind, long payloadId, String digest,
                                  int width, int height, int byteCount, Instant modifiedAt) {
        public String publicUrl() {
            return MediaUrls.publicUrl(this);
        }

        public String previewUrl() {
            return MediaUrls.previewUrl(this);
        }
    }
}
