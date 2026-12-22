package am.mghon._43.catalog;

import am.mghon._43.media.CoverCrop;
import am.mghon._43.media.CoverEditor;
import am.mghon._43.media.CoverEditor.CoverLanguage;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.multipart.MultipartFile;

import java.time.LocalDate;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static am.mghon._43.catalog.SeasonalRateEditorService.RateValues;
import static am.mghon._43.catalog.TagEditorService.TagLabels;
import static am.mghon._43.catalog.TourEditorService.*;

final class CatalogEditorForms {
    private static final String STABLE_KEY = "[a-z0-9]+(-[a-z0-9]+)*";

    private CatalogEditorForms() {
    }

    private static <T> Set<T> orEmpty(Set<T> values) {
        return values == null ? Set.of() : values;
    }

    interface Edit {
    }

    interface CreateOption {
    }

    public record OptionForm(
            @NotBlank(groups = CreateOption.class, message = "{editor.validation.required}")
            @Size(max = 100, groups = CreateOption.class, message = "{editor.validation.size}")
            @Pattern(regexp = STABLE_KEY, groups = CreateOption.class, message = "{editor.validation.optionKey}")
            String optionKey,
            @NotNull(message = "{editor.validation.required}") TourOption.Kind kind,
            @Size(max = 100, message = "{editor.validation.size}")
            @Pattern(regexp = "(?:" + STABLE_KEY + ")?", message = "{editor.validation.optionKey}") String activityKey,
            @NotBlank(message = "{editor.validation.required}") String hy,
            @NotBlank(message = "{editor.validation.required}") String en,
            @NotBlank(message = "{editor.validation.required}") String ru,
            @NotNull(message = "{editor.validation.required}") Long deltaAmd,
            @NotBlank(groups = Edit.class, message = "{editor.error.STALE_EDIT}") String revision) {
        TourOption.Values values() {
            return new TourOption.Values(kind, "".equals(activityKey) ? null : activityKey, hy, en, ru, deltaAmd);
        }
    }

    public record TagForm(
            @NotBlank(message = "{editor.validation.required}")
            @Size(max = 100, message = "{editor.validation.size}") String code,
            @NotBlank(message = "{editor.validation.required}")
            @Size(max = 100, message = "{editor.validation.size}") String category,
            @NotBlank(message = "{editor.validation.required}") String hy,
            @NotBlank(message = "{editor.validation.required}") String en,
            @NotBlank(message = "{editor.validation.required}") String ru,
            @NotBlank(groups = Edit.class, message = "{editor.error.STALE_EDIT}") String revision) {
        TagLabels labels() {
            return new TagLabels(hy, en, ru);
        }
    }

    public record TagTypeForm(
            @NotBlank(message = "{editor.validation.required}")
            @Size(max = 100, message = "{editor.validation.size}")
            @Pattern(regexp = TagType.CODE_PATTERN, message = "{editor.validation.tagTypeCode}") String code,
            @NotBlank(message = "{editor.validation.required}") String hy,
            @NotBlank(message = "{editor.validation.required}") String en,
            @NotBlank(message = "{editor.validation.required}") String ru) {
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
            Boolean featured,
            @NotBlank(groups = Edit.class, message = "{editor.error.STALE_EDIT}") String revision,
            MultipartFile cover, String coverConfirmation, @Valid CoverCrop crop, UUID coverFormId,
            Map<TourLanguage, @Valid CoverLanguage> coverReview) implements CoverEditor.Form {
        TemplateValues values() {
            return new TemplateValues(new TemplateDetails(pace, orEmpty(suitableMonths), Boolean.TRUE.equals(featured)),
                    orEmpty(tagIds));
        }
    }

    public record TranslationForm(
            String title, String summary, String whomItSuits, String signatureExperience, String itinerary,
            Map<Long, String> inlineAltTexts, Map<Long, String> inlineCaptions,
            Map<Long, String> captionConflictChoices,
            @NotBlank(message = "{editor.error.STALE_EDIT}") String revision) {
        public TranslationForm {
            inlineAltTexts = inlineAltTexts == null ? Map.of() : inlineAltTexts;
            inlineCaptions = inlineCaptions == null ? Map.of() : inlineCaptions;
            captionConflictChoices = captionConflictChoices == null ? Map.of() : captionConflictChoices;
        }

        TranslationCopy copy() {
            return new TranslationCopy(title, summary, whomItSuits, signatureExperience, itinerary);
        }

        public TranslationForm(String title, String summary, String whomItSuits, String signatureExperience,
                               String itinerary, String revision) {
            this(title, summary, whomItSuits, signatureExperience, itinerary,
                    Map.of(), Map.of(), Map.of(), revision);
        }

        public TranslationForm(String title, String summary, String whomItSuits, String signatureExperience,
                               String itinerary, Map<Long, String> inlineAltTexts,
                               Map<Long, String> inlineCaptions, String revision) {
            this(title, summary, whomItSuits, signatureExperience, itinerary,
                    inlineAltTexts, inlineCaptions, Map.of(), revision);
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
