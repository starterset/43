package am.mghon._43.staff;

import org.junit.jupiter.api.Test;
import org.springframework.security.crypto.factory.PasswordEncoderFactories;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.util.Set;

import static am.mghon._43.staff.StaffRole.EDITOR;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.*;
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
        when(repository.insert(eq("staff"), anyString())).thenReturn(42L);

        service.provision("staff", "new password".toCharArray(), Set.of(EDITOR));

        verify(repository).insert(eq("staff"), argThat(hash -> encoder.matches("new password", hash)));
        verify(repository).replaceRoles(42L, Set.of(EDITOR));
    }

    @Test
    void shouldRejectPasswordsThatExceedBcryptByteLimit() {
        assertThrows(IllegalArgumentException.class,
                () -> service.resetPassword("staff", "ա".repeat(37).toCharArray()));
        verifyNoInteractions(repository);
    }
}
