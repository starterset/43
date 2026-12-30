package am.mghon._43.blog;

import am.mghon._43.blog.BlogService.ArticleCard;
import am.mghon._43.catalog.TourLanguage;
import am.mghon._43.catalog.LanguageEditionStatus;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

interface BlogLanguageEditionRepository extends JpaRepository<BlogLanguageEdition, Long> {
    @Query("""
            select new am.mghon._43.blog.BlogService$ArticleCard(article.publicId, article.id, translation.title,
                    translation.summary, article.articleDate, null)
            from BlogLanguageEdition translation join translation.article article
            where translation.language = :language and translation.status = :status
            order by article.articleDate desc, article.id desc
            """)
    List<ArticleCard> findCards(@Param("language") TourLanguage language,
                                @Param("status") LanguageEditionStatus status, Pageable pageable);

    List<BlogLanguageEdition> findByArticleIdOrderByLanguageAsc(long articleId);

    List<BlogLanguageEdition> findByArticleIdAndStatus(long articleId, LanguageEditionStatus status);

    Optional<BlogLanguageEdition> findByArticleIdAndLanguage(long id, TourLanguage language);

    Optional<BlogLanguageEdition> findByArticleIdAndLanguageAndStatus(
            long id, TourLanguage language, LanguageEditionStatus status);
}
