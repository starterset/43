package am.mghon._43.media;

import am.mghon._43.blog.BlogService;
import am.mghon._43.catalog.CatalogEditException;
import am.mghon._43.catalog.CatalogService;
import am.mghon._43.catalog.TourLanguage;
import am.mghon._43.foundation.EditorRevision;
import am.mghon._43.foundation.RichText;
import am.mghon._43.media.MediaPreviewConfirmation.Review;
import am.mghon._43.showcase.ServiceShowcaseService;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import java.util.*;
import java.util.function.Function;
import java.util.function.Supplier;
import java.util.stream.Collectors;

import static am.mghon._43.catalog.CatalogEditException.Code.INVALID_VALUE;
import static am.mghon._43.catalog.CatalogEditException.Code.REQUIRED_FOR_PUBLICATION;

@Service
public class InlineImageService {
    private final MediaService media;
    private final MediaPreviewConfirmation confirmations;
    private final BlogService blog;
    private final ServiceShowcaseService services;
    private final CatalogService catalog;
    private final InlineImageRenderer renderer;

    InlineImageService(MediaService media, MediaPreviewConfirmation confirmations, BlogService blog,
                       ServiceShowcaseService services, CatalogService catalog, InlineImageRenderer renderer) {
        this.media = media;
        this.confirmations = confirmations;
        this.blog = blog;
        this.services = services;
        this.catalog = catalog;
        this.renderer = renderer;
    }

    public static String withBodyRevision(String copyRevision, String bodyRevision) {
        return bodyRevision == null ? copyRevision : EditorRevision.revision(copyRevision, bodyRevision);
    }

    public void discardPreview(String token, String editor) {
        confirmations.discard(token, editor);
    }

    public Optional<String> previewUrl(String token, String editor) {
        return confirmations.previewUrl(token, editor);
    }

    public void addArticleImage(long articleId, TourLanguage language, MediaUpload.PreparedImage prepared,
                                String altText, String caption) {
        media.addArticleBodyImage(articleId, language, prepared, altText, caption);
    }

    public List<EditorImage> editorImages(long articleId, TourLanguage language, Map<Long, String> altOverrides,
                                          Map<Long, String> captionOverrides) {
        return editorImages(MediaService.CoverOwner.ARTICLE, articleId, language, altOverrides, captionOverrides);
    }

    public List<EditorImage> editorImages(MediaService.CoverOwner owner, long ownerId, TourLanguage language,
                                          Map<Long, String> altOverrides, Map<Long, String> captionOverrides) {
        return media.bodyImages(owner, ownerId, language).stream().map(image -> {
            var preview = image.variants().stream()
                    .filter(variant -> variant.kind() == MediaVariantKind.INLINE_SMALL).findFirst().orElseThrow();
            String altText = altOverrides != null && altOverrides.containsKey(image.imageId())
                    ? plainText(altOverrides.get(image.imageId())) : image.altText();
            String caption = captionOverrides != null && captionOverrides.containsKey(image.imageId())
                    ? plainText(captionOverrides.get(image.imageId())) : image.caption();
            return new EditorImage(image.imageId(), "[image:" + image.imageId() + "]", preview.previewUrl(),
                    preview.width(), preview.height(), altText, caption, !ImageMarkers.hasVisibleText(altText));
        }).toList();
    }

    public Review reviewUpload(MultipartFile file, String token, String editor, long articleId, String revision,
                               Object formValues, boolean previewRequested) {
        if (!ImageUpload.missing(file)) {
            media.checkArticleBodyCapacity(articleId);
        }
        return confirmations.reviewInline(file, token, editor, articleId, revision, formValues, previewRequested,
                digest -> media.checkArticleBodyDuplicate(articleId, digest));
    }

    public String bodyRevision(MediaService.CoverOwner owner, long ownerId) {
        return media.bodyRevision(owner, ownerId);
    }

    public GalleryResult manageGallery(MediaService.CoverOwner owner, long ownerId, TourLanguage language,
                                       GalleryAction action, long imageId, String confirmation, String currentRevision,
                                       Map<String, String> submittedFields, Map<Long, String> captions,
                                       Supplier<List<GalleryField>> savedFields, Supplier<String> updatedRevision) {
        var image = media.bodyImage(owner, ownerId, imageId, language)
                .orElseThrow(() -> new CatalogEditException(CatalogEditException.Code.NOT_FOUND));
        if (action == GalleryAction.CANCEL) {
            return new GalleryResult(currentRevision, null, List.of(), false, false);
        }
        if (action == GalleryAction.UP || action == GalleryAction.DOWN) {
            media.moveBodyImage(owner, ownerId, imageId, action == GalleryAction.UP ? -1 : 1);
            return new GalleryResult(updatedRevision.get(), null, List.of(), false, false);
        }
        List<GalleryReference> references = new ArrayList<>();
        submittedFields.forEach((field, html) -> {
            if (ImageMarkers.references(RichText.sanitizeForRender(html), imageId, true)) {
                references.add(new GalleryReference(language, field, true));
            }
        });
        savedFields.get().stream()
                .filter(field -> ImageMarkers.references(RichText.sanitizeForRender(field.html()), imageId, false))
                .map(field -> new GalleryReference(field.language(), field.name(), false))
                .forEach(references::add);
        if (!references.isEmpty()) {
            return new GalleryResult(currentRevision, null, references, false, false);
        }
        boolean pendingCaption = captions != null && captions.containsKey(imageId)
                && !plainText(captions.get(imageId)).equals(image.caption());
        String expectedConfirmation = EditorRevision.revision(owner, ownerId, language, imageId, currentRevision,
                pendingCaption);
        if (action == GalleryAction.DELETE) {
            return new GalleryResult(currentRevision, expectedConfirmation, List.of(), pendingCaption, false);
        }
        if (!EditorRevision.matches(confirmation, expectedConfirmation)) {
            String previousCaptionState = EditorRevision.revision(owner, ownerId, language, imageId, currentRevision,
                    !pendingCaption);
            if (EditorRevision.matches(confirmation, previousCaptionState)) {
                return new GalleryResult(currentRevision, expectedConfirmation, List.of(), pendingCaption, false);
            }
            throw new CatalogEditException(CatalogEditException.Code.STALE_EDIT);
        }
        media.deleteBodyImage(owner, ownerId, imageId);
        return new GalleryResult(updatedRevision.get(), null, List.of(), false, true);
    }

    public Optional<MediaService.VariantMetadata> publicVariant(long imageId, MediaVariantKind kind,
                                                                String digest) {
        Optional<MediaService.BodyOwner> owner = media.bodyOwner(imageId);
        if (owner.isEmpty()) {
            return Optional.empty();
        }
        var bodyOwner = owner.orElseThrow();
        List<String> publishedFields = switch (bodyOwner.owner()) {
            case ARTICLE -> blog.publishedBodies(bodyOwner.id());
            case SERVICE -> services.publishedDescriptions(bodyOwner.id());
            case TOUR -> catalog.publishedInlineFields(bodyOwner.id());
            case COUNTRY -> List.of();
        };
        boolean referenced = publishedFields.stream().anyMatch(body -> {
            String safeBody = RichText.sanitizeForRender(body);
            try {
                return ImageMarkers.parse(safeBody, "body").imageIds().contains(imageId);
            } catch (CatalogEditException ignored) {
                return false;
            }
        });
        return referenced ? media.publicBodyVariant(imageId, kind, digest) : Optional.empty();
    }

    public enum GalleryAction {
        UP, DOWN, DELETE, CONFIRM, CANCEL
    }

    public record GalleryField(TourLanguage language, String name, String html) {
    }

    public record GalleryReference(TourLanguage language, String name, boolean submitted) {
    }

    public String articleRevision(long articleId) {
        return media.articleBodyRevision(articleId);
    }

    public void validateArticleBody(long articleId, TourLanguage language, List<Long> imageIds,
                                    Map<Long, String> submittedAltTexts, Map<Long, String> submittedCaptions,
                                    boolean requireAltText) {
        validateBody(MediaService.CoverOwner.ARTICLE, articleId, language, imageIds, submittedAltTexts,
                submittedCaptions, requireAltText, "body");
    }

    public void validateBody(MediaService.CoverOwner owner, long ownerId, TourLanguage language, List<Long> imageIds,
                             Map<Long, String> submittedAltTexts, Map<Long, String> submittedCaptions,
                             boolean requireAltText, String field) {
        var images = media.bodyImages(owner, ownerId, language);
        Map<Long, MediaService.BodyImage> byId = images.stream()
                .collect(Collectors.toMap(MediaService.BodyImage::imageId, Function.identity()));
        Map<Long, String> updates = submittedAltTexts == null ? Map.of() : submittedAltTexts;
        Map<Long, String> captionUpdates = submittedCaptions == null ? Map.of() : submittedCaptions;
        for (var entry : updates.entrySet()) {
            MediaService.BodyImage image = byId.get(entry.getKey());
            String altText = plainText(entry.getValue());
            if (image == null || altText.length() > 250) {
                throw new CatalogEditException(INVALID_VALUE, field);
            }
        }
        for (var entry : captionUpdates.entrySet()) {
            String caption = plainText(entry.getValue());
            if (!byId.containsKey(entry.getKey()) || caption.length() > 500) {
                throw new CatalogEditException(INVALID_VALUE, field);
            }
        }
        for (long imageId : imageIds) {
            MediaService.BodyImage image = byId.get(imageId);
            if (image == null) {
                throw new CatalogEditException(INVALID_VALUE, field);
            }
            String altText = updates.containsKey(imageId) ? plainText(updates.get(imageId)) : image.altText();
            if (requireAltText && !ImageMarkers.hasVisibleText(altText)) {
                throw new CatalogEditException(REQUIRED_FOR_PUBLICATION, field);
            }
        }
    }

    public void saveArticleText(long articleId, TourLanguage language, Map<Long, String> altTexts,
                                Map<Long, String> captions) {
        saveBodyText(MediaService.CoverOwner.ARTICLE, articleId, language, altTexts, captions, "body");
    }

    public void saveBodyText(MediaService.CoverOwner owner, long ownerId, TourLanguage language,
                             Map<Long, String> altTexts, Map<Long, String> captions, String field) {
        media.saveBodyText(owner, ownerId, language, altTexts, captions, field);
    }

    private static String plainText(String value) {
        return value == null ? "" : value.replace("\r\n", "\n").replace('\r', '\n');
    }

    public record GalleryResult(String revision, String confirmation, List<GalleryReference> references,
                                boolean pendingCaption, boolean deleted) {
        public Map<Long, String> retained(Map<Long, String> values, long imageId) {
            if (!deleted || values == null) {
                return values;
            }
            var retained = new LinkedHashMap<>(values);
            retained.remove(imageId);
            return retained;
        }
    }

    public String renderArticleBody(long articleId, TourLanguage language, String sanitizedHtml) {
        return render(MediaService.CoverOwner.ARTICLE, articleId, language, sanitizedHtml);
    }

    public String renderServiceDescription(long serviceId, TourLanguage language, String sanitizedHtml) {
        return render(MediaService.CoverOwner.SERVICE, serviceId, language, sanitizedHtml);
    }

    public String renderTourField(long tourId, TourLanguage language, String sanitizedHtml) {
        return render(MediaService.CoverOwner.TOUR, tourId, language, sanitizedHtml);
    }

    private String render(MediaService.CoverOwner owner, long ownerId, TourLanguage language, String sanitizedHtml) {
        return renderer.render(sanitizedHtml, media.bodyImages(owner, ownerId, language));
    }

    public record EditorImage(long imageId, String marker, String previewUrl, int width, int height, String altText,
                              String caption, boolean altMissing) {
    }
}