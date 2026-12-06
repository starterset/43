package am.mghon._43.pages;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;

import java.util.Optional;

interface SitePageRepository extends JpaRepository<SitePage, String> {
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    Optional<SitePage> findForUpdateByKey(String key);
}
