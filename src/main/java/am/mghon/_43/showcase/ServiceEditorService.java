package am.mghon._43.showcase;

import am.mghon._43.catalog.CatalogEditException;
import am.mghon._43.catalog.LanguageEditionStatus;
import am.mghon._43.catalog.TourLanguage;
import am.mghon._43.foundation.EditorRevision;
import am.mghon._43.foundation.LanguageEditionSummary;
import am.mghon._43.foundation.PublicationReadiness;
import am.mghon._43.foundation.RichText;
import am.mghon._43.inquiry.InquiryRepository;
import am.mghon._43.media.*;
import am.mghon._43.media.InlineImageService.GalleryAction;
import am.mghon._43.media.InlineImageService.GalleryField;
import am.mghon._43.media.InlineImageService.GalleryResult;
import am.mghon._43.media.MediaService.CoverChange;
import am.mghon._43.media.MediaService.CoverState;
import am.mghon._43.media.MediaUpload.PreparedImage;
import am.mghon._43.staff.StaffAccount;
import am.mghon._43.staff.StaffAccountRepository;
import org.hibernate.exception.ConstraintViolationException;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionOperations;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.*;

import static am.mghon._43.catalog.CatalogEditException.Code.*;
import static am.mghon._43.catalog.LanguageEditionStatus.*;
import static am.mghon._43.foundation.EditorRevision.revision;
import static am.mghon._43.media.MediaService.CoverOwner.SERVICE;

@Service
public class ServiceEditorService {
    private final ServiceTemplateRepository templates;
    private final ServiceLanguageEditionRepository languageEditions;
    private final InquiryRepository inquiries;
    private final StaffAccountRepository staffAccounts;
    private final MediaService media;
    private final InlineImageService inlineImages;
    private final TransactionOperations writeTx;

    ServiceEditorService(ServiceTemplateRepository templates, ServiceLanguageEditionRepository languageEditions,
                         InquiryRepository inquiries, StaffAccountRepository staffAccounts,
                         MediaService media, InlineImageService inlineImages,
                         ObjectProvider<PlatformTransactionManager> transactionManager) {
        this.templates = templates;
        this.languageEditions = languageEditions;
        this.inquiries = inquiries;
        this.staffAccounts = staffAccounts;
        this.media = media;
        this.inlineImages = inlineImages;
        PlatformTransactionManager manager = transactionManager.getIfAvailable();
        this.writeTx = manager == null ? TransactionOperations.withoutTransaction() : new TransactionTemplate(manager);
    }

    static String languageEditionRevision(Optional<LanguageEditionValues> values) {
        return values.map(value -> {
            Copy copy = value.copy();
            return revision(value.status(), Optional.ofNullable(copy.title()), Optional.ofNullable(copy.summary()),
                    Optional.ofNullable(copy.description()), Optional.ofNullable(copy.callToAction()));
        }).orElseGet(() -> revision());
    }

    String languageEditionRevision(long id, Optional<LanguageEditionValues> values) {
        return languageEditionRevision(id, values, media.bodyRevision(SERVICE, id));
    }

    private String languageEditionRevision(long id, Optional<LanguageEditionValues> values, String bodyRevision) {
        return InlineImageService.withBodyRevision(languageEditionRevision(values), bodyRevision);
    }

    private static void requireOriginal(String original, String current) {
        if (!EditorRevision.matches(original, current)) {
            throw new CatalogEditException(STALE_EDIT);
        }
    }

    private static void validatePublication(ServiceTemplate template, Copy copy) {
        List<String> missing = missingPublicationFields(template, copy);
        if (!missing.isEmpty()) {
            throw new CatalogEditException(REQUIRED_FOR_PUBLICATION, missing);
        }
    }

    private static List<String> missingPublicationFields(ServiceTemplate template, Copy copy) {
        List<String> missing = new ArrayList<>();
        if (blank(template.serviceKey())) {
            missing.add("serviceKey");
        }
        if (blank(copy.title())) {
            missing.add("title");
        }
        if (RichText.isBlank(copy.summary())) {
            missing.add("summary");
        }
        if (!ImageMarkers.parse(copy.description(), "description").hasActualText()) {
            missing.add("description");
        }
        if (RichText.isBlank(copy.callToAction())) {
            missing.add("callToAction");
        }
        return missing;
    }

    private static boolean blank(String value) {
        return value == null || value.isBlank();
    }

    private static String resolveTitle(ServiceTemplate template, List<ServiceLanguageEdition> allLanguageEditions,
                                       TourLanguage language) {
        return allLanguageEditions.stream()
                .filter(translation -> translation.language() == language && !blank(translation.title()))
                .map(ServiceLanguageEdition::title)
                .findFirst()
                .orElseGet(() -> allLanguageEditions.stream()
                        .filter(translation -> !blank(translation.title()))
                        .min(Comparator.comparing(translation -> translation.language().name()))
                        .map(ServiceLanguageEdition::title)
                        .orElse(template.serviceKey()));
    }

    private static String wholeObjectRevision(ServiceTemplate template, List<ServiceLanguageEdition> allLanguageEditions,
                                              CoverState cover) {
        List<Object> languageEditionSnapshots = allLanguageEditions.stream()
                .sorted(Comparator.comparing(translation -> translation.language().name()))
                .map(translation -> (Object) Arrays.asList(
                        translation.language(),
                        translation.status(),
                        translation.title(),
                        translation.summary(),
                        translation.description(),
                        translation.callToAction()))
                .toList();
        return revision(
                template.id(),
                template.serviceKey(),
                template.displayOrder(),
                template.createdBy() == null ? null : template.createdBy().id(),
                languageEditionSnapshots, cover.revision());
    }

    @Transactional(readOnly = true)
    List<ServiceTemplate> list() {
        return templates.findAllByOrderByDisplayOrderAscIdAsc();
    }

    @Transactional(readOnly = true)
    ServiceTemplate template(long id) {
        return templates.findById(id).orElseThrow(() -> new CatalogEditException(NOT_FOUND));
    }

    @Transactional(readOnly = true)
    ServiceTemplate template(UUID publicId) {
        return templates.findByPublicId(publicId).orElseThrow(() -> new CatalogEditException(NOT_FOUND));
    }

    @Transactional(readOnly = true)
    String creatorLogin(long id) {
        ServiceTemplate template = templates.findById(id).orElseThrow(() -> new CatalogEditException(NOT_FOUND));
        return template.createdBy() == null ? null : template.createdBy().login();
    }

    @Transactional(readOnly = true)
    Optional<LanguageEditionValues> languageEdition(long id, TourLanguage language) {
        template(id);
        return currentLanguageEdition(id, language).map(LanguageEditionValues::from);
    }

    List<LanguageEditionSummary> languageEditionSummaries(long id) {
        var allLanguageEditions = languageEditions.findByTemplateIdOrderByLanguageAsc(id);
        return LanguageEditionSummary.build(allLanguageEditions, ServiceLanguageEdition::language,
                ServiceLanguageEdition::status, ServiceLanguageEdition::title);
    }

    private static List<TourLanguage> publishedLanguages(List<ServiceLanguageEdition> allLanguageEditions) {
        return allLanguageEditions.stream().filter(translation -> translation.status() == PUBLISHED)
                .map(ServiceLanguageEdition::language).toList();
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    SharedPreview sharedPreview(long id) {
        var template = template(id);
        var allLanguageEditions = languageEditions.findByTemplateIdOrderByLanguageAsc(id);
        var cover = media.coverState(SERVICE, id, publishedLanguages(allLanguageEditions));
        var editions = LanguageEditionSummary.build(allLanguageEditions, ServiceLanguageEdition::language,
                ServiceLanguageEdition::status, ServiceLanguageEdition::title);
        return new SharedPreview(template, wholeObjectRevision(template, allLanguageEditions, cover), cover, editions);
    }

    @Transactional
    long create(String key, int order) {
        return create(key, order, null, null);
    }

    @Transactional
    long create(String key, int order, String creatorLogin, PreparedImage cover) {
        if (blank(key)) {
            throw new CatalogEditException(INVALID_VALUE, "serviceKey");
        }
        try {
            long id = templates.saveAndFlush(new ServiceTemplate(key, order, resolveCreator(creatorLogin))).id();
            media.addCover(SERVICE, id, cover);
            return id;
        } catch (DataIntegrityViolationException error) {
            if (error.getCause() instanceof ConstraintViolationException violation
                    && "service_template_service_key_key".equals(violation.getConstraintName())) {
                throw new CatalogEditException(DUPLICATE_SERVICE_KEY);
            }
            throw error;
        }
    }

    @Transactional
    void updateShared(long id, String original, int order, CoverChange change) {
        ServiceTemplate template = lockTemplate(id);
        var allLanguageEditions = languageEditions.findByTemplateIdOrderByLanguageAsc(id);
        var published = publishedLanguages(allLanguageEditions);
        requireOriginal(original, wholeObjectRevision(template, allLanguageEditions, media.coverState(SERVICE, id, published)));
        media.changeCover(SERVICE, id, published, change);
        template.changeDisplayOrder(order);
    }

    @Transactional(readOnly = true)
    DeletePreview deletePreview(long id, TourLanguage language) {
        ServiceTemplate template = templates.findById(id).orElseThrow(() -> new CatalogEditException(NOT_FOUND));
        List<ServiceLanguageEdition> allLanguageEditions = languageEditions.findByTemplateIdOrderByLanguageAsc(id);
        String creatorLogin = template.createdBy() == null ? null : template.createdBy().login();
        List<String> dependencies = inquiries.existsByServiceId(id) ? List.of("inquiries") : List.of();
        var published = publishedLanguages(allLanguageEditions);
        return new DeletePreview(id, resolveTitle(template, allLanguageEditions, language), creatorLogin,
                wholeObjectRevision(template, allLanguageEditions, media.coverState(SERVICE, id, List.of())), dependencies, published);
    }

    @Transactional
    void saveLanguageEdition(long id, TourLanguage language, String original, Copy copy) {
        saveLanguageEdition(id, language, original, copy, Map.of(), Map.of());
    }

    @Transactional
    void saveLanguageEdition(long id, TourLanguage language, String original, Copy copy,
                         Map<UUID, String> altTexts, Map<UUID, String> captions) {
        saveLanguageEdition(id, language, original, copy, altTexts, captions, null, Map.of());
    }

    @Transactional
    void saveLanguageEdition(long id, TourLanguage language, String original, Copy copy,
                         Map<UUID, String> altTexts, Map<UUID, String> submittedCaptions,
                         InlineCaptionConflicts.State captionConflicts, Map<UUID, String> captionChoices) {
        ServiceTemplate template = lockTemplate(id);
        var current = currentLanguageEdition(id, language);
        var currentValues = current.map(LanguageEditionValues::from);
        String currentRevision = languageEditionRevision(id, currentValues);
        Map<UUID, String> captions = submittedCaptions;
        if (captionConflicts == null) {
            requireOriginal(original, currentRevision);
        } else {
            String normalizedBodyRevision = media.bodyRevision(SERVICE, id,
                    inlineImages.captionOverrides(SERVICE, id, captionConflicts, language));
            String normalizedRevision = languageEditionRevision(id, currentValues, normalizedBodyRevision);
            captions = inlineImages.resolveCaptionConflicts(SERVICE, id, language, original, currentRevision,
                    normalizedBodyRevision, normalizedRevision, captionConflicts, submittedCaptions, captionChoices);
        }
        copy = copy.sanitized();
        var parsedDescription = validateMarkers(copy);
        inlineImages.validateBody(SERVICE, id, language, parsedDescription.imageIds(), altTexts, captions,
                current.map(translation -> translation.status() == PUBLISHED).orElse(false), "description");
        if (current.isEmpty()) {
            languageEditions.save(new ServiceLanguageEdition(template, language, copy.title(), copy.summary(),
                    copy.description(), copy.callToAction()));
            inlineImages.saveBodyText(SERVICE, id, language, altTexts, captions, "description");
            return;
        }

        ServiceLanguageEdition translation = current.orElseThrow();
        if (translation.status() == PUBLISHED) {
            validatePublication(template, copy);
        }
        translation.changeCopy(copy.title(), copy.summary(), copy.description(), copy.callToAction());
        inlineImages.saveBodyText(SERVICE, id, language, altTexts, captions, "description");
    }

    @Transactional
    void saveAndPublishLanguageEdition(long id, TourLanguage language, String original, Copy copy,
                                       Map<UUID, String> altTexts, Map<UUID, String> submittedCaptions,
                                       InlineCaptionConflicts.State captionConflicts, Map<UUID, String> captionChoices) {
        ServiceTemplate template = lockTemplate(id);
        var current = currentLanguageEdition(id, language);
        var currentValues = current.map(LanguageEditionValues::from);
        String currentRevision = languageEditionRevision(id, currentValues);
        Map<UUID, String> captions = submittedCaptions;
        if (captionConflicts == null) {
            requireOriginal(original, currentRevision);
        } else {
            String normalizedBodyRevision = media.bodyRevision(SERVICE, id,
                    inlineImages.captionOverrides(SERVICE, id, captionConflicts, language));
            String normalizedRevision = languageEditionRevision(id, currentValues, normalizedBodyRevision);
            captions = inlineImages.resolveCaptionConflicts(SERVICE, id, language, original, currentRevision,
                    normalizedBodyRevision, normalizedRevision, captionConflicts, submittedCaptions, captionChoices);
        }
        ServiceLanguageEdition translation = current.orElseThrow(() -> new CatalogEditException(INVALID_TRANSITION));
        if (translation.status() != DRAFT && translation.status() != WITHDRAWN) {
            throw new CatalogEditException(INVALID_TRANSITION);
        }

        Copy canonical = copy.sanitized();
        ImageMarkers.Parsed parsedDescription = validateMarkers(canonical);
        inlineImages.validateBody(SERVICE, id, language, parsedDescription.imageIds(), altTexts, captions, true,
                "description");
        validatePublication(template, canonical);

        translation.changeCopy(canonical.title(), canonical.summary(), canonical.description(), canonical.callToAction());
        inlineImages.saveBodyText(SERVICE, id, language, altTexts, captions, "description");
        translation.changeStatus(PUBLISHED);
    }

    @Transactional(readOnly = true)
    List<String> publicationBlockers(long id, TourLanguage language, Copy copy,
                                     Map<UUID, String> altTexts, Map<UUID, String> captions) {
        ServiceTemplate template = templates.findById(id).orElseThrow(() -> new CatalogEditException(NOT_FOUND));
        var blockers = new LinkedHashSet<String>();
        Copy canonical = copy.sanitized();
        ImageMarkers.Parsed parsedDescription = null;
        try {
            parsedDescription = validateMarkers(canonical);
        } catch (CatalogEditException invalidMarkers) {
            blockers.add("editor.readiness.validMarkers");
        }
        if (parsedDescription != null) {
            try {
                missingPublicationFields(template, canonical).stream()
                        .map(PublicationReadiness::fieldKey).forEach(blockers::add);
            } catch (CatalogEditException invalidMarkers) {
                blockers.add("editor.readiness.validMarkers");
            }
            try {
                inlineImages.validateBody(SERVICE, id, language, parsedDescription.imageIds(), altTexts, captions, true,
                        "description");
            } catch (CatalogEditException error) {
                blockers.add(error.code() == REQUIRED_FOR_PUBLICATION
                        ? "editor.readiness.inlineAlt" : "editor.readiness.validMedia");
            }
        }
        return List.copyOf(blockers);
    }

    @Transactional
    void transition(long id, TourLanguage language, String original, LanguageEditionStatus target) {
        ServiceTemplate template = lockTemplate(id);
        var current = currentLanguageEdition(id, language);
        requireOriginal(original, languageEditionRevision(id, current.map(LanguageEditionValues::from)));
        ServiceLanguageEdition translation = current.orElseThrow(() -> new CatalogEditException(INVALID_TRANSITION));
        LanguageEditionStatus status = translation.status();
        if (target == PUBLISHED && (status == DRAFT || status == WITHDRAWN)) {
            Copy copy = LanguageEditionValues.from(translation).copy();
            var parsedDescription = validateMarkers(copy);
            inlineImages.validateBody(SERVICE, id, language, parsedDescription.imageIds(), Map.of(), Map.of(),
                    true, "description");
            validatePublication(template, copy);
        } else if (target != WITHDRAWN || status != PUBLISHED) {
            throw new CatalogEditException(INVALID_TRANSITION);
        }
        translation.changeStatus(target);
    }

    void delete(long id, String submittedRevision) {
        try {
            writeTx.executeWithoutResult(status -> {
                ServiceTemplate template = lockTemplate(id);
                List<ServiceLanguageEdition> allLanguageEditions = languageEditions.findByTemplateIdOrderByLanguageAsc(id);
                requireOriginal(submittedRevision, wholeObjectRevision(template, allLanguageEditions, media.coverState(SERVICE, id, List.of())));
                if (inquiries.existsByServiceId(id)) {
                    throw new CatalogEditException(DELETE_BLOCKED, "inquiries");
                }
                if (templates.deleteByIdReturningCount(id) != 1) {
                    throw new CatalogEditException(NOT_FOUND);
                }
            });
        } catch (DataIntegrityViolationException error) {
            if (CatalogEditException.foreignKeyConstraint(error).isPresent()) {
                throw new CatalogEditException(DELETE_BLOCKED, "inquiries");
            }
            throw error;
        }
    }

    record SharedPreview(ServiceTemplate template, String revision, CoverState cover,
                         List<LanguageEditionSummary> editions) {
    }

    private StaffAccount resolveCreator(String creatorLogin) {
        if (creatorLogin == null || creatorLogin.isBlank()) {
            return null;
        }
        return staffAccounts.findByLogin(creatorLogin)
                .orElseThrow(() -> new IllegalStateException("Authenticated staff account not found: " + creatorLogin));
    }

    private Optional<ServiceLanguageEdition> currentLanguageEdition(long id, TourLanguage language) {
        return languageEditions.findByTemplateIdAndLanguage(id, language);
    }

    private static ImageMarkers.Parsed validateMarkers(Copy copy) {
        if (ImageMarkers.containsCandidate(copy.title())) {
            throw new CatalogEditException(INVALID_VALUE, "title");
        }
        if (ImageMarkers.containsCandidate(copy.summary())) {
            throw new CatalogEditException(INVALID_VALUE, "summary");
        }
        if (ImageMarkers.containsCandidate(copy.callToAction())) {
            throw new CatalogEditException(INVALID_VALUE, "callToAction");
        }
        return ImageMarkers.parse(copy.description(), "description");
    }


    @Transactional
    GalleryResult manageGallery(long id, TourLanguage language, String original, GalleryAction action,
                                UUID imageId, String confirmation, Map<String, String> submittedFields,
                                Map<UUID, String> captions) {
        lockTemplate(id);
        var values = currentLanguageEdition(id, language).map(LanguageEditionValues::from);
        String currentRevision = languageEditionRevision(id, values);
        requireOriginal(original, currentRevision);
        return inlineImages.manageGallery(SERVICE, id, language, action, imageId, confirmation, currentRevision,
                submittedFields, captions, () -> languageEditions.findByTemplateIdOrderByLanguageAsc(id).stream()
                        .map(translation -> new GalleryField(translation.language(), "description", translation.description()))
                        .toList(),
                () -> languageEditionRevision(id, values));
    }

    @Transactional(readOnly = true)
    List<GalleryField> publishedBodyFields(long id) {
        return languageEditions.findByTemplateIdOrderByLanguageAsc(id).stream()
                .filter(translation -> translation.status() == PUBLISHED)
                .map(translation -> new GalleryField(translation.language(), "description", translation.description()))
                .toList();
    }

    @Transactional
    InlineImageService.BodyReplacementResult replaceBodyImage(long id, TourLanguage language, String original,
                                                              UUID imageId, String expectedContextRevision,
                                                              PreparedImage prepared,
                                                              Map<TourLanguage, BodyReplacementForm.ReviewText> review) {
        lockTemplate(id);
        var current = currentLanguageEdition(id, language).map(LanguageEditionValues::from);
        requireOriginal(original, languageEditionRevision(id, current));
        var commit = inlineImages.replaceBodyImage(SERVICE, id, imageId, expectedContextRevision, prepared,
                review, publishedBodyFields(id));
        return new InlineImageService.BodyReplacementResult(languageEditionRevision(id, current), commit);
    }

    private ServiceTemplate lockTemplate(long id) {
        return templates.findForUpdateById(id).orElseThrow(() -> new CatalogEditException(NOT_FOUND));
    }

    record DeletePreview(long id, String title, String creatorLogin, String revision,
                         List<String> dependencies, List<TourLanguage> publishedLanguages) {
        boolean canDelete() {
            return dependencies.isEmpty();
        }
    }

    record Copy(String title, String summary, String description, String callToAction) {
        Copy sanitized() {
            return new Copy(title, RichText.sanitize(summary), RichText.sanitize(description),
                    RichText.sanitize(callToAction));
        }
    }

    record LanguageEditionValues(LanguageEditionStatus status, Copy copy) {
        static LanguageEditionValues from(ServiceLanguageEdition translation) {
            return new LanguageEditionValues(translation.status(), new Copy(translation.title(), translation.summary(),
                    translation.description(), translation.callToAction()));
        }
    }
}
