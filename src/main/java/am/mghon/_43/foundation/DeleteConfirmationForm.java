package am.mghon._43.foundation;

import jakarta.validation.constraints.NotBlank;

public record DeleteConfirmationForm(
        @NotBlank(message = "{editor.delete.stale}") String revision) {
}
