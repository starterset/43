package am.mghon._43.staff;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.web.bind.annotation.ControllerAdvice;
import org.springframework.web.bind.annotation.ModelAttribute;

import java.security.Principal;

@ControllerAdvice
class StaffNavigationAdvice {
    private final StaffAccountService accounts;

    StaffNavigationAdvice(StaffAccountService accounts) {
        this.accounts = accounts;
    }

    @ModelAttribute("catalogEditor")
    boolean catalogEditor(HttpServletRequest request, Principal principal) {
        String path = request.getRequestURI().substring(request.getContextPath().length());
        return (path.startsWith("/staff/editor/") || path.startsWith("/staff/agent/")) && principal != null
                && accounts.isEnabledEditor(principal.getName());
    }

    @ModelAttribute("inquiryAgent")
    boolean inquiryAgent(HttpServletRequest request, Principal principal) {
        String path = request.getRequestURI().substring(request.getContextPath().length());
        return (path.equals("/staff") || path.equals("/staff/") || path.startsWith("/staff/editor/")
                || path.startsWith("/staff/agent/"))
                && principal != null && accounts.findEnabledAgent(principal.getName()).isPresent();
    }
}