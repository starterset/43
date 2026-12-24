package am.mghon._43.catalog;

import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface TourTranslationRepository extends JpaRepository<TourTranslation, Long> {
    @EntityGraph(attributePaths = {"template", "template.tags", "template.countries", "template.countries.region",
            "template.subregions"})
    List<TourTranslation> findByLanguageAndStatusAndTemplateCountriesIsNotEmpty(
            TourLanguage language, TranslationStatus status);

    List<TourTranslation> findByLanguageAndStatusAndTemplateCountriesIsNotEmptyOrderByTitleAscTemplateIdAsc(
            TourLanguage language, TranslationStatus status);

    @EntityGraph(attributePaths = {"template", "template.tags"})
    List<TourTranslation> findHomeToursByLanguageAndStatusAndTemplateFeaturedTrueAndTemplateCountriesIsNotEmptyOrderByTitleAscTemplateIdAsc(
            TourLanguage language, TranslationStatus status);

    @Query("""
            select new am.mghon._43.catalog.TourTranslationRepository$CountryCoverCandidate(
                   tour.id, country.id)
            from TourTemplate tour join tour.countries country
            where tour.id in :tourIds and country.cover.bytes is not null
            order by tour.id, country.id
            """)
    List<CountryCoverCandidate> findTourCoverCandidates(@Param("tourIds") List<Long> tourIds);

    List<TourTranslation> findByTemplateCountriesIdAndLanguageAndStatusOrderByTitleAscTemplateIdAsc(
            long countryId, TourLanguage language, TranslationStatus status);

    List<TourTranslation> findByTemplateIdOrderByLanguage(long templateId);

    @EntityGraph(attributePaths = {"template", "template.countries", "template.countries.region",
            "template.subregions"})
    Optional<TourTranslation> findByTemplateIdAndLanguageAndStatusAndTemplateCountriesIsNotEmpty(
            long templateId, TourLanguage language, TranslationStatus status);

    @EntityGraph(attributePaths = {"template", "template.tags", "template.countries", "template.countries.region",
            "template.subregions"})
    Optional<TourTranslation> findByTemplatePublicIdAndLanguageAndStatusAndTemplateCountriesIsNotEmpty(
            UUID publicId, TourLanguage language, TranslationStatus status);

    Optional<TourTranslation> findByTemplateIdAndLanguage(long templateId, TourLanguage language);

    @Query("""
            select t.template.id as templateId, t.title as title
            from TourTranslation t where t.language = :language
            """)
    List<EditorTitle> findEditorTitles(@Param("language") TourLanguage language);

    boolean existsByTemplateIdAndStatus(long templateId, TranslationStatus status);

    interface EditorTitle {
        long getTemplateId();

        String getTitle();
    }

    record CountryCoverCandidate(long tourId, long countryId) {
    }
}
