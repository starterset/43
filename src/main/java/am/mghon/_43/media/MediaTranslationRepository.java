package am.mghon._43.media;

import am.mghon._43.catalog.TourLanguage;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.util.List;
import java.util.Optional;

interface MediaTranslationRepository extends JpaRepository<MediaTranslation, MediaTranslation.Id> {
    List<MediaTranslation> findByIdImageIdOrderByIdLanguage(long imageId);

    @Query("""
            select translation.altText from MediaTranslation translation
            where translation.id.imageId = :imageId and translation.id.language = :language
            """)
    Optional<String> findAlt(long imageId, TourLanguage language);

    @Query("""
            select coalesce(translation.caption, '') from MediaTranslation translation
            where translation.id.imageId = :imageId and translation.id.language = :language
            """)
    Optional<String> findCaption(long imageId, TourLanguage language);
}
