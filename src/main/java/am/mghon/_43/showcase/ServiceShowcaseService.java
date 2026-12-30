package am.mghon._43.showcase;

import am.mghon._43.catalog.TourLanguage;
import am.mghon._43.catalog.LanguageEditionStatus;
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
    private final ServiceLanguageEditionRepository languageEditions;
    private final MediaService media;

    ServiceShowcaseService(ServiceLanguageEditionRepository languageEditions, MediaService media) {
        this.languageEditions = languageEditions;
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
        return languageEditions.findCards(TourLanguage.fromLocale(locale), LanguageEditionStatus.PUBLISHED, pageable)
                .stream()
                .map(card -> new ServiceCard(card.publicId(), card.templateId(), card.title(),
                        RichText.sanitizeForRender(card.summary())))
                .toList();
    }

    public Optional<ServiceDetail> detail(UUID publicId, Locale locale) {
        return languageEditions.findByTemplate_PublicIdAndLanguageAndStatus(publicId, TourLanguage.fromLocale(locale),
                        LanguageEditionStatus.PUBLISHED)
                .map(translation -> new ServiceDetail(publicId, translation.templateId(), translation.language(),
                        translation.title(), RichText.sanitizeForRender(translation.description()),
                        RichText.sanitizeForRender(translation.callToAction())));
    }

    public List<String> publishedDescriptions(long serviceId) {
        return languageEditions.findByTemplateIdAndStatus(serviceId, LanguageEditionStatus.PUBLISHED).stream()
                .map(ServiceLanguageEdition::description).toList();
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
