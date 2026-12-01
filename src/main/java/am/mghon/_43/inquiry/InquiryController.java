package am.mghon._43.inquiry;

import am.mghon._43.catalog.CatalogService;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.WebDataBinder;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.view.RedirectView;
import org.springframework.web.util.UriComponentsBuilder;

import java.time.LocalDate;
import java.time.YearMonth;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;

@Controller
class InquiryController {
    private final SubmissionKeys keys;
    private final InquiryService service;
    private final String siteKey;
    private final CatalogService catalog;

    InquiryController(SubmissionKeys keys, InquiryService service, CatalogService catalog,
                      @Value("${inquiry.turnstile.site-key}") String siteKey) {
        this.catalog = catalog;
        this.keys = keys;
        this.service = service;
        this.siteKey = siteKey;
    }

    @InitBinder
    void bindConstructorOnly(WebDataBinder binder) {
        binder.setDeclarativeBinding(true);
    }

    @GetMapping("/callback")
    String form(@RequestParam(required = false) Long tourTemplateId,
                @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate startDate,
                @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate endDate,
                @RequestParam(required = false) @DateTimeFormat(pattern = "uuuu-MM") YearMonth preferredMonth,
                Locale locale, Model model, HttpServletResponse response) {
        if (tourTemplateId != null) {
            model.addAttribute("selectedTour", catalog.publishedTour(tourTemplateId, locale)
                    .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND)));
        }
        try {
            var form = InquiryForm.empty(keys.issue(), tourTemplateId, startDate, endDate, preferredMonth);
            model.addAttribute("inquiryForm", form);
            return renderForm(model, SubmissionKeys.CURRENT_NOTICE_VERSION, form);
        } catch (InquiryService.Rejected rejection) {
            return renderRejection(rejection, model, response);
        }
    }

    @PostMapping("/callback")
    Object submit(@ModelAttribute InquiryForm inquiryForm, BindingResult binding,
                  @RequestParam(name = "cf-turnstile-response", required = false) String turnstileResponse,
                  Locale locale, Model model, HttpServletResponse response) {
        try {
            int noticeVersion = keys.read((String) binding.getFieldValue("submissionKey")).noticeVersion();
            if (binding.hasErrors()) {
                response.setStatus(HttpStatus.BAD_REQUEST.value());
                return redisplayForm(model, noticeVersion, inquiryForm, locale);
            }
            try {
                var confirmation = service.submit(inquiryForm, turnstileResponse, locale);
                var redirect = new RedirectView("/callback/confirmation/" + confirmation.submissionUuid(), true);
                redirect.setStatusCode(HttpStatus.SEE_OTHER);
                redirect.setExposeModelAttributes(false);
                return redirect;
            } catch (InquiryService.Rejected rejection) {
                String view = renderRejection(rejection, model, response);
                return "inquiry-form".equals(view) ? redisplayForm(model, noticeVersion, inquiryForm, locale) : view;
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

    private String redisplayForm(Model model, int noticeVersion, InquiryForm form, Locale locale) {
        if (form != null && form.tourTemplateId() != null) {
            catalog.publishedTour(form.tourTemplateId(), locale).ifPresent(tour -> model.addAttribute("selectedTour", tour));
        }
        return renderForm(model, noticeVersion, form);
    }

    private String renderForm(Model model, int noticeVersion, InquiryForm form) {
        var path = UriComponentsBuilder.fromPath("/callback");
        if (form != null) {
            path.queryParamIfPresent("tourTemplateId", Optional.ofNullable(form.tourTemplateId()))
                    .queryParamIfPresent("startDate", Optional.ofNullable(form.startDate()))
                    .queryParamIfPresent("endDate", Optional.ofNullable(form.endDate()))
                    .queryParamIfPresent("preferredMonth", Optional.ofNullable(form.preferredMonth()));
        }
        model.addAttribute("languagePath", path.toUriString());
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
