package am.mghon._43.foundation;

import am.mghon._43.catalog.TourLanguage;
import am.mghon._43.catalog.TranslationStatus;

import java.util.Collection;
import java.util.EnumMap;
import java.util.List;
import java.util.function.Function;

public record LanguageEditionSummary(TourLanguage language, TranslationStatus status, String title) {
    public static List<LanguageEditionSummary> empty() {
        EnumMap<TourLanguage, LanguageEditionSummary> editions = new EnumMap<>(TourLanguage.class);
        for (TourLanguage language : TourLanguage.values()) {
            editions.put(language, new LanguageEditionSummary(language, null, null));
        }
        return List.copyOf(editions.values());
    }

    public static <T> List<LanguageEditionSummary> build(Collection<T> translations,
                                                         Function<T, TourLanguage> languageExtractor,
                                                         Function<T, TranslationStatus> statusExtractor,
                                                         Function<T, String> titleExtractor) {
        EnumMap<TourLanguage, LanguageEditionSummary> editions = new EnumMap<>(TourLanguage.class);
        for (TourLanguage language : TourLanguage.values()) {
            editions.put(language, new LanguageEditionSummary(language, null, null));
        }
        for (T translation : translations) {
            TourLanguage language = languageExtractor.apply(translation);
            String title = titleExtractor.apply(translation);
            String normalizedTitle = title == null || title.isBlank() ? null : title;
            editions.put(language, new LanguageEditionSummary(language, statusExtractor.apply(translation),
                    normalizedTitle));
        }
        return List.copyOf(editions.values());
    }

    public static String titleFor(List<LanguageEditionSummary> editions, TourLanguage language) {
        return editions.stream()
                .filter(edition -> edition.language() == language)
                .map(LanguageEditionSummary::title)
                .filter(title -> title != null && !title.isBlank())
                .findFirst()
                .orElse(null);
    }
}
