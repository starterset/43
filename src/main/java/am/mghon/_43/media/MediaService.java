package am.mghon._43.media;

import am.mghon._43.catalog.CatalogEditException;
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

import static am.mghon._43.catalog.CatalogEditException.Code.INVALID_VALUE;
import static am.mghon._43.catalog.CatalogEditException.Code.STALE_EDIT;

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
    public void addCover(CoverOwner owner, long id, MediaUpload.PreparedImage cover) {
        if (cover != null) {
            var image = images.save(new MediaImage(owner, id, cover, Instant.now()));
            storage.store(image, cover);
        }
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void changeCountryCover(long countryId, MediaUpload.PreparedImage cover) {
        var current = images.findByCountryIdAndRole(countryId, MediaImage.Role.COVER);
        if (cover == null) {
            current.ifPresent(image -> images.deleteCoverById(image.id));
        } else if (current.isEmpty()) {
            addCover(CoverOwner.COUNTRY, countryId, cover);
        } else {
            replaceCover(current.orElseThrow(), cover, List.of());
        }
    }

    public String countryCoverSourceDigest(long countryId) {
        return images.findByCountryIdAndRole(countryId, MediaImage.Role.COVER)
                .map(image -> image.sourceSha256).orElse(null);
    }

    public boolean hasCountryDetail(long countryId) {
        return variants.existsByImageCountryIdAndImageRoleAndKind(
                countryId, MediaImage.Role.COVER, MediaVariantKind.DETAIL);
    }

    private void replaceCover(MediaImage image, MediaUpload.PreparedImage cover, List<CoverText> reviewed) {
        image.recordUpload(cover, Instant.now());
        storage.replace(image, cover);
        for (var text : reviewed) {
            translations.save(new MediaTranslation(image, text.language(), text.altText(),
                    text.caption().isEmpty() ? null : text.caption()));
        }
    }

    public Optional<VariantMetadata> articleCover(long articleId) {
        return variants.findArticleCover(articleId, MediaImage.Role.COVER, MediaVariantKind.DETAIL);
    }

    public Map<Long, PublicCover> articleCovers(List<Long> articleIds) {
        return publicCovers(articleIds, ids -> variants.findArticleCovers(ids, MediaImage.Role.COVER,
                MediaVariantKind.DETAIL));
    }

    public Map<Long, PublicCover> serviceCovers(List<Long> serviceIds) {
        return publicCovers(serviceIds, ids -> variants.findServiceCovers(ids, MediaImage.Role.COVER,
                MediaVariantKind.DETAIL));
    }

    private Map<Long, PublicCover> publicCovers(List<Long> ownerIds,
                                                Function<List<Long>, List<CoverCandidate>> lookup) {
        var ids = ownerIds.stream().distinct().toList();
        if (ids.isEmpty()) {
            return Map.of();
        }
        return lookup.apply(ids).stream().collect(Collectors.toUnmodifiableMap(
                CoverCandidate::ownerId, CoverCandidate::publicCover));
    }

    private Optional<MediaImage> coverImage(CoverOwner owner, long id) {
        return switch (owner) {
            case ARTICLE -> images.findByBlogArticleIdAndRole(id, MediaImage.Role.COVER);
            case SERVICE -> images.findByServiceTemplateIdAndRole(id, MediaImage.Role.COVER);
            case TOUR -> images.findByTourTemplateIdAndRole(id, MediaImage.Role.COVER);
            case COUNTRY -> images.findByCountryIdAndRole(id, MediaImage.Role.COVER);
        };
    }

    public CoverState coverState(CoverOwner owner, long id, List<TourLanguage> published) {
        var current = coverImage(owner, id);
        if (current.isEmpty()) {
            return new CoverState(Optional.empty(), List.of(), Optional.empty());
        }
        var image = current.orElseThrow();
        var allVariants = variants.findVariants(image.id);
        var metadata = translations.findByIdImageIdOrderByIdLanguage(image.id);
        var stored = metadata.stream().collect(Collectors.toMap(text -> text.id.language(),
                text -> new CoverText(text.id.language(), text.altText, text.caption == null ? "" : text.caption)));
        var publishedText = published.stream()
                .map(language -> stored.getOrDefault(language, new CoverText(language, "", ""))).toList();
        var detail = allVariants.stream().filter(variant -> variant.kind() == MediaVariantKind.DETAIL).findFirst();
        var localized = metadata.stream()
                .map(text -> EditorRevision.revision(text.id.language(), text.altText, text.caption)).toList();
        return new CoverState(detail, publishedText, Optional.of(EditorRevision.revision(
                image.id, image.displayOrder, image.role, image.sourceSha256, image.modifiedAt, allVariants, localized)));
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void changeCover(CoverOwner owner, long id, List<TourLanguage> published, CoverChange change) {
        if (change.approved() == null && !change.remove()) {
            return;
        }
        var current = coverImage(owner, id);
        if (change.remove()) {
            if (change.approved() != null || current.isEmpty()
                    || images.deleteCoverById(current.orElseThrow().id) != 1) {
                throw new CatalogEditException(INVALID_VALUE, "cover");
            }
        } else if (current.isEmpty()) {
            addCover(owner, id, change.approved());
        } else {
            if (!published.equals(change.reviewed().stream().map(CoverText::language).toList())) {
                throw new CatalogEditException(STALE_EDIT);
            }
            if ((!published.isEmpty() && !change.acknowledged()) || change.reviewed().stream()
                    .anyMatch(text -> text.altText().length() > 250 || text.caption().length() > 500)) {
                throw new CatalogEditException(INVALID_VALUE, "cover");
            }
            replaceCover(current.orElseThrow(), change.approved(), change.reviewed());
        }
    }

    public enum CoverOwner {
        ARTICLE, SERVICE, TOUR, COUNTRY
    }

    public record CoverState(Optional<VariantMetadata> detail, List<CoverText> publishedText,
                             Optional<String> revision) {
    }

    public record CoverChange(MediaUpload.PreparedImage approved, List<CoverText> reviewed,
                              boolean acknowledged, boolean remove) {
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
                                  int width, int height, int byteCount, int quality, Instant modifiedAt) {
        public String publicUrl() {
            return MediaUrls.publicUrl(this);
        }

        public String previewUrl() {
            return MediaUrls.previewUrl(this);
        }
    }

    public record PublicCover(String src, int width, int height) {
    }

    public record CoverCandidate(long ownerId, long imageId, MediaVariantKind kind, long payloadId,
                                 String digest, int width, int height, int byteCount, int quality,
                                 Instant modifiedAt) {
        PublicCover publicCover() {
            var metadata = new VariantMetadata(imageId, kind, payloadId, digest, width, height,
                    byteCount, quality, modifiedAt);
            return new PublicCover(metadata.publicUrl(), width, height);
        }
    }
}
