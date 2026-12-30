package am.mghon._43.media;

import am.mghon._43.catalog.LanguageEditionStatus;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

interface MediaVariantRepository extends JpaRepository<MediaVariant, Long> {
    @Modifying(flushAutomatically = true)
    @Query("delete from MediaVariant variant where variant.image.id = :imageId")
    void deleteForImage(long imageId);

    String METADATA = """
            select new am.mghon._43.media.MediaService$VariantMetadata(
                image.id, image.publicId, variant.kind, payload.id, payload.sha256, payload.width, payload.height,
                payload.byteCount, variant.quality, variant.modifiedAt)
            from MediaVariant variant join variant.image image join variant.payload payload
            """;

    boolean existsByImageCountryIdAndImageRoleAndKind(long countryId, MediaImage.Role role, MediaVariantKind kind);

    @Query("""
            select new am.mghon._43.media.CoverResolver$VariantCandidate(
                image.tourTemplateId, image.id, image.publicId, variant.kind, payload.id, payload.sha256,
                payload.width, payload.height, payload.byteCount, variant.quality, variant.modifiedAt)
            from MediaVariant variant join variant.image image join variant.payload payload
            where image.tourTemplateId in :ownerIds and image.role = :role and variant.kind in :kinds
            order by image.tourTemplateId, variant.kind
            """)
    List<CoverResolver.VariantCandidate> findTourCoverVariants(
            List<Long> ownerIds, MediaImage.Role role, List<MediaVariantKind> kinds);

    @Query("""
            select new am.mghon._43.media.CoverResolver$VariantCandidate(
                image.countryId, image.id, image.publicId, variant.kind, payload.id, payload.sha256,
                payload.width, payload.height, payload.byteCount, variant.quality, variant.modifiedAt)
            from MediaVariant variant join variant.image image join variant.payload payload
            where image.countryId in :ownerIds and image.role = :role and variant.kind in :kinds
            order by image.countryId, variant.kind
            """)
    List<CoverResolver.VariantCandidate> findCountryCoverVariants(
            List<Long> ownerIds, MediaImage.Role role, List<MediaVariantKind> kinds);

    @Query(METADATA + """
            where image.blogArticleId = :articleId and image.role = :role and variant.kind = :kind
            """)
    Optional<MediaService.VariantMetadata> findArticleCover(long articleId, MediaImage.Role role, MediaVariantKind kind);

    @Query(METADATA + """
            where image.serviceTemplateId = :serviceId and image.role = :role and variant.kind = :kind
            """)
    Optional<MediaService.VariantMetadata> findServiceCover(long serviceId, MediaImage.Role role,
                                                            MediaVariantKind kind);

    @Query(METADATA + """
            where image.tourTemplateId = :tourId and image.role = :role and variant.kind = :kind
            """)
    Optional<MediaService.VariantMetadata> findTourCover(long tourId, MediaImage.Role role, MediaVariantKind kind);

    @Query("""
            select new am.mghon._43.media.MediaService$CoverCandidate(
                image.blogArticleId, image.id, image.publicId, variant.kind, payload.id, payload.sha256,
                payload.width, payload.height, payload.byteCount, variant.quality, variant.modifiedAt)
            from MediaVariant variant join variant.image image join variant.payload payload
            where image.blogArticleId in :ownerIds and image.role = :role and variant.kind = :kind
            order by image.blogArticleId
            """)
    List<MediaService.CoverCandidate> findArticleCovers(@Param("ownerIds") List<Long> articleIds,
                                                        @Param("role") MediaImage.Role role,
                                                        @Param("kind") MediaVariantKind kind);

    @Query("""
            select new am.mghon._43.media.MediaService$CoverCandidate(
                image.serviceTemplateId, image.id, image.publicId, variant.kind, payload.id, payload.sha256,
                payload.width, payload.height, payload.byteCount, variant.quality, variant.modifiedAt)
            from MediaVariant variant join variant.image image join variant.payload payload
            where image.serviceTemplateId in :ownerIds and image.role = :role and variant.kind = :kind
            order by image.serviceTemplateId
            """)
    List<MediaService.CoverCandidate> findServiceCovers(@Param("ownerIds") List<Long> serviceIds,
                                                        @Param("role") MediaImage.Role role,
                                                        @Param("kind") MediaVariantKind kind);

    @Query("""
            select payload.bytes from MediaVariant variant join variant.payload payload
            where variant.image.id = :imageId and variant.kind = :kind
              and payload.id = :payloadId and payload.sha256 = :digest
            """)
    Optional<byte[]> findBytes(long imageId, MediaVariantKind kind, long payloadId, String digest);

    @Query(METADATA + "where image.id = :id order by variant.kind")
    List<MediaService.VariantMetadata> findVariants(long id);

    @Query(METADATA + "where image.id = :id and variant.kind = :kind")
    Optional<MediaService.VariantMetadata> findPreview(long id, MediaVariantKind kind);

    @Query(METADATA + "where image.publicId = :publicId and variant.kind = :kind")
    Optional<MediaService.VariantMetadata> findPreview(UUID publicId, MediaVariantKind kind);

    @Query(METADATA + """
            where image.publicId = :publicId and variant.kind = :kind and payload.sha256 = :digest
              and image.role = :role and (exists (
                  select 1 from BlogLanguageEdition translation
                  where translation.article.id = image.blogArticleId and translation.status = :status
              ) or exists (
                  select 1 from ServiceLanguageEdition translation
                  where translation.template.id = image.serviceTemplateId and translation.status = :status
              ) or exists (
                  select 1 from TourLanguageEdition translation
                  join translation.template template join template.countries country
                  where translation.status = :status
                    and (template.id = image.tourTemplateId or country.id = image.countryId)
              ))
            """)
    Optional<MediaService.VariantMetadata> findPublic(
            UUID publicId, MediaVariantKind kind, String digest, MediaImage.Role role, LanguageEditionStatus status);
}
