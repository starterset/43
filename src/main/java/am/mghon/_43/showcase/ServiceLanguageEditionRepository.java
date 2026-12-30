package am.mghon._43.showcase;

import am.mghon._43.catalog.TourLanguage;
import am.mghon._43.catalog.LanguageEditionStatus;
import am.mghon._43.showcase.ServiceShowcaseService.ServiceCard;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

interface ServiceLanguageEditionRepository extends JpaRepository<ServiceLanguageEdition, Long> {
    @Query("""
            select new am.mghon._43.showcase.ServiceShowcaseService$ServiceCard(template.publicId, template.id,
                    translation.title, translation.summary)
            from ServiceLanguageEdition translation join translation.template template
            where translation.language = :language and translation.status = :status
            order by template.displayOrder, template.id
            """)
    List<ServiceCard> findCards(@Param("language") TourLanguage language,
                                @Param("status") LanguageEditionStatus status, Pageable pageable);

    List<ServiceLanguageEdition> findByTemplateIdOrderByLanguageAsc(long templateId);

    List<ServiceLanguageEdition> findByTemplateIdAndStatus(long templateId, LanguageEditionStatus status);

    Optional<ServiceLanguageEdition> findByTemplateIdAndLanguage(long id, TourLanguage language);

    Optional<ServiceLanguageEdition> findByTemplateIdAndLanguageAndStatus(
            long id, TourLanguage language, LanguageEditionStatus status);

    @EntityGraph(attributePaths = "template")
    Optional<ServiceLanguageEdition> findByTemplate_PublicIdAndLanguageAndStatus(
            UUID publicId, TourLanguage language, LanguageEditionStatus status);
}
