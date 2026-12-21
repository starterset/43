package am.mghon._43.media;

import am.mghon._43.catalog.TourLanguage;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.util.List;
import java.util.Optional;

interface MediaTranslationRepository extends JpaRepository<MediaTranslation, MediaTranslation.Id> {
    @Query("""
            select translation from MediaTranslation translation
            where translation.image.blogArticleId = :articleId and translation.image.role = :role
            order by translation.id.imageId, translation.id.language
            """)
    List<MediaTranslation> findArticleMetadata(long articleId, MediaImage.Role role);

    @Query("""
            select translation.altText from MediaTranslation translation
            where translation.id.imageId = :imageId and translation.id.language = :language
            """)
    Optional<String> findAlt(long imageId, TourLanguage language);
}
