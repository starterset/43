package am.mghon._43.blog;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

interface BlogArticleRepository extends JpaRepository<BlogArticle, Long> {
    Optional<BlogArticle> findByPublicId(UUID publicId);

    List<BlogArticle> findAllByOrderByArticleDateDescIdDesc();

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    Optional<BlogArticle> findForUpdateById(long id);

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("delete from BlogArticle a where a.id = :id")
    int deleteByIdReturningCount(@Param("id") long id);
}
