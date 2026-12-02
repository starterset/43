package am.mghon._43.staff;

import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;

import java.security.Principal;

@Controller
class StaffController {
    private final StaffAccountService accounts;

    StaffController(StaffAccountService accounts) {
        this.accounts = accounts;
    }

    @GetMapping({"/staff", "/staff/"})
    String landing(Principal principal, Model model) {
        model.addAttribute("inquiryAgent", principal != null && accounts.findEnabledAgent(principal.getName()).isPresent());
        model.addAttribute("catalogEditor", principal != null && accounts.isEnabledEditor(principal.getName()));
        return "staff";
    }

    @GetMapping("/staff/login")
    String login() {
        return "staff-login";
    }
}
