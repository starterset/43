package am.mghon._43.staff;

import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.nio.CharBuffer;
import java.nio.charset.StandardCharsets;
import java.util.Optional;
import java.util.Set;

@Service
public class StaffAccountService {
    private final StaffAccountRepository repository;
    private final PasswordEncoder encoder;

    StaffAccountService(StaffAccountRepository repository, PasswordEncoder encoder) {
        this.repository = repository;
        this.encoder = encoder;
    }

    private static void requireRoles(Set<StaffRole> roles) {
        if (roles.isEmpty()) {
            throw new IllegalArgumentException("At least one staff role is required");
        }
    }

    @Transactional
    public void provision(String login, char[] password, Set<StaffRole> roles) {
        requireRoles(roles);
        repository.save(new StaffAccount(login, encode(password), roles));
    }

    @Transactional
    public void assignRoles(String login, Set<StaffRole> roles) {
        requireRoles(roles);
        lockAccount(login).replaceRoles(roles);
    }

    @Transactional
    public void resetPassword(String login, char[] password) {
        String hash = encode(password);
        lockAccount(login).resetPassword(hash);
    }

    @Transactional
    public void disable(String login) {
        lockAccount(login).disable();
    }

    @Transactional(readOnly = true)
    public Optional<StaffAccount> findEnabledAgent(String login) {
        return login == null ? Optional.empty() : repository.findByLogin(login).filter(this::isEnabledAgent);
    }

    @Transactional(readOnly = true)
    public boolean isEnabledEditor(String login) {
        return findEnabledEditor(login).isPresent();
    }

    @Transactional(readOnly = true)
    public Optional<StaffAccount> findEnabledEditor(String login) {
        return login == null ? Optional.empty() : repository.findByLogin(login).filter(StaffAccount::enabled)
                .filter(account -> account.roles().contains(StaffRole.EDITOR));
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public Optional<StaffAccount> lockEnabledAgent(String login) {
        return login == null ? Optional.empty() : repository.findForUpdateByLogin(login).filter(this::isEnabledAgent);
    }

    private boolean isEnabledAgent(StaffAccount account) {
        return account.enabled() && account.roles().contains(StaffRole.AGENT);
    }

    private StaffAccount lockAccount(String login) {
        return repository.findForUpdateByLogin(login)
                .orElseThrow(() -> new IllegalArgumentException("Unknown staff login"));
    }

    private String encode(char[] password) {
        CharBuffer chars = CharBuffer.wrap(password);
        if (chars.isEmpty() || StandardCharsets.UTF_8.encode(chars.duplicate()).remaining() > 72) {
            throw new IllegalArgumentException("Password must contain 1 to 72 UTF-8 bytes");
        }
        return encoder.encode(chars);
    }
}
