package am.mghon._43.catalog;

import am.mghon._43.foundation.EditorRevision;
import am.mghon._43.foundation.RichText;
import am.mghon._43.inquiry.InquiryRepository;
import am.mghon._43.staff.StaffAccount;
import am.mghon._43.staff.StaffAccountRepository;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionOperations;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.*;
import java.util.stream.Collectors;

import static am.mghon._43.catalog.CatalogEditException.Code.*;
import static am.mghon._43.catalog.TranslationStatus.*;
import static am.mghon._43.foundation.EditorRevision.revision;

@Service
public class TourEditorService {
    private final TourTemplateRepository templates;
    private final TourTranslationRepository translations;
    private final TagRepository tags;
    private final SeasonalRateRepository rates;
    private final TourOptionRepository options;
    private final InquiryRepository inquiries;
    private final StaffAccountRepository staffAccounts;
    private final TransactionOperations writeTx;

    public TourEditorService(TourTemplateRepository templates, TourTranslationRepository translations,
                             TagRepository tags, SeasonalRateRepository rates,
                             TourOptionRepository options, InquiryRepository inquiries,
                             StaffAccountRepository staffAccounts,
                             ObjectProvider<PlatformTransactionManager> transactionManager) {
        this.templates = templates;
        this.translations = translations;
        this.tags = tags;
        this.rates = rates;
        this.options = options;
        this.inquiries = inquiries;
        this.staffAccounts = staffAccounts;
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
        if (RichText.isBlank(copy.signatureExperience())) {
            missing.add("signatureExperience");
        }
        if (RichText.isBlank(TourItinerary.renderHtml(copy.itinerary(), Map.of()))) {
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

    private static Set<Tag> mergeHistoricalRegionTags(TourTemplate template, Set<Tag> editableTags) {
        Set<Tag> combined = new HashSet<>(editableTags);
        template.tags().stream()
                .filter(tag -> tag.category() == TagCategory.REGION)
                .forEach(combined::add);
        return combined;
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
    public long createTemplate(TemplateDetails details, Set<Long> tagIds) {
        return createTemplate(details, tagIds, null);
    }

    @Transactional
    public long createTemplate(TemplateDetails details, Set<Long> tagIds, String creatorLogin) {
        validateMonths(details);
        return templates.save(new TourTemplate(details.pace(), resolveTags(tagIds), details.suitableMonths(),
                resolveCreator(creatorLogin))).id();
    }

    @Transactional
    public void updateTemplate(long templateId, TemplateValues original, TemplateValues values) {
        TourTemplate template = lockCurrentTemplate(templateId, original);
        TemplateDetails details = values.details();
        validateMonths(details);
        Set<Tag> assigned = mergeHistoricalRegionTags(template, resolveTags(values.tagIds()));
        validateSharedEdit(template, details, assigned);
        template.changeDetails(details.pace(), details.suitableMonths());
        template.assignTags(assigned);
    }

    @Transactional
    public void updateTemplate(long templateId, TemplateValues original, TemplateDetails details) {
        TourTemplate template = lockCurrentTemplate(templateId, original);
        validateMonths(details);
        validateSharedEdit(template, details, template.tags());
        template.changeDetails(details.pace(), details.suitableMonths());
    }

    @Transactional
    public void assignTags(long templateId, TemplateValues original, Set<Long> tagIds) {
        TourTemplate template = lockCurrentTemplate(templateId, original);
        Set<Tag> assigned = mergeHistoricalRegionTags(template, resolveTags(tagIds));
        validateSharedEdit(template, original.details(), assigned);
        template.assignTags(assigned);
    }

    private Set<Tag> resolveTags(Set<Long> tagIds) {
        Set<Tag> assigned = new HashSet<>(tags.findAllById(tagIds));
        if (assigned.size() != tagIds.size()
                || assigned.stream().anyMatch(tag -> tag.category() == TagCategory.PACE || tag.category() == TagCategory.REGION)) {
            throw new CatalogEditException(INVALID_VALUE, "tagIds");
        }
        return assigned;
    }

    @Transactional
    public TranslationValues saveTranslation(long templateId, TourLanguage language,
                                             Optional<TranslationValues> original, TranslationCopy copy) {
        TourTemplate template = lockTemplate(templateId);
        Optional<TourTranslation> current = translations.findByTemplateIdAndLanguage(templateId, language);
        if (!current.map(TranslationValues::from).equals(original)) {
            throw new CatalogEditException(STALE_EDIT);
        }
        copy = copy.sanitized();
        if (current.isEmpty()) {
            var draft = new TourTranslation(template, language, DRAFT, copy.title(), copy.summary(),
                    copy.whomItSuits(), copy.signatureExperience(), copy.itinerary());
            return TranslationValues.from(translations.save(draft));
        }
        TourTranslation translation = current.orElseThrow();
        validateItineraryReferences(templateId, translation.itinerary(), copy.itinerary());
        if (translation.status() == PUBLISHED) {
            validatePublication(template, copy);
        }
        translation.changeCopy(copy.title(), copy.summary(), copy.whomItSuits(),
                copy.signatureExperience(), copy.itinerary());
        return TranslationValues.from(translation);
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

    @Transactional(readOnly = true)
    public DeletePreview deletePreview(long templateId, TourLanguage language) {
        TourTemplate template = templates.findById(templateId).orElseThrow(() -> new CatalogEditException(NOT_FOUND));
        List<TourTranslation> allTranslations = translations.findByTemplateIdOrderByLanguage(templateId);
        String creatorLogin = template.createdBy() == null ? null : template.createdBy().login();
        List<String> dependencies = inquiries.existsByTourTemplateId(templateId) ? List.of("inquiries") : List.of();
        List<TourLanguage> published = allTranslations.stream()
                .filter(translation -> translation.status() == PUBLISHED)
                .map(TourTranslation::language)
                .toList();
        return new DeletePreview(templateId, resolveTitle(allTranslations, language), creatorLogin,
                wholeObjectRevision(template, allTranslations), dependencies, published);
    }

    public void deleteTemplate(long templateId, String submittedRevision) {
        try {
            writeTx.executeWithoutResult(status -> {
                TourTemplate template = lockTemplate(templateId);
                List<TourTranslation> allTranslations = translations.findByTemplateIdOrderByLanguage(templateId);
                if (!EditorRevision.matches(submittedRevision, wholeObjectRevision(template, allTranslations))) {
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

    private String wholeObjectRevision(TourTemplate template, List<TourTranslation> allTranslations) {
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
                template.createdBy() == null ? null : template.createdBy().id(),
                template.suitableMonths().stream().sorted().toList(),
                template.tags().stream().map(Tag::id).sorted().toList(),
                template.countries().stream().map(Country::id).sorted().toList(),
                template.subregions().stream().map(Subregion::id).sorted().toList(),
                translationSnapshots,
                rateSnapshots,
                optionSnapshots);
    }

    private StaffAccount resolveCreator(String creatorLogin) {
        if (creatorLogin == null || creatorLogin.isBlank()) {
            return null;
        }
        return staffAccounts.findByLogin(creatorLogin)
                .orElseThrow(() -> new IllegalStateException("Authenticated staff account not found: " + creatorLogin));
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

    public record TemplateDetails(TourPace pace, Set<Integer> suitableMonths) {
        public TemplateDetails {
            suitableMonths = Set.copyOf(suitableMonths);
        }

        public static TemplateDetails from(TourTemplate template) {
            return new TemplateDetails(template.pace(), template.suitableMonths());
        }
    }

    public record TemplateValues(TemplateDetails details, Set<Long> tagIds) {
        public TemplateValues {
            tagIds = Set.copyOf(tagIds);
        }

        public static TemplateValues from(TourTemplate template) {
            return new TemplateValues(TemplateDetails.from(template),
                    template.tags().stream()
                            .filter(tag -> tag.category() != TagCategory.REGION)
                            .map(Tag::id)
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
