package am.mghon._43.catalog;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.*;
import java.util.stream.Collectors;

import static am.mghon._43.catalog.CatalogEditException.Code.*;
import static am.mghon._43.catalog.TranslationStatus.*;

@Service
@Transactional
public class TourEditorService {
    private final TourTemplateRepository templates;
    private final TourTranslationRepository translations;
    private final TagRepository tags;

    public TourEditorService(TourTemplateRepository templates, TourTranslationRepository translations,
                             TagRepository tags) {
        this.templates = templates;
        this.translations = translations;
        this.tags = tags;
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
        if (copy.summary().isBlank()) {
            missing.add("summary");
        }
        if (copy.whomItSuits().isBlank()) {
            missing.add("whomItSuits");
        }
        if (copy.signatureExperience().isBlank()) {
            missing.add("signatureExperience");
        }
        if (copy.itinerary().isBlank()) {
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

    public long createTemplate(TemplateDetails details) {
        return createTemplate(details, Set.of());
    }

    public long createTemplate(TemplateDetails details, Set<Long> tagIds) {
        validateMonths(details);
        return templates.save(new TourTemplate(details.pace(), resolveTags(tagIds), details.suitableMonths())).id();
    }

    public void updateTemplate(long templateId, TemplateValues original, TemplateValues values) {
        TourTemplate template = lockCurrentTemplate(templateId, original);
        TemplateDetails details = values.details();
        validateMonths(details);
        Set<Tag> assigned = mergeHistoricalRegionTags(template, resolveTags(values.tagIds()));
        validateSharedEdit(template, details, assigned);
        template.changeDetails(details.pace(), details.suitableMonths());
        template.assignTags(assigned);
    }

    public void updateTemplate(long templateId, TemplateValues original, TemplateDetails details) {
        TourTemplate template = lockCurrentTemplate(templateId, original);
        validateMonths(details);
        validateSharedEdit(template, details, template.tags());
        template.changeDetails(details.pace(), details.suitableMonths());
    }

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

    public TranslationValues saveTranslation(long templateId, TourLanguage language,
                                             Optional<TranslationValues> original, TranslationCopy copy) {
        TourTemplate template = lockTemplate(templateId);
        Optional<TourTranslation> current = translations.findByTemplateIdAndLanguage(templateId, language);
        if (!current.map(TranslationValues::from).equals(original)) {
            throw new CatalogEditException(STALE_EDIT);
        }
        if (current.isEmpty()) {
            var draft = new TourTranslation(template, language, DRAFT, copy.title(), copy.summary(),
                    copy.whomItSuits(), copy.signatureExperience(), copy.itinerary());
            return TranslationValues.from(translations.save(draft));
        }
        TourTranslation translation = current.orElseThrow();
        if (translation.status() == PUBLISHED) {
            validatePublication(template, copy);
        }
        translation.changeCopy(copy.title(), copy.summary(), copy.whomItSuits(),
                copy.signatureExperience(), copy.itinerary());
        return TranslationValues.from(translation);
    }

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

    public TranslationValues withdrawTranslation(long templateId, TourLanguage language, TranslationValues original) {
        lockTemplate(templateId);
        TourTranslation translation = currentTranslation(templateId, language, original);
        if (translation.status() != PUBLISHED) {
            throw new CatalogEditException(INVALID_TRANSITION);
        }
        translation.changeStatus(WITHDRAWN);
        return TranslationValues.from(translation);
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
    }

    public record TranslationValues(TranslationStatus status, TranslationCopy copy) {
        public static TranslationValues from(TourTranslation translation) {
            return new TranslationValues(translation.status(),
                    new TranslationCopy(translation.title(), translation.summary(), translation.whomItSuits(),
                            translation.signatureExperience(), translation.itinerary()));
        }
    }
}
