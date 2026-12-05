package am.mghon._43.showcase;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

final class ServiceEditorForms {
    private ServiceEditorForms() {
    }

    record Create(
            @NotBlank(message = "{editor.validation.required}")
            @Size(max = 100, message = "{editor.validation.size}") String serviceKey,
            @NotNull(message = "{editor.validation.required}") Integer order) {
    }

    record Shared(
            @NotNull(message = "{editor.validation.required}") Integer order,
            @NotBlank(message = "{editor.validation.required}") String revision) {
    }

    record Translation(String title, String summary, String description, String callToAction,
                       @NotBlank(message = "{editor.validation.required}") String revision) {
        ServiceEditorService.Copy copy() {
            return new ServiceEditorService.Copy(title, summary, description, callToAction);
        }
    }

    record Transition(@NotBlank(message = "{editor.validation.required}") String revision) {
    }
}
