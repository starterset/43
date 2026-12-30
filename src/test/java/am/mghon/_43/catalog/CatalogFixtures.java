package am.mghon._43.catalog;

import java.time.LocalDate;
import java.util.Set;

import static am.mghon._43.catalog.TourLanguage.*;
import static am.mghon._43.catalog.LanguageEditionStatus.*;

record CatalogFixtures(TourTemplate gap, TourTemplate partialMonth, TourTemplate splitMonth,
                       TourTemplate fullMonth, TourTemplate noRates) {
    // All windows use May 2027. The gap is May 11 and the split falls between May 15 and 16.
    static final LocalDate FIRST = LocalDate.of(2027, 5, 1);

    static CatalogFixtures persist(TourTemplateRepository templates, TourLanguageEditionRepository translations,
                                   SeasonalRateRepository rates, TagRepository tags) {
        Tag hiking = tags.save(new Tag("hiking"));
        TourTemplate gap = template(templates, hiking);
        TourTemplate partial = template(templates, hiking);
        TourTemplate split = template(templates, hiking);
        TourTemplate full = template(templates, hiking);
        TourTemplate empty = template(templates, hiking);

        rates.save(rate(gap, 1, 10));
        rates.save(rate(gap, 12, 31));
        rates.save(rate(partial, 2, 31));
        rates.save(rate(split, 1, 15));
        rates.save(rate(split, 16, 31));
        rates.save(rate(full, 1, 31));

        translations.save(languageEdition(gap, HY, PUBLISHED, "Լեռնային արահետներ"));
        translations.save(languageEdition(gap, EN, DRAFT, "Mountain trails"));
        translations.save(languageEdition(gap, RU, WITHDRAWN, "Горные тропы"));
        translations.save(languageEdition(partial, EN, PUBLISHED, "Valley walk"));
        translations.save(languageEdition(split, RU, PUBLISHED, "Озёрный маршрут"));
        translations.save(languageEdition(full, EN, PUBLISHED, "Spring hike"));
        translations.save(languageEdition(empty, EN, PUBLISHED, "Forest walk"));
        return new CatalogFixtures(gap, partial, split, full, empty);
    }

    private static TourTemplate template(TourTemplateRepository templates, Tag tag) {
        return templates.save(new TourTemplate(TourPace.MODERATE, Set.of(tag), Set.of(5, 6)));
    }

    static SeasonalRate rate(TourTemplate template, int firstDay, int lastDay) {
        return new SeasonalRate(template, FIRST.withDayOfMonth(firstDay), FIRST.withDayOfMonth(lastDay), 150_000L);
    }

    static TourLanguageEdition languageEdition(TourTemplate template, TourLanguage language, LanguageEditionStatus status,
                                       String title) {
        return new TourLanguageEdition(template, language, status, title, "A guided walking tour",
                "Travelers who enjoy hiking", "A picnic at the summit", "Follow the trail to the summit.");
    }
}
