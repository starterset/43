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
import java.util.UUID;

@Service
@Transactional(readOnly = true)
public class ServiceShowcaseService {
    private final ServiceTranslationRepository translations;
    private final ServiceTemplateRepository templates;
    private final MediaService media;

    ServiceShowcaseService(ServiceTranslationRepository translations, ServiceTemplateRepository templates,
                           MediaService media) {
        this.translations = translations;
        this.templates = templates;
        this.media = media;
    }

    List<ServiceCard> list(Locale locale) {
        return list(locale, Pageable.unpaged());
    }

    public List<ServiceCard> homepagePreview(Locale locale) {
        var cards = list(locale, PageRequest.of(0, 3));
        var covers = media.serviceCovers(cards.stream().map(ServiceCard::templateId).toList());
        return cards.stream().map(card -> new ServiceCard(card.publicId(), card.templateId(), card.title(), card.summary(),
                covers.get(card.templateId()))).toList();
    }

    private List<ServiceCard> list(Locale locale, Pageable pageable) {
        return translations.findCards(TourLanguage.fromLocale(locale), TranslationStatus.PUBLISHED, pageable)
                .stream()
                .map(card -> new ServiceCard(card.publicId(), card.templateId(), card.title(),
                        RichText.sanitizeForRender(card.summary())))
                .toList();
    }

    public Optional<ServiceDetail> detail(UUID id, Locale locale) {
        return translations.findByTemplate_PublicIdAndLanguageAndStatus(id, TourLanguage.fromLocale(locale),
                        TranslationStatus.PUBLISHED)
                .map(translation -> new ServiceDetail(id, translation.templateId(), translation.language(), translation.title(),
                        RichText.sanitizeForRender(translation.description()),
                        RichText.sanitizeForRender(translation.callToAction())));
    }

    public Optional<UUID> publicId(long id) {
        return templates.findById(id).map(ServiceTemplate::publicId);
    }

    public List<String> publishedDescriptions(long serviceId) {
        return translations.findByTemplateIdAndStatus(serviceId, TranslationStatus.PUBLISHED).stream()
                .map(ServiceTranslation::description).toList();
    }

    public record ServiceCard(UUID publicId, long templateId, String title, String summary,
                              MediaService.PublicCover cover) {
        public ServiceCard(UUID publicId, long templateId, String title, String summary) {
            this(publicId, templateId, title, summary, null);
        }
    }

    public record ServiceDetail(UUID publicId, long templateId, TourLanguage language, String title, String description,
                                String callToAction) {
    }
}
