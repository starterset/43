package am.mghon._43.media;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

import java.util.Optional;

interface MediaImageRepository extends JpaRepository<MediaImage, Long> {
    Optional<MediaImage> findByBlogArticleIdAndRole(long articleId, MediaImage.Role role);

    @Modifying(flushAutomatically = true)
    @Query("delete from MediaImage image where image.blogArticleId = :articleId and image.role = :role")
    int deleteByBlogArticleIdAndRole(long articleId, MediaImage.Role role);
}
