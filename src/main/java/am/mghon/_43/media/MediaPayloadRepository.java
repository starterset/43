package am.mghon._43.media;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

interface MediaPayloadRepository extends JpaRepository<MediaVariantPayload, Long> {
    @Modifying(flushAutomatically = true)
    @Query("delete from MediaVariantPayload payload where payload.imageId = :imageId")
    void deleteForImage(long imageId);

}
