package am.mghon._43.catalog;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface LegacyRegionMappingRepository extends JpaRepository<LegacyRegionMapping, Long> {
    @Query("""
            select m from LegacyRegionMapping m
            join fetch m.tag t
            left join fetch m.targetRegion
            left join fetch m.targetCountry c
            left join fetch c.region
            left join fetch m.targetSubregion s
            left join fetch s.country sc
            left join fetch sc.region
            order by t.id
            """)
    List<LegacyRegionMapping> findAllWithDetails();

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select m from LegacyRegionMapping m join fetch m.tag where m.tagId = :tagId")
    Optional<LegacyRegionMapping> findForUpdateByTagId(@Param("tagId") long tagId);

    @Query("""
            select distinct t from TourTemplate t
            left join fetch t.tags
            left join fetch t.countries c
            left join fetch c.region
            left join fetch t.translations
            where exists (select 1 from t.tags rt where rt.category = :category)
            order by t.id
            """)
    List<TourTemplate> findToursWithTagCategory(@Param("category") TagCategory category);

    @Query("select m.tagId from LegacyRegionMapping m where m.targetRegion.id = :regionId order by m.tagId")
    List<Long> findTagIdsByTargetRegionId(@Param("regionId") long regionId);

    @Query("select m.tagId from LegacyRegionMapping m where m.targetCountry.id = :countryId order by m.tagId")
    List<Long> findTagIdsByTargetCountryId(@Param("countryId") long countryId);

    @Query("select m.tagId from LegacyRegionMapping m where m.targetSubregion.id = :subregionId order by m.tagId")
    List<Long> findTagIdsByTargetSubregionId(@Param("subregionId") long subregionId);
}
