package am.mghon._43.catalog;

import am.mghon._43.foundation.EditorRevision;
import am.mghon._43.foundation.LanguageEditionSummary;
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
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionOperations;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.*;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static am.mghon._43.catalog.CatalogEditException.Code.*;
import static am.mghon._43.catalog.TranslationStatus.*;
import static am.mghon._43.foundation.EditorRevision.revision;
import static am.mghon._43.media.MediaService.CoverOwner.TOUR;

@Service
public class TourEditorService {
    private final TourTemplateRepository templates;
    private final TourTranslationRepository translations;
    private final TagRepository tags;
    private final SeasonalRateRepository rates;
    private final TourOptionRepository options;
    private final InquiryRepository inquiries;
    private final StaffAccountRepository staffAccounts;
    private final MediaService media;
    private final InlineImageService inlineImages;
    private final TransactionOperations writeTx;

    public TourEditorService(TourTemplateRepository templates, TourTranslationRepository translations,
                             TagRepository tags, SeasonalRateRepository rates,
                             TourOptionRepository options, InquiryRepository inquiries,
                             StaffAccountRepository staffAccounts,
                             MediaService media, InlineImageService inlineImages,
                             ObjectProvider<PlatformTransactionManager> transactionManager) {
        this.templates = templates;
        this.translations = translations;
        this.tags = tags;
        this.rates = rates;
        this.options = options;
        this.inquiries = inquiries;
        this.staffAccounts = staffAccounts;
        this.media = media;
        this.inlineImages = inlineImages;
        PlatformTransactionManager manager = transactionManager.getIfAvailable();
        this.writeTx = manager == null ? TransactionOperations.withoutTransaction() : new TransactionTemplate(manager);
    }

    private static void validateMonths(TemplateDetails details) {
        if (details.suitableMonths().stream().anyMatch(month -> month < 1 || month > 12)) {
            throw new CatalogEditException(INVALID_VALUE, "suitableMonths");
        }
    }

    private static void validatePublication(TourTemplate template, TranslationCopy copy) {
        List<String> missing = missingSharedFields(template, TemplateDetails.from(template), template.tags());
        if (copy.title().isBlank()) {
            missing.add("title");
        }
        if (RichText.isBlank(copy.summary())) {
            missing.add("summary");
        }
        if (RichText.isBlank(copy.whomItSuits())) {
            missing.add("whomItSuits");
        }
        if (!ImageMarkers.parse(copy.signatureExperience(), "signatureExperience").hasActualText()) {
            missing.add("signatureExperience");
        }
        if (!ImageMarkers.parse(copy.itinerary(), "itinerary").hasActualText()) {
            missing.add("itinerary");
        }
        rejectMissingFields(missing);
    }

    private static List<String> missingSharedFields(TourTemplate template, TemplateDetails details, Set<Tag> assigned) {
        List<String> missing = new ArrayList<>();
        if (details.pace() == null) {
            missing.add("pace");
        }
        if (details.suitableMonths().isEmpty()) {
            missing.add("suitableMonths");
        }
        if (assigned.stream().noneMatch(tag -> tag.category() == TagCategory.INTEREST)) {
            missing.add("interestTags");
        }
        if (template.countries().isEmpty()) {
            missing.add("countries");
        }
        return missing;
    }

    private static void rejectMissingFields(List<String> missing) {
        if (!missing.isEmpty()) {
            throw new CatalogEditException(REQUIRED_FOR_PUBLICATION, missing);
        }
    }

    private static String resolveTitle(List<TourTranslation> allTranslations, TourLanguage language) {
        return allTranslations.stream()
                .filter(translation -> translation.language() == language && !translation.title().isBlank())
                .map(TourTranslation::title)
                .findFirst()
                .orElseGet(() -> allTranslations.stream()
                        .filter(translation -> !translation.title().isBlank())
                        .min(Comparator.comparing(translation -> translation.language().name()))
                        .map(TourTranslation::title)
                        .orElse(null));
    }

    @Transactional
    public long createTemplate(TemplateDetails details) {
        return createTemplate(details, Set.of(), null);
    }

    @Transactional
    public long createTemplate(TemplateDetails details, Set<UUID> tagIds) {
        return createTemplate(details, tagIds, null);
    }

    private static List<TourLanguage> publishedLanguages(List<TourTranslation> allTranslations) {
        return allTranslations.stream().filter(translation -> translation.status() == PUBLISHED)
                .map(TourTranslation::language).toList();
    }

    @Transactional
    public long createTemplate(TemplateDetails details, Set<UUID> tagIds, String creatorLogin) {
        return createTemplate(details, tagIds, creatorLogin, null);
    }

    @Transactional
    public long createTemplate(TemplateDetails details, Set<UUID> tagIds, String creatorLogin, PreparedImage cover) {
        validateMonths(details);
        long id = templates.save(new TourTemplate(details.pace(), resolveTags(tagIds), details.suitableMonths(),
                resolveCreator(creatorLogin), details.featured())).id();
        media.addCover(TOUR, id, cover);
        return id;
    }

    @Transactional
    public void updateTemplate(long templateId, TemplateValues original, TemplateValues values) {
        updateTemplate(lockCurrentTemplate(templateId, original), values);
    }

    @Transactional
    public void updateTemplate(long templateId, String original, TemplateValues values, CoverChange change) {
        var template = lockTemplate(templateId);
        var allTranslations = translations.findByTemplateIdOrderByLanguage(templateId);
        var published = publishedLanguages(allTranslations);
        var cover = media.coverState(TOUR, templateId, published);
        if (!EditorRevision.matches(original, wholeObjectRevision(template, allTranslations, cover))) {
            throw new CatalogEditException(STALE_EDIT);
        }
        updateTemplate(template, values);
        media.changeCover(TOUR, templateId, published, change);
    }

    @Transactional
    public void updateTemplate(long templateId, TemplateValues original, TemplateDetails details) {
        TourTemplate template = lockCurrentTemplate(templateId, original);
        validateMonths(details);
        validateSharedEdit(template, details, template.tags());
        template.changeDetails(details.pace(), details.suitableMonths(), details.featured());
    }

    @Transactional
    public void assignTags(long templateId, TemplateValues original, Set<UUID> tagIds) {
        TourTemplate template = lockCurrentTemplate(templateId, original);
        Set<Tag> assigned = resolveTags(tagIds);
        validateSharedEdit(template, original.details(), assigned);
        template.assignTags(assigned);
    }

    private Set<Tag> resolveTags(Set<UUID> tagIds) {
        Set<Tag> assigned = new HashSet<>(tags.findByPublicIdIn(tagIds));
        if (assigned.size() != tagIds.size()
                || assigned.stream().anyMatch(tag -> tag.category() == TagCategory.PACE)) {
            throw new CatalogEditException(INVALID_VALUE, "tagIds");
        }
        return assigned;
    }

    static String copyRevision(Optional<TranslationValues> values) {
        return values.map(value -> revision(value.status(), value.copy().title(), value.copy().summary(),
                        value.copy().whomItSuits(), value.copy().signatureExperience(), value.copy().itinerary()))
                .orElseGet(EditorRevision::revision);
    }

    String translationRevision(long id, Optional<TranslationValues> values) {
        return translationRevision(id, values, media.bodyRevision(TOUR, id));
    }

    private String translationRevision(long id, Optional<TranslationValues> values, String bodyRevision) {
        return InlineImageService.withBodyRevision(copyRevision(values), bodyRevision);
    }

    @Transactional
    void saveTranslation(long templateId, TourLanguage language, String original, TranslationCopy copy,
                         Map<UUID, String> altTexts, Map<UUID, String> captions) {
        saveTranslation(templateId, language, original, copy, altTexts, captions, null, Map.of());
    }

    @Transactional
    void saveTranslation(long templateId, TourLanguage language, String original, TranslationCopy copy,
                         Map<UUID, String> altTexts, Map<UUID, String> submittedCaptions,
                         InlineCaptionConflicts.State captionConflicts, Map<UUID, String> captionChoices) {
        TourTemplate template = lockTemplate(templateId);
        Optional<TourTranslation> currentTranslation = translations.findByTemplateIdAndLanguage(templateId, language);
        var current = currentTranslation.map(TranslationValues::from);
        String currentRevision = translationRevision(templateId, current);
        Map<UUID, String> captions = submittedCaptions;
        if (captionConflicts == null) {
            if (!EditorRevision.matches(original, currentRevision)) {
                throw new CatalogEditException(STALE_EDIT);
            }
        } else {
            String normalizedBodyRevision = media.bodyRevision(TOUR, templateId,
                    inlineImages.captionOverrides(TOUR, templateId, captionConflicts, language));
            String normalizedRevision = translationRevision(templateId, current, normalizedBodyRevision);
            captions = inlineImages.resolveCaptionConflicts(TOUR, templateId, language, original, currentRevision,
                    normalizedBodyRevision, normalizedRevision, captionConflicts, submittedCaptions, captionChoices);
        }
        saveTranslationLocked(template, templateId, language, currentTranslation, copy, altTexts, captions);
    }

    @Transactional
    TranslationValues transitionTranslation(long templateId, TourLanguage language, String original, boolean publish) {
        var current = lockTranslationRevision(templateId, language, original)
                .orElseThrow(() -> new CatalogEditException(INVALID_TRANSITION));
        return publish ? publishTranslation(templateId, language, current)
                : withdrawTranslation(templateId, language, current);
    }

    private Optional<TranslationValues> lockTranslationRevision(long id, TourLanguage language, String original) {
        lockTemplate(id);
        var current = translations.findByTemplateIdAndLanguage(id, language).map(TranslationValues::from);
        if (!EditorRevision.matches(original, translationRevision(id, current))) {
            throw new CatalogEditException(STALE_EDIT);
        }
        return current;
    }

    @Transactional
    public TranslationValues saveTranslation(long templateId, TourLanguage language,
                                             Optional<TranslationValues> original, TranslationCopy copy) {
        return saveTranslation(templateId, language, original, copy, Map.of(), Map.of());
    }

    @Transactional
    public TranslationValues saveTranslation(long templateId, TourLanguage language,
                                             Optional<TranslationValues> original, TranslationCopy copy,
                                             Map<UUID, String> altTexts, Map<UUID, String> captions) {
        TourTemplate template = lockTemplate(templateId);
        Optional<TourTranslation> current = translations.findByTemplateIdAndLanguage(templateId, language);
        if (!current.map(TranslationValues::from).equals(original)) {
            throw new CatalogEditException(STALE_EDIT);
        }
        return saveTranslationLocked(template, templateId, language, current, copy, altTexts, captions);
    }

    private TranslationValues saveTranslationLocked(TourTemplate template, long templateId, TourLanguage language,
                                                    Optional<TourTranslation> current, TranslationCopy copy,
                                                    Map<UUID, String> altTexts, Map<UUID, String> captions) {
        copy = copy.sanitized();
        var placements = validateMarkers(copy);
        var imageIds = new LinkedHashSet<UUID>();
        placements.values().forEach(parsed -> imageIds.addAll(parsed.imageIds()));
        inlineImages.validateBody(TOUR, templateId, language, List.copyOf(imageIds), altTexts, captions,
                current.map(translation -> translation.status() == PUBLISHED).orElse(false), "itinerary");
        if (current.isEmpty()) {
            var draft = new TourTranslation(template, language, DRAFT, copy.title(), copy.summary(),
                    copy.whomItSuits(), copy.signatureExperience(), copy.itinerary());
            var saved = translations.save(draft);
            inlineImages.saveBodyText(TOUR, templateId, language, altTexts, captions, "itinerary");
            return TranslationValues.from(saved);
        }
        TourTranslation translation = current.orElseThrow();
        validateItineraryReferences(templateId, translation.itinerary(), copy.itinerary());
        if (translation.status() == PUBLISHED) {
            validatePublication(template, copy);
        }
        translation.changeCopy(copy.title(), copy.summary(), copy.whomItSuits(),
                copy.signatureExperience(), copy.itinerary());
        inlineImages.saveBodyText(TOUR, templateId, language, altTexts, captions, "itinerary");
        return TranslationValues.from(translation);
    }

    private static Map<String, ImageMarkers.Parsed> validateMarkers(TranslationCopy copy) {
        if (ImageMarkers.containsCandidate(copy.title())) {
            throw new CatalogEditException(INVALID_VALUE, "title");
        }
        if (ImageMarkers.containsCandidate(copy.summary())) {
            throw new CatalogEditException(INVALID_VALUE, "summary");
        }
        if (ImageMarkers.containsCandidate(copy.whomItSuits())) {
            throw new CatalogEditException(INVALID_VALUE, "whomItSuits");
        }
        var placements = new LinkedHashMap<String, ImageMarkers.Parsed>();
        placements.put("signatureExperience", ImageMarkers.parse(copy.signatureExperience(), "signatureExperience"));
        placements.put("itinerary", ImageMarkers.parse(copy.itinerary(), "itinerary"));
        ImageMarkers.requireUniquePlacement(placements);
        return placements;
    }

    private void validateItineraryReferences(long templateId, String previous, String proposed) {
        var previousActivities = TourItinerary.activities(previous);
        var proposedActivities = TourItinerary.activities(proposed);
        if (proposedActivities.keySet().containsAll(previousActivities.keySet())) {
            return;
        }
        boolean orphaned = options.findAllByTemplateIdOrderById(templateId).stream()
                .map(TourOption::values)
                .filter(option -> option.kind() == TourOption.Kind.SUBSTITUTION)
                .map(TourOption.Values::activityKey)
                .anyMatch(key -> previousActivities.containsKey(key) && !proposedActivities.containsKey(key));
        if (orphaned) {
            throw new CatalogEditException(ITINERARY_REFERENCE, "itinerary");
        }
    }

    @Transactional
    public TranslationValues publishTranslation(long templateId, TourLanguage language, TranslationValues original) {
        TourTemplate template = lockTemplate(templateId);
        TourTranslation translation = currentTranslation(templateId, language, original);
        if (translation.status() != DRAFT && translation.status() != WITHDRAWN) {
            throw new CatalogEditException(INVALID_TRANSITION);
        }
        var placements = validateMarkers(original.copy());
        var imageIds = new LinkedHashSet<UUID>();
        placements.values().forEach(parsed -> imageIds.addAll(parsed.imageIds()));
        inlineImages.validateBody(TOUR, templateId, language, List.copyOf(imageIds), Map.of(), Map.of(), true,
                "itinerary");
        validatePublication(template, original.copy());
        translation.changeStatus(PUBLISHED);
        return TranslationValues.from(translation);
    }

    @Transactional
    public TranslationValues withdrawTranslation(long templateId, TourLanguage language, TranslationValues original) {
        lockTemplate(templateId);
        TourTranslation translation = currentTranslation(templateId, language, original);
        if (translation.status() != PUBLISHED) {
            throw new CatalogEditException(INVALID_TRANSITION);
        }
        translation.changeStatus(WITHDRAWN);
        return TranslationValues.from(translation);
    }

    private void updateTemplate(TourTemplate template, TemplateValues values) {
        TemplateDetails details = values.details();
        validateMonths(details);
        Set<Tag> assigned = resolveTags(values.tagIds());
        validateSharedEdit(template, details, assigned);
        template.changeDetails(details.pace(), details.suitableMonths(), details.featured());
        template.assignTags(assigned);
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public SharedPreview sharedPreview(long id) {
        var template = templates.findById(id).orElseThrow(() -> new CatalogEditException(NOT_FOUND));
        var allTranslations = translations.findByTemplateIdOrderByLanguage(id);
        var cover = media.coverState(TOUR, id, publishedLanguages(allTranslations));
        var editions = LanguageEditionSummary.build(allTranslations, TourTranslation::language,
                TourTranslation::status, TourTranslation::title);
        return new SharedPreview(TemplateValues.from(template), wholeObjectRevision(template, allTranslations, cover),
                cover, editions);
    }

    @Transactional(readOnly = true)
    public DeletePreview deletePreview(long templateId, TourLanguage language) {
        TourTemplate template = templates.findById(templateId).orElseThrow(() -> new CatalogEditException(NOT_FOUND));
        List<TourTranslation> allTranslations = translations.findByTemplateIdOrderByLanguage(templateId);
        String creatorLogin = template.createdBy() == null ? null : template.createdBy().login();
        List<String> dependencies = inquiries.existsByTourTemplateId(templateId) ? List.of("inquiries") : List.of();
        var published = publishedLanguages(allTranslations);
        return new DeletePreview(templateId, resolveTitle(allTranslations, language), creatorLogin,
                wholeObjectRevision(template, allTranslations, media.coverState(TOUR, templateId, List.of())), dependencies, published);
    }

    public void deleteTemplate(long templateId, String submittedRevision) {
        try {
            writeTx.executeWithoutResult(status -> {
                TourTemplate template = lockTemplate(templateId);
                List<TourTranslation> allTranslations = translations.findByTemplateIdOrderByLanguage(templateId);
                if (!EditorRevision.matches(submittedRevision, wholeObjectRevision(template, allTranslations, media.coverState(TOUR, templateId, List.of())))) {
                    throw new CatalogEditException(STALE_EDIT);
                }
                if (inquiries.existsByTourTemplateId(templateId)) {
                    throw new CatalogEditException(DELETE_BLOCKED, "inquiries");
                }
                if (!template.subregions().isEmpty()) {
                    template.assignSubregions(Set.of());
                    templates.flush();
                }
                if (templates.deleteByIdReturningCount(templateId) != 1) {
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

    private String wholeObjectRevision(TourTemplate template, List<TourTranslation> allTranslations, CoverState cover) {
        long templateId = template.id();
        List<Object> translationSnapshots = allTranslations.stream()
                .sorted(Comparator.comparing(translation -> translation.language().name()))
                .map(translation -> (Object) Arrays.asList(
                        translation.language(),
                        translation.status(),
                        translation.title(),
                        translation.summary(),
                        translation.whomItSuits(),
                        translation.signatureExperience(),
                        translation.itinerary()))
                .toList();
        List<Object> rateSnapshots = rates.findByTemplateIdOrderByStartDateAsc(templateId).stream()
                .sorted(Comparator.comparing(SeasonalRate::startDate).thenComparing(SeasonalRate::id))
                .map(rate -> (Object) Arrays.asList(
                        rate.id(),
                        rate.startDate(),
                        rate.endDate(),
                        rate.amountAmd()))
                .toList();
        List<Object> optionSnapshots = options.findAllByTemplateIdOrderById(templateId).stream()
                .map(option -> {
                    var values = option.values();
                    return (Object) Arrays.asList(
                            option.id(),
                            option.optionKey(),
                            values.kind(),
                            values.activityKey(),
                            values.hy(),
                            values.en(),
                            values.ru(),
                            values.deltaAmd());
                })
                .toList();
        return revision(
                templateId,
                template.pace(),
                template.featured(),
                template.createdBy() == null ? null : template.createdBy().id(),
                template.suitableMonths().stream().sorted().toList(),
                template.tags().stream().map(Tag::id).sorted().toList(),
                template.countries().stream().map(Country::id).sorted().toList(),
                template.subregions().stream().map(Subregion::id).sorted().toList(),
                translationSnapshots,
                rateSnapshots,
                optionSnapshots, cover.revision());
    }

    public record SharedPreview(TemplateValues values, String revision, CoverState cover,
                                List<LanguageEditionSummary> editions) {
        public SharedPreview(TemplateValues values, String revision, CoverState cover) {
            this(values, revision, cover, LanguageEditionSummary.empty());
        }
    }

    private StaffAccount resolveCreator(String creatorLogin) {
        if (creatorLogin == null || creatorLogin.isBlank()) {
            return null;
        }
        return staffAccounts.findByLogin(creatorLogin)
                .orElseThrow(() -> new IllegalStateException("Authenticated staff account not found: " + creatorLogin));
    }


    @Transactional
    GalleryResult manageGallery(long id, TourLanguage language, String original, GalleryAction action,
                                UUID imageId, String confirmation, Map<String, String> submittedFields,
                                Map<UUID, String> captions) {
        var values = lockTranslationRevision(id, language, original);
        return inlineImages.manageGallery(TOUR, id, language, action, imageId, confirmation, original,
                submittedFields, captions, () -> translations.findByTemplateIdOrderByLanguage(id).stream()
                        .flatMap(translation -> Stream.of(
                                new GalleryField(translation.language(), "signatureExperience", translation.signatureExperience()),
                                new GalleryField(translation.language(), "itinerary", translation.itinerary())))
                        .toList(),
                () -> translationRevision(id, values));
    }

    @Transactional(readOnly = true)
    List<GalleryField> publishedBodyFields(long id) {
        return translations.findByTemplateIdOrderByLanguage(id).stream()
                .filter(translation -> translation.status() == PUBLISHED)
                .flatMap(translation -> Stream.of(
                        new GalleryField(translation.language(), "signatureExperience", translation.signatureExperience()),
                        new GalleryField(translation.language(), "itinerary", translation.itinerary())))
                .toList();
    }

    @Transactional
    InlineImageService.BodyReplacementResult replaceBodyImage(long id, TourLanguage language, String original,
                                                              UUID imageId, String expectedContextRevision,
                                                              PreparedImage prepared,
                                                              Map<TourLanguage, BodyReplacementForm.ReviewText> review) {
        lockTemplate(id);
        var current = translations.findByTemplateIdAndLanguage(id, language).map(TranslationValues::from);
        if (!EditorRevision.matches(original, translationRevision(id, current))) {
            throw new CatalogEditException(STALE_EDIT);
        }
        var commit = inlineImages.replaceBodyImage(TOUR, id, imageId, expectedContextRevision, prepared,
                review, publishedBodyFields(id));
        return new InlineImageService.BodyReplacementResult(translationRevision(id, current), commit);
    }

    private TourTemplate lockTemplate(long templateId) {
        return templates.findForUpdateById(templateId).orElseThrow(() -> new CatalogEditException(NOT_FOUND));
    }

    private TourTemplate lockCurrentTemplate(long templateId, TemplateValues original) {
        TourTemplate template = lockTemplate(templateId);
        if (!TemplateValues.from(template).equals(original)) {
            throw new CatalogEditException(STALE_EDIT);
        }
        return template;
    }

    private TourTranslation currentTranslation(long templateId, TourLanguage language, TranslationValues original) {
        TourTranslation translation = translations.findByTemplateIdAndLanguage(templateId, language)
                .orElseThrow(() -> new CatalogEditException(NOT_FOUND));
        if (!TranslationValues.from(translation).equals(original)) {
            throw new CatalogEditException(STALE_EDIT);
        }
        return translation;
    }

    private void validateSharedEdit(TourTemplate template, TemplateDetails details, Set<Tag> assigned) {
        if (translations.existsByTemplateIdAndStatus(template.id(), PUBLISHED)) {
            rejectMissingFields(missingSharedFields(template, details, assigned));
        }
    }

    public record DeletePreview(long id, String title, String creatorLogin, String revision,
                                List<String> dependencies, List<TourLanguage> publishedLanguages) {
        public boolean canDelete() {
            return dependencies.isEmpty();
        }
    }

    public record TemplateDetails(TourPace pace, Set<Integer> suitableMonths, boolean featured) {
        public TemplateDetails {
            suitableMonths = Set.copyOf(suitableMonths);
        }

        public TemplateDetails(TourPace pace, Set<Integer> suitableMonths) {
            this(pace, suitableMonths, false);
        }

        public static TemplateDetails from(TourTemplate template) {
            return new TemplateDetails(template.pace(), template.suitableMonths(), template.featured());
        }
    }

    public record TemplateValues(TemplateDetails details, Set<UUID> tagIds) {
        public TemplateValues {
            tagIds = Set.copyOf(tagIds);
        }

        public static TemplateValues from(TourTemplate template) {
            return new TemplateValues(TemplateDetails.from(template),
                    template.tags().stream()
                            .map(Tag::publicId)
                            .collect(Collectors.toSet()));
        }
    }

    public record TranslationCopy(String title, String summary, String whomItSuits,
                                  String signatureExperience, String itinerary) {
        public TranslationCopy {
            title = Objects.requireNonNullElse(title, "");
            summary = Objects.requireNonNullElse(summary, "");
            whomItSuits = Objects.requireNonNullElse(whomItSuits, "");
            signatureExperience = Objects.requireNonNullElse(signatureExperience, "");
            itinerary = Objects.requireNonNullElse(itinerary, "");
        }

        TranslationCopy sanitized() {
            return new TranslationCopy(title, RichText.sanitize(summary), RichText.sanitize(whomItSuits),
                    RichText.sanitize(signatureExperience), RichText.sanitize(itinerary));
        }
    }

    public record TranslationValues(TranslationStatus status, TranslationCopy copy) {
        public static TranslationValues from(TourTranslation translation) {
            return new TranslationValues(translation.status(),
                    new TranslationCopy(translation.title(), translation.summary(), translation.whomItSuits(),
                            translation.signatureExperience(), translation.itinerary()));
        }
    }
}
