package am.mghon._43.foundation;

import org.springframework.web.bind.annotation.ControllerAdvice;
import org.springframework.web.bind.annotation.ModelAttribute;

import java.security.Principal;

@ControllerAdvice
class SharedNavigationAdvice {
    @ModelAttribute("staffAccountName")
    String staffAccountName(Principal principal) {
        return principal == null ? null : principal.getName();
    }
}
