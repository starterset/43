package am.mghon._43.staff;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;
import java.util.Set;

@Repository
class StaffAccountRepository {
    private final JdbcClient jdbc;

    StaffAccountRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    long insert(String login, String hash) {
        return jdbc.sql("INSERT INTO staff_account (login, password_hash) VALUES (?, ?) RETURNING id")
                .params(login, hash).query(Long.class).single();
    }

    long lockAccount(String login) {
        return jdbc.sql("SELECT id FROM staff_account WHERE login = ? FOR UPDATE")
                .param(login).query(Long.class).optional()
                .orElseThrow(() -> new IllegalArgumentException("Unknown staff login"));
    }

    void replaceRoles(long id, Set<StaffRole> roles) {
        jdbc.sql("DELETE FROM staff_account_role WHERE account_id = ?").param(id).update();
        for (StaffRole role : roles) {
            jdbc.sql("INSERT INTO staff_account_role (account_id, role) VALUES (?, ?)")
                    .params(id, role.databaseValue()).update();
        }
    }

    void updatePassword(long id, String hash) {
        jdbc.sql("UPDATE staff_account SET password_hash = ? WHERE id = ?").params(hash, id).update();
    }

    void disable(long id) {
        jdbc.sql("UPDATE staff_account SET enabled = false WHERE id = ?").param(id).update();
    }

    Optional<Account> find(String login) {
        return jdbc.sql("""
                        SELECT a.password_hash, a.enabled, ARRAY(
                            SELECT r.role FROM staff_account_role r WHERE r.account_id = a.id ORDER BY r.role
                        ) AS roles
                        FROM staff_account a WHERE a.login = ?
                        """).param(login).query((rs, rowNum) -> new Account(
                        rs.getString("password_hash"), rs.getBoolean("enabled"),
                        List.of((String[]) rs.getArray("roles").getArray())))
                .optional();
    }

    record Account(String passwordHash, boolean enabled, List<String> roles) {
    }
}
