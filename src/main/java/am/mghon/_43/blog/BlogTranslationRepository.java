package am.mghon._43.blog;

import am.mghon._43.blog.BlogService.ArticleCard;
import am.mghon._43.catalog.TourLanguage;
import am.mghon._43.catalog.TranslationStatus;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

interface BlogTranslationRepository extends JpaRepository<BlogTranslation, Long> {
    @Query("""
            select new am.mghon._43.blog.BlogService$ArticleCard(article.publicId, article.id, translation.title,
                    translation.summary, article.articleDate, null)
            from BlogTranslation translation join translation.article article
            where translation.language = :language and translation.status = :status
            order by article.articleDate desc, article.id desc
            """)
    List<ArticleCard> findCards(@Param("language") TourLanguage language,
                                @Param("status") TranslationStatus status, Pageable pageable);

    List<BlogTranslation> findByArticleIdOrderByLanguageAsc(long articleId);

    List<BlogTranslation> findByArticleIdAndStatus(long articleId, TranslationStatus status);

    Optional<BlogTranslation> findByArticleIdAndLanguage(long id, TourLanguage language);

    Optional<BlogTranslation> findByArticleIdAndLanguageAndStatus(
            long id, TourLanguage language, TranslationStatus status);
}
