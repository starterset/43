package am.mghon._43.staff;

import jakarta.persistence.*;

import java.util.HashSet;
import java.util.Locale;
import java.util.Set;

@Entity
@Table(name = "staff_account")
public class StaffAccount {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false)
    private String login;

    @Column(name = "password_hash", nullable = false)
    private String passwordHash;

    @Column(nullable = false)
    private boolean enabled;

    @ElementCollection
    @CollectionTable(name = "staff_account_role", joinColumns = @JoinColumn(name = "account_id"))
    @Column(name = "role", nullable = false)
    @Convert(converter = RoleConverter.class)
    private Set<StaffRole> roles = new HashSet<>();

    protected StaffAccount() {
    }

    StaffAccount(String login, String passwordHash, Set<StaffRole> roles) {
        this.login = login;
        this.passwordHash = passwordHash;
        this.enabled = true;
        this.roles.addAll(roles);
    }

    public long id() {
        return id;
    }

    public String login() {
        return login;
    }

    String passwordHash() {
        return passwordHash;
    }

    boolean enabled() {
        return enabled;
    }

    Set<StaffRole> roles() {
        return roles;
    }

    void replaceRoles(Set<StaffRole> roles) {
        this.roles.clear();
        this.roles.addAll(roles);
    }

    void resetPassword(String hash) {
        passwordHash = hash;
    }

    void disable() {
        enabled = false;
    }

    static class RoleConverter implements AttributeConverter<StaffRole, String> {
        @Override
        public String convertToDatabaseColumn(StaffRole role) {
            return role.databaseValue();
        }

        @Override
        public StaffRole convertToEntityAttribute(String value) {
            return StaffRole.valueOf(value.toUpperCase(Locale.ROOT));
        }
    }
}
