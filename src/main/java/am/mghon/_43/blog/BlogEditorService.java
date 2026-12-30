package am.mghon._43.blog;

import am.mghon._43.catalog.CatalogEditException;
import am.mghon._43.catalog.TourLanguage;
import am.mghon._43.catalog.LanguageEditionStatus;
import am.mghon._43.foundation.EditorRevision;
import am.mghon._43.foundation.LanguageEditionSummary;
import am.mghon._43.foundation.PublicationReadiness;
import am.mghon._43.foundation.RichText;
import am.mghon._43.media.*;
import am.mghon._43.media.InlineImageService.GalleryAction;
import am.mghon._43.media.InlineImageService.GalleryField;
import am.mghon._43.media.InlineImageService.GalleryResult;
import am.mghon._43.media.MediaService.CoverChange;
import am.mghon._43.media.MediaService.CoverState;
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
import static am.mghon._43.catalog.LanguageEditionStatus.*;
import static am.mghon._43.foundation.EditorRevision.revision;
import static am.mghon._43.media.MediaService.CoverOwner.ARTICLE;

@Service
public class BlogEditorService {
    private final BlogArticleRepository articles;
    private final BlogLanguageEditionRepository languageEditions;
    private final StaffAccountRepository staffAccounts;
    private final TransactionOperations writeTx;
    private final MediaService media;
    private final InlineImageService inlineImages;

    BlogEditorService(BlogArticleRepository articles, BlogLanguageEditionRepository languageEditions) {
        this(articles, languageEditions, null, null, null, TransactionOperations.withoutTransaction());
    }

    @Autowired
    BlogEditorService(BlogArticleRepository articles, BlogLanguageEditionRepository languageEditions,
                      StaffAccountRepository staffAccounts, MediaService media, InlineImageService inlineImages,
                      ObjectProvider<PlatformTransactionManager> transactionManager) {
        this(articles, languageEditions, staffAccounts, media, inlineImages, transactionManager.getIfAvailable() == null
                ? TransactionOperations.withoutTransaction()
                : new TransactionTemplate(transactionManager.getIfAvailable()));
    }

    private BlogEditorService(BlogArticleRepository articles, BlogLanguageEditionRepository languageEditions,
                              StaffAccountRepository staffAccounts, MediaService media, InlineImageService inlineImages,
                              TransactionOperations writeTx) {
        this.articles = articles;
        this.languageEditions = languageEditions;
        this.staffAccounts = staffAccounts;
        this.writeTx = writeTx;
        this.media = media;
        this.inlineImages = inlineImages;
    }

    private static List<TourLanguage> publishedLanguages(List<BlogLanguageEdition> allLanguageEditions) {
        return allLanguageEditions.stream().filter(translation -> translation.status() == PUBLISHED)
                .map(BlogLanguageEdition::language).toList();
    }

    private static List<LanguageEditionSummary> languageEditions(List<BlogLanguageEdition> allLanguageEditions) {
        return LanguageEditionSummary.build(allLanguageEditions, BlogLanguageEdition::language,
                BlogLanguageEdition::status, BlogLanguageEdition::title);
    }

    private String wholeObjectRevision(BlogArticle article, List<BlogLanguageEdition> allLanguageEditions,
                                       CoverState cover) {
        List<Object> languageEditionSnapshots = allLanguageEditions.stream()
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
                languageEditionSnapshots, cover.revision(), bodyRevision(article.id()));
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    SharedPreview sharedPreview(long id) {
        BlogArticle article = article(id);
        var allLanguageEditions = languageEditions.findByArticleIdOrderByLanguageAsc(id);
        var cover = coverState(id, publishedLanguages(allLanguageEditions));
        return new SharedPreview(article, wholeObjectRevision(article, allLanguageEditions, cover), cover,
                languageEditions(allLanguageEditions));
    }

    static String languageEditionRevision(Optional<LanguageEditionValues> values) {
        return values.map(value -> {
            Copy copy = value.copy();
            return revision(value.status(), Optional.ofNullable(copy.title()), Optional.ofNullable(copy.summary()),
                    Optional.ofNullable(copy.body()));
        }).orElseGet(EditorRevision::revision);
    }

    private CoverState coverState(long id, List<TourLanguage> published) {
        return media == null ? new CoverState(Optional.empty(), List.of(), Optional.empty())
                : media.coverState(ARTICLE, id, published);
    }

    private String languageEditionRevision(long articleId, Optional<LanguageEditionValues> values) {
        return languageEditionRevision(articleId, values, bodyRevision(articleId));
    }

    private String languageEditionRevision(long articleId, Optional<LanguageEditionValues> values, String bodyRevision) {
        String copyRevision = languageEditionRevision(values);
        var cover = coverRevision(articleId);
        if (cover.isEmpty() && bodyRevision == null) {
            return copyRevision;
        }
        return revision(copyRevision, cover.orElse(null), bodyRevision);
    }

    private String bodyRevision(long articleId) {
        return inlineImages == null ? null : inlineImages.articleRevision(articleId);
    }

    private static void requireOriginal(String original, String current) {
        if (!EditorRevision.matches(original, current)) {
            throw new CatalogEditException(STALE_EDIT);
        }
    }

    private static void validatePublication(BlogArticle article, Copy copy, boolean hasBodyText) {
        List<String> missing = missingPublicationFields(article, copy, hasBodyText);
        if (!missing.isEmpty()) {
            throw new CatalogEditException(REQUIRED_FOR_PUBLICATION, missing);
        }
    }

    private static List<String> missingPublicationFields(BlogArticle article, Copy copy, boolean hasBodyText) {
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
        if (!hasBodyText) {
            missing.add("body");
        }
        return missing;
    }

    private static boolean blank(String value) {
        return value == null || value.isBlank();
    }

    private static void requireDate(LocalDate date) {
        if (date == null) {
            throw new CatalogEditException(INVALID_VALUE, "articleDate");
        }
    }

    private static String resolveTitle(BlogArticle article, List<BlogLanguageEdition> allLanguageEditions,
                                       TourLanguage language) {
        return allLanguageEditions.stream()
                .filter(translation -> translation.language() == language && !blank(translation.title()))
                .map(BlogLanguageEdition::title)
                .findFirst()
                .orElseGet(() -> allLanguageEditions.stream()
                        .filter(translation -> !blank(translation.title()))
                        .min(Comparator.comparing(translation -> translation.language().name()))
                        .map(BlogLanguageEdition::title)
                        .orElse(article.articleDate().toString()));
    }

    private Optional<String> coverRevision(Long articleId) {
        return coverState(articleId, List.of()).revision();
    }

    private String wholeObjectRevision(BlogArticle article, List<BlogLanguageEdition> allLanguageEditions) {
        return wholeObjectRevision(article, allLanguageEditions, coverState(article.id(), List.of()));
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
    long internalId(UUID publicId) {
        return articles.findByPublicId(publicId).map(BlogArticle::id)
                .orElseThrow(() -> new CatalogEditException(NOT_FOUND));
    }

    @Transactional(readOnly = true)
    String creatorLogin(long id) {
        BlogArticle article = articles.findById(id).orElseThrow(() -> new CatalogEditException(NOT_FOUND));
        return article.createdBy() == null ? null : article.createdBy().login();
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    LanguageEditionPreview languageEditionPreview(long id, TourLanguage language) {
        article(id);
        var allLanguageEditions = languageEditions.findByArticleIdOrderByLanguageAsc(id);
        var values = allLanguageEditions.stream()
                .filter(edition -> edition.language() == language)
                .findFirst()
                .map(LanguageEditionValues::from);
        var summaries = LanguageEditionSummary.build(allLanguageEditions, BlogLanguageEdition::language,
                BlogLanguageEdition::status, BlogLanguageEdition::title);
        return new LanguageEditionPreview(values, languageEditionRevision(id, values), summaries);
    }

    @Transactional
    long create(LocalDate date) {
        return create(date, null, null);
    }

    @Transactional
    long create(LocalDate date, String creatorLogin, PreparedImage cover) {
        requireDate(date);
        long id = articles.save(new BlogArticle(date, resolveCreator(creatorLogin))).id();
        if (cover != null) {
            media.addCover(ARTICLE, id, cover);
        }
        return id;
    }

    @Transactional
    void updateShared(long id, String original, LocalDate date) {
        updateShared(id, original, date, new CoverChange(null, List.of(), false, false));
    }

    @Transactional
    void updateShared(long id, String original, LocalDate date, CoverChange change) {
        BlogArticle article = lockArticle(id);
        var allLanguageEditions = languageEditions.findByArticleIdOrderByLanguageAsc(id);
        var published = publishedLanguages(allLanguageEditions);
        requireOriginal(original, wholeObjectRevision(article, allLanguageEditions, coverState(id, published)));
        requireDate(date);
        if (media != null) {
            media.changeCover(ARTICLE, id, published, change);
        }
        article.changeDate(date);
    }

    @Transactional
    void saveLanguageEdition(long id, TourLanguage language, String original, Copy copy) {
        saveLanguageEdition(id, language, original, copy, Map.of());
    }

    @Transactional
    void saveLanguageEdition(long id, TourLanguage language, String original, Copy copy,
                         Map<UUID, String> submittedAltTexts) {
        saveLanguageEdition(id, language, original, copy, submittedAltTexts, Map.of());
    }

    @Transactional
    void saveLanguageEdition(long id, TourLanguage language, String original, Copy copy,
                         Map<UUID, String> submittedAltTexts, Map<UUID, String> submittedCaptions) {
        saveLanguageEdition(id, language, original, copy, submittedAltTexts, submittedCaptions, null, Map.of());
    }

    @Transactional
    void saveLanguageEdition(long id, TourLanguage language, String original, Copy copy,
                         Map<UUID, String> submittedAltTexts, Map<UUID, String> submittedCaptions,
                         InlineCaptionConflicts.State captionConflicts, Map<UUID, String> captionChoices) {
        BlogArticle article = lockArticle(id);
        var current = currentLanguageEdition(id, language);
        String currentRevision = languageEditionRevision(id, current.map(LanguageEditionValues::from));
        Map<UUID, String> captions = submittedCaptions;
        if (captionConflicts == null) {
            requireOriginal(original, currentRevision);
        } else {
            String normalizedBodyRevision = media.bodyRevision(ARTICLE, id,
                    inlineImages.captionOverrides(ARTICLE, id, captionConflicts, language));
            String normalizedRevision = languageEditionRevision(id, current.map(LanguageEditionValues::from),
                    normalizedBodyRevision);
            captions = inlineImages.resolveCaptionConflicts(ARTICLE, id, language, original, currentRevision,
                    normalizedBodyRevision, normalizedRevision, captionConflicts, submittedCaptions, captionChoices);
        }
        Copy canonical = new Copy(copy.title(), copy.summary(), RichText.sanitize(copy.body()));
        if (ImageMarkers.containsCandidate(canonical.title())) {
            throw new CatalogEditException(INVALID_VALUE, "title");
        }
        if (ImageMarkers.containsCandidate(canonical.summary())) {
            throw new CatalogEditException(INVALID_VALUE, "summary");
        }
        var parsedBody = ImageMarkers.parse(canonical.body(), "body");
        if (inlineImages != null) {
            inlineImages.validateArticleBody(id, language, parsedBody.imageIds(), submittedAltTexts, captions,
                    current.map(translation -> translation.status() == PUBLISHED).orElse(false));
        }
        if (current.isEmpty()) {
            languageEditions.save(new BlogLanguageEdition(article, language, canonical.title(), canonical.summary(),
                    canonical.body()));
            if (inlineImages != null) {
                inlineImages.saveArticleText(id, language, submittedAltTexts, captions);
            }
            return;
        }

        BlogLanguageEdition translation = current.orElseThrow();
        if (translation.status() == PUBLISHED) {
            validatePublication(article, canonical, parsedBody.hasActualText());
        }
        translation.changeCopy(canonical.title(), canonical.summary(), canonical.body());
        if (inlineImages != null) {
            inlineImages.saveArticleText(id, language, submittedAltTexts, captions);
        }
    }

    @Transactional
    void saveAndPublishLanguageEdition(long id, TourLanguage language, String original, Copy copy,
                                       Map<UUID, String> submittedAltTexts, Map<UUID, String> submittedCaptions,
                                       InlineCaptionConflicts.State captionConflicts, Map<UUID, String> captionChoices) {
        BlogArticle article = lockArticle(id);
        var current = currentLanguageEdition(id, language);
        String currentRevision = languageEditionRevision(id, current.map(LanguageEditionValues::from));
        Map<UUID, String> captions = submittedCaptions;
        if (captionConflicts == null) {
            requireOriginal(original, currentRevision);
        } else {
            String normalizedBodyRevision = media.bodyRevision(ARTICLE, id,
                    inlineImages.captionOverrides(ARTICLE, id, captionConflicts, language));
            String normalizedRevision = languageEditionRevision(id, current.map(LanguageEditionValues::from),
                    normalizedBodyRevision);
            captions = inlineImages.resolveCaptionConflicts(ARTICLE, id, language, original, currentRevision,
                    normalizedBodyRevision, normalizedRevision, captionConflicts, submittedCaptions, captionChoices);
        }
        BlogLanguageEdition translation = current.orElseThrow(() -> new CatalogEditException(INVALID_TRANSITION));
        if (translation.status() != DRAFT && translation.status() != WITHDRAWN) {
            throw new CatalogEditException(INVALID_TRANSITION);
        }

        Copy canonical = new Copy(copy.title(), copy.summary(), RichText.sanitize(copy.body()));
        if (ImageMarkers.containsCandidate(canonical.title())) {
            throw new CatalogEditException(INVALID_VALUE, "title");
        }
        if (ImageMarkers.containsCandidate(canonical.summary())) {
            throw new CatalogEditException(INVALID_VALUE, "summary");
        }
        var parsedBody = ImageMarkers.parse(canonical.body(), "body");
        if (inlineImages != null) {
            inlineImages.validateArticleBody(id, language, parsedBody.imageIds(), submittedAltTexts, captions, true);
        }
        validatePublication(article, canonical, parsedBody.hasActualText());

        translation.changeCopy(canonical.title(), canonical.summary(), canonical.body());
        if (inlineImages != null) {
            inlineImages.saveArticleText(id, language, submittedAltTexts, captions);
        }
        translation.changeStatus(PUBLISHED);
    }

    @Transactional(readOnly = true)
    List<String> publicationBlockers(long id, TourLanguage language, Copy copy,
                                     Map<UUID, String> submittedAltTexts, Map<UUID, String> submittedCaptions) {
        BlogArticle article = article(id);
        var blockers = new LinkedHashSet<String>();
        Copy canonical = new Copy(copy.title(), copy.summary(), RichText.sanitize(copy.body()));
        ImageMarkers.Parsed parsedBody = null;
        if (ImageMarkers.containsCandidate(canonical.title()) || ImageMarkers.containsCandidate(canonical.summary())) {
            blockers.add("editor.readiness.validMarkers");
        }
        try {
            parsedBody = ImageMarkers.parse(canonical.body(), "body");
        } catch (CatalogEditException invalidMarkers) {
            blockers.add("editor.readiness.validMarkers");
        }
        if (parsedBody != null) {
            missingPublicationFields(article, canonical, parsedBody.hasActualText()).stream()
                    .map(PublicationReadiness::fieldKey).forEach(blockers::add);
            if (inlineImages != null) {
                try {
                    inlineImages.validateArticleBody(id, language, parsedBody.imageIds(), submittedAltTexts,
                            submittedCaptions, true);
                } catch (CatalogEditException error) {
                    blockers.add(error.code() == REQUIRED_FOR_PUBLICATION
                            ? "editor.readiness.inlineAlt" : "editor.readiness.validMedia");
                }
            }
        }
        return List.copyOf(blockers);
    }

    @Transactional
    void transition(long id, TourLanguage language, String original, LanguageEditionStatus target) {
        BlogArticle article = lockArticle(id);
        var current = currentLanguageEdition(id, language);
        requireOriginal(original, languageEditionRevision(id, current.map(LanguageEditionValues::from)));
        BlogLanguageEdition translation = current.orElseThrow(() -> new CatalogEditException(INVALID_TRANSITION));
        LanguageEditionStatus status = translation.status();
        if (target == PUBLISHED && (status == DRAFT || status == WITHDRAWN)) {
            Copy canonical = LanguageEditionValues.from(translation).copy();
            var parsedBody = ImageMarkers.parse(canonical.body(), "body");
            if (inlineImages != null) {
                inlineImages.validateArticleBody(id, language, parsedBody.imageIds(), Map.of(), Map.of(), true);
            }
            if (ImageMarkers.containsCandidate(canonical.summary())) {
                throw new CatalogEditException(INVALID_VALUE, "summary");
            }
            if (ImageMarkers.containsCandidate(canonical.title())) {
                throw new CatalogEditException(INVALID_VALUE, "title");
            }
            validatePublication(article, canonical, parsedBody.hasActualText());
            translation.changeCopy(canonical.title(), canonical.summary(), canonical.body());
        } else if (target != WITHDRAWN || status != PUBLISHED) {
            throw new CatalogEditException(INVALID_TRANSITION);
        }
        translation.changeStatus(target);
    }

    @Transactional(readOnly = true)
    DeletePreview deletePreview(long id, TourLanguage language) {
        BlogArticle article = articles.findById(id).orElseThrow(() -> new CatalogEditException(NOT_FOUND));
        List<BlogLanguageEdition> allLanguageEditions = languageEditions.findByArticleIdOrderByLanguageAsc(id);
        String creatorLogin = article.createdBy() == null ? null : article.createdBy().login();
        return new DeletePreview(id, resolveTitle(article, allLanguageEditions, language), creatorLogin,
                wholeObjectRevision(article, allLanguageEditions));
    }

    void delete(long id, String submittedRevision) {
        writeTx.executeWithoutResult(status -> {
            BlogArticle article = lockArticle(id);
            List<BlogLanguageEdition> allLanguageEditions = languageEditions.findByArticleIdOrderByLanguageAsc(id);
            requireOriginal(submittedRevision, wholeObjectRevision(article, allLanguageEditions));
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

    private Optional<BlogLanguageEdition> currentLanguageEdition(long id, TourLanguage language) {
        return languageEditions.findByArticleIdAndLanguage(id, language);
    }

    private BlogArticle lockArticle(long id) {
        return articles.findForUpdateById(id).orElseThrow(() -> new CatalogEditException(NOT_FOUND));
    }

    @Transactional
    String addArticleBodyImages(long id, TourLanguage language, String original,
                                List<PreparedImage> preparedImages, String altText, String caption) {
        lockArticle(id);
        var current = currentLanguageEdition(id, language);
        requireOriginal(original, languageEditionRevision(id, current.map(LanguageEditionValues::from)));
        if (inlineImages == null) {
            throw new IllegalStateException("Inline image service is not configured");
        }
        for (PreparedImage prepared : preparedImages) {
            inlineImages.addArticleImage(id, language, prepared, altText, caption);
        }
        return languageEditionRevision(id, current.map(LanguageEditionValues::from));
    }

    record LanguageEditionPreview(Optional<LanguageEditionValues> values, String revision,
                                  List<LanguageEditionSummary> editions) {
    }

    record SharedPreview(BlogArticle article, String revision, CoverState cover,
                         List<LanguageEditionSummary> editions) {
    }

    record DeletePreview(long id, String title, String creatorLogin, String revision) {
    }

    record Copy(String title, String summary, String body) {
    }

    @Transactional
    GalleryResult manageGallery(long id, TourLanguage language, String original, GalleryAction action,
                                UUID imageId, String confirmation, Map<String, String> submittedFields,
                                Map<UUID, String> captions) {
        lockArticle(id);
        var values = currentLanguageEdition(id, language).map(LanguageEditionValues::from);
        String currentRevision = languageEditionRevision(id, values);
        requireOriginal(original, currentRevision);
        return inlineImages.manageGallery(ARTICLE, id, language, action, imageId, confirmation, currentRevision,
                submittedFields, captions, () -> languageEditions.findByArticleIdOrderByLanguageAsc(id).stream()
                        .map(translation -> new GalleryField(translation.language(), "body", translation.body())).toList(),
                () -> languageEditionRevision(id, values));
    }

    @Transactional(readOnly = true)
    List<GalleryField> publishedBodyFields(long id) {
        return languageEditions.findByArticleIdOrderByLanguageAsc(id).stream()
                .filter(translation -> translation.status() == PUBLISHED)
                .map(translation -> new GalleryField(translation.language(), "body", translation.body())).toList();
    }

    @Transactional
    InlineImageService.BodyReplacementResult replaceBodyImage(long id, TourLanguage language, String original,
                                                              UUID imageId, String expectedContextRevision,
                                                              PreparedImage prepared,
                                                              Map<TourLanguage, BodyReplacementForm.ReviewText> review) {
        lockArticle(id);
        var current = currentLanguageEdition(id, language).map(LanguageEditionValues::from);
        requireOriginal(original, languageEditionRevision(id, current));
        var commit = inlineImages.replaceBodyImage(ARTICLE, id, imageId, expectedContextRevision, prepared,
                review, publishedBodyFields(id));
        return new InlineImageService.BodyReplacementResult(languageEditionRevision(id, current), commit);
    }

    record LanguageEditionValues(LanguageEditionStatus status, Copy copy) {
        static LanguageEditionValues from(BlogLanguageEdition translation) {
            return new LanguageEditionValues(translation.status(), new Copy(translation.title(), translation.summary(),
                    RichText.sanitize(translation.body())));
        }
    }
}
