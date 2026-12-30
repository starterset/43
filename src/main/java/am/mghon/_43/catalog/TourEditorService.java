package am.mghon._43.catalog;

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
import static am.mghon._43.catalog.LanguageEditionStatus.*;
import static am.mghon._43.foundation.EditorRevision.revision;
import static am.mghon._43.media.MediaService.CoverOwner.TOUR;

@Service
public class TourEditorService {
    private final TourTemplateRepository templates;
    private final TourLanguageEditionRepository languageEditions;
    private final TagRepository tags;
    private final SeasonalRateRepository rates;
    private final TourOptionRepository options;
    private final InquiryRepository inquiries;
    private final StaffAccountRepository staffAccounts;
    private final MediaService media;
    private final InlineImageService inlineImages;
    private final TransactionOperations writeTx;

    public TourEditorService(TourTemplateRepository templates, TourLanguageEditionRepository languageEditions,
                             TagRepository tags, SeasonalRateRepository rates,
                             TourOptionRepository options, InquiryRepository inquiries,
                             StaffAccountRepository staffAccounts,
                             MediaService media, InlineImageService inlineImages,
                             ObjectProvider<PlatformTransactionManager> transactionManager) {
        this.templates = templates;
        this.languageEditions = languageEditions;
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

    private static void validatePublication(TourTemplate template, LanguageEditionCopy copy) {
        rejectMissingFields(missingPublicationFields(template, copy));
    }

    private static List<String> missingPublicationFields(TourTemplate template, LanguageEditionCopy copy) {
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
        return missing;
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

    private static String resolveTitle(List<TourLanguageEdition> allLanguageEditions, TourLanguage language) {
        return allLanguageEditions.stream()
                .filter(translation -> translation.language() == language && !translation.title().isBlank())
                .map(TourLanguageEdition::title)
                .findFirst()
                .orElseGet(() -> allLanguageEditions.stream()
                        .filter(translation -> !translation.title().isBlank())
                        .min(Comparator.comparing(translation -> translation.language().name()))
                        .map(TourLanguageEdition::title)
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

    private static List<TourLanguage> publishedLanguages(List<TourLanguageEdition> allLanguageEditions) {
        return allLanguageEditions.stream().filter(translation -> translation.status() == PUBLISHED)
                .map(TourLanguageEdition::language).toList();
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
        var allLanguageEditions = languageEditions.findByTemplateIdOrderByLanguage(templateId);
        var published = publishedLanguages(allLanguageEditions);
        var cover = media.coverState(TOUR, templateId, published);
        if (!EditorRevision.matches(original, wholeObjectRevision(template, allLanguageEditions, cover))) {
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

    static String copyRevision(Optional<LanguageEditionValues> values) {
        return values.map(value -> revision(value.status(), value.copy().title(), value.copy().summary(),
                        value.copy().whomItSuits(), value.copy().signatureExperience(), value.copy().itinerary()))
                .orElseGet(EditorRevision::revision);
    }

    String languageEditionRevision(long id, Optional<LanguageEditionValues> values) {
        return languageEditionRevision(id, values, media.bodyRevision(TOUR, id));
    }

    private String languageEditionRevision(long id, Optional<LanguageEditionValues> values, String bodyRevision) {
        return InlineImageService.withBodyRevision(copyRevision(values), bodyRevision);
    }

    @Transactional
    void saveLanguageEdition(long templateId, TourLanguage language, String original, LanguageEditionCopy copy,
                         Map<UUID, String> altTexts, Map<UUID, String> captions) {
        saveLanguageEdition(templateId, language, original, copy, altTexts, captions, null, Map.of());
    }

    @Transactional
    void saveLanguageEdition(long templateId, TourLanguage language, String original, LanguageEditionCopy copy,
                         Map<UUID, String> altTexts, Map<UUID, String> submittedCaptions,
                         InlineCaptionConflicts.State captionConflicts, Map<UUID, String> captionChoices) {
        TourTemplate template = lockTemplate(templateId);
        Optional<TourLanguageEdition> currentLanguageEdition = languageEditions.findByTemplateIdAndLanguage(templateId, language);
        var current = currentLanguageEdition.map(LanguageEditionValues::from);
        String currentRevision = languageEditionRevision(templateId, current);
        Map<UUID, String> captions = submittedCaptions;
        if (captionConflicts == null) {
            if (!EditorRevision.matches(original, currentRevision)) {
                throw new CatalogEditException(STALE_EDIT);
            }
        } else {
            String normalizedBodyRevision = media.bodyRevision(TOUR, templateId,
                    inlineImages.captionOverrides(TOUR, templateId, captionConflicts, language));
            String normalizedRevision = languageEditionRevision(templateId, current, normalizedBodyRevision);
            captions = inlineImages.resolveCaptionConflicts(TOUR, templateId, language, original, currentRevision,
                    normalizedBodyRevision, normalizedRevision, captionConflicts, submittedCaptions, captionChoices);
        }
        saveLanguageEditionLocked(template, templateId, language, currentLanguageEdition, copy, altTexts, captions);
    }

    @Transactional
    void saveAndPublishLanguageEdition(long templateId, TourLanguage language, String original,
                                       LanguageEditionCopy copy, Map<UUID, String> altTexts,
                                       Map<UUID, String> submittedCaptions,
                                       InlineCaptionConflicts.State captionConflicts, Map<UUID, String> captionChoices) {
        TourTemplate template = lockTemplate(templateId);
        Optional<TourLanguageEdition> current = languageEditions.findByTemplateIdAndLanguage(templateId, language);
        var currentValues = current.map(LanguageEditionValues::from);
        String currentRevision = languageEditionRevision(templateId, currentValues);
        Map<UUID, String> captions = submittedCaptions;
        if (captionConflicts == null) {
            if (!EditorRevision.matches(original, currentRevision)) {
                throw new CatalogEditException(STALE_EDIT);
            }
        } else {
            String normalizedBodyRevision = media.bodyRevision(TOUR, templateId,
                    inlineImages.captionOverrides(TOUR, templateId, captionConflicts, language));
            String normalizedRevision = languageEditionRevision(templateId, currentValues, normalizedBodyRevision);
            captions = inlineImages.resolveCaptionConflicts(TOUR, templateId, language, original, currentRevision,
                    normalizedBodyRevision, normalizedRevision, captionConflicts, submittedCaptions, captionChoices);
        }
        TourLanguageEdition translation = current.orElseThrow(() -> new CatalogEditException(INVALID_TRANSITION));
        if (translation.status() != DRAFT && translation.status() != WITHDRAWN) {
            throw new CatalogEditException(INVALID_TRANSITION);
        }

        LanguageEditionCopy canonical = copy.sanitized();
        var placements = validateMarkers(canonical);
        var imageIds = new LinkedHashSet<UUID>();
        placements.values().forEach(parsed -> imageIds.addAll(parsed.imageIds()));
        validateItineraryReferences(templateId, translation.itinerary(), canonical.itinerary());
        inlineImages.validateBody(TOUR, templateId, language, List.copyOf(imageIds), altTexts, captions, true,
                "itinerary");
        validatePublication(template, canonical);

        translation.changeCopy(canonical.title(), canonical.summary(), canonical.whomItSuits(),
                canonical.signatureExperience(), canonical.itinerary());
        inlineImages.saveBodyText(TOUR, templateId, language, altTexts, captions, "itinerary");
        translation.changeStatus(PUBLISHED);
    }

    @Transactional(readOnly = true)
    List<String> publicationBlockers(long templateId, TourLanguage language, LanguageEditionCopy copy,
                                     Map<UUID, String> altTexts, Map<UUID, String> captions) {
        TourTemplate template = templates.findById(templateId).orElseThrow(() -> new CatalogEditException(NOT_FOUND));
        var blockers = new LinkedHashSet<String>();
        LanguageEditionCopy canonical = copy.sanitized();
        Map<String, ImageMarkers.Parsed> placements = Map.of();
        try {
            placements = validateMarkers(canonical);
        } catch (CatalogEditException invalidMarkers) {
            blockers.add("editor.readiness.validMarkers");
        }
        try {
            missingPublicationFields(template, canonical).stream()
                    .map(PublicationReadiness::fieldKey).forEach(blockers::add);
        } catch (CatalogEditException invalidMarkers) {
            blockers.add("editor.readiness.validMarkers");
        }
        var current = languageEditions.findByTemplateIdAndLanguage(templateId, language);
        if (current.isPresent()) {
            try {
                validateItineraryReferences(templateId, current.orElseThrow().itinerary(), canonical.itinerary());
            } catch (CatalogEditException error) {
                if (error.code() == ITINERARY_REFERENCE) {
                    blockers.add("editor.readiness.itineraryReferences");
                }
            }
        }
        var imageIds = new LinkedHashSet<UUID>();
        placements.values().forEach(parsed -> imageIds.addAll(parsed.imageIds()));
        try {
            inlineImages.validateBody(TOUR, templateId, language, List.copyOf(imageIds), altTexts, captions, true,
                    "itinerary");
        } catch (CatalogEditException error) {
            blockers.add(error.code() == REQUIRED_FOR_PUBLICATION
                    ? "editor.readiness.inlineAlt" : "editor.readiness.validMedia");
        }
        return List.copyOf(blockers);
    }

    @Transactional
    LanguageEditionValues transitionLanguageEdition(long templateId, TourLanguage language, String original, boolean publish) {
        var current = lockLanguageEditionRevision(templateId, language, original)
                .orElseThrow(() -> new CatalogEditException(INVALID_TRANSITION));
        return publish ? publishLanguageEdition(templateId, language, current)
                : withdrawLanguageEdition(templateId, language, current);
    }

    private Optional<LanguageEditionValues> lockLanguageEditionRevision(long id, TourLanguage language, String original) {
        lockTemplate(id);
        var current = languageEditions.findByTemplateIdAndLanguage(id, language).map(LanguageEditionValues::from);
        if (!EditorRevision.matches(original, languageEditionRevision(id, current))) {
            throw new CatalogEditException(STALE_EDIT);
        }
        return current;
    }

    @Transactional
    public LanguageEditionValues saveLanguageEdition(long templateId, TourLanguage language,
                                             Optional<LanguageEditionValues> original, LanguageEditionCopy copy) {
        return saveLanguageEdition(templateId, language, original, copy, Map.of(), Map.of());
    }

    @Transactional
    public LanguageEditionValues saveLanguageEdition(long templateId, TourLanguage language,
                                             Optional<LanguageEditionValues> original, LanguageEditionCopy copy,
                                             Map<UUID, String> altTexts, Map<UUID, String> captions) {
        TourTemplate template = lockTemplate(templateId);
        Optional<TourLanguageEdition> current = languageEditions.findByTemplateIdAndLanguage(templateId, language);
        if (!current.map(LanguageEditionValues::from).equals(original)) {
            throw new CatalogEditException(STALE_EDIT);
        }
        return saveLanguageEditionLocked(template, templateId, language, current, copy, altTexts, captions);
    }

    private LanguageEditionValues saveLanguageEditionLocked(TourTemplate template, long templateId, TourLanguage language,
                                                            Optional<TourLanguageEdition> current, LanguageEditionCopy copy,
                                                            Map<UUID, String> altTexts, Map<UUID, String> captions) {
        copy = copy.sanitized();
        var placements = validateMarkers(copy);
        var imageIds = new LinkedHashSet<UUID>();
        placements.values().forEach(parsed -> imageIds.addAll(parsed.imageIds()));
        inlineImages.validateBody(TOUR, templateId, language, List.copyOf(imageIds), altTexts, captions,
                current.map(translation -> translation.status() == PUBLISHED).orElse(false), "itinerary");
        if (current.isEmpty()) {
            var draft = new TourLanguageEdition(template, language, DRAFT, copy.title(), copy.summary(),
                    copy.whomItSuits(), copy.signatureExperience(), copy.itinerary());
            var saved = languageEditions.save(draft);
            inlineImages.saveBodyText(TOUR, templateId, language, altTexts, captions, "itinerary");
            return LanguageEditionValues.from(saved);
        }
        TourLanguageEdition translation = current.orElseThrow();
        validateItineraryReferences(templateId, translation.itinerary(), copy.itinerary());
        if (translation.status() == PUBLISHED) {
            validatePublication(template, copy);
        }
        translation.changeCopy(copy.title(), copy.summary(), copy.whomItSuits(),
                copy.signatureExperience(), copy.itinerary());
        inlineImages.saveBodyText(TOUR, templateId, language, altTexts, captions, "itinerary");
        return LanguageEditionValues.from(translation);
    }

    private static Map<String, ImageMarkers.Parsed> validateMarkers(LanguageEditionCopy copy) {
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
    public LanguageEditionValues publishLanguageEdition(long templateId, TourLanguage language, LanguageEditionValues original) {
        TourTemplate template = lockTemplate(templateId);
        TourLanguageEdition translation = currentLanguageEdition(templateId, language, original);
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
        return LanguageEditionValues.from(translation);
    }

    @Transactional
    public LanguageEditionValues withdrawLanguageEdition(long templateId, TourLanguage language, LanguageEditionValues original) {
        lockTemplate(templateId);
        TourLanguageEdition translation = currentLanguageEdition(templateId, language, original);
        if (translation.status() != PUBLISHED) {
            throw new CatalogEditException(INVALID_TRANSITION);
        }
        translation.changeStatus(WITHDRAWN);
        return LanguageEditionValues.from(translation);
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
        var allLanguageEditions = languageEditions.findByTemplateIdOrderByLanguage(id);
        var cover = media.coverState(TOUR, id, publishedLanguages(allLanguageEditions));
        var editions = LanguageEditionSummary.build(allLanguageEditions, TourLanguageEdition::language,
                TourLanguageEdition::status, TourLanguageEdition::title);
        return new SharedPreview(TemplateValues.from(template), wholeObjectRevision(template, allLanguageEditions, cover),
                cover, editions);
    }

    @Transactional(readOnly = true)
    public DeletePreview deletePreview(long templateId, TourLanguage language) {
        TourTemplate template = templates.findById(templateId).orElseThrow(() -> new CatalogEditException(NOT_FOUND));
        List<TourLanguageEdition> allLanguageEditions = languageEditions.findByTemplateIdOrderByLanguage(templateId);
        String creatorLogin = template.createdBy() == null ? null : template.createdBy().login();
        List<String> dependencies = inquiries.existsByTourTemplateId(templateId) ? List.of("inquiries") : List.of();
        var published = publishedLanguages(allLanguageEditions);
        return new DeletePreview(templateId, resolveTitle(allLanguageEditions, language), creatorLogin,
                wholeObjectRevision(template, allLanguageEditions, media.coverState(TOUR, templateId, List.of())), dependencies, published);
    }

    public void deleteTemplate(long templateId, String submittedRevision) {
        try {
            writeTx.executeWithoutResult(status -> {
                TourTemplate template = lockTemplate(templateId);
                List<TourLanguageEdition> allLanguageEditions = languageEditions.findByTemplateIdOrderByLanguage(templateId);
                if (!EditorRevision.matches(submittedRevision, wholeObjectRevision(template, allLanguageEditions, media.coverState(TOUR, templateId, List.of())))) {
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

    private String wholeObjectRevision(TourTemplate template, List<TourLanguageEdition> allLanguageEditions, CoverState cover) {
        long templateId = template.id();
        List<Object> languageEditionSnapshots = allLanguageEditions.stream()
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
                languageEditionSnapshots,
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
        var values = lockLanguageEditionRevision(id, language, original);
        return inlineImages.manageGallery(TOUR, id, language, action, imageId, confirmation, original,
                submittedFields, captions, () -> languageEditions.findByTemplateIdOrderByLanguage(id).stream()
                        .flatMap(translation -> Stream.of(
                                new GalleryField(translation.language(), "signatureExperience", translation.signatureExperience()),
                                new GalleryField(translation.language(), "itinerary", translation.itinerary())))
                        .toList(),
                () -> languageEditionRevision(id, values));
    }

    @Transactional(readOnly = true)
    List<GalleryField> publishedBodyFields(long id) {
        return languageEditions.findByTemplateIdOrderByLanguage(id).stream()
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
        var current = languageEditions.findByTemplateIdAndLanguage(id, language).map(LanguageEditionValues::from);
        if (!EditorRevision.matches(original, languageEditionRevision(id, current))) {
            throw new CatalogEditException(STALE_EDIT);
        }
        var commit = inlineImages.replaceBodyImage(TOUR, id, imageId, expectedContextRevision, prepared,
                review, publishedBodyFields(id));
        return new InlineImageService.BodyReplacementResult(languageEditionRevision(id, current), commit);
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

    private TourLanguageEdition currentLanguageEdition(long templateId, TourLanguage language, LanguageEditionValues original) {
        TourLanguageEdition translation = languageEditions.findByTemplateIdAndLanguage(templateId, language)
                .orElseThrow(() -> new CatalogEditException(NOT_FOUND));
        if (!LanguageEditionValues.from(translation).equals(original)) {
            throw new CatalogEditException(STALE_EDIT);
        }
        return translation;
    }

    private void validateSharedEdit(TourTemplate template, TemplateDetails details, Set<Tag> assigned) {
        if (languageEditions.existsByTemplateIdAndStatus(template.id(), PUBLISHED)) {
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

    public record LanguageEditionCopy(String title, String summary, String whomItSuits,
                                  String signatureExperience, String itinerary) {
        public LanguageEditionCopy {
            title = Objects.requireNonNullElse(title, "");
            summary = Objects.requireNonNullElse(summary, "");
            whomItSuits = Objects.requireNonNullElse(whomItSuits, "");
            signatureExperience = Objects.requireNonNullElse(signatureExperience, "");
            itinerary = Objects.requireNonNullElse(itinerary, "");
        }

        LanguageEditionCopy sanitized() {
            return new LanguageEditionCopy(title, RichText.sanitize(summary), RichText.sanitize(whomItSuits),
                    RichText.sanitize(signatureExperience), RichText.sanitize(itinerary));
        }
    }

    public record LanguageEditionValues(LanguageEditionStatus status, LanguageEditionCopy copy) {
        public static LanguageEditionValues from(TourLanguageEdition translation) {
            return new LanguageEditionValues(translation.status(),
                    new LanguageEditionCopy(translation.title(), translation.summary(), translation.whomItSuits(),
                            translation.signatureExperience(), translation.itinerary()));
        }
    }
}
