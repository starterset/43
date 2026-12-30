package am.mghon._43.catalog;

import am.mghon._43.foundation.LanguageEditionSummary;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.*;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static am.mghon._43.catalog.CatalogEditException.Code.NOT_FOUND;
import static am.mghon._43.catalog.TourEditorService.TemplateValues;
import static am.mghon._43.catalog.TourEditorService.LanguageEditionValues;

@Service
@Transactional(readOnly = true)
class CatalogEditorQueries {
    private final TagRepository tags;
    private final TagTypeRepository tagTypes;
    private final TourTemplateRepository templates;
    private final TourLanguageEditionRepository languageEditions;
    private final SeasonalRateRepository rates;

    CatalogEditorQueries(TagRepository tags, TagTypeRepository tagTypes, TourTemplateRepository templates,
                         TourLanguageEditionRepository languageEditions, SeasonalRateRepository rates) {
        this.tags = tags;
        this.tagTypes = tagTypes;
        this.templates = templates;
        this.languageEditions = languageEditions;
        this.rates = rates;
    }

    static List<String> editableTagTypes(Map<String, String> customTypes) {
        var builtIn = Arrays.stream(TagCategory.values())
                .filter(category -> category != TagCategory.PACE)
                .map(TagCategory::name);
        return Stream.concat(builtIn, customTypes.keySet().stream()).toList();
    }

    private static int tagTypeOrder(String code) {
        TagCategory category = TagCategory.fromCode(code);
        return category == null ? Integer.MAX_VALUE : category.ordinal();
    }

    List<Tag> tags() {
        return tags.findAll(Sort.by("categoryCode", "code"));
    }

    Map<String, String> customTagTypeLabels(TourLanguage language) {
        var labels = new LinkedHashMap<String, String>();
        for (TagType type : tagTypes.findByLabelEnIsNotNullOrderByCodeAsc()) {
            labels.put(type.code(), type.label(language));
        }
        return labels;
    }

    List<TagGroup> tagGroups() {
        var byCategory = tags().stream().collect(Collectors.groupingBy(Tag::categoryCode));
        var categoryOrder = Comparator.comparingInt(CatalogEditorQueries::tagTypeOrder)
                .thenComparing(Comparator.naturalOrder());
        return byCategory.entrySet().stream()
                .filter(entry -> !TagCategory.PACE.name().equals(entry.getKey()))
                .sorted(Map.Entry.comparingByKey(categoryOrder))
                .map(entry -> new TagGroup(entry.getKey(), List.copyOf(entry.getValue())))
                .toList();
    }

    Tag tag(UUID publicId) {
        return tags.findByPublicId(publicId).orElseThrow(() -> new CatalogEditException(NOT_FOUND));
    }

    UUID tagPublicId(long id) {
        return tags.findById(id).map(Tag::publicId).orElseThrow(() -> new CatalogEditException(NOT_FOUND));
    }

    List<TemplateRow> templates(TourLanguage language) {
        var titles = languageEditions.findEditorTitles(language).stream().collect(Collectors.toMap(
                TourLanguageEditionRepository.EditorTitle::getTemplateId, TourLanguageEditionRepository.EditorTitle::getTitle));
        return templates.findAll(Sort.by("id")).stream()
                .map(template -> new TemplateRow(template.publicId(), titles.getOrDefault(template.id(), "")))
                .toList();
    }

    long templateId(UUID publicId) {
        return templates.findByPublicId(publicId).map(TourTemplate::id)
                .orElseThrow(() -> new CatalogEditException(NOT_FOUND));
    }

    UUID templatePublicId(long id) {
        return templates.findById(id).map(TourTemplate::publicId)
                .orElseThrow(() -> new CatalogEditException(NOT_FOUND));
    }

    String templateTitle(long id, TourLanguage language) {
        return languageEditions.findByTemplateIdAndLanguage(id, language).map(TourLanguageEdition::title).orElse(null);
    }

    int assignedCountryCount(long templateId) {
        return templates.findById(templateId).map(template -> template.countries().size())
                .orElseThrow(() -> new CatalogEditException(NOT_FOUND));
    }

    TemplateValues template(long id) {
        return templates.findById(id).map(TemplateValues::from)
                .orElseThrow(() -> new CatalogEditException(NOT_FOUND));
    }

    String creatorLogin(long id) {
        TourTemplate template = templates.findById(id).orElseThrow(() -> new CatalogEditException(NOT_FOUND));
        return template.createdBy() == null ? null : template.createdBy().login();
    }

    Optional<LanguageEditionValues> languageEdition(long templateId, TourLanguage language) {
        requireTemplate(templateId);
        return languageEditions.findByTemplateIdAndLanguage(templateId, language).map(LanguageEditionValues::from);
    }

    List<LanguageEditionSummary> languageEditionSummaries(long templateId) {
        requireTemplate(templateId);
        var editions = languageEditions.findByTemplateIdOrderByLanguage(templateId);
        return LanguageEditionSummary.build(editions, TourLanguageEdition::language,
                TourLanguageEdition::status, TourLanguageEdition::title);
    }

    List<SeasonalRate> rates(long templateId) {
        requireTemplate(templateId);
        return rates.findByTemplateIdOrderByStartDateAsc(templateId);
    }

    Optional<SeasonalRate> rate(long templateId, UUID ratePublicId) {
        requireTemplate(templateId);
        return rates.findByTemplateIdAndPublicId(templateId, ratePublicId);
    }

    private void requireTemplate(long templateId) {
        if (!templates.existsById(templateId)) {
            throw new CatalogEditException(NOT_FOUND);
        }
    }

    public record TagGroup(String category, List<Tag> tags) {
    }

    public record TemplateRow(UUID publicId, String title) {
    }
}
