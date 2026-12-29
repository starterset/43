package am.mghon._43.catalog;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.springframework.web.multipart.MultipartFile;

import java.util.Set;

final class DestinationEditorForms {
    private DestinationEditorForms() {
    }

    interface Edit {
    }

    record DestinationForm(
            @NotBlank(message = "{editor.destination.nameRequired}")
            @Size(max = 255, message = "{editor.destination.nameLength}") String hy,
            @NotBlank(message = "{editor.destination.nameRequired}")
            @Size(max = 255, message = "{editor.destination.nameLength}") String en,
            @NotBlank(message = "{editor.destination.nameRequired}")
            @Size(max = 255, message = "{editor.destination.nameLength}") String ru,
            @NotNull(message = "{typeMismatch.form.displayOrder}") Integer displayOrder,
            MultipartFile cover, Boolean remove,
            @NotBlank(groups = Edit.class, message = "{editor.error.STALE_EDIT}") String revision) {

        DestinationNames names() {
            return new DestinationNames(hy.strip(), en.strip(), ru.strip());
        }

        String nameIn(TourLanguage language) {
            String value = switch (language) {
                case HY -> hy;
                case EN -> en;
                case RU -> ru;
            };
            return value == null || value.isBlank() ? null : value.strip();
        }
    }

    record AssignmentForm(
            Set<@NotBlank(message = "{editor.destination.invalidCountry}") String> countryIds,
            Set<@NotBlank(message = "{editor.destination.invalidSubregion}") String> subregionIds,
            @NotBlank(message = "{editor.error.STALE_EDIT}") String revision) {

        AssignmentForm {
            countryIds = countryIds == null ? Set.of() : countryIds;
            subregionIds = subregionIds == null ? Set.of() : subregionIds;
        }
    }
}
