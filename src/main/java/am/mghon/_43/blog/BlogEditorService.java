package am.mghon._43.blog;

import am.mghon._43.catalog.CatalogEditException;
import am.mghon._43.catalog.TourLanguage;
import am.mghon._43.catalog.TranslationStatus;
import am.mghon._43.foundation.EditorRevision;
import am.mghon._43.foundation.RichText;
import am.mghon._43.media.MediaService;
import am.mghon._43.media.MediaService.CoverText;
import am.mghon._43.media.MediaUpload.PreparedImage;
import am.mghon._43.staff.StaffAccount;
import am.mghon._43.staff.StaffAccountRepository;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionOperations;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.LocalDate;
import java.util.*;

import static am.mghon._43.catalog.CatalogEditException.Code.*;
import static am.mghon._43.catalog.TranslationStatus.*;
import static am.mghon._43.foundation.EditorRevision.revision;

@Service
public class BlogEditorService {
    private final BlogArticleRepository articles;
    private final BlogTranslationRepository translations;
    private final StaffAccountRepository staffAccounts;
    private final TransactionOperations writeTx;
    private final MediaService media;

    BlogEditorService(BlogArticleRepository articles, BlogTranslationRepository translations) {
        this(articles, translations, null, null, TransactionOperations.withoutTransaction());
    }

    @Autowired
    BlogEditorService(BlogArticleRepository articles, BlogTranslationRepository translations,
                      StaffAccountRepository staffAccounts, MediaService media,
                      ObjectProvider<PlatformTransactionManager> transactionManager) {
        this(articles, translations, staffAccounts, media, transactionManager.getIfAvailable() == null
                ? TransactionOperations.withoutTransaction()
                : new TransactionTemplate(transactionManager.getIfAvailable()));
    }

    private BlogEditorService(BlogArticleRepository articles, BlogTranslationRepository translations,
                              StaffAccountRepository staffAccounts, MediaService media, TransactionOperations writeTx) {
        this.articles = articles;
        this.translations = translations;
        this.staffAccounts = staffAccounts;
        this.writeTx = writeTx;
        this.media = media;
    }

    private static List<TourLanguage> publishedLanguages(List<BlogTranslation> allTranslations) {
        return allTranslations.stream().filter(translation -> translation.status() == PUBLISHED)
                .map(BlogTranslation::language).toList();
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    SharedPreview sharedPreview(long id) {
        BlogArticle article = article(id);
        var cover = cover(id);
        var allTranslations = translations.findByArticleIdOrderByLanguageAsc(id);
        var review = cover.isPresent() ? publishedCoverText(id, allTranslations) : List.<CoverText>of();
        return new SharedPreview(article, wholeObjectRevision(article, allTranslations), cover, review);
    }

    private List<CoverText> publishedCoverText(long id, List<BlogTranslation> allTranslations) {
        var stored = media.articleCoverText(id);
        return publishedLanguages(allTranslations).stream()
                .map(language -> stored.getOrDefault(language, new CoverText(language, "", "")))
                .toList();
    }

    Optional<MediaService.VariantMetadata> cover(Long id) {
        return media == null ? Optional.empty() : media.articleCover(id);
    }

    static String translationRevision(Optional<TranslationValues> values) {
        return values.map(value -> {
            Copy copy = value.copy();
            return revision(value.status(), Optional.ofNullable(copy.title()), Optional.ofNullable(copy.summary()),
                    Optional.ofNullable(copy.body()));
        }).orElseGet(() -> revision());
    }

    private Optional<String> coverRevision(Long articleId) {
        return media == null ? Optional.empty() : media.articleCoverRevision(articleId);
    }

    private String translationRevision(long articleId, Optional<TranslationValues> values) {
        String copyRevision = translationRevision(values);
        return coverRevision(articleId).map(cover -> revision(copyRevision, cover)).orElse(copyRevision);
    }

    private static void requireOriginal(String original, String current) {
        if (!EditorRevision.matches(original, current)) {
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
        if (RichText.isBlank(copy.body())) {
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

    private static String resolveTitle(BlogArticle article, List<BlogTranslation> allTranslations,
                                       TourLanguage language) {
        return allTranslations.stream()
                .filter(translation -> translation.language() == language && !blank(translation.title()))
                .map(BlogTranslation::title)
                .findFirst()
                .orElseGet(() -> allTranslations.stream()
                        .filter(translation -> !blank(translation.title()))
                        .min(Comparator.comparing(translation -> translation.language().name()))
                        .map(BlogTranslation::title)
                        .orElse(article.articleDate().toString()));
    }

    private String wholeObjectRevision(BlogArticle article, List<BlogTranslation> allTranslations) {
        List<Object> translationSnapshots = allTranslations.stream()
                .sorted(Comparator.comparing(translation -> translation.language().name()))
                .map(translation -> (Object) Arrays.asList(
                        translation.language(),
                        translation.status(),
                        translation.title(),
                        translation.summary(),
                        RichText.sanitize(translation.body())))
                .toList();
        return revision(
                article.id(),
                article.articleDate(),
                article.createdBy() == null ? null : article.createdBy().id(),
                translationSnapshots, coverRevision(article.id()));
    }

    @Transactional(readOnly = true)
    List<BlogArticle> list() {
        return articles.findAllByOrderByArticleDateDescIdDesc();
    }

    @Transactional(readOnly = true)
    BlogArticle article(long id) {
        return articles.findById(id).orElseThrow(() -> new CatalogEditException(NOT_FOUND));
    }

    @Transactional(readOnly = true)
    String creatorLogin(long id) {
        BlogArticle article = articles.findById(id).orElseThrow(() -> new CatalogEditException(NOT_FOUND));
        return article.createdBy() == null ? null : article.createdBy().login();
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    TranslationPreview translationPreview(long id, TourLanguage language) {
        article(id);
        var values = currentTranslation(id, language).map(TranslationValues::from);
        return new TranslationPreview(values, translationRevision(id, values));
    }

    @Transactional
    long create(LocalDate date) {
        return create(date, null);
    }

    @Transactional
    long create(LocalDate date, String creatorLogin) {
        return create(date, creatorLogin, null);
    }

    @Transactional
    long create(LocalDate date, String creatorLogin, PreparedImage cover) {
        requireDate(date);
        long id = articles.save(new BlogArticle(date, resolveCreator(creatorLogin))).id();
        if (cover != null) {
            media.addArticleCover(id, cover);
        }
        return id;
    }

    @Transactional
    void updateShared(long id, String original, LocalDate date) {
        updateShared(id, original, date, null, new CoverReview(List.of(), false), false);
    }

    @Transactional
    void updateShared(long id, String original, LocalDate date, PreparedImage cover,
                      CoverReview review, boolean removeCover) {
        BlogArticle article = lockArticle(id);
        var allTranslations = translations.findByArticleIdOrderByLanguageAsc(id);
        requireOriginal(original, wholeObjectRevision(article, allTranslations));
        requireDate(date);
        if (removeCover) {
            if (cover != null || !media.removeArticleCover(id)) {
                throw new CatalogEditException(INVALID_VALUE, "cover");
            }
        } else if (cover != null) {
            if (cover(id).isEmpty()) {
                media.addArticleCover(id, cover);
            } else {
                if (!publishedLanguages(allTranslations).equals(review.text().stream().map(CoverText::language).toList())) {
                    throw new CatalogEditException(STALE_EDIT);
                }
                if (review.needsAcknowledgment()) {
                    throw new CatalogEditException(INVALID_VALUE, "cover");
                }
                media.replaceArticleCover(id, cover, review.text());
            }
        }
        article.changeDate(date);
    }

    @Transactional
    void saveTranslation(long id, TourLanguage language, String original, Copy copy) {
        BlogArticle article = lockArticle(id);
        var current = currentTranslation(id, language);
        requireOriginal(original, translationRevision(id, current.map(TranslationValues::from)));
        Copy canonical = new Copy(copy.title(), copy.summary(), RichText.sanitize(copy.body()));
        if (current.isEmpty()) {
            translations.save(new BlogTranslation(article, language, canonical.title(), canonical.summary(),
                    canonical.body()));
            return;
        }

        BlogTranslation translation = current.orElseThrow();
        if (translation.status() == PUBLISHED) {
            validatePublication(article, canonical);
        }
        translation.changeCopy(canonical.title(), canonical.summary(), canonical.body());
    }

    @Transactional
    void transition(long id, TourLanguage language, String original, TranslationStatus target) {
        BlogArticle article = lockArticle(id);
        var current = currentTranslation(id, language);
        requireOriginal(original, translationRevision(id, current.map(TranslationValues::from)));
        BlogTranslation translation = current.orElseThrow(() -> new CatalogEditException(INVALID_TRANSITION));
        TranslationStatus status = translation.status();
        if (target == PUBLISHED && (status == DRAFT || status == WITHDRAWN)) {
            Copy canonical = TranslationValues.from(translation).copy();
            validatePublication(article, canonical);
            translation.changeCopy(canonical.title(), canonical.summary(), canonical.body());
        } else if (target != WITHDRAWN || status != PUBLISHED) {
            throw new CatalogEditException(INVALID_TRANSITION);
        }
        translation.changeStatus(target);
    }

    @Transactional(readOnly = true)
    DeletePreview deletePreview(long id, TourLanguage language) {
        BlogArticle article = articles.findById(id).orElseThrow(() -> new CatalogEditException(NOT_FOUND));
        List<BlogTranslation> allTranslations = translations.findByArticleIdOrderByLanguageAsc(id);
        String creatorLogin = article.createdBy() == null ? null : article.createdBy().login();
        return new DeletePreview(id, resolveTitle(article, allTranslations, language), creatorLogin,
                wholeObjectRevision(article, allTranslations));
    }

    void delete(long id, String submittedRevision) {
        writeTx.executeWithoutResult(status -> {
            BlogArticle article = lockArticle(id);
            List<BlogTranslation> allTranslations = translations.findByArticleIdOrderByLanguageAsc(id);
            requireOriginal(submittedRevision, wholeObjectRevision(article, allTranslations));
            if (articles.deleteByIdReturningCount(id) != 1) {
                throw new CatalogEditException(NOT_FOUND);
            }
        });
    }

    private StaffAccount resolveCreator(String creatorLogin) {
        if (creatorLogin == null || creatorLogin.isBlank() || staffAccounts == null) {
            return null;
        }
        return staffAccounts.findByLogin(creatorLogin)
                .orElseThrow(() -> new IllegalStateException("Authenticated staff account not found: " + creatorLogin));
    }

    private Optional<BlogTranslation> currentTranslation(long id, TourLanguage language) {
        return translations.findByArticleIdAndLanguage(id, language);
    }

    private BlogArticle lockArticle(long id) {
        return articles.findForUpdateById(id).orElseThrow(() -> new CatalogEditException(NOT_FOUND));
    }

    record TranslationPreview(Optional<TranslationValues> values, String revision) {
    }

    record SharedPreview(BlogArticle article, String revision, Optional<MediaService.VariantMetadata> cover,
                         List<CoverText> publishedCoverText) {
    }

    record CoverReview(List<CoverText> text, boolean acknowledged) {
        boolean needsAcknowledgment() {
            return !text.isEmpty() && !acknowledged;
        }
    }

    record DeletePreview(long id, String title, String creatorLogin, String revision) {
    }

    record Copy(String title, String summary, String body) {
    }

    record TranslationValues(TranslationStatus status, Copy copy) {
        static TranslationValues from(BlogTranslation translation) {
            return new TranslationValues(translation.status(), new Copy(translation.title(), translation.summary(),
                    RichText.sanitize(translation.body())));
        }
    }
}
