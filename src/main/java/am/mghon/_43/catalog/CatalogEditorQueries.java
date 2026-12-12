package am.mghon._43.catalog;

import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.stream.Collectors;

import static am.mghon._43.catalog.CatalogEditException.Code.NOT_FOUND;
import static am.mghon._43.catalog.TourEditorService.TemplateValues;
import static am.mghon._43.catalog.TourEditorService.TranslationValues;

@Service
@Transactional(readOnly = true)
class CatalogEditorQueries {
    private final TagRepository tags;
    private final TourTemplateRepository templates;
    private final TourTranslationRepository translations;
    private final SeasonalRateRepository rates;

    CatalogEditorQueries(TagRepository tags, TourTemplateRepository templates,
                         TourTranslationRepository translations, SeasonalRateRepository rates) {
        this.tags = tags;
        this.templates = templates;
        this.translations = translations;
        this.rates = rates;
    }

    List<Tag> tags() {
        return tags.findAll(Sort.by("category", "code"));
    }

    List<TagGroup> tagGroups() {
        var byCategory = tags().stream()
                .filter(tag -> tag.category() != TagCategory.PACE && tag.category() != TagCategory.REGION)
                .collect(Collectors.groupingBy(Tag::category));
        return Arrays.stream(TagCategory.values())
                .filter(category -> category != TagCategory.PACE && category != TagCategory.REGION
                        && byCategory.containsKey(category))
                .map(category -> new TagGroup(category, List.copyOf(byCategory.get(category))))
                .toList();
    }

    Tag tag(long id) {
        return tags.findById(id).orElseThrow(() -> new CatalogEditException(NOT_FOUND));
    }

    List<TemplateRow> templates(TourLanguage language) {
        var titles = translations.findEditorTitles(language).stream().collect(Collectors.toMap(
                TourTranslationRepository.EditorTitle::getTemplateId, TourTranslationRepository.EditorTitle::getTitle));
        return templates.findAll(Sort.by("id")).stream()
                .map(template -> new TemplateRow(template.id(), titles.getOrDefault(template.id(), "")))
                .toList();
    }

    TemplateValues template(long id) {
        return templates.findById(id).map(TemplateValues::from)
                .orElseThrow(() -> new CatalogEditException(NOT_FOUND));
    }

    String creatorLogin(long id) {
        TourTemplate template = templates.findById(id).orElseThrow(() -> new CatalogEditException(NOT_FOUND));
        return template.createdBy() == null ? null : template.createdBy().login();
    }

    Optional<TranslationValues> translation(long templateId, TourLanguage language) {
        requireTemplate(templateId);
        return translations.findByTemplateIdAndLanguage(templateId, language).map(TranslationValues::from);
    }

    List<SeasonalRate> rates(long templateId) {
        requireTemplate(templateId);
        return rates.findByTemplateIdOrderByStartDateAsc(templateId);
    }

    Optional<SeasonalRate> rate(long templateId, long rateId) {
        requireTemplate(templateId);
        return rates.findByTemplateIdAndId(templateId, rateId);
    }

    private void requireTemplate(long templateId) {
        if (!templates.existsById(templateId)) {
            throw new CatalogEditException(NOT_FOUND);
        }
    }

    public record TagGroup(TagCategory category, List<Tag> tags) {
    }

    public record TemplateRow(long id, String title) {
    }
}
