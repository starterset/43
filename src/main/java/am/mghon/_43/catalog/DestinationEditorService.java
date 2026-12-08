package am.mghon._43.catalog;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.*;
import java.util.stream.Collectors;

import static am.mghon._43.catalog.CatalogEditException.Code.*;
import static am.mghon._43.catalog.DestinationEditorForms.AssignmentForm;
import static am.mghon._43.catalog.DestinationEditorForms.DestinationForm;
import static am.mghon._43.foundation.EditorRevision.revision;

@Service
@Transactional(readOnly = true)
class DestinationEditorService {
    private final RegionRepository regions;
    private final CountryRepository countries;
    private final TourTemplateRepository tours;

    DestinationEditorService(RegionRepository regions, CountryRepository countries, TourTemplateRepository tours) {
        this.regions = regions;
        this.countries = countries;
        this.tours = tours;
    }

    private static Country inRegion(long regionId, Country country) {
        if (!country.region().id().equals(regionId)) {
            throw notFound();
        }
        return country;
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

    private static String assignmentToken(Set<Long> ids) {
        return revision(ids.stream().sorted().toList());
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
        var country = inRegion(regionId, countries.findById(id).orElseThrow(DestinationEditorService::notFound));
        return new State(country.names(), country.displayOrder(), country.cover());
    }

    List<DestinationRow> regions() {
        return regions.editorRegions();
    }

    List<DestinationRow> countries(long regionId) {
        return countries.editorCountries(regionId);
    }

    List<CountryChoice> choices() {
        return countries.assignmentChoices();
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

    AssignmentForm assignment(long tourId) {
        var tour = tours.findById(tourId).orElseThrow(DestinationEditorService::notFound);
        var ids = countryIds(tour);
        return new AssignmentForm(ids, assignmentToken(ids));
    }

    @Transactional
    void assign(long tourId, AssignmentForm form) {
        var tour = tours.findForUpdateById(tourId).orElseThrow(DestinationEditorService::notFound);
        requireRevision(form.revision(), assignmentToken(countryIds(tour)));
        var selected = new HashSet<>(countries.findAllById(form.countryIds()));
        if (selected.size() != form.countryIds().size()) {
            throw new CatalogEditException(INVALID_VALUE);
        }
        tour.assignCountries(selected);
    }

    private Region findRegion(long id) {
        return regions.findById(id).orElseThrow(DestinationEditorService::notFound);
    }

    interface DestinationRow {
        long getId();

        DestinationNames getNames();
    }

    interface CountryChoice extends DestinationRow {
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
}
