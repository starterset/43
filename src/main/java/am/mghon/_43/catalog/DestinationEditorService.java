package am.mghon._43.catalog;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.*;
import java.util.stream.Collectors;

import static am.mghon._43.catalog.CatalogEditException.Code.*;
import static am.mghon._43.catalog.DestinationEditorForms.*;
import static am.mghon._43.foundation.EditorRevision.revision;

@Service
@Transactional(readOnly = true)
public class DestinationEditorService {
    private final RegionRepository regions;
    private final CountryRepository countries;
    private final SubregionRepository subregions;
    private final TourTemplateRepository tours;
    private final TourTranslationRepository translations;
    private final LegacyRegionMappingRepository legacyMappings;
    private final LegacyRegionQuestionLookup questionLookup;

    DestinationEditorService(RegionRepository regions, CountryRepository countries,
                             SubregionRepository subregions, TourTemplateRepository tours,
                             TourTranslationRepository translations,
                             LegacyRegionMappingRepository legacyMappings,
                             LegacyRegionQuestionLookup questionLookup) {
        this.regions = regions;
        this.countries = countries;
        this.subregions = subregions;
        this.tours = tours;
        this.translations = translations;
        this.legacyMappings = legacyMappings;
        this.questionLookup = questionLookup;
    }

    private static Country inRegion(long regionId, Country country) {
        if (!country.region().id().equals(regionId)) {
            throw notFound();
        }
        return country;
    }

    private static Subregion inCountry(long regionId, long countryId, Subregion subregion) {
        inRegion(regionId, subregion.country());
        if (!subregion.country().id().equals(countryId)) {
            throw notFound();
        }
        return subregion;
    }

    private static DestinationCover nextCover(DestinationForm form, DestinationCover upload, DestinationCover current) {
        if (Boolean.TRUE.equals(form.remove())) {
            return null;
        }
        return upload == null ? current : upload;
    }

    private static Set<Long> countryIds(TourTemplate tour) {
        return tour.countries().stream().map(Country::id).collect(Collectors.toUnmodifiableSet());
    }

    private static Set<Long> subregionIds(TourTemplate tour) {
        return tour.subregions().stream().map(Subregion::id).collect(Collectors.toUnmodifiableSet());
    }

    private static String assignmentToken(Set<Long> countryIds, Set<Long> subregionIds) {
        return revision(countryIds.stream().sorted().toList(), subregionIds.stream().sorted().toList());
    }

    private static String reconciliationToken(LegacyRegionMapping mapping) {
        return revision(mapping.tagId(),
                mapping.resolved(),
                mapping.tooBroad(),
                mapping.targetRegion() == null ? null : mapping.targetRegion().id(),
                mapping.targetCountry() == null ? null : mapping.targetCountry().id(),
                mapping.targetSubregion() == null ? null : mapping.targetSubregion().id());
    }

    private static String targetValue(LegacyRegionMapping mapping) {
        if (!mapping.resolved()) {
            return "";
        }
        if (mapping.targetRegion() != null) {
            return "region:" + mapping.targetRegion().id();
        }
        if (mapping.targetCountry() != null) {
            return "country:" + mapping.targetCountry().id();
        }
        if (mapping.targetSubregion() != null) {
            return "subregion:" + mapping.targetSubregion().id();
        }
        return mapping.tooBroad() ? "broad" : "";
    }

    private static String targetSummary(LegacyRegionMapping mapping, TourLanguage language) {
        if (!mapping.resolved()) {
            return null;
        }
        if (mapping.targetRegion() != null) {
            return mapping.targetRegion().names().in(language);
        }
        if (mapping.targetCountry() != null) {
            var country = mapping.targetCountry();
            return country.names().in(language) + " (" + country.region().names().in(language) + ")";
        }
        if (mapping.targetSubregion() != null) {
            var subregion = mapping.targetSubregion();
            return subregion.names().in(language) + " (" + subregion.country().names().in(language) + ")";
        }
        return null;
    }

    private static long parseTargetId(String raw) {
        try {
            long id = Long.parseLong(raw);
            if (id <= 0) {
                throw new CatalogEditException(INVALID_VALUE, "target");
            }
            return id;
        } catch (NumberFormatException error) {
            throw new CatalogEditException(INVALID_VALUE, "target");
        }
    }

    private static String tourTitle(TourTemplate tour, TourLanguage language) {
        return tour.translations().stream()
                .filter(translation -> translation.language() == language)
                .map(TourTranslation::title)
                .findFirst()
                .orElseGet(() -> tour.translations().stream()
                        .min(Comparator.comparing(TourTranslation::language))
                        .map(TourTranslation::title)
                        .orElse(null));
    }

    private static boolean missingRequiredCountry(LegacyRegionMapping mapping, TourTemplate tour) {
        if (!mapping.tooBroad()) {
            return false;
        }
        if (mapping.targetRegion() != null) {
            long targetRegionId = mapping.targetRegion().id();
            return tour.countries().stream().noneMatch(country -> country.region().id().equals(targetRegionId));
        }
        return tour.countries().isEmpty();
    }

    private static void requireRevision(String submitted, String current) {
        if (!current.equals(submitted)) {
            throw new CatalogEditException(STALE_EDIT);
        }
    }

    private static CatalogEditException notFound() {
        return new CatalogEditException(NOT_FOUND);
    }

    State region(long id) {
        var region = findRegion(id);
        return new State(region.names(), region.displayOrder(), region.cover());
    }

    State country(long regionId, long id) {
        var country = findCountry(regionId, id);
        return new State(country.names(), country.displayOrder(), country.cover());
    }

    State subregion(long regionId, long countryId, long id) {
        var subregion = inCountry(regionId, countryId,
                subregions.findById(id).orElseThrow(DestinationEditorService::notFound));
        return new State(subregion.names(), subregion.displayOrder(), null);
    }

    List<DestinationRow> regions() {
        return regions.editorRegions();
    }

    List<DestinationRow> countries(long regionId) {
        return countries.editorCountries(regionId);
    }

    List<DestinationRow> subregions(long countryId) {
        return subregions.editorSubregions(countryId);
    }

    List<CountryChoice> choices() {
        return countries.assignmentChoices();
    }

    List<SubregionChoice> subregionChoices() {
        return subregions.assignmentChoices();
    }

    @Transactional
    long createRegion(DestinationForm form, DestinationCover cover) {
        return regions.save(new Region(UUID.randomUUID().toString(), form.names(), form.displayOrder(), cover)).id();
    }

    @Transactional
    long createCountry(long regionId, DestinationForm form, DestinationCover cover) {
        return countries.save(new Country(findRegion(regionId), UUID.randomUUID().toString(), form.names(),
                form.displayOrder(), cover)).id();
    }

    @Transactional
    long createSubregion(long regionId, long countryId, DestinationForm form) {
        var country = findCountry(regionId, countryId);
        return subregions.save(new Subregion(country, UUID.randomUUID().toString(), form.names(),
                form.displayOrder())).id();
    }

    @Transactional
    void updateRegion(long id, DestinationForm form, DestinationCover upload) {
        var region = regions.findForUpdateById(id).orElseThrow(DestinationEditorService::notFound);
        var current = new State(region.names(), region.displayOrder(), region.cover());
        requireRevision(form.revision(), current.token());
        region.update(form.names(), form.displayOrder(), nextCover(form, upload, current.cover()));
    }

    @Transactional
    void updateCountry(long regionId, long id, DestinationForm form, DestinationCover upload) {
        var country = inRegion(regionId,
                countries.findForUpdateById(id).orElseThrow(DestinationEditorService::notFound));
        var current = new State(country.names(), country.displayOrder(), country.cover());
        requireRevision(form.revision(), current.token());
        country.update(form.names(), form.displayOrder(), nextCover(form, upload, current.cover()));
    }

    @Transactional
    void updateSubregion(long regionId, long countryId, long id, DestinationForm form) {
        var subregion = inCountry(regionId, countryId,
                subregions.findForUpdateById(id).orElseThrow(DestinationEditorService::notFound));
        var current = new State(subregion.names(), subregion.displayOrder(), null);
        requireRevision(form.revision(), current.token());
        subregion.update(form.names(), form.displayOrder());
    }

    AssignmentForm assignment(long tourId) {
        var tour = tours.findById(tourId).orElseThrow(DestinationEditorService::notFound);
        var cIds = countryIds(tour);
        var sIds = subregionIds(tour);
        return new AssignmentForm(cIds, sIds, assignmentToken(cIds, sIds));
    }

    @Transactional
    void assign(long tourId, AssignmentForm form) {
        var tour = tours.findForUpdateById(tourId).orElseThrow(DestinationEditorService::notFound);
        requireRevision(form.revision(), assignmentToken(countryIds(tour), subregionIds(tour)));
        var selectedCountries = new HashSet<>(countries.findAllById(form.countryIds()));
        if (selectedCountries.size() != form.countryIds().size()) {
            throw new CatalogEditException(INVALID_VALUE, "countryIds");
        }
        var selectedSubregions = new HashSet<>(subregions.findAllById(form.subregionIds()));
        if (selectedSubregions.size() != form.subregionIds().size()) {
            throw new CatalogEditException(INVALID_VALUE, "subregionIds");
        }
        var selectedCountryIds = selectedCountries.stream().map(Country::id).collect(Collectors.toSet());
        for (var subregion : selectedSubregions) {
            if (!selectedCountryIds.contains(subregion.country().id())) {
                throw new CatalogEditException(INVALID_VALUE, "subregionIds");
            }
        }
        if (selectedCountries.isEmpty()
                && translations.existsByTemplateIdAndStatus(tourId, TranslationStatus.PUBLISHED)) {
            throw new CatalogEditException(REQUIRED_FOR_PUBLICATION, "countries");
        }
        // Remove dropped subregions before dropping countries to honor RESTRICT on (tour_template_id, country_id).
        var retainedSubregions = tour.subregions().stream()
                .filter(selectedSubregions::contains)
                .collect(Collectors.toSet());
        tour.assignSubregions(retainedSubregions);
        tours.flush();
        tour.assignCountries(selectedCountries);
        tours.flush();
        tour.assignSubregions(selectedSubregions);
    }

    ReconciliationView reconciliation(TourLanguage language) {
        var mappings = legacyMappings.findAllWithDetails();
        if (mappings.isEmpty()) {
            return new ReconciliationView(List.of(), false);
        }
        var tagCodes = mappings.stream().map(mapping -> mapping.tag().code()).collect(Collectors.toSet());
        var optionsByCode = questionLookup.findOptionsForRegionTags(tagCodes);
        var toursByTagId = new HashMap<Long, List<TourTemplate>>();
        for (var tour : legacyMappings.findToursWithTagCategory(TagCategory.REGION)) {
            for (var tag : tour.tags()) {
                if (tag.category() == TagCategory.REGION) {
                    toursByTagId.computeIfAbsent(tag.id(), ignored -> new ArrayList<>()).add(tour);
                }
            }
        }
        var rows = new ArrayList<ReconciliationRow>(mappings.size());
        for (var mapping : mappings) {
            var tag = mapping.tag();
            var options = optionsByCode.getOrDefault(tag.code(), List.of());
            var mappedTours = toursByTagId.getOrDefault(tag.id(), List.of()).stream()
                    .map(tour -> {
                        var assignedCountries = tour.countries().stream()
                                .sorted(Comparator.comparingInt(Country::displayOrder).thenComparingLong(Country::id))
                                .map(country -> country.names().in(language))
                                .toList();
                        return new ReconciliationTour(tour.id(), tourTitle(tour, language), assignedCountries,
                                missingRequiredCountry(mapping, tour));
                    })
                    .toList();
            boolean optionNeedsTarget = mapping.tooBroad() && mapping.targetRegion() == null && !options.isEmpty();
            boolean ready = mapping.resolved() && !optionNeedsTarget
                    && mappedTours.stream().noneMatch(ReconciliationTour::needsCountry);
            rows.add(new ReconciliationRow(
                    tag.id(),
                    tag.code(),
                    tag.label(TourLanguage.HY),
                    tag.label(TourLanguage.EN),
                    tag.label(TourLanguage.RU),
                    mapping.resolved(),
                    mapping.tooBroad(),
                    optionNeedsTarget,
                    ready,
                    targetValue(mapping),
                    targetSummary(mapping, language),
                    options,
                    mappedTours,
                    reconciliationToken(mapping)));
        }
        boolean hasUnresolved = rows.stream().anyMatch(row -> !row.ready());
        return new ReconciliationView(rows, hasUnresolved);
    }

    @Transactional
    void reconcile(long tagId, ReconciliationForm form) {
        var mapping = legacyMappings.findForUpdateByTagId(tagId).orElseThrow(DestinationEditorService::notFound);
        requireRevision(form.revision(), reconciliationToken(mapping));
        String target = form.target().strip();
        if ("broad".equals(target)) {
            mapping.resolveAsTooBroad();
        } else if (target.startsWith("region:")) {
            long regionId = parseTargetId(target.substring("region:".length()));
            mapping.resolveToRegion(regions.findById(regionId)
                    .orElseThrow(() -> new CatalogEditException(INVALID_VALUE, "target")));
        } else if (target.startsWith("country:")) {
            long countryId = parseTargetId(target.substring("country:".length()));
            mapping.resolveToCountry(countries.findById(countryId)
                    .orElseThrow(() -> new CatalogEditException(INVALID_VALUE, "target")));
        } else if (target.startsWith("subregion:")) {
            long subregionId = parseTargetId(target.substring("subregion:".length()));
            mapping.resolveToSubregion(subregions.findById(subregionId)
                    .orElseThrow(() -> new CatalogEditException(INVALID_VALUE, "target")));
        } else {
            throw new CatalogEditException(INVALID_VALUE, "target");
        }
    }

    private Region findRegion(long id) {
        return regions.findById(id).orElseThrow(DestinationEditorService::notFound);
    }

    private Country findCountry(long regionId, long id) {
        return inRegion(regionId, countries.findById(id).orElseThrow(DestinationEditorService::notFound));
    }

    public interface DestinationRow {
        long getId();

        DestinationNames getNames();
    }

    public interface CountryChoice extends DestinationRow {
        DestinationNames getRegionNames();
    }

    public interface SubregionChoice extends DestinationRow {
        long getCountryId();

        DestinationNames getCountryNames();

        DestinationNames getRegionNames();
    }

    record State(DestinationNames names, int displayOrder, DestinationCover cover) {
        String token() {
            return revision(names.hy(), names.en(), names.ru(), displayOrder,
                    cover == null ? null : Base64.getEncoder().encodeToString(cover.bytes()),
                    cover == null ? null : cover.contentType(),
                    cover == null ? null : cover.width(), cover == null ? null : cover.height());
        }
    }

    record ReconciliationTour(long tourId, String title, List<String> assignedCountries, boolean needsCountry) {
    }

    record ReconciliationRow(long tagId, String tagCode, String labelHy, String labelEn, String labelRu,
                             boolean resolved, boolean tooBroad, boolean optionNeedsTarget, boolean ready,
                             String targetValue, String targetSummary,
                             List<LegacyRegionQuestionLookup.OptionLink> options,
                             List<ReconciliationTour> tours, String revision) {
    }

    record ReconciliationView(List<ReconciliationRow> rows, boolean hasUnresolved) {
    }
}
