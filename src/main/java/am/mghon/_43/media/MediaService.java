package am.mghon._43.media;

import am.mghon._43.catalog.TourLanguage;
import am.mghon._43.catalog.TranslationStatus;
import am.mghon._43.foundation.EditorRevision;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
public class MediaService {
    private final MediaImageRepository images;
    private final MediaVariantRepository variants;
    private final MediaStorage storage;
    private final MediaTranslationRepository translations;

    MediaService(MediaImageRepository images, MediaVariantRepository variants, MediaStorage storage,
                 MediaTranslationRepository translations) {
        this.images = images;
        this.variants = variants;
        this.storage = storage;
        this.translations = translations;
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void addArticleCover(long articleId, MediaUpload.PreparedImage cover) {
        var image = images.save(new MediaImage(articleId, cover, Instant.now()));
        storage.store(image, cover);
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void replaceArticleCover(long articleId, MediaUpload.PreparedImage cover, List<CoverText> reviewed) {
        var image = images.findByBlogArticleIdAndRole(articleId, MediaImage.Role.COVER).orElseThrow();
        image.recordUpload(cover, Instant.now());
        storage.replace(image, cover);
        for (var text : reviewed) {
            translations.save(new MediaTranslation(image, text.language(), text.altText(),
                    text.caption().isEmpty() ? null : text.caption()));
        }
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public boolean removeArticleCover(long articleId) {
        return images.deleteByBlogArticleIdAndRole(articleId, MediaImage.Role.COVER) == 1;
    }

    public Map<TourLanguage, CoverText> articleCoverText(long articleId) {
        return translations.findArticleMetadata(articleId, MediaImage.Role.COVER).stream()
                .map(metadata -> new CoverText(metadata.id.language(), metadata.altText,
                        metadata.caption == null ? "" : metadata.caption))
                .collect(Collectors.toMap(CoverText::language, Function.identity()));
    }

    public Optional<String> articleCoverRevision(long articleId) {
        var coverVariants = variants.findArticleVariants(articleId, MediaImage.Role.COVER);
        if (coverVariants.isEmpty()) {
            return Optional.empty();
        }
        var localized = translations.findArticleMetadata(articleId, MediaImage.Role.COVER).stream()
                .map(metadata -> EditorRevision.revision(metadata.id.language(), metadata.altText, metadata.caption))
                .toList();
        return Optional.of(EditorRevision.revision(coverVariants, localized));
    }

    public Optional<VariantMetadata> articleCover(long articleId) {
        return variants.findArticleCover(articleId, MediaImage.Role.COVER, MediaVariantKind.DETAIL);
    }

    public String altText(long imageId, TourLanguage language) {
        return translations.findAlt(imageId, language).orElse("");
    }

    public record CoverText(TourLanguage language, String altText, String caption) {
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
