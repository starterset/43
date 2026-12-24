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

public interface SubregionRepository extends JpaRepository<Subregion, Long> {
    Optional<Subregion> findByPublicId(UUID publicId);

    List<Subregion> findByPublicIdIn(Collection<UUID> publicIds);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    Optional<Subregion> findForUpdateByPublicId(UUID publicId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    Optional<Subregion> findForUpdateById(long id);

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("delete from Subregion s where s.id = :id")
    int deleteByIdReturningCount(@Param("id") long id);

    @Query("select s.id from Subregion s where s.country.id = :countryId order by s.id")
    List<Long> findIdsByCountryIdOrderById(@Param("countryId") long countryId);

    @Query("select t.id from Subregion s join s.templates t where s.id = :subregionId order by t.id")
    List<Long> findAssignedTourIds(@Param("subregionId") long subregionId);

    @Query("""
            select s.publicId as publicId, s.names as names
            from Subregion s where s.country.id = :countryId order by s.displayOrder, s.id
            """)
    List<DestinationEditorService.DestinationRow> editorSubregions(@Param("countryId") long countryId);

    @Query("""
            select s.publicId as publicId, s.names as names, c.id as countryId, c.names as countryNames,
                   r.names as regionNames
            from Subregion s join s.country c join c.region r
            order by r.displayOrder, r.id, c.displayOrder, c.id, s.displayOrder, s.id
            """)
    List<DestinationEditorService.SubregionChoice> assignmentChoices();
}
