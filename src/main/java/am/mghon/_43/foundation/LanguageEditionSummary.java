package am.mghon._43.foundation;

import am.mghon._43.catalog.TourLanguage;
import am.mghon._43.catalog.LanguageEditionStatus;

import java.util.Collection;
import java.util.EnumMap;
import java.util.List;
import java.util.function.Function;

public record LanguageEditionSummary(TourLanguage language, LanguageEditionStatus status, String title) {
    public static List<LanguageEditionSummary> empty() {
        EnumMap<TourLanguage, LanguageEditionSummary> editions = new EnumMap<>(TourLanguage.class);
        for (TourLanguage language : TourLanguage.values()) {
            editions.put(language, new LanguageEditionSummary(language, null, null));
        }
        return List.copyOf(editions.values());
    }

    public static <T> List<LanguageEditionSummary> build(Collection<T> languageEditions,
                                                         Function<T, TourLanguage> languageExtractor,
                                                         Function<T, LanguageEditionStatus> statusExtractor,
                                                         Function<T, String> titleExtractor) {
        EnumMap<TourLanguage, LanguageEditionSummary> editions = new EnumMap<>(TourLanguage.class);
        for (TourLanguage language : TourLanguage.values()) {
            editions.put(language, new LanguageEditionSummary(language, null, null));
        }
        for (T languageEdition : languageEditions) {
            TourLanguage language = languageExtractor.apply(languageEdition);
            String title = titleExtractor.apply(languageEdition);
            String normalizedTitle = title == null || title.isBlank() ? null : title;
            editions.put(language, new LanguageEditionSummary(language, statusExtractor.apply(languageEdition),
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
