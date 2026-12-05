package am.mghon._43.blog;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;

import java.util.List;
import java.util.Optional;

interface BlogArticleRepository extends JpaRepository<BlogArticle, Long> {
    List<BlogArticle> findAllByOrderByArticleDateDescIdDesc();

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    Optional<BlogArticle> findForUpdateById(long id);
}
