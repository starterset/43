package am.mghon._43.catalog;

import org.springframework.context.MessageSource;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Month;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;

@Service
@Transactional(readOnly = true)
public class CatalogService {
    private final TourTranslationRepository translations;
    private final MessageSource messages;

    public CatalogService(TourTranslationRepository translations, MessageSource messages) {
        this.messages = messages;
        this.translations = translations;
    }

    private static TourLanguage language(Locale locale) {
        // The MVC locale resolver only supplies supported languages.
        return TourLanguage.valueOf(locale.getLanguage().toUpperCase(Locale.ROOT));
    }

    List<TourCard> list(Locale locale) {
        return translations.findByLanguageAndStatusOrderByTitleAscTemplateIdAsc(language(locale),
                        TranslationStatus.PUBLISHED).stream()
                .map(tour -> new TourCard(tour.template().id(), tour.title(), tour.summary()))
                .toList();
    }

    Optional<TourDetail> detail(long id, Locale locale) {
        return publishedTranslation(id, locale).map(tour -> {
            var template = tour.template();
            return new TourDetail(id, tour.title(), tour.summary(), tour.whomItSuits(), template.pace(),
                    tour.signatureExperience(), tour.itinerary(),
                    template.tags().stream().map(Tag::code).sorted()
                            .map(code -> messages.getMessage("catalog.tag." + code, null, null, locale))
                            .filter(Objects::nonNull).toList(),
                    template.suitableMonths().stream().sorted().map(Month::of).toList());
        });
    }

    public Optional<PublishedTour> publishedTour(long id, Locale locale) {
        return publishedTranslation(id, locale)
                .map(tour -> new PublishedTour(id, tour.language(), tour.title()));
    }

    boolean isPublished(long id, Locale locale) {
        return publishedTranslation(id, locale).isPresent();
    }

    private Optional<TourTranslation> publishedTranslation(long id, Locale locale) {
        return translations.findByTemplateIdAndLanguageAndStatus(id, language(locale), TranslationStatus.PUBLISHED);
    }

    public record PublishedTour(long templateId, TourLanguage language, String title) {
    }

    public record TourCard(long id, String title, String summary) {
    }

    public record TourDetail(long id, String title, String summary, String whomItSuits, TourPace pace,
                             String signatureExperience, String itinerary, List<String> tags,
                             List<Month> suitableMonths) {
    }
}
