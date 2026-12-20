package am.mghon._43.media;

import am.mghon._43.catalog.TourLanguage;
import am.mghon._43.catalog.TranslationStatus;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.util.List;
import java.util.Optional;

interface MediaVariantRepository extends JpaRepository<MediaVariant, Long> {
    String METADATA = """
            select new am.mghon._43.media.MediaService$VariantMetadata(
                image.id, variant.kind, payload.id, payload.sha256, payload.width, payload.height,
                payload.byteCount, variant.modifiedAt)
            from MediaVariant variant join variant.image image join variant.payload payload
            """;

    @Query(METADATA + """
            where image.blogArticleId = :articleId and image.role = :role and variant.kind = :kind
            """)
    Optional<MediaService.VariantMetadata> findArticleCover(long articleId, MediaImage.Role role, MediaVariantKind kind);

    @Query(METADATA + """
            where image.blogArticleId = :articleId and image.role = :role order by variant.kind
            """)
    List<MediaService.VariantMetadata> findArticleVariants(long articleId, MediaImage.Role role);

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

    @Query("""
            select payload.bytes from MediaVariant variant join variant.payload payload
            where variant.image.id = :imageId and variant.kind = :kind
              and payload.id = :payloadId and payload.sha256 = :digest
            """)
    Optional<byte[]> findBytes(long imageId, MediaVariantKind kind, long payloadId, String digest);

    @Query(METADATA + "where image.id = :id and variant.kind = :kind")
    Optional<MediaService.VariantMetadata> findPreview(long id, MediaVariantKind kind);

    @Query(METADATA + """
            where image.id = :id and variant.kind = :kind and payload.sha256 = :digest
              and image.role = :role and (exists (
                  select 1 from BlogTranslation translation
                  where translation.article.id = image.blogArticleId and translation.status = :status
              ) or exists (
                  select 1 from ServiceTranslation translation
                  where translation.template.id = image.serviceTemplateId and translation.status = :status
              ) or exists (
                  select 1 from TourTranslation translation
                  join translation.template template join template.countries country
                  where translation.status = :status
                    and (template.id = image.tourTemplateId or country.id = image.countryId)
              ))
            """)
    Optional<MediaService.VariantMetadata> findPublic(
            long id, MediaVariantKind kind, String digest, MediaImage.Role role, TranslationStatus status);
}
