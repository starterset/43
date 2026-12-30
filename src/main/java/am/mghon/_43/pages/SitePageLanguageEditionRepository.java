package am.mghon._43.pages;

import am.mghon._43.catalog.TourLanguage;
import am.mghon._43.catalog.LanguageEditionStatus;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

interface SitePageLanguageEditionRepository extends JpaRepository<SitePageLanguageEdition, Long> {
    Optional<SitePageLanguageEdition> findByPageKeyAndLanguage(String key, TourLanguage language);

    @EntityGraph(attributePaths = "page")
    List<SitePageLanguageEdition> findAllByPageKeyIn(List<String> pageKeys);

    @EntityGraph(attributePaths = "page")
    Optional<SitePageLanguageEdition> findByPageKeyAndLanguageAndStatus(
            String key, TourLanguage language, LanguageEditionStatus status);

    List<SitePageLanguageEdition> findAllByPageKeyAndStatus(String key, LanguageEditionStatus status);

    @Query("""
            select translation.language from SitePageLanguageEdition translation
            where translation.page.key = :key and translation.status = :status
            """)
    List<TourLanguage> findLanguages(@Param("key") String key, @Param("status") LanguageEditionStatus status);

    @Query("""
            select translation.page.key from SitePageLanguageEdition translation
            where translation.language = :language and translation.status = :status
            """)
    List<String> findPageKeys(@Param("language") TourLanguage language, @Param("status") LanguageEditionStatus status);
}
