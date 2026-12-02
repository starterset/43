package am.mghon._43.catalog;

import jakarta.validation.constraints.*;
import org.springframework.format.annotation.DateTimeFormat;

import java.time.LocalDate;
import java.util.Set;

import static am.mghon._43.catalog.SeasonalRateEditorService.RateValues;
import static am.mghon._43.catalog.TagEditorService.TagLabels;
import static am.mghon._43.catalog.TourEditorService.*;

final class CatalogEditorForms {
    private CatalogEditorForms() {
    }

    private static <T> Set<T> orEmpty(Set<T> values) {
        return values == null ? Set.of() : values;
    }

    interface Edit {
    }

    public record TagForm(
            @NotBlank(message = "{editor.validation.required}")
            @Size(max = 100, message = "{editor.validation.size}") String code,
            @NotNull(message = "{editor.validation.required}") TagCategory category,
            @NotBlank(message = "{editor.validation.required}") String hy,
            @NotBlank(message = "{editor.validation.required}") String en,
            @NotBlank(message = "{editor.validation.required}") String ru,
            @NotBlank(groups = Edit.class, message = "{editor.error.STALE_EDIT}") String revision) {
        TagLabels labels() {
            return new TagLabels(hy, en, ru);
        }
    }

    public record TemplateForm(
            TourPace pace,
            Set<@NotNull(message = "{editor.validation.invalid}")
            @Min(value = 1, message = "{editor.validation.invalid}")
            @Max(value = 12, message = "{editor.validation.invalid}") Integer> suitableMonths,
            Set<@NotNull(message = "{editor.validation.invalid}")
            @Positive(message = "{editor.validation.invalid}") Long> tagIds,
            @NotBlank(groups = Edit.class, message = "{editor.error.STALE_EDIT}") String revision) {
        TemplateValues values() {
            return new TemplateValues(new TemplateDetails(pace, orEmpty(suitableMonths)), orEmpty(tagIds));
        }
    }

    public record TranslationForm(
            String title, String summary, String whomItSuits, String signatureExperience, String itinerary,
            @NotBlank(message = "{editor.error.STALE_EDIT}") String revision) {
        TranslationCopy copy() {
            return new TranslationCopy(title, summary, whomItSuits, signatureExperience, itinerary);
        }
    }

    public record RateForm(
            @NotNull(message = "{editor.validation.required}")
            @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate startDate,
            @NotNull(message = "{editor.validation.required}")
            @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate endDate,
            @NotNull(message = "{editor.validation.required}")
            @PositiveOrZero(message = "{editor.validation.nonnegative}") Long amountAmd,
            @NotBlank(groups = Edit.class, message = "{editor.error.STALE_EDIT}") String revision) {
        RateValues values() {
            return new RateValues(startDate, endDate, amountAmd);
        }
    }

    public record RevisionForm(@NotBlank(message = "{editor.error.STALE_EDIT}") String revision) {
    }
}
