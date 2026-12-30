package am.mghon._43.catalog;

import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface TourLanguageEditionRepository extends JpaRepository<TourLanguageEdition, Long> {
    @EntityGraph(attributePaths = {"template", "template.tags", "template.countries", "template.countries.region",
            "template.subregions"})
    List<TourLanguageEdition> findByLanguageAndStatusAndTemplateCountriesIsNotEmpty(
            TourLanguage language, LanguageEditionStatus status);

    List<TourLanguageEdition> findByLanguageAndStatusAndTemplateCountriesIsNotEmptyOrderByTitleAscTemplateIdAsc(
            TourLanguage language, LanguageEditionStatus status);

    @EntityGraph(attributePaths = {"template", "template.tags"})
    List<TourLanguageEdition> findHomeToursByLanguageAndStatusAndTemplateFeaturedTrueAndTemplateCountriesIsNotEmptyOrderByTitleAscTemplateIdAsc(
            TourLanguage language, LanguageEditionStatus status);

    @Query("""
            select new am.mghon._43.catalog.TourLanguageEditionRepository$CountryCoverCandidate(
                   tour.id, country.id)
            from TourTemplate tour join tour.countries country
            where tour.id in :tourIds and country.cover.bytes is not null
            order by tour.id, country.id
            """)
    List<CountryCoverCandidate> findTourCoverCandidates(@Param("tourIds") List<Long> tourIds);

    List<TourLanguageEdition> findByTemplateCountriesIdAndLanguageAndStatusOrderByTitleAscTemplateIdAsc(
            long countryId, TourLanguage language, LanguageEditionStatus status);

    List<TourLanguageEdition> findByTemplateIdOrderByLanguage(long templateId);

    @EntityGraph(attributePaths = {"template", "template.countries", "template.countries.region",
            "template.subregions"})
    Optional<TourLanguageEdition> findByTemplateIdAndLanguageAndStatusAndTemplateCountriesIsNotEmpty(
            long templateId, TourLanguage language, LanguageEditionStatus status);

    @EntityGraph(attributePaths = {"template", "template.tags", "template.countries", "template.countries.region",
            "template.subregions"})
    Optional<TourLanguageEdition> findByTemplatePublicIdAndLanguageAndStatusAndTemplateCountriesIsNotEmpty(
            UUID publicId, TourLanguage language, LanguageEditionStatus status);

    Optional<TourLanguageEdition> findByTemplateIdAndLanguage(long templateId, TourLanguage language);

    @Query("""
            select t.template.id as templateId, t.title as title
            from TourLanguageEdition t where t.language = :language
            """)
    List<EditorTitle> findEditorTitles(@Param("language") TourLanguage language);

    boolean existsByTemplateIdAndStatus(long templateId, LanguageEditionStatus status);

    interface EditorTitle {
        long getTemplateId();

        String getTitle();
    }

    record CountryCoverCandidate(long tourId, long countryId) {
    }
}
