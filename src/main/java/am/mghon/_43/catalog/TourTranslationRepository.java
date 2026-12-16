package am.mghon._43.catalog;

import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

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
            select tour.id as tourId, country.id as countryId, country.region.id as regionId,
                   country.cover.width as width, country.cover.height as height
            from TourTemplate tour join tour.countries country
            where tour.id in :tourIds and country.id = (
                select min(covered.id) from TourTemplate candidate join candidate.countries covered
                where candidate.id = tour.id and covered.cover.width is not null
            )
            """)
    List<HomeCover> findHomeCovers(@Param("tourIds") List<Long> tourIds);

    List<TourTranslation> findByTemplateCountriesIdAndLanguageAndStatusOrderByTitleAscTemplateIdAsc(
            long countryId, TourLanguage language, TranslationStatus status);

    List<TourTranslation> findByTemplateIdOrderByLanguage(long templateId);

    @EntityGraph(attributePaths = {"template", "template.countries", "template.countries.region",
            "template.subregions"})
    Optional<TourTranslation> findByTemplateIdAndLanguageAndStatusAndTemplateCountriesIsNotEmpty(
            long templateId, TourLanguage language, TranslationStatus status);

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

    interface HomeCover {
        long getTourId();

        long getCountryId();

        long getRegionId();

        int getWidth();

        int getHeight();
    }
}
