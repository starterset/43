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
    private static final int MAX_UPLOAD_BATCH_SIZE = 5;
    private static final Set<String> RETAINED_ERRORS = Set.of(
            "editor.blog.inline.bytes", "editor.blog.inline.type", "editor.blog.inline.corrupt",
            "editor.blog.inline.dimensions", "editor.blog.inline.orientation", "editor.blog.inline.minimum",
            "editor.blog.inline.encoding", "editor.blog.inline.capacity", "editor.blog.inline.duplicate");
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

    public static int confirmationPosition(List<String> positions, int index, int fallback) {
        if (index < positions.size()) {
            String position = positions.get(index);
            if (position.matches("[1-9][0-9]?")) {
                return Integer.parseInt(position);
            }
        }
        return fallback;
    }

    public static List<String> uploadFilenames(List<MultipartFile> files) {
        return files.stream().filter(file -> !ImageUpload.missing(file))
                .map(file -> ImageUpload.filename(file.getOriginalFilename())).toList();
    }

    public BatchReview reviewUploads(List<MultipartFile> files, List<String> tokens, String editor, long articleId,
                                     String revision, Object formValues, boolean previewRequested) {
        return reviewUploads(files, tokens, List.of(), editor, articleId, revision, formValues, previewRequested, 0);
    }

    private static UploadOutcome error(int position, String filename, String messageKey, Long duplicateImageId) {
        return new UploadOutcome(position, filename, "error", messageKey, null, null, duplicateImageId, null);
    }

    public BatchReview reviewUploads(List<MultipartFile> files, List<String> tokens, List<String> positions,
                                     String editor, long articleId, String revision, Object formValues,
                                     boolean previewRequested, int positionOffset) {
        List<MultipartFile> batch = files == null ? List.of() : files;
        if (batch.size() > MAX_UPLOAD_BATCH_SIZE) {
            return new BatchReview(List.of(), "editor.blog.inline.batchLimit");
        }
        List<String> submittedTokens = tokens == null ? List.of() : tokens;
        var existingImages = media.bodyImages(MediaService.CoverOwner.ARTICLE, articleId, TourLanguage.HY);
        int remaining = Math.max(0, 12 - existingImages.size());
        Set<String> acceptedDigests = new HashSet<>();
        var results = new ArrayList<UploadOutcome>();
        int accepted = 0;
        for (int index = 0; index < batch.size(); index++) {
            MultipartFile file = batch.get(index);
            if (ImageUpload.missing(file)) {
                continue;
            }
            int position = index + 1;
            String filename = ImageUpload.filename(file.getOriginalFilename());
            String token = index < submittedTokens.size() ? submittedTokens.get(index) : null;
            if (accepted >= remaining) {
                discardSubmitted(token, editor);
                results.add(error(position, filename, "editor.blog.inline.capacity", null));
                continue;
            }
            boolean confirmThisFile = !previewRequested && token != null && !token.isBlank();
            int confirmationPosition = confirmationPosition(positions, index, position + positionOffset);
            try {
                Review review = confirmations.reviewInline(file, token, editor, articleId, revision,
                        Arrays.asList(formValues, confirmationPosition), !confirmThisFile, digest -> {
                            if (acceptedDigests.contains(digest)) {
                                throw new DuplicateBatchImage();
                            }
                            media.checkArticleBodyDuplicate(articleId, digest);
                        });
                if (review.sourceDigest() != null) {
                    acceptedDigests.add(review.sourceDigest());
                }
                if (review.previewUrl() != null) {
                    results.add(new UploadOutcome(position, filename, "preview", "editor.blog.inline.previewReady",
                            review.previewUrl(), review.token(), null, null, confirmationPosition));
                    accepted++;
                } else if (review.approved() != null) {
                    results.add(new UploadOutcome(position, filename, "ready", "editor.blog.inline.saved", null,
                            null, null, review.approved()));
                    accepted++;
                }
            } catch (MediaUpload.ProcessingBusy error) {
                for (int retryIndex = index; retryIndex < batch.size(); retryIndex++) {
                    MultipartFile unprocessed = batch.get(retryIndex);
                    if (ImageUpload.missing(unprocessed)) {
                        continue;
                    }
                    String retryToken = retryIndex < submittedTokens.size() ? submittedTokens.get(retryIndex) : null;
                    results.add(UploadOutcome.unprocessed(retryIndex + 1,
                            ImageUpload.filename(unprocessed.getOriginalFilename()), retryToken,
                            confirmationPosition(positions, retryIndex, retryIndex + 1 + positionOffset)));
                }
                return new BatchReview(results, null, error.retrySeconds());
            } catch (DuplicateBatchImage error) {
                discardSubmitted(token, editor);
                results.add(error(position, filename, "editor.blog.inline.duplicate", null));
            } catch (MediaService.DuplicateBodyImage error) {
                discardSubmitted(token, editor);
                results.add(error(position, filename, "editor.blog.inline.duplicate", error.imageId()));
            } catch (ImageUpload.InvalidImage error) {
                discardSubmitted(token, editor);
                results.add(error(position, filename, "editor.blog.inline." + error.reason(), null));
            }
        }
        return new BatchReview(results, null);
    }

    public BatchReview restoreUploads(List<String> tokens, List<String> filenames, List<String> positions, String editor) {
        List<String> submittedTokens = tokens == null ? List.of() : tokens;
        List<String> submittedNames = filenames == null ? List.of() : filenames;
        int count = Math.max(submittedTokens.size(), submittedNames.size());
        var results = new ArrayList<UploadOutcome>();
        for (int index = 0; index < count; index++) {
            String token = index < submittedTokens.size() ? submittedTokens.get(index) : null;
            String filename = index < submittedNames.size() ? submittedNames.get(index) : "";
            Optional<String> preview = previewUrl(token, editor);
            if (preview.isPresent()) {
                results.add(new UploadOutcome(index + 1, filename, "preview", "editor.blog.inline.previewReady",
                        preview.orElseThrow(), token, null, null, confirmationPosition(positions, index, index + 1)));
            } else if (!filename.isBlank()) {
                results.add(error(index + 1, filename, "editor.blog.inline.reselectRequired", null));
            }
        }
        return new BatchReview(results, null);
    }

    public List<UploadOutcome> restoreErrors(List<String> errors) {
        return errors.stream().limit(MAX_UPLOAD_BATCH_SIZE).map(value -> value.split(":", 3))
                .filter(parts -> parts.length == 3 && parts[0].matches("[1-9][0-9]?")
                        && RETAINED_ERRORS.contains(parts[1]))
                .map(parts -> error(Integer.parseInt(parts[0]), ImageUpload.filename(parts[2]), parts[1], null))
                .toList();
    }

    private void discardSubmitted(String token, String editor) {
        if (token != null && !token.isBlank()) {
            confirmations.discard(token, editor);
        }
    }

    private static final class DuplicateBatchImage extends RuntimeException {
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

    public record BatchReview(List<UploadOutcome> outcomes, String errorKey, int retryAfterSeconds) {
        public BatchReview {
            outcomes = List.copyOf(outcomes);
        }

        public BatchReview(List<UploadOutcome> outcomes, String errorKey) {
            this(outcomes, errorKey, 0);
        }

        public List<MediaUpload.PreparedImage> approvedImages() {
            return outcomes.stream().map(UploadOutcome::approved).filter(Objects::nonNull).toList();
        }

        public BatchReview saved() {
            return new BatchReview(outcomes.stream().map(UploadOutcome::saved).toList(), errorKey, retryAfterSeconds);
        }

        public List<String> unprocessedFilenames() {
            return outcomes.stream().filter(outcome -> outcome.status().equals("unprocessed"))
                    .map(UploadOutcome::filename).toList();
        }
    }

    public record UploadOutcome(int position, String filename, String status, String messageKey, String previewUrl,
                                String confirmation, Long duplicateImageId, MediaUpload.PreparedImage approved,
                                int confirmationPosition) {
        UploadOutcome(int position, String filename, String status, String messageKey, String previewUrl,
                      String confirmation, Long duplicateImageId, MediaUpload.PreparedImage approved) {
            this(position, filename, status, messageKey, previewUrl, confirmation, duplicateImageId, approved, position);
        }

        public static UploadOutcome unprocessed(int position, String filename, String token, int confirmationPosition) {
            return new UploadOutcome(position, filename, "unprocessed", "editor.blog.inline.unprocessed",
                    null, token, null, null, confirmationPosition);
        }

        public UploadOutcome atPosition(int newPosition) {
            return new UploadOutcome(newPosition, filename, status, messageKey, previewUrl, confirmation,
                    duplicateImageId, approved, confirmationPosition);
        }

        private UploadOutcome saved() {
            return approved == null ? this : new UploadOutcome(position, filename, "saved",
                    "editor.blog.inline.saved", null, null, duplicateImageId, null);
        }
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