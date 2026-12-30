package am.mghon._43.catalog;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface CountryRepository extends JpaRepository<Country, Long> {
    Optional<Country> findByPublicId(UUID publicId);

    Optional<Country> findByRegionAndCountryKey(Region region, String countryKey);

    List<Country> findByPublicIdIn(Collection<UUID> publicIds);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    Optional<Country> findForUpdateByPublicId(UUID publicId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    Optional<Country> findForUpdateById(long id);

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("delete from Country c where c.id = :id")
    int deleteByIdReturningCount(@Param("id") long id);

    @Query("select c.id from Country c where c.region.id = :regionId order by c.id")
    List<Long> findIdsByRegionIdOrderById(@Param("regionId") long regionId);

    @Query("select t.id from Country c join c.templates t where c.id = :countryId order by t.id")
    List<Long> findAssignedTourIds(@Param("countryId") long countryId);

    @Query("""
            select c.publicId as publicId, c.names as names
            from Country c where c.region.id = :regionId order by c.displayOrder, c.id
            """)
    List<DestinationEditorService.DestinationRow> editorCountries(@Param("regionId") long regionId);

    @Query("""
            select c.publicId as publicId, c.names as names, r.names as regionNames
            from Country c join c.region r order by r.displayOrder, r.id, c.displayOrder, c.id
            """)
    List<DestinationEditorService.CountryChoice> assignmentChoices();

    List<Country> findDistinctByRegionIdAndTemplatesLanguageEditionsLanguageAndTemplatesLanguageEditionsStatusOrderByDisplayOrderAscIdAsc(
            long regionId, TourLanguage language, LanguageEditionStatus status);

    default List<Country> findPublished(long regionId, TourLanguage language) {
        return findDistinctByRegionIdAndTemplatesLanguageEditionsLanguageAndTemplatesLanguageEditionsStatusOrderByDisplayOrderAscIdAsc(
                regionId, language, LanguageEditionStatus.PUBLISHED);
    }

    @Query("""
            select distinct d.id as internalId, d.publicId as publicId, d.names as names, d.displayOrder as displayOrder,
                   d.cover.width as width, d.cover.height as height
            from Country d join d.templates template join template.languageEditions t
            where d.region.id = :regionId and t.language = :language and t.status = :status
            order by d.displayOrder, d.id
            """)
    List<RegionRepository.Tile> findPublishedTiles(@Param("regionId") long regionId,
                                                   @Param("language") TourLanguage language, @Param("status") LanguageEditionStatus status);

    @Query("""
            select r.id as regionId, r.names as regionNames, c.publicId as countryPublicId, c.names as countryNames
            from Country c join c.region r
            order by r.displayOrder, r.id, c.displayOrder, c.id
            """)
    List<DestinationOptionRow> allDestinations();

    @Query("""
            select r.id as regionId, r.names as regionNames, c.publicId as countryPublicId, c.names as countryNames
            from Country c join c.region r join c.templates t
            where t.id = :templateId
            order by r.displayOrder, r.id, c.displayOrder, c.id
            """)
    List<DestinationOptionRow> assignedDestinations(@Param("templateId") long templateId);

    interface DestinationOptionRow {
        long getRegionId();

        DestinationNames getRegionNames();

        UUID getCountryPublicId();

        DestinationNames getCountryNames();
    }
}
