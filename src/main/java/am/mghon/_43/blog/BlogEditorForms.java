package am.mghon._43.blog;

import am.mghon._43.catalog.TourLanguage;
import am.mghon._43.media.CoverCrop;
import am.mghon._43.media.CoverEditor;
import am.mghon._43.media.CoverEditor.CoverLanguage;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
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
            MultipartFile cover, String coverConfirmation, @Valid CoverCrop crop,
            UUID coverFormId) implements CoverEditor.Form {
    }

    record Shared(
            @NotNull(message = "{editor.validation.required}")
            @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate articleDate,
            @NotBlank(message = "{editor.validation.required}") String revision,
            MultipartFile cover, String coverConfirmation, @Valid CoverCrop crop,
            Map<TourLanguage, @Valid CoverLanguage> coverReview) implements CoverEditor.Form {
    }

    record LanguageEditionForm(String title, String summary, String body,
                       @NotBlank(message = "{editor.validation.required}") String revision,
                       Map<UUID, String> inlineAltTexts, Map<UUID, String> inlineCaptions,
                       Map<UUID, String> captionConflictChoices) {
        LanguageEditionForm(String title, String summary, String body, String revision) {
            this(title, summary, body, revision, Map.of(), Map.of(), Map.of());
        }

        LanguageEditionForm(String title, String summary, String body, String revision,
                    Map<UUID, String> inlineAltTexts, Map<UUID, String> inlineCaptions) {
            this(title, summary, body, revision, inlineAltTexts, inlineCaptions, Map.of());
        }

        BlogEditorService.Copy copy() {
            return new BlogEditorService.Copy(title, summary, body);
        }
    }

    record Transition(@NotBlank(message = "{editor.validation.required}") String revision) {
    }
}
