package am.mghon._43.media;

import am.mghon._43.catalog.CatalogEditException;
import am.mghon._43.catalog.LanguageEditionStatus;
import am.mghon._43.catalog.TourLanguage;
import am.mghon._43.foundation.EditorRevision;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.*;
import java.util.function.Function;
import java.util.stream.Collectors;

import static am.mghon._43.catalog.CatalogEditException.Code.INVALID_VALUE;
import static am.mghon._43.catalog.CatalogEditException.Code.STALE_EDIT;

@Service
public class MediaService {
    public static final int BODY_CAPACITY = 12;
    private final MediaImageRepository images;
    private final MediaVariantRepository variants;
    private final MediaStorage storage;
    private final MediaLanguageEditionRepository languageEditions;

    MediaService(MediaImageRepository images, MediaVariantRepository variants, MediaStorage storage,
                 MediaLanguageEditionRepository languageEditions) {
        this.images = images;
        this.variants = variants;
        this.storage = storage;
        this.languageEditions = languageEditions;
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void addCover(CoverOwner owner, long id, MediaUpload.PreparedImage cover) {
        if (cover != null) {
            var image = images.save(new MediaImage(owner, id, cover, Instant.now()));
            storage.store(image, cover);
        }
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public long addArticleBodyImage(long articleId, TourLanguage language, MediaUpload.PreparedImage prepared,
                                    String altText, String captionText) {
        return addBodyImage(CoverOwner.ARTICLE, articleId, language, prepared, altText, captionText);
    }

    private static void requireBodySlot(List<MediaImage> gallery) {
        if (gallery.size() >= BODY_CAPACITY) {
            throw new ImageUpload.InvalidImage("capacity");
        }
    }

    private static void rejectDuplicate(List<MediaImage> gallery, String digest) {
        for (MediaImage image : gallery) {
            if (image.sourceSha256.equals(digest)) {
                throw new DuplicateBodyImage(image.id);
            }
        }
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public long addBodyImage(CoverOwner owner, long ownerId, TourLanguage language, MediaUpload.PreparedImage prepared,
                             String altText, String captionText) {
        if (owner == CoverOwner.COUNTRY) {
            throw new IllegalArgumentException("Country media is reserved for covers");
        }
        var current = bodyImages(owner, ownerId);
        requireBodySlot(current);
        rejectDuplicate(current, prepared.sourceDigest());
        String alt = plainText(altText);
        if (alt.length() > 250) {
            throw new CatalogEditException(INVALID_VALUE, "body");
        }
        String caption = optionalPlainText(captionText);
        if (caption != null && caption.length() > 500) {
            throw new CatalogEditException(INVALID_VALUE, "body");
        }
        var image = images.save(new MediaImage(owner, ownerId, current.size(), prepared, Instant.now()));
        storage.store(image, prepared);
        languageEditions.save(new MediaLanguageEdition(image, language, alt, caption));
        return image.id;
    }

    void checkArticleBodyCapacity(long articleId) {
        requireBodySlot(bodyImages(CoverOwner.ARTICLE, articleId));
    }

    void checkArticleBodyDuplicate(long articleId, String sourceDigest) {
        rejectDuplicate(bodyImages(CoverOwner.ARTICLE, articleId), sourceDigest);
    }

    public void checkBodyReplacementDuplicate(CoverOwner owner, long ownerId, long imageId, String sourceDigest) {
        bodyImages(owner, ownerId).stream().filter(image -> image.id != imageId)
                .filter(image -> image.sourceSha256.equals(sourceDigest)).findFirst()
                .ifPresent(image -> {
                    throw new DuplicateBodyImage(image.id);
                });
    }

    public void requireBodyImage(CoverOwner owner, long ownerId, long imageId) {
        images.findByIdAndRole(imageId, MediaImage.Role.BODY)
                .filter(found -> bodyOwner(found).filter(ownerRef -> ownerRef.equals(new BodyOwner(owner, ownerId)))
                        .isPresent())
                .orElseThrow(() -> new CatalogEditException(CatalogEditException.Code.NOT_FOUND));
    }

    public long requireBodyImage(CoverOwner owner, long ownerId, UUID publicId) {
        return ownedBodyImage(owner, ownerId, publicId).map(image -> image.id)
                .orElseThrow(() -> new CatalogEditException(CatalogEditException.Code.NOT_FOUND));
    }

    public Optional<UUID> imagePublicId(long imageId) {
        return images.findById(imageId).map(MediaImage::publicId);
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public Map<TourLanguage, BodyText> replaceBodyImage(CoverOwner owner, long ownerId, long imageId,
                                                        MediaUpload.PreparedImage prepared,
                                                        Map<TourLanguage, BodyText> reviewed) {
        MediaImage image = images.findByIdAndRole(imageId, MediaImage.Role.BODY)
                .filter(found -> bodyOwner(found).filter(ownerRef -> ownerRef.equals(new BodyOwner(owner, ownerId)))
                        .isPresent())
                .orElseThrow(() -> new CatalogEditException(CatalogEditException.Code.NOT_FOUND));
        checkBodyReplacementDuplicate(owner, ownerId, imageId, prepared.sourceDigest());
        var previous = new LinkedHashMap<TourLanguage, BodyText>();
        for (var entry : reviewed.entrySet()) {
            var old = languageEditions.findById(new MediaLanguageEdition.Id(imageId, entry.getKey()));
            previous.put(entry.getKey(), new BodyText(old.map(text -> text.altText).orElse(""),
                    old.map(text -> text.caption == null ? "" : text.caption).orElse("")));
            BodyText text = entry.getValue();
            if (text.altText().length() > 250 || !ImageMarkers.hasVisibleText(text.altText())
                    || text.caption().length() > 500) {
                throw new CatalogEditException(INVALID_VALUE, "body");
            }
        }
        image.recordUpload(prepared, Instant.now());
        storage.replace(image, prepared);
        reviewed.forEach((language, text) -> languageEditions.save(new MediaLanguageEdition(image, language,
                plainText(text.altText()), optionalPlainText(text.caption()))));
        return Map.copyOf(previous);
    }

    @Transactional(propagation = Propagation.MANDATORY)
    void moveBodyImage(CoverOwner owner, long ownerId, long imageId, int direction) {
        var gallery = bodyImages(owner, ownerId);
        for (int index = 0; index < gallery.size(); index++) {
            MediaImage image = gallery.get(index);
            if (image.id == imageId) {
                int neighborIndex = index + direction;
                if (neighborIndex >= 0 && neighborIndex < gallery.size()) {
                    MediaImage neighbor = gallery.get(neighborIndex);
                    int previousOrder = image.displayOrder;
                    image.displayOrder = neighbor.displayOrder;
                    neighbor.displayOrder = previousOrder;
                }
                return;
            }
        }
        throw new CatalogEditException(CatalogEditException.Code.NOT_FOUND);
    }

    @Transactional(propagation = Propagation.MANDATORY)
    void deleteBodyImage(CoverOwner owner, long ownerId, long imageId) {
        int order = 0;
        for (MediaImage image : bodyImages(owner, ownerId)) {
            if (image.id == imageId) {
                if (images.deleteImageByIdAndRole(imageId, MediaImage.Role.BODY) != 1) {
                    throw new CatalogEditException(CatalogEditException.Code.NOT_FOUND);
                }
            } else {
                image.displayOrder = order++;
            }
        }
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void saveBodyText(CoverOwner owner, long ownerId, TourLanguage language, Map<Long, String> altTexts,
                             Map<Long, String> captions, String field) {
        Map<Long, String> altChanges = altTexts == null ? Map.of() : altTexts;
        Map<Long, String> captionChanges = captions == null ? Map.of() : captions;
        Set<Long> changedIds = new LinkedHashSet<>(altChanges.keySet());
        changedIds.addAll(captionChanges.keySet());
        if (changedIds.isEmpty()) {
            return;
        }
        var owned = bodyImages(owner, ownerId).stream()
                .collect(Collectors.toMap(image -> image.id, Function.identity()));
        Map<MediaImage, LocalizedBodyText> changes = new LinkedHashMap<>();
        for (long imageId : changedIds) {
            MediaImage image = owned.get(imageId);
            if (image == null) {
                throw new CatalogEditException(INVALID_VALUE, field);
            }
            var id = new MediaLanguageEdition.Id(image.id, language);
            var previous = languageEditions.findById(id);
            String alt = altChanges.containsKey(imageId) ? plainText(altChanges.get(imageId))
                    : previous.map(text -> text.altText).orElse("");
            String caption = captionChanges.containsKey(imageId) ? optionalPlainText(captionChanges.get(imageId))
                    : previous.map(text -> text.caption).orElse(null);
            if (alt.length() > 250 || caption != null && caption.length() > 500) {
                throw new CatalogEditException(INVALID_VALUE, field);
            }
            changes.put(image, new LocalizedBodyText(alt, caption));
        }
        changes.forEach((image, text) -> languageEditions.save(
                new MediaLanguageEdition(image, language, text.altText(), text.caption())));
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void saveArticleBodyText(long articleId, TourLanguage language, Map<Long, String> altTexts,
                                    Map<Long, String> captions) {
        saveBodyText(CoverOwner.ARTICLE, articleId, language, altTexts, captions, "body");
    }

    public static final class DuplicateBodyImage extends RuntimeException {
        private final long imageId;

        DuplicateBodyImage(long imageId) {
            this.imageId = imageId;
        }

        public long imageId() {
            return imageId;
        }
    }

    private static String plainText(String value) {
        return value == null ? "" : value.replace("\r\n", "\n").replace('\r', '\n');
    }

    private static String optionalPlainText(String value) {
        String text = plainText(value);
        return text.isBlank() ? null : text;
    }

    public List<BodyImage> articleBodyImages(long articleId, TourLanguage language) {
        return bodyImages(CoverOwner.ARTICLE, articleId, language);
    }

    public List<BodyImage> bodyImages(CoverOwner owner, long ownerId, TourLanguage language) {
        return bodyImages(owner, ownerId).stream()
                .map(image -> bodyImage(image, language)).toList();
    }

    public Optional<BodyImage> articleBodyImage(long articleId, long imageId, TourLanguage language) {
        return bodyImage(CoverOwner.ARTICLE, articleId, imageId, language);
    }

    public Optional<BodyImage> bodyImage(CoverOwner owner, long ownerId, long imageId, TourLanguage language) {
        return images.findByIdAndRole(imageId, MediaImage.Role.BODY)
                .filter(image -> bodyOwner(image).filter(found -> found.equals(new BodyOwner(owner, ownerId))).isPresent())
                .map(image -> bodyImage(image, language));
    }

    public Optional<BodyImage> bodyImage(CoverOwner owner, long ownerId, UUID publicId, TourLanguage language) {
        return ownedBodyImage(owner, ownerId, publicId).map(image -> bodyImage(image, language));
    }

    private Optional<MediaImage> ownedBodyImage(CoverOwner owner, long ownerId, UUID publicId) {
        return images.findByPublicIdAndRole(publicId, MediaImage.Role.BODY)
                .filter(image -> bodyOwner(image).filter(found -> found.equals(new BodyOwner(owner, ownerId))).isPresent());
    }

    private BodyImage bodyImage(MediaImage image, TourLanguage language) {
        var localized = languageEditions.findById(new MediaLanguageEdition.Id(image.id, language));
        var bodyVariants = variants.findVariants(image.id).stream()
                .filter(variant -> variant.kind() == MediaVariantKind.INLINE_SMALL
                        || variant.kind() == MediaVariantKind.INLINE).toList();
        return new BodyImage(image.id, image.publicId, image.displayOrder, image.sourceSha256, image.modifiedAt,
                localized.map(text -> text.altText).orElse(""),
                localized.map(text -> text.caption == null ? "" : text.caption).orElse(""), bodyVariants);
    }

    public String articleBodyRevision(long articleId) {
        return bodyRevision(CoverOwner.ARTICLE, articleId);
    }

    public String bodyRevision(CoverOwner owner, long ownerId) {
        return bodyRevision(owner, ownerId, Map.of());
    }

    public String bodyRevision(CoverOwner owner, long ownerId, Map<BodyCaptionKey, String> captionOverrides) {
        var snapshot = bodyImages(owner, ownerId).stream()
                .map(image -> Arrays.asList(image.id, image.displayOrder, image.role, image.sourceSha256,
                        image.modifiedAt, variants.findVariants(image.id),
                        languageEditions.findByIdImageIdOrderByIdLanguage(image.id).stream()
                                .map(text -> Arrays.asList(text.id.language(), text.altText,
                                        captionOverrides.containsKey(new BodyCaptionKey(image.id, text.id.language()))
                                                ? optionalPlainText(captionOverrides.get(
                                                new BodyCaptionKey(image.id, text.id.language())))
                                                : text.caption))
                                .toList()))
                .toList();
        return snapshot.isEmpty() ? null : EditorRevision.revision(snapshot);
    }

    public String bodyCaption(CoverOwner owner, long ownerId, long imageId, TourLanguage language) {
        return bodyImage(owner, ownerId, imageId, language).map(BodyImage::caption)
                .orElseThrow(() -> new CatalogEditException(CatalogEditException.Code.NOT_FOUND));
    }

    public String bodyCaption(CoverOwner owner, long ownerId, UUID publicId, TourLanguage language) {
        return bodyImage(owner, ownerId, publicId, language).map(BodyImage::caption)
                .orElseThrow(() -> new CatalogEditException(CatalogEditException.Code.NOT_FOUND));
    }

    public boolean ownsArticleBodyImage(long articleId, long imageId) {
        return ownsBodyImage(CoverOwner.ARTICLE, articleId, imageId);
    }

    public boolean ownsBodyImage(CoverOwner owner, long ownerId, long imageId) {
        return bodyImage(owner, ownerId, imageId, TourLanguage.HY).isPresent();
    }

    public Optional<Long> articleBodyOwner(long imageId) {
        return images.findByIdAndRole(imageId, MediaImage.Role.BODY)
                .filter(image -> image.blogArticleId != null).map(image -> image.blogArticleId);
    }

    public Optional<BodyOwner> bodyOwner(long imageId) {
        return images.findByIdAndRole(imageId, MediaImage.Role.BODY).flatMap(MediaService::bodyOwner);
    }

    public Optional<BodyOwner> bodyOwner(UUID publicId) {
        return images.findByPublicIdAndRole(publicId, MediaImage.Role.BODY).flatMap(MediaService::bodyOwner);
    }

    private List<MediaImage> bodyImages(CoverOwner owner, long ownerId) {
        return switch (owner) {
            case ARTICLE -> images.findByBlogArticleIdAndRoleOrderByDisplayOrder(ownerId, MediaImage.Role.BODY);
            case SERVICE -> images.findByServiceTemplateIdAndRoleOrderByDisplayOrder(ownerId, MediaImage.Role.BODY);
            case TOUR -> images.findByTourTemplateIdAndRoleOrderByDisplayOrder(ownerId, MediaImage.Role.BODY);
            case COUNTRY -> List.of();
        };
    }

    private static Optional<BodyOwner> bodyOwner(MediaImage image) {
        if (image.blogArticleId != null) {
            return Optional.of(new BodyOwner(CoverOwner.ARTICLE, image.blogArticleId));
        }
        if (image.serviceTemplateId != null) {
            return Optional.of(new BodyOwner(CoverOwner.SERVICE, image.serviceTemplateId));
        }
        if (image.tourTemplateId != null) {
            return Optional.of(new BodyOwner(CoverOwner.TOUR, image.tourTemplateId));
        }
        return Optional.empty();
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
            languageEditions.save(new MediaLanguageEdition(image, text.language(), text.altText(),
                    text.caption().isEmpty() ? null : text.caption()));
        }
    }

    public Optional<VariantMetadata> articleCover(long articleId) {
        return variants.findArticleCover(articleId, MediaImage.Role.COVER, MediaVariantKind.DETAIL);
    }

    public Optional<VariantMetadata> serviceCover(long serviceId) {
        return variants.findServiceCover(serviceId, MediaImage.Role.COVER, MediaVariantKind.DETAIL);
    }

    public Optional<VariantMetadata> tourCover(long tourId) {
        return variants.findTourCover(tourId, MediaImage.Role.COVER, MediaVariantKind.DETAIL);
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
        var metadata = languageEditions.findByIdImageIdOrderByIdLanguage(image.id);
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

    public boolean hasMissingDetailCoverAltText(CoverOwner owner, long id, TourLanguage language) {
        return coverImage(owner, id)
                .filter(image -> variants.findVariants(image.id).stream()
                        .anyMatch(variant -> variant.kind() == MediaVariantKind.DETAIL))
                .map(image -> !ImageMarkers.hasVisibleText(altText(image.id, language)))
                .orElse(false);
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

    public record BodyOwner(CoverOwner owner, long id) {
    }

    public record BodyCaptionKey(long imageId, TourLanguage language) {
    }

    public record CoverState(Optional<VariantMetadata> detail, List<CoverText> publishedText,
                             Optional<String> revision) {
    }

    public record CoverChange(MediaUpload.PreparedImage approved, List<CoverText> reviewed,
                              boolean acknowledged, boolean remove) {
    }

    public String altText(long imageId, TourLanguage language) {
        return languageEditions.findAlt(imageId, language).orElse("");
    }

    public String coverCaption(long imageId, TourLanguage language) {
        return languageEditions.findCaption(imageId, language).orElse("");
    }

    public record CoverText(TourLanguage language, String altText, String caption) {
    }

    Optional<VariantMetadata> publicVariant(UUID publicId, MediaVariantKind kind, String digest) {
        return variants.findPublic(publicId, kind, digest, MediaImage.Role.COVER, LanguageEditionStatus.PUBLISHED);
    }

    Optional<VariantMetadata> publicBodyVariant(UUID publicId, MediaVariantKind kind, String digest) {
        return variants.findPublic(publicId, kind, digest, MediaImage.Role.BODY, LanguageEditionStatus.PUBLISHED);
    }

    Optional<VariantMetadata> preview(long id, MediaVariantKind kind) {
        return variants.findPreview(id, kind);
    }

    Optional<VariantMetadata> preview(UUID publicId, MediaVariantKind kind) {
        return variants.findPreview(publicId, kind);
    }

    Optional<byte[]> read(VariantMetadata variant) {
        return storage.read(variant.imageId(), variant.kind(), variant.payloadId(), variant.digest());
    }

    public record VariantMetadata(long imageId, UUID publicId, MediaVariantKind kind, long payloadId, String digest,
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

    public record BodyImage(long imageId, UUID publicId, int displayOrder, String sourceDigest, Instant modifiedAt,
                            String altText, String caption, List<VariantMetadata> variants) {
        public BodyImage {
            variants = List.copyOf(variants);
        }
    }

    public record BodyText(String altText, String caption) {
        public BodyText {
            altText = plainText(altText);
            caption = plainText(caption);
        }
    }

    private record LocalizedBodyText(String altText, String caption) {
    }

    public record CoverCandidate(long ownerId, long imageId, UUID publicId, MediaVariantKind kind, long payloadId,
                                 String digest, int width, int height, int byteCount, int quality,
                                 Instant modifiedAt) {
        PublicCover publicCover() {
            var metadata = new VariantMetadata(imageId, publicId, kind, payloadId, digest, width, height,
                    byteCount, quality, modifiedAt);
            return new PublicCover(metadata.publicUrl(), width, height);
        }
    }
}
