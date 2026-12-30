package am.mghon._43.catalog;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface RegionRepository extends JpaRepository<Region, Long> {
    Optional<Region> findByPublicId(UUID publicId);

    Optional<Region> findByRegionKey(String regionKey);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    Optional<Region> findForUpdateByPublicId(UUID publicId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    Optional<Region> findForUpdateById(long id);

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("delete from Region r where r.id = :id")
    int deleteByIdReturningCount(@Param("id") long id);

    @Query("""
            select r.publicId as publicId, r.names as names
            from Region r order by r.displayOrder, r.id
            """)
    List<DestinationEditorService.DestinationRow> editorRegions();

    List<Region> findDistinctByCountriesTemplatesLanguageEditionsLanguageAndCountriesTemplatesLanguageEditionsStatusOrderByDisplayOrderAscIdAsc(
            TourLanguage language, LanguageEditionStatus status);

    default List<Region> findPublished(TourLanguage language) {
        return findDistinctByCountriesTemplatesLanguageEditionsLanguageAndCountriesTemplatesLanguageEditionsStatusOrderByDisplayOrderAscIdAsc(
                language, LanguageEditionStatus.PUBLISHED);
    }

    @Query("""
            select distinct d.id as internalId, d.publicId as publicId, d.names as names, d.displayOrder as displayOrder,
                   d.cover.width as width, d.cover.height as height
            from Region d join d.countries c join c.templates template join template.languageEditions t
            where t.language = :language and t.status = :status
            order by d.displayOrder, d.id
            """)
    List<Tile> findPublishedTiles(
            @Param("language") TourLanguage language, @Param("status") LanguageEditionStatus status);

    interface Tile {
        long getInternalId();

        UUID getPublicId();

        DestinationNames getNames();

        Integer getWidth();

        Integer getHeight();
    }
}
