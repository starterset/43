package am.mghon._43.staff;

import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;

@Controller
class StaffController {
    @GetMapping({"/staff", "/staff/"})
    String landing() {
        return "staff";
    }

    @GetMapping("/staff/login")
    String login() {
        return "staff-login";
    }
}
