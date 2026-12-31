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

import static am.mghon._43.catalog.CatalogEditException.Code.*;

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

    private static UploadOutcome error(int position, String filename, String messageKey, UUID duplicateImageId) {
        return new UploadOutcome(position, filename, "error", messageKey, null, null, duplicateImageId, null);
    }

    public BodyReplacementPreview reviewBodyReplacement(MediaService.CoverOwner owner, long ownerId, UUID publicId,
                                                        BodyReplacementForm form, MultipartFile replacementFile,
                                                        String editor, String revision, Object formValues,
                                                        List<GalleryField> publishedFields) {
        if ("cancel".equals(form.bodyReplacementAction())) {
            confirmations.discard(form.bodyReplacementConfirmation(), editor);
            return new BodyReplacementPreview(null, List.of(), null, null, null, 0, true);
        }
        long imageId = media.requireBodyImage(owner, ownerId, publicId);
        List<ReplacementLanguage> languages = replacementLanguages(owner, ownerId, publicId, publishedFields,
                form.bodyReplacementReview());
        String contextRevision = replacementContextRevision(owner, ownerId, publicId, publishedFields);
        var reviewed = languages.stream().map(language -> List.of(language.language(), language.altText(),
                language.caption())).toList();
        try {
            Review review = confirmations.reviewInline(replacementFile,
                    form.bodyReplacementConfirmation(), editor, ownerId, revision,
                    Arrays.asList(owner, imageId, contextRevision, formValues, reviewed),
                    !"confirm".equals(form.bodyReplacementAction()),
                    digest -> media.checkBodyReplacementDuplicate(owner, ownerId, imageId, digest));
            String errorKey = review.previewUrl() == null && review.approved() == null
                    ? "editor.mediaReplacement.reselectRequired" : null;
            return new BodyReplacementPreview(review, languages, contextRevision, errorKey, null, 0, false);
        } catch (MediaService.DuplicateBodyImage error) {
            confirmations.discard(form.bodyReplacementConfirmation(), editor);
            return new BodyReplacementPreview(null, languages, contextRevision,
                    "editor.blog.inline.duplicate", media.imagePublicId(error.imageId()).orElse(null), 0, false);
        } catch (ImageUpload.InvalidImage error) {
            confirmations.discard(form.bodyReplacementConfirmation(), editor);
            return new BodyReplacementPreview(null, languages, contextRevision,
                    "editor.blog.inline." + error.reason(), null, 0, false);
        } catch (MediaUpload.ProcessingBusy error) {
            confirmations.discard(form.bodyReplacementConfirmation(), editor);
            return new BodyReplacementPreview(null, languages, contextRevision,
                    "editor.blog.inline.busy", null, error.retrySeconds(), false);
        }
    }

    public void addArticleImage(long articleId, TourLanguage language, MediaUpload.PreparedImage prepared,
                                String altText, String caption) {
        media.addArticleBodyImage(articleId, language, prepared, altText, caption);
    }

    public ReplacementCommit replaceBodyImage(MediaService.CoverOwner owner, long ownerId, UUID publicId,
                                              String expectedContextRevision, MediaUpload.PreparedImage prepared,
                                              Map<TourLanguage, BodyReplacementForm.ReviewText> submittedReview,
                                              List<GalleryField> publishedFields) {
        long imageId = media.requireBodyImage(owner, ownerId, publicId);
        String currentContextRevision = replacementContextRevision(owner, ownerId, publicId, publishedFields);
        if (!EditorRevision.matches(expectedContextRevision, currentContextRevision)) {
            throw new CatalogEditException(STALE_EDIT);
        }
        var languages = replacementLanguages(owner, ownerId, publicId, publishedFields, submittedReview);
        Set<TourLanguage> expectedLanguages = languages.stream().map(ReplacementLanguage::language)
                .collect(Collectors.toSet());
        if (submittedReview == null || !submittedReview.keySet().equals(expectedLanguages)
                || languages.stream().anyMatch(language -> !language.acknowledged())) {
            throw new CatalogEditException(INVALID_VALUE, "body");
        }
        var reviewed = new LinkedHashMap<TourLanguage, MediaService.BodyText>();
        for (ReplacementLanguage language : languages) {
            if (!ImageMarkers.hasVisibleText(language.altText()) || language.altText().length() > 250
                    || language.caption().length() > 500) {
                throw new CatalogEditException(language.altText().isBlank() ? REQUIRED_FOR_PUBLICATION : INVALID_VALUE,
                        "body");
            }
            reviewed.put(language.language(), new MediaService.BodyText(language.altText(), language.caption()));
        }
        Map<TourLanguage, MediaService.BodyText> previous = media.replaceBodyImage(owner, ownerId, imageId,
                prepared, reviewed);
        return new ReplacementCommit(previous, reviewed, media.bodyRevision(owner, ownerId));
    }

    private List<ReplacementLanguage> replacementLanguages(MediaService.CoverOwner owner, long ownerId,
                                                           UUID publicId, List<GalleryField> publishedFields,
                                                           Map<TourLanguage, BodyReplacementForm.ReviewText> submitted) {
        Map<TourLanguage, List<String>> affected = publishedFields.stream()
                .filter(field -> ImageMarkers.references(RichText.sanitizeForRender(field.html()), publicId, false))
                .collect(Collectors.groupingBy(GalleryField::language,
                        Collectors.mapping(GalleryField::name, Collectors.toList())));
        return affected.entrySet().stream()
                .sorted(Map.Entry.comparingByKey(Comparator.comparing(TourLanguage::name)))
                .map(entry -> {
                    var stored = media.bodyImage(owner, ownerId, publicId, entry.getKey())
                            .orElseThrow(() -> new CatalogEditException(CatalogEditException.Code.NOT_FOUND));
                    var review = submitted == null ? null : submitted.get(entry.getKey());
                    return new ReplacementLanguage(entry.getKey(), entry.getValue(),
                            review == null ? stored.altText() : review.altText(),
                            review == null ? stored.caption() : review.caption(),
                            review != null && review.isAcknowledged());
                }).toList();
    }

    public String replacementContextRevision(MediaService.CoverOwner owner, long ownerId, UUID publicId,
                                             List<GalleryField> publishedFields) {
        List<Object> references = publishedFields.stream()
                .filter(field -> ImageMarkers.references(RichText.sanitizeForRender(field.html()), publicId, false))
                .map(field -> (Object) List.of(field.language(), field.name(),
                        RichText.sanitizeForRender(field.html())))
                .toList();
        return EditorRevision.revision(owner, ownerId, publicId, media.bodyRevision(owner, ownerId), references);
    }

    public Map<MediaService.BodyCaptionKey, String> captionOverrides(MediaService.CoverOwner owner, long ownerId,
                                                                     InlineCaptionConflicts.State conflicts,
                                                                     TourLanguage language) {
        if (conflicts == null) {
            return Map.of();
        }
        return conflicts.conflicts().values().stream().collect(Collectors.toMap(
                conflict -> new MediaService.BodyCaptionKey(
                        media.requireBodyImage(owner, ownerId, conflict.imageId()), language),
                InlineCaptionConflicts.Conflict::reviewedCaption));
    }

    public Map<UUID, String> resolveCaptionConflicts(MediaService.CoverOwner owner, long ownerId,
                                                     TourLanguage language, String originalRevision,
                                                     String currentRevision, String normalizedBodyRevision,
                                                     String revisionWithNormalizedBody,
                                                     InlineCaptionConflicts.State conflicts,
                                                     Map<UUID, String> captions, Map<UUID, String> choices) {
        Map<UUID, String> pending = captions == null ? Map.of() : captions;
        if (conflicts == null) {
            return pending;
        }
        if (!EditorRevision.matches(originalRevision, conflicts.revision())) {
            throw new CatalogEditException(STALE_EDIT);
        }
        var resolved = new LinkedHashMap<>(pending);
        for (InlineCaptionConflicts.Conflict conflict : conflicts.conflicts().values()) {
            String choice = choices == null ? conflict.choice() : choices.getOrDefault(conflict.imageId(),
                    conflict.choice());
            if (choice == null || choice.isBlank()) {
                throw new CatalogEditException(CAPTION_CONFLICT);
            }
            switch (choice) {
                case "KEEP_MY_EDIT" -> resolved.put(conflict.imageId(), pending.getOrDefault(conflict.imageId(),
                        conflict.pendingCaption()));
                case "USE_REVIEWED" -> resolved.put(conflict.imageId(), conflict.reviewedCaption());
                case "EDIT_MANUALLY" -> {
                    if (!pending.containsKey(conflict.imageId())) {
                        throw new CatalogEditException(CAPTION_CONFLICT);
                    }
                }
                default -> throw new CatalogEditException(CAPTION_CONFLICT);
            }
        }
        if (!EditorRevision.matches(normalizedBodyRevision, conflicts.bodyRevision())
                || !EditorRevision.matches(revisionWithNormalizedBody, conflicts.revision())) {
            throw new CatalogEditException(STALE_EDIT);
        }
        if (!EditorRevision.matches(currentRevision, originalRevision)) {
            var latest = new LinkedHashMap<UUID, String>();
            for (InlineCaptionConflicts.Conflict conflict : conflicts.conflicts().values()) {
                String caption;
                try {
                    caption = media.bodyCaption(owner, ownerId, conflict.imageId(), language);
                } catch (CatalogEditException error) {
                    throw new CatalogEditException(STALE_EDIT);
                }
                if (!caption.equals(conflict.reviewedCaption())) {
                    latest.put(conflict.imageId(), caption);
                }
            }
            if (latest.isEmpty()) {
                throw new CatalogEditException(STALE_EDIT);
            }
            throw new StaleCaptionConflictsException(latest, resolved);
        }
        return resolved;
    }

    public List<EditorImage> editorImages(long articleId, TourLanguage language, Map<UUID, String> altOverrides,
                                          Map<UUID, String> captionOverrides) {
        return editorImages(MediaService.CoverOwner.ARTICLE, articleId, language, altOverrides, captionOverrides);
    }

    public boolean hasMissingDetailCoverAltText(MediaService.CoverOwner owner, long ownerId, TourLanguage language) {
        return media.hasMissingDetailCoverAltText(owner, ownerId, language);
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

    public List<EditorImage> editorImages(MediaService.CoverOwner owner, long ownerId, TourLanguage language,
                                          Map<UUID, String> altOverrides, Map<UUID, String> captionOverrides) {
        return media.bodyImages(owner, ownerId, language).stream().map(image -> {
            var preview = image.variants().stream()
                    .filter(variant -> variant.kind() == MediaVariantKind.INLINE_SMALL).findFirst().orElseThrow();
            String altText = altOverrides != null && altOverrides.containsKey(image.publicId())
                    ? plainText(altOverrides.get(image.publicId())) : image.altText();
            String caption = captionOverrides != null && captionOverrides.containsKey(image.publicId())
                    ? plainText(captionOverrides.get(image.publicId())) : image.caption();
            return new EditorImage(image.publicId(), "[image:" + image.publicId() + "]", preview.previewUrl(),
                    preview.width(), preview.height(), altText, caption, !ImageMarkers.hasVisibleText(altText));
        }).toList();
    }

    public boolean hasPendingText(MediaService.CoverOwner owner, long ownerId, TourLanguage language,
                                  Map<UUID, String> altOverrides, Map<UUID, String> captionOverrides) {
        List<EditorImage> saved = editorImages(owner, ownerId, language, Map.of(), Map.of());
        List<EditorImage> submitted = editorImages(owner, ownerId, language, altOverrides, captionOverrides);
        if (saved.size() != submitted.size()) {
            return true;
        }
        for (int index = 0; index < saved.size(); index++) {
            EditorImage savedImage = saved.get(index);
            EditorImage submittedImage = submitted.get(index);
            if (!savedImage.publicId().equals(submittedImage.publicId())
                    || !Objects.equals(savedImage.altText(), submittedImage.altText())
                    || !Objects.equals(savedImage.caption(), submittedImage.caption())) {
                return true;
            }
        }
        return false;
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
                results.add(error(position, filename, "editor.blog.inline.duplicate",
                        media.imagePublicId(error.imageId()).orElse(null)));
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
                                       GalleryAction action, UUID publicId, String confirmation, String currentRevision,
                                       Map<String, String> submittedFields, Map<UUID, String> captions,
                                       Supplier<List<GalleryField>> savedFields, Supplier<String> updatedRevision) {
        var image = media.bodyImage(owner, ownerId, publicId, language)
                .orElseThrow(() -> new CatalogEditException(CatalogEditException.Code.NOT_FOUND));
        long imageId = image.imageId();
        if (action == GalleryAction.CANCEL) {
            return new GalleryResult(currentRevision, null, List.of(), false, false);
        }
        if (action == GalleryAction.UP || action == GalleryAction.DOWN) {
            media.moveBodyImage(owner, ownerId, imageId, action == GalleryAction.UP ? -1 : 1);
            return new GalleryResult(updatedRevision.get(), null, List.of(), false, false);
        }
        List<GalleryReference> references = new ArrayList<>();
        submittedFields.forEach((field, html) -> {
            if (ImageMarkers.references(RichText.sanitizeForRender(html), publicId, true)) {
                references.add(new GalleryReference(language, field, true));
            }
        });
        savedFields.get().stream()
                .filter(field -> ImageMarkers.references(RichText.sanitizeForRender(field.html()), publicId, false))
                .map(field -> new GalleryReference(field.language(), field.name(), false))
                .forEach(references::add);
        if (!references.isEmpty()) {
            return new GalleryResult(currentRevision, null, references, false, false);
        }
        boolean pendingCaption = captions != null && captions.containsKey(publicId)
                && !plainText(captions.get(publicId)).equals(image.caption());
        String expectedConfirmation = EditorRevision.revision(owner, ownerId, language, publicId, currentRevision,
                pendingCaption);
        if (action == GalleryAction.DELETE) {
            return new GalleryResult(currentRevision, expectedConfirmation, List.of(), pendingCaption, false);
        }
        if (!EditorRevision.matches(confirmation, expectedConfirmation)) {
            String previousCaptionState = EditorRevision.revision(owner, ownerId, language, publicId, currentRevision,
                    !pendingCaption);
            if (EditorRevision.matches(confirmation, previousCaptionState)) {
                return new GalleryResult(currentRevision, expectedConfirmation, List.of(), pendingCaption, false);
            }
            throw new CatalogEditException(CatalogEditException.Code.STALE_EDIT);
        }
        media.deleteBodyImage(owner, ownerId, imageId);
        return new GalleryResult(updatedRevision.get(), null, List.of(), false, true);
    }

    public Optional<MediaService.VariantMetadata> publicVariant(UUID publicId, MediaVariantKind kind,
                                                                String digest) {
        Optional<MediaService.BodyOwner> owner = media.bodyOwner(publicId);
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
                return ImageMarkers.parse(safeBody, "body").imageIds().contains(publicId);
            } catch (CatalogEditException ignored) {
                return false;
            }
        });
        return referenced ? media.publicBodyVariant(publicId, kind, digest) : Optional.empty();
    }

    public enum GalleryAction {
        UP, DOWN, DELETE, CONFIRM, CANCEL
    }

    public record GalleryField(TourLanguage language, String name, String html) {
    }

    public record ReplacementLanguage(TourLanguage language, List<String> fields, String altText, String caption,
                                      boolean acknowledged) {
        public ReplacementLanguage {
            fields = List.copyOf(fields);
        }
    }

    public void validateArticleBody(long articleId, TourLanguage language, List<UUID> imageIds,
                                    Map<UUID, String> submittedAltTexts, Map<UUID, String> submittedCaptions,
                                    boolean requireAltText) {
        validateBody(MediaService.CoverOwner.ARTICLE, articleId, language, imageIds, submittedAltTexts,
                submittedCaptions, requireAltText, "body");
    }

    public record ReplacementCommit(Map<TourLanguage, MediaService.BodyText> previous,
                                    Map<TourLanguage, MediaService.BodyText> reviewed, String bodyRevision) {
        public ReplacementCommit {
            previous = Map.copyOf(previous);
            reviewed = Map.copyOf(reviewed);
        }
    }

    public record BodyReplacementResult(String revision, ReplacementCommit commit) {
    }

    public void validateBody(MediaService.CoverOwner owner, long ownerId, TourLanguage language, List<UUID> imageIds,
                             Map<UUID, String> submittedAltTexts, Map<UUID, String> submittedCaptions,
                             boolean requireAltText, String field) {
        var images = media.bodyImages(owner, ownerId, language);
        Map<UUID, MediaService.BodyImage> byId = images.stream()
                .collect(Collectors.toMap(MediaService.BodyImage::publicId, Function.identity()));
        Map<UUID, String> updates = submittedAltTexts == null ? Map.of() : submittedAltTexts;
        Map<UUID, String> captionUpdates = submittedCaptions == null ? Map.of() : submittedCaptions;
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
        for (UUID publicId : imageIds) {
            MediaService.BodyImage image = byId.get(publicId);
            if (image == null) {
                throw new CatalogEditException(INVALID_VALUE, field);
            }
            String altText = updates.containsKey(publicId) ? plainText(updates.get(publicId)) : image.altText();
            if (requireAltText && !ImageMarkers.hasVisibleText(altText)) {
                throw new CatalogEditException(REQUIRED_FOR_PUBLICATION, field);
            }
        }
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

    public void saveArticleText(long articleId, TourLanguage language, Map<UUID, String> altTexts,
                                Map<UUID, String> captions) {
        saveBodyText(MediaService.CoverOwner.ARTICLE, articleId, language, altTexts, captions, "body");
    }

    public record GalleryReference(TourLanguage language, String name, boolean submitted) {
    }

    public String articleRevision(long articleId) {
        return media.articleBodyRevision(articleId);
    }

    public void saveBodyText(MediaService.CoverOwner owner, long ownerId, TourLanguage language,
                             Map<UUID, String> altTexts, Map<UUID, String> captions, String field) {
        media.saveBodyText(owner, ownerId, language, internalImageValues(owner, ownerId, language, altTexts, field),
                internalImageValues(owner, ownerId, language, captions, field), field);
    }

    private Map<Long, String> internalImageValues(MediaService.CoverOwner owner, long ownerId, TourLanguage language,
                                                  Map<UUID, String> values, String field) {
        if (values == null || values.isEmpty()) {
            return Map.of();
        }
        Map<UUID, Long> imageIds = media.bodyImages(owner, ownerId, language).stream()
                .collect(Collectors.toMap(MediaService.BodyImage::publicId, MediaService.BodyImage::imageId));
        var internalValues = new LinkedHashMap<Long, String>();
        values.forEach((publicId, value) -> {
            Long imageId = imageIds.get(publicId);
            if (imageId == null) {
                throw new CatalogEditException(INVALID_VALUE, field);
            }
            internalValues.put(imageId, value);
        });
        return internalValues;
    }

    public record BodyReplacementPreview(Review review, List<ReplacementLanguage> languages,
                                         String contextRevision, String errorKey, UUID duplicateImageId,
                                         int retryAfterSeconds, boolean cancelled) {
        public BodyReplacementPreview {
            languages = List.copyOf(languages);
        }
    }

    public static final class StaleCaptionConflictsException extends RuntimeException {
        private final Map<UUID, String> latestCaptions;
        private final Map<UUID, String> submittedCaptions;

        public StaleCaptionConflictsException(Map<UUID, String> latestCaptions,
                                              Map<UUID, String> submittedCaptions) {
            this.latestCaptions = Map.copyOf(latestCaptions);
            this.submittedCaptions = Map.copyOf(submittedCaptions);
        }

        public Map<UUID, String> latestCaptions() {
            return latestCaptions;
        }

        public Map<UUID, String> submittedCaptions() {
            return submittedCaptions;
        }
    }

    public record UploadOutcome(int position, String filename, String status, String messageKey, String previewUrl,
                                String confirmation, UUID duplicateImageId, MediaUpload.PreparedImage approved,
                                int confirmationPosition) {
        UploadOutcome(int position, String filename, String status, String messageKey, String previewUrl,
                      String confirmation, UUID duplicateImageId, MediaUpload.PreparedImage approved) {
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

    private static String plainText(String value) {
        return value == null ? "" : value.replace("\r\n", "\n").replace('\r', '\n');
    }

    public record GalleryResult(String revision, String confirmation, List<GalleryReference> references,
                                boolean pendingCaption, boolean deleted) {
        public Map<UUID, String> retained(Map<UUID, String> values, UUID imageId) {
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

    public record EditorImage(UUID publicId, String marker, String previewUrl, int width, int height,
                              String altText, String caption, boolean altMissing) {
    }
}