package am.mghon._43.media;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

interface MediaImageRepository extends JpaRepository<MediaImage, Long> {
    Optional<MediaImage> findByPublicId(UUID publicId);

    Optional<MediaImage> findByPublicIdAndRole(UUID publicId, MediaImage.Role role);

    Optional<MediaImage> findByBlogArticleIdAndRole(long articleId, MediaImage.Role role);

    List<MediaImage> findByBlogArticleIdAndRoleOrderByDisplayOrder(long articleId, MediaImage.Role role);

    List<MediaImage> findByServiceTemplateIdAndRoleOrderByDisplayOrder(long serviceId, MediaImage.Role role);

    List<MediaImage> findByTourTemplateIdAndRoleOrderByDisplayOrder(long tourId, MediaImage.Role role);

    Optional<MediaImage> findByIdAndRole(long id, MediaImage.Role role);

    Optional<MediaImage> findByServiceTemplateIdAndRole(long serviceId, MediaImage.Role role);

    Optional<MediaImage> findByTourTemplateIdAndRole(long tourId, MediaImage.Role role);

    Optional<MediaImage> findByCountryIdAndRole(long countryId, MediaImage.Role role);

    @Modifying(flushAutomatically = true)
    @Query("delete from MediaImage image where image.id = :id")
    int deleteCoverById(long id);

    @Modifying(flushAutomatically = true)
    @Query("delete from MediaImage image where image.id = :id and image.role = :role")
    int deleteImageByIdAndRole(long id, MediaImage.Role role);
}
