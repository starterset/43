package am.mghon._43.inquiry;

import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.WebDataBinder;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.view.RedirectView;

import java.util.UUID;

@Controller
class InquiryController {
    private final SubmissionKeys keys;
    private final InquiryService service;
    private final String siteKey;

    InquiryController(SubmissionKeys keys, InquiryService service, @Value("${inquiry.turnstile.site-key}") String siteKey) {
        this.keys = keys;
        this.service = service;
        this.siteKey = siteKey;
    }

    @InitBinder
    void bindConstructorOnly(WebDataBinder binder) {
        binder.setDeclarativeBinding(true);
    }

    @GetMapping("/callback")
    String form(Model model, HttpServletResponse response) {
        try {
            model.addAttribute("inquiryForm", InquiryForm.empty(keys.issue()));
            return renderForm(model, SubmissionKeys.CURRENT_NOTICE_VERSION);
        } catch (InquiryService.Rejected rejection) {
            return renderRejection(rejection, model, response);
        }
    }

    @PostMapping("/callback")
    Object submit(@ModelAttribute InquiryForm inquiryForm, BindingResult binding,
                  @RequestParam(name = "cf-turnstile-response", required = false) String turnstileResponse,
                  Model model, HttpServletResponse response) {
        try {
            int noticeVersion = keys.read((String) binding.getFieldValue("submissionKey")).noticeVersion();
            if (binding.hasErrors()) {
                response.setStatus(HttpStatus.BAD_REQUEST.value());
                return renderForm(model, noticeVersion);
            }
            try {
                var confirmation = service.submit(inquiryForm, turnstileResponse);
                var redirect = new RedirectView("/callback/confirmation/" + confirmation.submissionUuid(), true);
                redirect.setStatusCode(HttpStatus.SEE_OTHER);
                redirect.setExposeModelAttributes(false);
                return redirect;
            } catch (InquiryService.Rejected rejection) {
                String view = renderRejection(rejection, model, response);
                return "inquiry-form".equals(view) ? renderForm(model, noticeVersion) : view;
            }
        } catch (InquiryService.Rejected rejection) {
            return renderRejection(rejection, model, response);
        }
    }

    @GetMapping("/callback/confirmation/{submissionUuid}")
    String confirmation(@PathVariable UUID submissionUuid) {
        if (!service.confirmed(submissionUuid)) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        }
        return "inquiry-confirmation";
    }

    private String renderForm(Model model, int noticeVersion) {
        model.addAttribute("siteKey", siteKey);
        model.addAttribute("turnstileAction", Turnstile.ACTION);
        model.addAttribute("contactMethods", ContactMethod.values());
        model.addAttribute("noticeMessage", "inquiry.consent.v" + noticeVersion);
        return "inquiry-form";
    }

    private String renderRejection(InquiryService.Rejected rejection, Model model, HttpServletResponse response) {
        String key = rejection.getMessage();
        model.addAttribute("inquiryError", key);
        return switch (key) {
            case "inquiry.error.conflict" -> {
                response.setStatus(HttpStatus.CONFLICT.value());
                yield "inquiry-refresh";
            }
            case "inquiry.error.refresh" -> {
                response.setStatus(HttpStatus.BAD_REQUEST.value());
                yield "inquiry-refresh";
            }
            case "inquiry.error.unavailable" -> {
                response.setStatus(HttpStatus.SERVICE_UNAVAILABLE.value());
                yield "inquiry-refresh";
            }
            case "inquiry.error.turnstile" -> {
                response.setStatus(HttpStatus.FORBIDDEN.value());
                yield "inquiry-form";
            }
            default -> {
                response.setStatus(HttpStatus.BAD_REQUEST.value());
                yield "inquiry-form";
            }
        };
    }
}
