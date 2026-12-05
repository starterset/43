package am.mghon._43.blog;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import org.springframework.format.annotation.DateTimeFormat;

import java.time.LocalDate;

final class BlogEditorForms {
    private BlogEditorForms() {
    }

    record Create(
            @NotNull(message = "{editor.validation.required}")
            @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate articleDate) {
    }

    record Shared(
            @NotNull(message = "{editor.validation.required}")
            @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate articleDate,
            @NotBlank(message = "{editor.validation.required}") String revision) {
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
