package am.mghon._43.pages;

import am.mghon._43.catalog.TourLanguage;
import am.mghon._43.catalog.TranslationStatus;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

interface SitePageTranslationRepository extends JpaRepository<SitePageTranslation, Long> {
    Optional<SitePageTranslation> findByPageKeyAndLanguage(String key, TourLanguage language);

    @EntityGraph(attributePaths = "page")
    Optional<SitePageTranslation> findByPageKeyAndLanguageAndStatus(
            String key, TourLanguage language, TranslationStatus status);

    List<SitePageTranslation> findAllByPageKeyAndStatus(String key, TranslationStatus status);

    @Query("""
            select translation.language from SitePageTranslation translation
            where translation.page.key = :key and translation.status = :status
            """)
    List<TourLanguage> findLanguages(@Param("key") String key, @Param("status") TranslationStatus status);

    @Query("""
            select translation.page.key from SitePageTranslation translation
            where translation.language = :language and translation.status = :status
            """)
    List<String> findPageKeys(@Param("language") TourLanguage language, @Param("status") TranslationStatus status);
}
