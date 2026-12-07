package am.mghon._43.foundation;

import org.springframework.boot.webmvc.autoconfigure.error.BasicErrorController;
import org.springframework.web.bind.annotation.ControllerAdvice;
import org.springframework.web.bind.annotation.ModelAttribute;

import java.security.Principal;

@ControllerAdvice(assignableTypes = BasicErrorController.class)
class ErrorPageAdvice {
    @ModelAttribute("signedIn")
    boolean signedIn(Principal principal) {
        return principal != null;
    }
}
