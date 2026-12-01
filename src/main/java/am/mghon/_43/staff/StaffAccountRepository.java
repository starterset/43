package am.mghon._43.staff;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.repository.Repository;

import java.util.Optional;

public interface StaffAccountRepository extends Repository<StaffAccount, Long> {
    <S extends StaffAccount> S save(S account);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    Optional<StaffAccount> findForUpdateByLogin(String login);

    @EntityGraph(attributePaths = "roles")
    Optional<StaffAccount> findByLogin(String login);
}
