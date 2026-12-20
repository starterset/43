package am.mghon._43.blog;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.multipart.MultipartFile;

import java.time.LocalDate;

final class BlogEditorForms {
    private BlogEditorForms() {
    }

    record Create(
            @NotNull(message = "{editor.validation.required}")
            @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate articleDate,
            MultipartFile cover, String coverConfirmation) {
    }

    record Shared(
            @NotNull(message = "{editor.validation.required}")
            @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate articleDate,
            @NotBlank(message = "{editor.validation.required}") String revision,
            MultipartFile cover, String coverConfirmation) {
    }

    record CancelCoverPreview(
            @NotBlank(message = "{editor.validation.required}")
            @Pattern(regexp = "[a-f0-9]{64}", message = "{editor.validation.invalid}") String coverConfirmation) {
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
