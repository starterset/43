package am.mghon._43.catalog;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface TourTranslationRepository extends JpaRepository<TourTranslation, Long> {
    List<TourTranslation> findByLanguageAndStatusOrderByTitleAscTemplateIdAsc(
            TourLanguage language, TranslationStatus status);

    Optional<TourTranslation> findByTemplateIdAndLanguageAndStatus(
            long templateId, TourLanguage language, TranslationStatus status);
}
