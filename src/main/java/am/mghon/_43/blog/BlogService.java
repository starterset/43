package am.mghon._43.blog;

import am.mghon._43.catalog.TourLanguage;
import am.mghon._43.catalog.LanguageEditionStatus;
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
import java.util.UUID;

@Service
@Transactional(readOnly = true)
public class BlogService {
    private final BlogArticleRepository articles;
    private final BlogLanguageEditionRepository languageEditions;
    private final MediaService media;

    BlogService(BlogArticleRepository articles, BlogLanguageEditionRepository languageEditions, MediaService media) {
        this.articles = articles;
        this.languageEditions = languageEditions;
        this.media = media;
    }

    List<ArticleCard> list(Locale locale) {
        return list(locale, Pageable.unpaged());
    }

    public List<ArticleCard> homepagePreview(Locale locale) {
        var cards = list(locale, PageRequest.of(0, 3));
        var covers = media.articleCovers(cards.stream().map(ArticleCard::internalId).toList());
        return cards.stream().map(card -> new ArticleCard(card.publicId(), card.internalId(), card.title(),
                card.summary(), card.date(), covers.get(card.internalId()))).toList();
    }

    private List<ArticleCard> list(Locale locale, Pageable pageable) {
        return languageEditions.findCards(TourLanguage.fromLocale(locale), LanguageEditionStatus.PUBLISHED, pageable);
    }

    public Optional<ArticleDetail> detail(UUID publicId, Locale locale) {
        return articles.findByPublicId(publicId)
                .flatMap(article -> languageEditions.findByArticleIdAndLanguageAndStatus(article.id(),
                                TourLanguage.fromLocale(locale), LanguageEditionStatus.PUBLISHED)
                        .map(translation -> new ArticleDetail(article.publicId(), article.id(), translation.language(),
                                translation.title(), article.articleDate(),
                                RichText.sanitizeForRender(translation.body()))));
    }

    public List<String> publishedBodies(long articleId) {
        return languageEditions.findByArticleIdAndStatus(articleId, LanguageEditionStatus.PUBLISHED).stream()
                .map(BlogLanguageEdition::body).toList();
    }

    public record ArticleCard(UUID publicId, long internalId, String title, String summary, LocalDate date,
                              MediaService.PublicCover cover) {
    }

    public record ArticleDetail(UUID publicId, long internalId, TourLanguage language, String title, LocalDate date,
                                String body) {
    }
}
