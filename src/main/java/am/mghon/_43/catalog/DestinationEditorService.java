package am.mghon._43.catalog;

import am.mghon._43.foundation.EditorRevision;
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
import static am.mghon._43.catalog.DestinationEditorForms.*;
import static am.mghon._43.foundation.EditorRevision.revision;

@Service
public class DestinationEditorService {
    private final RegionRepository regions;
    private final CountryRepository countries;
    private final SubregionRepository subregions;
    private final TourTemplateRepository tours;
    private final TourTranslationRepository translations;
    private final LegacyRegionMappingRepository legacyMappings;
    private final LegacyRegionQuestionLookup questionLookup;
    private final StaffAccountRepository staffAccounts;
    private final TransactionOperations writeTx;

    DestinationEditorService(RegionRepository regions, CountryRepository countries,
                             SubregionRepository subregions, TourTemplateRepository tours,
                             TourTranslationRepository translations,
                             LegacyRegionMappingRepository legacyMappings,
                             LegacyRegionQuestionLookup questionLookup,
                             StaffAccountRepository staffAccounts,
                             ObjectProvider<PlatformTransactionManager> transactionManager) {
        this.regions = regions;
        this.countries = countries;
        this.subregions = subregions;
        this.tours = tours;
        this.translations = translations;
        this.legacyMappings = legacyMappings;
        this.questionLookup = questionLookup;
        this.staffAccounts = staffAccounts;
        PlatformTransactionManager manager = transactionManager.getIfAvailable();
        this.writeTx = manager == null ? TransactionOperations.withoutTransaction() : new TransactionTemplate(manager);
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
        if (!EditorRevision.matches(submitted, current)) {
            throw new CatalogEditException(STALE_EDIT);
        }
    }

    private static String creatorLogin(StaffAccount creator) {
        return creator == null ? null : creator.login();
    }

    private static Long creatorId(StaffAccount creator) {
        return creator == null ? null : creator.id();
    }

    private static CatalogEditException translateDeleteViolation(DataIntegrityViolationException error,
                                                                 String fallbackDependency) {
        var constraint = CatalogEditException.foreignKeyConstraint(error);
        if (constraint.isEmpty()) {
            throw error;
        }
        String name = constraint.get();
        if (name.contains("country_region_id_fkey") || name.contains("subregion_country_id_fkey")) {
            return new CatalogEditException(DELETE_BLOCKED, "childDestinations");
        }
        if (name.contains("tour_template_country") || name.contains("tour_template_subregion")) {
            return new CatalogEditException(DELETE_BLOCKED, "assignedTours");
        }
        if (name.contains("questionnaire_option")) {
            return new CatalogEditException(DELETE_BLOCKED, "questionnaireMappings");
        }
        if (name.contains("legacy_region_mapping")) {
            return new CatalogEditException(DELETE_BLOCKED, "reconciliationRecords");
        }
        return new CatalogEditException(DELETE_BLOCKED, fallbackDependency);
    }

    private static CatalogEditException notFound() {
        return new CatalogEditException(NOT_FOUND);
    }

    @Transactional(readOnly = true)
    State region(long id) {
        var region = findRegion(id);
        return new State(region.names(), region.displayOrder(), region.cover(), creatorLogin(region.createdBy()));
    }

    @Transactional(readOnly = true)
    State country(long regionId, long id) {
        var country = findCountry(regionId, id);
        return new State(country.names(), country.displayOrder(), country.cover(), creatorLogin(country.createdBy()));
    }

    @Transactional(readOnly = true)
    State subregion(long regionId, long countryId, long id) {
        var subregion = inCountry(regionId, countryId,
                subregions.findById(id).orElseThrow(DestinationEditorService::notFound));
        return new State(subregion.names(), subregion.displayOrder(), null, creatorLogin(subregion.createdBy()));
    }

    @Transactional(readOnly = true)
    List<DestinationRow> regions() {
        return regions.editorRegions();
    }

    @Transactional(readOnly = true)
    List<DestinationRow> countries(long regionId) {
        return countries.editorCountries(regionId);
    }

    @Transactional(readOnly = true)
    List<DestinationRow> subregions(long countryId) {
        return subregions.editorSubregions(countryId);
    }

    @Transactional(readOnly = true)
    List<CountryChoice> choices() {
        return countries.assignmentChoices();
    }

    @Transactional(readOnly = true)
    List<SubregionChoice> subregionChoices() {
        return subregions.assignmentChoices();
    }

    @Transactional
    long createRegion(DestinationForm form, DestinationCover cover) {
        return createRegion(form, cover, null);
    }

    @Transactional
    long createRegion(DestinationForm form, DestinationCover cover, String creatorLogin) {
        return regions.save(new Region(UUID.randomUUID().toString(), form.names(), form.displayOrder(), cover,
                resolveCreator(creatorLogin))).id();
    }

    @Transactional
    long createCountry(long regionId, DestinationForm form, DestinationCover cover) {
        return createCountry(regionId, form, cover, null);
    }

    @Transactional
    long createCountry(long regionId, DestinationForm form, DestinationCover cover, String creatorLogin) {
        var region = regions.findForUpdateById(regionId).orElseThrow(DestinationEditorService::notFound);
        return countries.save(new Country(region, UUID.randomUUID().toString(), form.names(),
                form.displayOrder(), cover, resolveCreator(creatorLogin))).id();
    }

    @Transactional
    long createSubregion(long regionId, long countryId, DestinationForm form) {
        return createSubregion(regionId, countryId, form, null);
    }

    @Transactional
    long createSubregion(long regionId, long countryId, DestinationForm form, String creatorLogin) {
        var country = inRegion(regionId,
                countries.findForUpdateById(countryId).orElseThrow(DestinationEditorService::notFound));
        return subregions.save(new Subregion(country, UUID.randomUUID().toString(), form.names(),
                form.displayOrder(), resolveCreator(creatorLogin))).id();
    }

    @Transactional
    void updateRegion(long id, DestinationForm form, DestinationCover upload) {
        var region = regions.findForUpdateById(id).orElseThrow(DestinationEditorService::notFound);
        var current = new State(region.names(), region.displayOrder(), region.cover(), null);
        requireRevision(form.revision(), current.token());
        region.update(form.names(), form.displayOrder(), nextCover(form, upload, current.cover()));
    }

    @Transactional
    void updateCountry(long regionId, long id, DestinationForm form, DestinationCover upload) {
        var country = inRegion(regionId,
                countries.findForUpdateById(id).orElseThrow(DestinationEditorService::notFound));
        var current = new State(country.names(), country.displayOrder(), country.cover(), null);
        requireRevision(form.revision(), current.token());
        country.update(form.names(), form.displayOrder(), nextCover(form, upload, current.cover()));
    }

    @Transactional
    void updateSubregion(long regionId, long countryId, long id, DestinationForm form) {
        var subregion = inCountry(regionId, countryId,
                subregions.findForUpdateById(id).orElseThrow(DestinationEditorService::notFound));
        var current = new State(subregion.names(), subregion.displayOrder(), null, null);
        requireRevision(form.revision(), current.token());
        subregion.update(form.names(), form.displayOrder());
    }

    @Transactional(readOnly = true)
    DeletePreview regionDeletePreview(long regionId, TourLanguage language) {
        var region = findRegion(regionId);
        var snapshot = inspectRegion(region);
        return new DeletePreview(region.names().in(language), creatorLogin(region.createdBy()),
                snapshot.revision(), snapshot.dependencies());
    }

    @Transactional(readOnly = true)
    DeletePreview countryDeletePreview(long regionId, long countryId, TourLanguage language) {
        var country = findCountry(regionId, countryId);
        var snapshot = inspectCountry(country);
        return new DeletePreview(country.names().in(language), creatorLogin(country.createdBy()),
                snapshot.revision(), snapshot.dependencies());
    }

    @Transactional(readOnly = true)
    DeletePreview subregionDeletePreview(long regionId, long countryId, long subregionId, TourLanguage language) {
        var subregion = inCountry(regionId, countryId,
                subregions.findById(subregionId).orElseThrow(DestinationEditorService::notFound));
        var snapshot = inspectSubregion(subregion);
        return new DeletePreview(subregion.names().in(language), creatorLogin(subregion.createdBy()),
                snapshot.revision(), snapshot.dependencies());
    }

    void deleteRegion(long regionId, String submittedRevision) {
        try {
            writeTx.executeWithoutResult(status -> {
                var region = regions.findForUpdateById(regionId).orElseThrow(DestinationEditorService::notFound);
                var snapshot = inspectRegion(region);
                requireRevision(submittedRevision, snapshot.revision());
                if (!snapshot.dependencies().isEmpty()) {
                    throw new CatalogEditException(DELETE_BLOCKED, snapshot.dependencies());
                }
                if (regions.deleteByIdReturningCount(regionId) != 1) {
                    throw notFound();
                }
            });
        } catch (DataIntegrityViolationException error) {
            throw translateDeleteViolation(error, "childDestinations");
        }
    }

    void deleteCountry(long regionId, long countryId, String submittedRevision) {
        try {
            writeTx.executeWithoutResult(status -> {
                var country = inRegion(regionId,
                        countries.findForUpdateById(countryId).orElseThrow(DestinationEditorService::notFound));
                var snapshot = inspectCountry(country);
                requireRevision(submittedRevision, snapshot.revision());
                if (!snapshot.dependencies().isEmpty()) {
                    throw new CatalogEditException(DELETE_BLOCKED, snapshot.dependencies());
                }
                if (countries.deleteByIdReturningCount(countryId) != 1) {
                    throw notFound();
                }
            });
        } catch (DataIntegrityViolationException error) {
            throw translateDeleteViolation(error, "assignedTours");
        }
    }

    void deleteSubregion(long regionId, long countryId, long subregionId, String submittedRevision) {
        try {
            writeTx.executeWithoutResult(status -> {
                var subregion = inCountry(regionId, countryId,
                        subregions.findForUpdateById(subregionId).orElseThrow(DestinationEditorService::notFound));
                var snapshot = inspectSubregion(subregion);
                requireRevision(submittedRevision, snapshot.revision());
                if (!snapshot.dependencies().isEmpty()) {
                    throw new CatalogEditException(DELETE_BLOCKED, snapshot.dependencies());
                }
                if (subregions.deleteByIdReturningCount(subregionId) != 1) {
                    throw notFound();
                }
            });
        } catch (DataIntegrityViolationException error) {
            throw translateDeleteViolation(error, "assignedTours");
        }
    }

    private DestinationSnapshot inspectRegion(Region region) {
        long regionId = region.id();
        var childCountries = countries.findIdsByRegionIdOrderById(regionId);
        var optionIds = questionLookup.findOptionIdsTargetingRegion(regionId);
        var mappingTagIds = legacyMappings.findTagIdsByTargetRegionId(regionId);
        var dependencies = new ArrayList<String>();
        if (!childCountries.isEmpty()) {
            dependencies.add("childDestinations");
        }
        if (!optionIds.isEmpty()) {
            dependencies.add("questionnaireMappings");
        }
        if (!mappingTagIds.isEmpty()) {
            dependencies.add("reconciliationRecords");
        }
        DestinationCover cover = region.cover();
        String rev = revision(
                "region",
                regionId,
                region.regionKey(),
                region.names().hy(),
                region.names().en(),
                region.names().ru(),
                region.displayOrder(),
                cover == null ? null : cover.bytes(),
                cover == null ? null : cover.contentType(),
                cover == null ? null : cover.width(),
                cover == null ? null : cover.height(),
                creatorId(region.createdBy()),
                childCountries,
                optionIds,
                mappingTagIds);
        return new DestinationSnapshot(rev, List.copyOf(dependencies));
    }

    private DestinationSnapshot inspectCountry(Country country) {
        long countryId = country.id();
        var childSubregions = subregions.findIdsByCountryIdOrderById(countryId);
        var assignedTourIds = countries.findAssignedTourIds(countryId);
        var optionIds = questionLookup.findOptionIdsTargetingCountry(countryId);
        var mappingTagIds = legacyMappings.findTagIdsByTargetCountryId(countryId);
        var dependencies = new ArrayList<String>();
        if (!childSubregions.isEmpty()) {
            dependencies.add("childDestinations");
        }
        if (!assignedTourIds.isEmpty()) {
            dependencies.add("assignedTours");
        }
        if (!optionIds.isEmpty()) {
            dependencies.add("questionnaireMappings");
        }
        if (!mappingTagIds.isEmpty()) {
            dependencies.add("reconciliationRecords");
        }
        DestinationCover cover = country.cover();
        String rev = revision(
                "country",
                countryId,
                country.region().id(),
                country.countryKey(),
                country.names().hy(),
                country.names().en(),
                country.names().ru(),
                country.displayOrder(),
                cover == null ? null : cover.bytes(),
                cover == null ? null : cover.contentType(),
                cover == null ? null : cover.width(),
                cover == null ? null : cover.height(),
                creatorId(country.createdBy()),
                childSubregions,
                assignedTourIds,
                optionIds,
                mappingTagIds);
        return new DestinationSnapshot(rev, List.copyOf(dependencies));
    }

    private DestinationSnapshot inspectSubregion(Subregion subregion) {
        long subregionId = subregion.id();
        var assignedTourIds = subregions.findAssignedTourIds(subregionId);
        var optionIds = questionLookup.findOptionIdsTargetingSubregion(subregionId);
        var mappingTagIds = legacyMappings.findTagIdsByTargetSubregionId(subregionId);
        var dependencies = new ArrayList<String>();
        if (!assignedTourIds.isEmpty()) {
            dependencies.add("assignedTours");
        }
        if (!optionIds.isEmpty()) {
            dependencies.add("questionnaireMappings");
        }
        if (!mappingTagIds.isEmpty()) {
            dependencies.add("reconciliationRecords");
        }
        String rev = revision(
                "subregion",
                subregionId,
                subregion.country().id(),
                subregion.country().region().id(),
                subregion.subregionKey(),
                subregion.names().hy(),
                subregion.names().en(),
                subregion.names().ru(),
                subregion.displayOrder(),
                creatorId(subregion.createdBy()),
                assignedTourIds,
                optionIds,
                mappingTagIds);
        return new DestinationSnapshot(rev, List.copyOf(dependencies));
    }

    @Transactional(readOnly = true)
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

    @Transactional(readOnly = true)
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
            mapping.resolveToRegion(regions.findForUpdateById(regionId)
                    .orElseThrow(() -> new CatalogEditException(INVALID_VALUE, "target")));
        } else if (target.startsWith("country:")) {
            long countryId = parseTargetId(target.substring("country:".length()));
            mapping.resolveToCountry(countries.findForUpdateById(countryId)
                    .orElseThrow(() -> new CatalogEditException(INVALID_VALUE, "target")));
        } else if (target.startsWith("subregion:")) {
            long subregionId = parseTargetId(target.substring("subregion:".length()));
            mapping.resolveToSubregion(subregions.findForUpdateById(subregionId)
                    .orElseThrow(() -> new CatalogEditException(INVALID_VALUE, "target")));
        } else {
            throw new CatalogEditException(INVALID_VALUE, "target");
        }
    }

    private StaffAccount resolveCreator(String creatorLogin) {
        if (creatorLogin == null || creatorLogin.isBlank()) {
            return null;
        }
        return staffAccounts.findByLogin(creatorLogin)
                .orElseThrow(() -> new IllegalStateException("Authenticated staff account not found: " + creatorLogin));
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

    private record DestinationSnapshot(String revision, List<String> dependencies) {
    }

    record DeletePreview(String name, String creatorLogin, String revision, List<String> dependencies) {
        boolean canDelete() {
            return dependencies.isEmpty();
        }
    }

    record State(DestinationNames names, int displayOrder, DestinationCover cover, String creatorLogin) {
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
