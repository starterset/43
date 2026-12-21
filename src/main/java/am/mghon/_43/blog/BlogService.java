package am.mghon._43.blog;

import am.mghon._43.catalog.TourLanguage;
import am.mghon._43.catalog.TranslationStatus;
import am.mghon._43.foundation.RichText;
import am.mghon._43.media.MediaService;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

@Service
@Transactional(readOnly = true)
public class BlogService {
    private final BlogTranslationRepository translations;
    private final MediaService media;

    BlogService(BlogTranslationRepository translations, MediaService media) {
        this.translations = translations;
        this.media = media;
    }

    List<ArticleCard> list(Locale locale) {
        return list(locale, Pageable.unpaged());
    }

    public List<ArticleCard> homepagePreview(Locale locale) {
        var cards = list(locale, PageRequest.of(0, 3));
        var covers = media.articleCovers(cards.stream().map(ArticleCard::id).toList());
        return cards.stream().map(card -> new ArticleCard(card.id(), card.title(), card.summary(), card.date(),
                covers.get(card.id()))).toList();
    }

    private List<ArticleCard> list(Locale locale, Pageable pageable) {
        return translations.findCards(TourLanguage.fromLocale(locale), TranslationStatus.PUBLISHED, pageable);
    }

    public Optional<ArticleDetail> detail(long id, Locale locale) {
        return translations.findByArticleIdAndLanguageAndStatus(id, TourLanguage.fromLocale(locale),
                        TranslationStatus.PUBLISHED)
                .map(translation -> new ArticleDetail(id, translation.language(), translation.title(),
                        translation.article().articleDate(), RichText.sanitizeForRender(translation.body())));
    }

    public List<String> publishedBodies(long articleId) {
        return translations.findByArticleIdAndStatus(articleId, TranslationStatus.PUBLISHED).stream()
                .map(BlogTranslation::body).toList();
    }

    public record ArticleCard(long id, String title, String summary, LocalDate date, MediaService.PublicCover cover) {
        public ArticleCard(long id, String title, String summary, LocalDate date) {
            this(id, title, summary, date, null);
        }
    }

    public record ArticleDetail(long id, TourLanguage language, String title, LocalDate date, String body) {
    }
}
