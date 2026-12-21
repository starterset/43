package am.mghon._43.blog;

import am.mghon._43.catalog.TourLanguage;
import am.mghon._43.media.CoverCrop;
import am.mghon._43.media.MediaService.CoverText;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.multipart.MultipartFile;

import java.time.LocalDate;
import java.util.Map;
import java.util.UUID;

final class BlogEditorForms {
    private BlogEditorForms() {
    }

    record Create(
            @NotNull(message = "{editor.validation.required}")
            @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate articleDate,
            MultipartFile cover, String coverConfirmation, @Valid CoverCrop crop, UUID coverFormId) {
    }

    record Shared(
            @NotNull(message = "{editor.validation.required}")
            @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate articleDate,
            @NotBlank(message = "{editor.validation.required}") String revision,
            MultipartFile cover, String coverConfirmation, @Valid CoverCrop crop,
            Map<TourLanguage, @Valid CoverLanguage> coverReview) {
    }

    record CoverLanguage(
            @Size(max = 250, message = "{editor.blog.cover.altLength}") String altText,
            @Size(max = 500, message = "{editor.blog.cover.captionLength}") String caption,
            String acknowledged) {
        CoverLanguage {
            altText = plainText(altText);
            caption = plainText(caption);
        }

        private static String plainText(String text) {
            return text == null ? "" : text.replace("\r\n", "\n").replace('\r', '\n');
        }

        CoverText text(TourLanguage language) {
            return new CoverText(language, altText, caption);
        }

        boolean isAcknowledged() {
            return "true".equals(acknowledged);
        }
    }

    record Translation(String title, String summary, String body,
                       @NotBlank(message = "{editor.validation.required}") String revision) {
        BlogEditorService.Copy copy() {
            return new BlogEditorService.Copy(title, summary, body);
        }
    }

    record Transition(@NotBlank(message = "{editor.validation.required}") String revision) {
    }
}
