package am.mghon._43.showcase;

import am.mghon._43.catalog.TourLanguage;
import am.mghon._43.media.CoverCrop;
import am.mghon._43.media.CoverEditor;
import am.mghon._43.media.CoverEditor.CoverLanguage;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.springframework.web.multipart.MultipartFile;

import java.util.Map;
import java.util.UUID;

final class ServiceEditorForms {
    private ServiceEditorForms() {
    }

    record Create(
            @NotBlank(message = "{editor.validation.required}")
            @Size(max = 100, message = "{editor.validation.size}") String serviceKey,
            @NotNull(message = "{editor.validation.required}") Integer order,
            MultipartFile cover, String coverConfirmation, @Valid CoverCrop crop,
            UUID coverFormId) implements CoverEditor.Form {
    }

    record Shared(
            @NotNull(message = "{editor.validation.required}") Integer order,
            @NotBlank(message = "{editor.validation.required}") String revision,
            MultipartFile cover, String coverConfirmation, @Valid CoverCrop crop,
            Map<TourLanguage, @Valid CoverLanguage> coverReview) implements CoverEditor.Form {
    }

    record LanguageEditionForm(String title, String summary, String description, String callToAction,
                       Map<UUID, String> inlineAltTexts, Map<UUID, String> inlineCaptions,
                       Map<UUID, String> captionConflictChoices,
                       @NotBlank(message = "{editor.validation.required}") String revision) {
        LanguageEditionForm {
            inlineAltTexts = inlineAltTexts == null ? Map.of() : inlineAltTexts;
            inlineCaptions = inlineCaptions == null ? Map.of() : inlineCaptions;
            captionConflictChoices = captionConflictChoices == null ? Map.of() : captionConflictChoices;
        }

        ServiceEditorService.Copy copy() {
            return new ServiceEditorService.Copy(title, summary, description, callToAction);
        }

        LanguageEditionForm(String title, String summary, String description, String callToAction, String revision) {
            this(title, summary, description, callToAction, Map.of(), Map.of(), Map.of(), revision);
        }

        LanguageEditionForm(String title, String summary, String description, String callToAction,
                    Map<UUID, String> inlineAltTexts, Map<UUID, String> inlineCaptions, String revision) {
            this(title, summary, description, callToAction, inlineAltTexts, inlineCaptions, Map.of(), revision);
        }
    }

    record Transition(@NotBlank(message = "{editor.validation.required}") String revision) {
    }
}
