package am.mghon._43.pages;

import am.mghon._43.catalog.TourLanguage;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Locale;
import java.util.Optional;

import static am.mghon._43.catalog.TranslationStatus.PUBLISHED;

@Service
@Transactional(readOnly = true)
public class SitePageService {
    private final SitePageTranslationRepository translations;

    SitePageService(SitePageTranslationRepository translations) {
        this.translations = translations;
    }

    Optional<Detail> detail(String key, Locale locale) {
        return translations.findByPageKeyAndLanguageAndStatus(key, TourLanguage.fromLocale(locale), PUBLISHED)
                .map(translation -> new Detail(translation.copy(), translation.page().contacts()));
    }

    public List<String> publishedKeys(Locale locale) {
        return translations.findPageKeys(TourLanguage.fromLocale(locale), PUBLISHED);
    }

    List<String> publishedLanguageTags(String key) {
        return translations.findLanguages(key, PUBLISHED).stream()
                .sorted()
                .map(language -> language.name().toLowerCase(Locale.ROOT))
                .toList();
    }

    record Detail(SitePageTranslation.Copy copy, SitePage.Contacts contacts) {
    }
}
