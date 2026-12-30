package am.mghon._43.catalog;

import am.mghon._43.foundation.EditorRevision;
import am.mghon._43.media.MediaService;
import am.mghon._43.media.MediaUpload;
import am.mghon._43.questionnaire.QuestionnaireQuestionRepository;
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
import static am.mghon._43.catalog.DestinationEditorForms.AssignmentForm;
import static am.mghon._43.catalog.DestinationEditorForms.DestinationForm;
import static am.mghon._43.foundation.EditorRevision.revision;

@Service
public class DestinationEditorService {
    private final RegionRepository regions;
    private final CountryRepository countries;
    private final SubregionRepository subregions;
    private final TourTemplateRepository tours;
    private final TourLanguageEditionRepository languageEditions;
    private final QuestionnaireQuestionRepository questions;
    private final StaffAccountRepository staffAccounts;
    private final MediaService media;
    private final MediaUpload uploads;
    private final TransactionOperations writeTx;

    DestinationEditorService(RegionRepository regions, CountryRepository countries,
                             SubregionRepository subregions, TourTemplateRepository tours,
                             TourLanguageEditionRepository languageEditions,
                             QuestionnaireQuestionRepository questions,
                             StaffAccountRepository staffAccounts,
                             MediaService media, MediaUpload uploads,
                             ObjectProvider<PlatformTransactionManager> transactionManager) {
        this.regions = regions;
        this.countries = countries;
        this.subregions = subregions;
        this.tours = tours;
        this.languageEditions = languageEditions;
        this.questions = questions;
        this.staffAccounts = staffAccounts;
        this.media = media;
        this.uploads = uploads;
        PlatformTransactionManager manager = transactionManager.getIfAvailable();
        this.writeTx = manager == null ? TransactionOperations.withoutTransaction() : new TransactionTemplate(manager);
    }

    private static Country inRegion(long regionId, Country country) {
        if (!country.region().id().equals(regionId)) {
            throw notFound();
        }
        return country;
    }

    private static Country inRegion(UUID regionPublicId, Country country) {
        if (!country.region().publicId().equals(regionPublicId)) {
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

    private static Subregion inCountry(UUID regionPublicId, UUID countryPublicId, Subregion subregion) {
        inRegion(regionPublicId, subregion.country());
        if (!subregion.country().publicId().equals(countryPublicId)) {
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

    private static Set<UUID> references(Set<String> values, String field) {
        try {
            return values.stream().map(value -> {
                UUID reference = UUID.fromString(value);
                if (!reference.toString().equalsIgnoreCase(value)) {
                    throw new IllegalArgumentException();
                }
                return reference;
            }).collect(Collectors.toSet());
        } catch (IllegalArgumentException invalidReference) {
            throw new CatalogEditException(INVALID_VALUE, field);
        }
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
    State region(UUID publicId) {
        return region(findRegion(publicId).id());
    }

    @Transactional(readOnly = true)
    State country(long regionId, long id) {
        var country = findCountry(regionId, id);
        return new State(country.names(), country.displayOrder(), country.cover(), creatorLogin(country.createdBy()),
                media.countryCoverSourceDigest(id));
    }

    @Transactional(readOnly = true)
    State country(UUID regionPublicId, UUID countryPublicId) {
        var country = findCountry(regionPublicId, countryPublicId);
        return country(country.region().id(), country.id());
    }

    @Transactional(readOnly = true)
    State subregion(long regionId, long countryId, long id) {
        var subregion = inCountry(regionId, countryId,
                subregions.findById(id).orElseThrow(DestinationEditorService::notFound));
        return new State(subregion.names(), subregion.displayOrder(), null, creatorLogin(subregion.createdBy()));
    }

    @Transactional(readOnly = true)
    State subregion(UUID regionPublicId, UUID countryPublicId, UUID subregionPublicId) {
        var subregion = inCountry(regionPublicId, countryPublicId,
                subregions.findByPublicId(subregionPublicId).orElseThrow(DestinationEditorService::notFound));
        return subregion(subregion.country().region().id(), subregion.country().id(), subregion.id());
    }

    @Transactional(readOnly = true)
    List<DestinationRow> regions() {
        return regions.editorRegions();
    }

    @Transactional(readOnly = true)
    List<DestinationRow> countries(UUID regionPublicId) {
        return countries(findRegion(regionPublicId).id());
    }

    @Transactional(readOnly = true)
    List<DestinationRow> countries(long regionId) {
        return countries.editorCountries(regionId);
    }

    @Transactional(readOnly = true)
    List<DestinationRow> subregions(UUID regionPublicId, UUID countryPublicId) {
        return subregions(findCountry(regionPublicId, countryPublicId).id());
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
    UUID createRegion(DestinationForm form, DestinationCover cover) {
        return createRegion(form, cover, null);
    }

    @Transactional
    UUID createRegion(DestinationForm form, DestinationCover cover, String creatorLogin) {
        return regions.save(new Region(UUID.randomUUID().toString(), form.names(), form.displayOrder(), cover,
                resolveCreator(creatorLogin))).publicId();
    }

    DestinationCover prepareRegionUpload(DestinationForm form) {
        return DestinationCoverUpload.read(form.cover(), uploads);
    }

    DestinationCoverUpload.CountryUpload prepareCountryUpload(DestinationForm form) {
        return DestinationCoverUpload.readCountry(form.cover(), uploads);
    }

    boolean hasCountryDetail(long id) {
        return media.hasCountryDetail(id);
    }

    @Transactional(readOnly = true)
    boolean hasCountryDetail(UUID publicId) {
        return hasCountryDetail(findCountryByPublicId(publicId).id());
    }

    @Transactional
    UUID createCountry(UUID regionPublicId, DestinationForm form, DestinationCoverUpload.CountryUpload upload,
                       String creatorLogin) {
        var region = regions.findForUpdateByPublicId(regionPublicId).orElseThrow(DestinationEditorService::notFound);
        return createCountry(region.id(), form, upload, creatorLogin);
    }

    @Transactional
    UUID createCountry(long regionId, DestinationForm form, DestinationCoverUpload.CountryUpload upload, String creatorLogin) {
        var region = regions.findForUpdateById(regionId).orElseThrow(DestinationEditorService::notFound);
        var country = countries.save(new Country(region, UUID.randomUUID().toString(), form.names(),
                form.displayOrder(), upload == null ? null : upload.tile(), resolveCreator(creatorLogin)));
        if (upload != null) {
            media.addCover(MediaService.CoverOwner.COUNTRY, country.id(), upload.variants());
        }
        return country.publicId();
    }

    @Transactional
    UUID createSubregion(UUID regionPublicId, UUID countryPublicId, DestinationForm form) {
        return createSubregion(regionPublicId, countryPublicId, form, null);
    }

    @Transactional
    UUID createSubregion(UUID regionPublicId, UUID countryPublicId, DestinationForm form, String creatorLogin) {
        var country = inRegion(regionPublicId, countries.findForUpdateByPublicId(countryPublicId)
                .orElseThrow(DestinationEditorService::notFound));
        return createSubregion(country.region().id(), country.id(), form, creatorLogin);
    }

    @Transactional
    UUID createSubregion(long regionId, long countryId, DestinationForm form) {
        return createSubregion(regionId, countryId, form, null);
    }

    @Transactional
    UUID createSubregion(long regionId, long countryId, DestinationForm form, String creatorLogin) {
        var country = inRegion(regionId,
                countries.findForUpdateById(countryId).orElseThrow(DestinationEditorService::notFound));
        return subregions.save(new Subregion(country, UUID.randomUUID().toString(), form.names(),
                form.displayOrder(), resolveCreator(creatorLogin))).publicId();
    }

    @Transactional
    void updateRegion(long id, DestinationForm form, DestinationCover upload) {
        var region = regions.findForUpdateById(id).orElseThrow(DestinationEditorService::notFound);
        updateRegion(region, form, upload);
    }

    @Transactional
    void updateRegion(UUID publicId, DestinationForm form, DestinationCover upload) {
        var region = regions.findForUpdateByPublicId(publicId).orElseThrow(DestinationEditorService::notFound);
        updateRegion(region, form, upload);
    }

    private void updateRegion(Region region, DestinationForm form, DestinationCover upload) {
        var current = new State(region.names(), region.displayOrder(), region.cover(), null);
        requireRevision(form.revision(), current.token());
        region.update(form.names(), form.displayOrder(), nextCover(form, upload, current.cover()));
    }

    @Transactional
    void updateCountry(long regionId, long id, DestinationForm form, DestinationCoverUpload.CountryUpload upload) {
        var country = inRegion(regionId,
                countries.findForUpdateById(id).orElseThrow(DestinationEditorService::notFound));
        updateCountry(country, form, upload);
    }

    @Transactional
    void updateCountry(UUID regionPublicId, UUID countryPublicId, DestinationForm form,
                       DestinationCoverUpload.CountryUpload upload) {
        var country = inRegion(regionPublicId, countries.findForUpdateByPublicId(countryPublicId)
                .orElseThrow(DestinationEditorService::notFound));
        updateCountry(country, form, upload);
    }

    private void updateCountry(Country country, DestinationForm form,
                               DestinationCoverUpload.CountryUpload upload) {
        long id = country.id();
        var current = new State(country.names(), country.displayOrder(), country.cover(), null,
                media.countryCoverSourceDigest(id));
        requireRevision(form.revision(), current.token());
        var nextCover = nextCover(form, upload == null ? null : upload.tile(), current.cover());
        country.update(form.names(), form.displayOrder(), nextCover);
        if (upload != null || Boolean.TRUE.equals(form.remove())) {
            media.changeCountryCover(id, nextCover == null || upload == null ? null : upload.variants());
        }
    }

    @Transactional
    void updateSubregion(long regionId, long countryId, long id, DestinationForm form) {
        var subregion = inCountry(regionId, countryId,
                subregions.findForUpdateById(id).orElseThrow(DestinationEditorService::notFound));
        updateSubregion(subregion, form);
    }

    @Transactional
    void updateSubregion(UUID regionPublicId, UUID countryPublicId, UUID subregionPublicId, DestinationForm form) {
        var subregion = inCountry(regionPublicId, countryPublicId,
                subregions.findForUpdateByPublicId(subregionPublicId).orElseThrow(DestinationEditorService::notFound));
        updateSubregion(subregion, form);
    }

    private void updateSubregion(Subregion subregion, DestinationForm form) {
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
    DeletePreview regionDeletePreview(UUID regionPublicId, TourLanguage language) {
        return regionDeletePreview(findRegion(regionPublicId).id(), language);
    }

    @Transactional(readOnly = true)
    DeletePreview countryDeletePreview(long regionId, long countryId, TourLanguage language) {
        var country = findCountry(regionId, countryId);
        var snapshot = inspectCountry(country);
        return new DeletePreview(country.names().in(language), creatorLogin(country.createdBy()),
                snapshot.revision(), snapshot.dependencies());
    }

    @Transactional(readOnly = true)
    DeletePreview countryDeletePreview(UUID regionPublicId, UUID countryPublicId, TourLanguage language) {
        var country = findCountry(regionPublicId, countryPublicId);
        return countryDeletePreview(country.region().id(), country.id(), language);
    }

    @Transactional(readOnly = true)
    DeletePreview subregionDeletePreview(long regionId, long countryId, long subregionId, TourLanguage language) {
        var subregion = inCountry(regionId, countryId,
                subregions.findById(subregionId).orElseThrow(DestinationEditorService::notFound));
        var snapshot = inspectSubregion(subregion);
        return new DeletePreview(subregion.names().in(language), creatorLogin(subregion.createdBy()),
                snapshot.revision(), snapshot.dependencies());
    }

    @Transactional(readOnly = true)
    DeletePreview subregionDeletePreview(UUID regionPublicId, UUID countryPublicId, UUID subregionPublicId,
                                         TourLanguage language) {
        var subregion = inCountry(regionPublicId, countryPublicId,
                subregions.findByPublicId(subregionPublicId).orElseThrow(DestinationEditorService::notFound));
        return subregionDeletePreview(subregion.country().region().id(), subregion.country().id(), subregion.id(), language);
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

    @Transactional
    void deleteRegion(UUID regionPublicId, String submittedRevision) {
        var region = regions.findForUpdateByPublicId(regionPublicId).orElseThrow(DestinationEditorService::notFound);
        deleteRegion(region.id(), submittedRevision);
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

    @Transactional
    void deleteCountry(UUID regionPublicId, UUID countryPublicId, String submittedRevision) {
        var country = inRegion(regionPublicId, countries.findForUpdateByPublicId(countryPublicId)
                .orElseThrow(DestinationEditorService::notFound));
        deleteCountry(country.region().id(), country.id(), submittedRevision);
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

    @Transactional
    void deleteSubregion(UUID regionPublicId, UUID countryPublicId, UUID subregionPublicId, String submittedRevision) {
        var subregion = inCountry(regionPublicId, countryPublicId,
                subregions.findForUpdateByPublicId(subregionPublicId)
                        .orElseThrow(DestinationEditorService::notFound));
        deleteSubregion(subregion.country().region().id(), subregion.country().id(), subregion.id(), submittedRevision);
    }

    private DestinationSnapshot inspectRegion(Region region) {
        long regionId = region.id();
        var childCountries = countries.findIdsByRegionIdOrderById(regionId);
        var optionIds = questions.findOptionIdsTargetingRegion(regionId);
        var dependencies = new ArrayList<String>();
        if (!childCountries.isEmpty()) {
            dependencies.add("childDestinations");
        }
        if (!optionIds.isEmpty()) {
            dependencies.add("questionnaireMappings");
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
                optionIds);
        return new DestinationSnapshot(rev, List.copyOf(dependencies));
    }

    private DestinationSnapshot inspectCountry(Country country) {
        long countryId = country.id();
        var childSubregions = subregions.findIdsByCountryIdOrderById(countryId);
        var assignedTourIds = countries.findAssignedTourIds(countryId);
        var optionIds = questions.findOptionIdsTargetingCountry(countryId);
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
                optionIds);
        return new DestinationSnapshot(rev, List.copyOf(dependencies));
    }

    private DestinationSnapshot inspectSubregion(Subregion subregion) {
        long subregionId = subregion.id();
        var assignedTourIds = subregions.findAssignedTourIds(subregionId);
        var optionIds = questions.findOptionIdsTargetingSubregion(subregionId);
        var dependencies = new ArrayList<String>();
        if (!assignedTourIds.isEmpty()) {
            dependencies.add("assignedTours");
        }
        if (!optionIds.isEmpty()) {
            dependencies.add("questionnaireMappings");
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
                optionIds);
        return new DestinationSnapshot(rev, List.copyOf(dependencies));
    }

    @Transactional(readOnly = true)
    AssignmentForm assignment(long tourId) {
        var tour = tours.findById(tourId).orElseThrow(DestinationEditorService::notFound);
        var cIds = countryIds(tour);
        var sIds = subregionIds(tour);
        var countryReferences = tour.countries().stream().map(Country::publicId).map(UUID::toString)
                .collect(Collectors.toSet());
        var subregionReferences = tour.subregions().stream().map(Subregion::publicId).map(UUID::toString)
                .collect(Collectors.toSet());
        return new AssignmentForm(countryReferences, subregionReferences, assignmentToken(cIds, sIds));
    }

    @Transactional
    void assign(long tourId, AssignmentForm form) {
        var tour = tours.findForUpdateById(tourId).orElseThrow(DestinationEditorService::notFound);
        requireRevision(form.revision(), assignmentToken(countryIds(tour), subregionIds(tour)));
        Set<UUID> countryReferences = references(form.countryIds(), "countryIds");
        Set<UUID> subregionReferences = references(form.subregionIds(), "subregionIds");
        var selectedCountries = countryReferences.isEmpty() ? new HashSet<Country>()
                : new HashSet<>(countries.findByPublicIdIn(countryReferences));
        if (selectedCountries.size() != form.countryIds().size()) {
            throw new CatalogEditException(INVALID_VALUE, "countryIds");
        }
        var selectedSubregions = subregionReferences.isEmpty() ? new HashSet<Subregion>()
                : new HashSet<>(subregions.findByPublicIdIn(subregionReferences));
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
                && languageEditions.existsByTemplateIdAndStatus(tourId, LanguageEditionStatus.PUBLISHED)) {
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

    private Region findRegion(UUID publicId) {
        return regions.findByPublicId(publicId).orElseThrow(DestinationEditorService::notFound);
    }

    private Country findCountry(long regionId, long id) {
        return inRegion(regionId, countries.findById(id).orElseThrow(DestinationEditorService::notFound));
    }

    private Country findCountry(UUID regionPublicId, UUID countryPublicId) {
        return inRegion(regionPublicId,
                countries.findByPublicId(countryPublicId).orElseThrow(DestinationEditorService::notFound));
    }

    private Country findCountryByPublicId(UUID publicId) {
        return countries.findByPublicId(publicId).orElseThrow(DestinationEditorService::notFound);
    }

    public interface DestinationRow {
        UUID getPublicId();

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

    record State(DestinationNames names, int displayOrder, DestinationCover cover, String creatorLogin,
                 String coverSourceDigest) {
        State(DestinationNames names, int displayOrder, DestinationCover cover, String creatorLogin) {
            this(names, displayOrder, cover, creatorLogin, null);
        }

        String token() {
            String destinationRevision = revision(names.hy(), names.en(), names.ru(), displayOrder,
                    cover == null ? null : Base64.getEncoder().encodeToString(cover.bytes()),
                    cover == null ? null : cover.contentType(),
                    cover == null ? null : cover.width(), cover == null ? null : cover.height());
            return coverSourceDigest == null ? destinationRevision : revision(destinationRevision, coverSourceDigest);
        }
    }
}
