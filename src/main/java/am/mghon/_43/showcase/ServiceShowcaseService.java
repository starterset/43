package am.mghon._43.showcase;

import am.mghon._43.catalog.TourLanguage;
import am.mghon._43.catalog.TranslationStatus;
import am.mghon._43.foundation.RichText;
import am.mghon._43.media.MediaService;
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
    private final MediaService media;

    ServiceShowcaseService(ServiceTranslationRepository translations, MediaService media) {
        this.translations = translations;
        this.media = media;
    }

    List<ServiceCard> list(Locale locale) {
        return list(locale, Pageable.unpaged());
    }

    public List<ServiceCard> homepagePreview(Locale locale) {
        var cards = list(locale, PageRequest.of(0, 3));
        var covers = media.serviceCovers(cards.stream().map(ServiceCard::id).toList());
        return cards.stream().map(card -> new ServiceCard(card.id(), card.title(), card.summary(),
                covers.get(card.id()))).toList();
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

    public List<String> publishedDescriptions(long serviceId) {
        return translations.findByTemplateIdAndStatus(serviceId, TranslationStatus.PUBLISHED).stream()
                .map(ServiceTranslation::description).toList();
    }

    public record ServiceCard(long id, String title, String summary, MediaService.PublicCover cover) {
        public ServiceCard(long id, String title, String summary) {
            this(id, title, summary, null);
        }
    }

    public record ServiceDetail(long id, TourLanguage language, String title, String description, String callToAction) {
    }
}
