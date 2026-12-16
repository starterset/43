package am.mghon._43.showcase;

import am.mghon._43.catalog.TourLanguage;
import am.mghon._43.catalog.TranslationStatus;
import am.mghon._43.foundation.RichText;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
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
        return list(locale, Pageable.unpaged());
    }

    public List<ServiceCard> homepagePreview(Locale locale) {
        return list(locale, PageRequest.of(0, 3));
    }

    private List<ServiceCard> list(Locale locale, Pageable pageable) {
        return translations.findCards(TourLanguage.fromLocale(locale), TranslationStatus.PUBLISHED, pageable)
                .stream()
                .map(card -> new ServiceCard(card.id(), card.title(), RichText.sanitizeForRender(card.summary())))
                .toList();
    }

    public Optional<ServiceDetail> detail(long id, Locale locale) {
        return translations.findByTemplateIdAndLanguageAndStatus(id, TourLanguage.fromLocale(locale),
                        TranslationStatus.PUBLISHED)
                .map(translation -> new ServiceDetail(id, translation.language(), translation.title(),
                        RichText.sanitizeForRender(translation.description()),
                        RichText.sanitizeForRender(translation.callToAction())));
    }

    public record ServiceCard(long id, String title, String summary) {
    }

    public record ServiceDetail(long id, TourLanguage language, String title, String description, String callToAction) {
    }
}
