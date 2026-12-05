package am.mghon._43.showcase;

import am.mghon._43.catalog.TourLanguage;
import am.mghon._43.catalog.TranslationStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Locale;
import java.util.Optional;

@Service
@Transactional(readOnly = true)
public class ServiceShowcaseService {
    private final ServiceTranslationRepository translations;

    ServiceShowcaseService(ServiceTranslationRepository translations) {
        this.translations = translations;
    }

    List<ServiceCard> list(Locale locale) {
        return translations.findCards(TourLanguage.fromLocale(locale), TranslationStatus.PUBLISHED);
    }

    public Optional<ServiceDetail> detail(long id, Locale locale) {
        return translations.findByTemplateIdAndLanguageAndStatus(id, TourLanguage.fromLocale(locale),
                        TranslationStatus.PUBLISHED)
                .map(translation -> new ServiceDetail(id, translation.language(), translation.title(), translation.description(),
                        translation.callToAction()));
    }

    public record ServiceCard(long id, String title, String summary) {
    }

    public record ServiceDetail(long id, TourLanguage language, String title, String description, String callToAction) {
    }
}
