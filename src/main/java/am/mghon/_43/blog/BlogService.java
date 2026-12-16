package am.mghon._43.blog;

import am.mghon._43.catalog.TourLanguage;
import am.mghon._43.catalog.TranslationStatus;
import am.mghon._43.foundation.RichText;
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

    BlogService(BlogTranslationRepository translations) {
        this.translations = translations;
    }

    List<ArticleCard> list(Locale locale) {
        return list(locale, Pageable.unpaged());
    }

    public List<ArticleCard> homepagePreview(Locale locale) {
        return list(locale, PageRequest.of(0, 3));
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

    public record ArticleCard(long id, String title, String summary, LocalDate date) {
    }

    public record ArticleDetail(long id, TourLanguage language, String title, LocalDate date, String body) {
    }
}
