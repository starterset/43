package am.mghon._43.media;

import am.mghon._43.blog.BlogService;
import am.mghon._43.catalog.CatalogEditException;
import am.mghon._43.catalog.TourLanguage;
import am.mghon._43.foundation.RichText;
import am.mghon._43.media.MediaPreviewConfirmation.Review;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import java.util.stream.Collectors;

import static am.mghon._43.catalog.CatalogEditException.Code.INVALID_VALUE;
import static am.mghon._43.catalog.CatalogEditException.Code.REQUIRED_FOR_PUBLICATION;

@Service
public class InlineImageService {
    private final MediaService media;
    private final MediaPreviewConfirmation confirmations;
    private final BlogService blog;
    private final InlineImageRenderer renderer;

    InlineImageService(MediaService media, MediaPreviewConfirmation confirmations, BlogService blog,
                       InlineImageRenderer renderer) {
        this.media = media;
        this.confirmations = confirmations;
        this.blog = blog;
        this.renderer = renderer;
    }

    public Review reviewUpload(MultipartFile file, String token, String editor, long articleId, String revision,
                               Object formValues, boolean previewRequested) {
        return confirmations.reviewInline(file, token, editor, articleId, revision, formValues, previewRequested);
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
        return media.articleBodyImages(articleId, language).stream().map(image -> {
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

    public String articleRevision(long articleId) {
        return media.articleBodyRevision(articleId);
    }

    public void validateArticleBody(long articleId, TourLanguage language, List<Long> imageIds,
                                    Map<Long, String> submittedAltTexts, Map<Long, String> submittedCaptions,
                                    boolean requireAltText) {
        var images = media.articleBodyImages(articleId, language);
        Map<Long, MediaService.BodyImage> byId = images.stream()
                .collect(Collectors.toMap(MediaService.BodyImage::imageId, Function.identity()));
        Map<Long, String> updates = submittedAltTexts == null ? Map.of() : submittedAltTexts;
        Map<Long, String> captionUpdates = submittedCaptions == null ? Map.of() : submittedCaptions;
        for (var entry : updates.entrySet()) {
            MediaService.BodyImage image = byId.get(entry.getKey());
            String altText = plainText(entry.getValue());
            if (image == null || altText.length() > 250) {
                throw new CatalogEditException(INVALID_VALUE, "body");
            }
        }
        for (var entry : captionUpdates.entrySet()) {
            String caption = plainText(entry.getValue());
            if (!byId.containsKey(entry.getKey()) || caption.length() > 500) {
                throw new CatalogEditException(INVALID_VALUE, "body");
            }
        }
        for (long imageId : imageIds) {
            MediaService.BodyImage image = byId.get(imageId);
            if (image == null) {
                throw new CatalogEditException(INVALID_VALUE, "body");
            }
            String altText = updates.containsKey(imageId) ? plainText(updates.get(imageId)) : image.altText();
            if (requireAltText && !ImageMarkers.hasVisibleText(altText)) {
                throw new CatalogEditException(REQUIRED_FOR_PUBLICATION, "body");
            }
        }
    }

    public void saveArticleText(long articleId, TourLanguage language, Map<Long, String> altTexts,
                                Map<Long, String> captions) {
        media.saveArticleBodyText(articleId, language, altTexts, captions);
    }

    private static String plainText(String value) {
        return value == null ? "" : value.replace("\r\n", "\n").replace('\r', '\n');
    }

    public Optional<MediaService.VariantMetadata> publicVariant(long imageId, MediaVariantKind kind,
                                                                 String digest) {
        Optional<Long> owner = media.articleBodyOwner(imageId);
        if (owner.isEmpty()) {
            return Optional.empty();
        }
        boolean referenced = blog.publishedBodies(owner.orElseThrow()).stream().anyMatch(body -> {
            String safeBody = RichText.sanitizeForRender(body);
            try {
                return ImageMarkers.parse(safeBody, "body").imageIds().contains(imageId);
            } catch (CatalogEditException ignored) {
                return false;
            }
        });
        return referenced ? media.publicBodyVariant(imageId, kind, digest) : Optional.empty();
    }

    public String renderArticleBody(long articleId, TourLanguage language, String sanitizedHtml) {
        return renderer.render(sanitizedHtml, media.articleBodyImages(articleId, language));
    }

    public record EditorImage(long imageId, String marker, String previewUrl, int width, int height, String altText,
                              String caption, boolean altMissing) {
    }
}