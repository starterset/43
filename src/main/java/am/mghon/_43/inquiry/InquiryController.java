package am.mghon._43.inquiry;

import am.mghon._43.catalog.CatalogPricing;
import am.mghon._43.catalog.CatalogService;
import am.mghon._43.catalog.LevelBEstimateCalculator;
import am.mghon._43.catalog.TourItinerary;
import am.mghon._43.foundation.PartySize;
import am.mghon._43.showcase.ServiceShowcaseService;
import jakarta.servlet.http.HttpServletRequest;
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
import java.util.*;

@Controller
class InquiryController {
    private final SubmissionKeys keys;
    private final InquiryService service;
    private final String siteKey;
    private final CatalogService catalog;
    private final CatalogPricing pricing;
    private final AssistedInquiry assisted;
    private final ServiceShowcaseService showcase;

    InquiryController(SubmissionKeys keys, InquiryService service, CatalogService catalog, CatalogPricing pricing,
                      AssistedInquiry assisted, ServiceShowcaseService showcase,
                      @Value("${inquiry.turnstile.site-key}") String siteKey) {
        this.catalog = catalog;
        this.pricing = pricing;
        this.keys = keys;
        this.service = service;
        this.siteKey = siteKey;
        this.assisted = assisted;
        this.showcase = showcase;
    }

    @InitBinder
    void bindConstructorOnly(WebDataBinder binder) {
        binder.setDeclarativeBinding(true);
    }

    private static void requireDirectServiceFlow(Long tourTemplateId, boolean assisted) {
        if (tourTemplateId != null || assisted) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        }
    }

    private static Long submittedServiceId(BindingResult binding) {
        // Binding can reject another field before it constructs the record.
        Object value = binding.getFieldValue("serviceId");
        if (value == null) {
            return null;
        }
        try {
            return Long.valueOf(value.toString());
        } catch (NumberFormatException invalid) {
            return null;
        }
    }

    @GetMapping("/callback/confirmation/{submissionUuid}")
    String confirmation(@PathVariable UUID submissionUuid, Model model) {
        model.addAttribute("confirmation", service.confirmationFor(submissionUuid)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND)));
        return "inquiry-confirmation";
    }

    @GetMapping("/callback")
    String form(@RequestParam(required = false) Long tourTemplateId,
                @RequestParam(required = false) Long serviceId,
                @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate startDate,
                @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate endDate,
                @RequestParam(required = false) @DateTimeFormat(pattern = "uuuu-MM") YearMonth preferredMonth,
                @RequestParam(required = false) UUID revision,
                @RequestParam(required = false) String selectionRevision,
                @RequestParam(name = "questionnaire", defaultValue = "false") boolean fromQuestionnaire,
                Locale locale, Model model, HttpServletRequest request, HttpServletResponse response) {
        if (serviceId != null) {
            requireDirectServiceFlow(tourTemplateId, fromQuestionnaire);
            model.addAttribute("serviceId", serviceId);
            model.addAttribute("selectedService", showcase.detail(serviceId, locale)
                    .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND)));
        }
        if (fromQuestionnaire) {
            response.setHeader("Cache-Control", "no-store");
            try {
                var context = assisted.open(request.getSession(false), tourTemplateId, revision, selectionRevision);
                var shortlist = context.result().shortlist();
                var form = InquiryForm.empty(keys.issue(shortlist.revision(), tourTemplateId), tourTemplateId,
                        shortlist.date(), shortlist.date(), shortlist.month(),
                        tourTemplateId == null ? null : context.result().selection(tourTemplateId));
                model.addAttribute("inquiryForm", form);
                renderAssisted(model, context);
                if (tourTemplateId != null) {
                    var preview = assisted.customize(context, form.selectedOptionKeys(), Integer.parseInt(form.partySize()));
                    model.addAttribute("reviewedItinerary", preview.itinerary());
                    model.addAttribute("adjustedEstimate", preview.estimate());
                    model.addAttribute("reviewedChoices", preview.choices());
                }
                return renderForm(model, SubmissionKeys.CURRENT_NOTICE_VERSION, form);
            } catch (InquiryService.Rejected rejection) {
                if ("inquiry.error.shortlist".equals(rejection.getMessage())) {
                    return "redirect:/questionnaire";
                }
                response.setStatus("inquiry.error.unavailable".equals(rejection.getMessage())
                        ? HttpStatus.SERVICE_UNAVAILABLE.value() : HttpStatus.BAD_REQUEST.value());
                model.addAttribute("questionnaireInquiry", true);
                model.addAttribute("inquiryError", rejection.getMessage());
                return "inquiry-refresh";
            }
        }
        try {
            var form = InquiryForm.emptyDirect(keys.issue(), tourTemplateId, serviceId, startDate, endDate, preferredMonth);
            model.addAttribute("inquiryForm", form);
            if (tourTemplateId != null) {
                var tour = catalog.detail(tourTemplateId, locale)
                        .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
                model.addAttribute("selectedTour", tour);
                renderDirectEstimate(model, form);
            }
            return renderForm(model, SubmissionKeys.CURRENT_NOTICE_VERSION, form);
        } catch (InquiryService.Rejected rejection) {
            return renderRejection(rejection, model, response);
        }
    }

    @PostMapping("/callback")
    Object submit(@ModelAttribute InquiryForm inquiryForm, BindingResult binding,
                  @RequestParam(name = "cf-turnstile-response", required = false) String turnstileResponse,
                  Locale locale, Model model, HttpServletRequest request, HttpServletResponse response) {
        response.setHeader("Cache-Control", "no-store");
        Long serviceId = inquiryForm == null ? submittedServiceId(binding) : inquiryForm.serviceId();
        model.addAttribute("serviceId", serviceId);
        model.addAttribute("callbackPath", callbackPath(serviceId, inquiryForm));
        model.addAttribute("questionnaireRefresh", "true".equals(request.getParameter("questionnaire")));
        try {
            var key = keys.read((String) binding.getFieldValue("submissionKey"));
            if (key.assisted() && request.getParameter("serviceId") != null) {
                throw new InquiryService.Rejected("inquiry.error.serviceSelection");
            }
            int noticeVersion = key.noticeVersion();
            if (key.assisted()) {
                model.addAttribute("questionnaireInquiry", true);
            }
            if (binding.hasErrors()) {
                if (PartySize.parseNew(request.getParameter("partySize")) == null) {
                    binding.rejectValue("partySize", "inquiry.error.partySize");
                }
                response.setStatus(HttpStatus.BAD_REQUEST.value());
                return redisplayForm(model, key, inquiryForm, locale, request);
            }
            try {
                var confirmation = service.submit(inquiryForm, turnstileResponse, locale,
                        () -> request.getSession(false));
                var redirect = new RedirectView("/callback/confirmation/" + confirmation.submissionUuid(), true);
                redirect.setStatusCode(HttpStatus.SEE_OTHER);
                redirect.setExposeModelAttributes(false);
                return redirect;
            } catch (AssistedInquiry.ReviewRequired review) {
                renderAssisted(model, review.context);
                model.addAttribute("reviewedItinerary", review.snapshot.itinerary());
                model.addAttribute("adjustedEstimate", review.snapshot.adjustedEstimate());
                model.addAttribute("reviewedChoices", review.snapshot.choices());
                model.addAttribute("itineraryReview", review.token);
                return renderForm(model, noticeVersion, inquiryForm);
            } catch (InquiryService.Rejected rejection) {
                String view = renderRejection(rejection, model, response);
                String field = switch (rejection.getMessage()) {
                    case "inquiry.error.destination" -> "destination";
                    case "inquiry.error.name" -> "travelerName";
                    case "inquiry.error.partySize" -> "partySize";
                    case "inquiry.error.method" -> "contactMethod";
                    case "inquiry.error.consent" -> "consent";
                    default -> null;
                };
                if (field != null) {
                    binding.rejectValue(field, rejection.getMessage());
                    model.asMap().remove("inquiryError");
                }
                if ("inquiry.error.service".equals(rejection.getMessage())) {
                    return renderForm(model, noticeVersion, inquiryForm);
                }
                return "inquiry-form".equals(view) ? redisplayForm(model, key, inquiryForm, locale, request) : view;
            }
        } catch (InquiryService.Rejected rejection) {
            return renderRejection(rejection, model, response);
        }
    }

    private String redisplayForm(Model model, SubmissionKeys.Key key, InquiryForm form, Locale locale,
                                 HttpServletRequest request) {
        if (key.assisted()) {
            var context = assisted.context(request.getSession(false), key, key.templateId());
            renderAssisted(model, context);
            Integer partySize = form == null ? null : PartySize.parseNew(form.partySize());
            if (context.tour() != null && partySize != null
                    && !"inquiry.error.options".equals(model.getAttribute("inquiryError"))) {
                try {
                    var preview = assisted.customize(context, form.selectedOptionKeys(), partySize);
                    model.addAttribute("reviewedItinerary", preview.itinerary());
                    model.addAttribute("adjustedEstimate", preview.estimate());
                    model.addAttribute("reviewedChoices", preview.choices());
                    model.addAttribute("itineraryReview", form.itineraryReview());
                } catch (InquiryService.Rejected invalidOptions) {
                    model.asMap().putIfAbsent("inquiryError", invalidOptions.getMessage());
                }
            }
        } else if (form != null && form.tourTemplateId() != null && form.serviceId() == null) {
            catalog.detail(form.tourTemplateId(), locale).ifPresent(tour -> {
                model.addAttribute("selectedTour", tour);
                if (PartySize.parseNew(form.partySize()) != null) {
                    renderDirectEstimate(model, form);
                }
            });
        }
        if (model.getAttribute("serviceId") instanceof Long id && id > 0
                && (form == null || form.tourTemplateId() == null)) {
            showcase.detail(id, locale).ifPresent(detail -> model.addAttribute("selectedService", detail));
        }
        return renderForm(model, key.noticeVersion(), form);
    }

    private void renderAssisted(Model model, AssistedInquiry.Context context) {
        model.addAttribute("questionnaireInquiry", true);
        if (context.tour() != null) {
            model.addAttribute("selectedTour", context.tour());
            model.addAttribute("baseItinerary", TourItinerary.render(context.tour().itinerary(), Map.of()));
            model.addAttribute("swapGroups", context.swapGroups());
            model.addAttribute("extras", context.extras());
        }
    }

    private void renderDirectEstimate(Model model, InquiryForm form) {
        CatalogPricing.Result estimate = CatalogPricing.RequestQuote.INSTANCE;
        if (form.startDate() != null) {
            estimate = pricing.resolveForDate(form.tourTemplateId(), form.startDate());
        } else if (form.preferredMonth() != null) {
            estimate = pricing.resolveForMonth(form.tourTemplateId(), form.preferredMonth());
        }
        if (estimate instanceof CatalogPricing.Price price) {
            model.addAttribute("directTotal", price.amd());
            Integer partySize = PartySize.parseNew(form.partySize());
            if (partySize != null) {
                var packagePrice = new LevelBEstimateCalculator.Price(price.amd(), List.of());
                model.addAttribute("directPerPerson", packagePrice.perPersonAmd(partySize));
            }
        }
    }

    private String callbackPath(Long serviceId, InquiryForm form) {
        var path = UriComponentsBuilder.fromPath("/callback")
                .queryParamIfPresent("serviceId", Optional.ofNullable(serviceId).filter(id -> id > 0));
        if (form != null && serviceId == null) {
            path.queryParamIfPresent("tourTemplateId", Optional.ofNullable(form.tourTemplateId()).filter(id -> id > 0))
                    .queryParamIfPresent("startDate", Optional.ofNullable(form.startDate()))
                    .queryParamIfPresent("endDate", Optional.ofNullable(form.endDate()))
                    .queryParamIfPresent("preferredMonth", Optional.ofNullable(form.preferredMonth()));
        }
        return path.toUriString();
    }

    private String renderForm(Model model, int noticeVersion, InquiryForm form) {
        model.addAttribute("languagePath", model.containsAttribute("questionnaireInquiry")
                ? "/questionnaire/results" : callbackPath((Long) model.getAttribute("serviceId"), form));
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
            case "inquiry.error.refresh", "inquiry.error.shortlist", "inquiry.error.serviceSelection" -> {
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
