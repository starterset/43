package am.mghon._43.staff;

import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.security.crypto.factory.PasswordEncoderFactories;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.util.Set;

import static am.mghon._43.staff.StaffRole.EDITOR;
import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.*;

class StaffAccountServiceTests {
    private final StaffAccountRepository repository = mock(StaffAccountRepository.class);
    private final PasswordEncoder encoder = PasswordEncoderFactories.createDelegatingPasswordEncoder();
    private final StaffAccountService service = new StaffAccountService(repository, encoder);

    @Test
    void shouldRejectProvisioningWithoutRoles() {
        assertThrows(IllegalArgumentException.class,
                () -> service.provision("staff", "new password".toCharArray(), Set.of()));
        verifyNoInteractions(repository);
    }

    @Test
    void shouldProvisionWithEncodedPasswordAndRequestedRoles() {
        service.provision("staff", "new password".toCharArray(), Set.of(EDITOR));

        var account = ArgumentCaptor.forClass(StaffAccount.class);
        verify(repository).save(account.capture());
        assertThat(encoder.matches("new password", account.getValue().passwordHash())).isTrue();
        assertThat(account.getValue().roles()).containsExactly(EDITOR);
    }

    @Test
    void shouldRejectPasswordsThatExceedBcryptByteLimit() {
        assertThrows(IllegalArgumentException.class,
                () -> service.resetPassword("staff", "ա".repeat(37).toCharArray()));
        verifyNoInteractions(repository);
    }
}
