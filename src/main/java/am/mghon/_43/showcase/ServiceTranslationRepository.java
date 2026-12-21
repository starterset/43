package am.mghon._43.showcase;

import am.mghon._43.catalog.TourLanguage;
import am.mghon._43.catalog.TranslationStatus;
import am.mghon._43.showcase.ServiceShowcaseService.ServiceCard;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

interface ServiceTranslationRepository extends JpaRepository<ServiceTranslation, Long> {
    @Query("""
            select new am.mghon._43.showcase.ServiceShowcaseService$ServiceCard(template.id, translation.title,
                    translation.summary)
            from ServiceTranslation translation join translation.template template
            where translation.language = :language and translation.status = :status
            order by template.displayOrder, template.id
            """)
    List<ServiceCard> findCards(@Param("language") TourLanguage language,
                                @Param("status") TranslationStatus status, Pageable pageable);

    List<ServiceTranslation> findByTemplateIdOrderByLanguageAsc(long templateId);

    List<ServiceTranslation> findByTemplateIdAndStatus(long templateId, TranslationStatus status);

    Optional<ServiceTranslation> findByTemplateIdAndLanguage(long id, TourLanguage language);

    Optional<ServiceTranslation> findByTemplateIdAndLanguageAndStatus(
            long id, TourLanguage language, TranslationStatus status);
}
