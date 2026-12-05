package am.mghon._43.blog;

import am.mghon._43.catalog.CatalogEditException;
import am.mghon._43.catalog.TourLanguage;
import am.mghon._43.catalog.TranslationStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import static am.mghon._43.catalog.CatalogEditException.Code.*;
import static am.mghon._43.catalog.TranslationStatus.*;
import static am.mghon._43.foundation.EditorRevision.revision;

@Service
@Transactional(readOnly = true)
public class BlogEditorService {
    private final BlogArticleRepository articles;
    private final BlogTranslationRepository translations;

    BlogEditorService(BlogArticleRepository articles, BlogTranslationRepository translations) {
        this.articles = articles;
        this.translations = translations;
    }

    static String sharedRevision(BlogArticle article) {
        return revision(article.articleDate());
    }

    static String translationRevision(Optional<TranslationValues> values) {
        return values.map(value -> {
            Copy copy = value.copy();
            return revision(value.status(), Optional.ofNullable(copy.title()), Optional.ofNullable(copy.summary()),
                    Optional.ofNullable(copy.body()));
        }).orElseGet(() -> revision());
    }

    private static void requireOriginal(String original, String current) {
        if (!current.equals(original)) {
            throw new CatalogEditException(STALE_EDIT);
        }
    }

    private static void validatePublication(BlogArticle article, Copy copy) {
        List<String> missing = new ArrayList<>();
        if (article.articleDate() == null) {
            missing.add("articleDate");
        }
        if (blank(copy.title())) {
            missing.add("title");
        }
        if (blank(copy.summary())) {
            missing.add("summary");
        }
        if (blank(copy.body())) {
            missing.add("body");
        }
        if (!missing.isEmpty()) {
            throw new CatalogEditException(REQUIRED_FOR_PUBLICATION, missing);
        }
    }

    private static boolean blank(String value) {
        return value == null || value.isBlank();
    }

    private static void requireDate(LocalDate date) {
        if (date == null) {
            throw new CatalogEditException(INVALID_VALUE, "articleDate");
        }
    }

    List<BlogArticle> list() {
        return articles.findAllByOrderByArticleDateDescIdDesc();
    }

    BlogArticle article(long id) {
        return articles.findById(id).orElseThrow(() -> new CatalogEditException(NOT_FOUND));
    }

    Optional<TranslationValues> translation(long id, TourLanguage language) {
        article(id);
        return currentTranslation(id, language).map(TranslationValues::from);
    }

    @Transactional
    long create(LocalDate date) {
        requireDate(date);
        return articles.save(new BlogArticle(date)).id();
    }

    @Transactional
    void updateShared(long id, String original, LocalDate date) {
        BlogArticle article = lockArticle(id);
        requireOriginal(original, sharedRevision(article));
        requireDate(date);
        article.changeDate(date);
    }

    @Transactional
    void saveTranslation(long id, TourLanguage language, String original, Copy copy) {
        BlogArticle article = lockArticle(id);
        var current = currentTranslation(id, language);
        requireOriginal(original, translationRevision(current.map(TranslationValues::from)));
        if (current.isEmpty()) {
            translations.save(new BlogTranslation(article, language, copy.title(), copy.summary(),
                    copy.body()));
            return;
        }

        BlogTranslation translation = current.orElseThrow();
        if (translation.status() == PUBLISHED) {
            validatePublication(article, copy);
        }
        translation.changeCopy(copy.title(), copy.summary(), copy.body());
    }

    @Transactional
    void transition(long id, TourLanguage language, String original, TranslationStatus target) {
        BlogArticle article = lockArticle(id);
        var current = currentTranslation(id, language);
        requireOriginal(original, translationRevision(current.map(TranslationValues::from)));
        BlogTranslation translation = current.orElseThrow(() -> new CatalogEditException(INVALID_TRANSITION));
        TranslationStatus status = translation.status();
        if (target == PUBLISHED && (status == DRAFT || status == WITHDRAWN)) {
            validatePublication(article, TranslationValues.from(translation).copy());
        } else if (target != WITHDRAWN || status != PUBLISHED) {
            throw new CatalogEditException(INVALID_TRANSITION);
        }
        translation.changeStatus(target);
    }

    private Optional<BlogTranslation> currentTranslation(long id, TourLanguage language) {
        return translations.findByArticleIdAndLanguage(id, language);
    }

    private BlogArticle lockArticle(long id) {
        return articles.findForUpdateById(id).orElseThrow(() -> new CatalogEditException(NOT_FOUND));
    }

    record Copy(String title, String summary, String body) {
    }

    record TranslationValues(TranslationStatus status, Copy copy) {
        static TranslationValues from(BlogTranslation translation) {
            return new TranslationValues(translation.status(), new Copy(translation.title(), translation.summary(),
                    translation.body()));
        }
    }
}
