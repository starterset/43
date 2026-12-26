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
import org.springframework.context.i18n.LocaleContextHolder;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.WebDataBinder;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.LocaleResolver;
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
    private final LocaleResolver localeResolver;

    InquiryController(SubmissionKeys keys, InquiryService service, CatalogService catalog, CatalogPricing pricing,
                      AssistedInquiry assisted, ServiceShowcaseService showcase, LocaleResolver localeResolver,
                      @Value("${inquiry.turnstile.site-key}") String siteKey) {
        this.catalog = catalog;
        this.pricing = pricing;
        this.keys = keys;
        this.service = service;
        this.siteKey = siteKey;
        this.assisted = assisted;
        this.showcase = showcase;
        this.localeResolver = localeResolver;
    }

    @InitBinder
    void bindConstructorOnly(WebDataBinder binder) {
        binder.setDeclarativeBinding(true);
    }

    private static void requireDirectServiceFlow(Long tourTemplateId, String tourPublicId, boolean assisted) {
        if (tourTemplateId != null || tourPublicId != null || assisted) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        }
    }

    private static UUID submittedServiceId(BindingResult binding) {
        // Binding can reject another field before it constructs the record.
        Object value = binding.getFieldValue("serviceId");
        return value == null ? null : parseServiceId(value.toString());
    }

    private static UUID parseServiceId(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        try {
            UUID serviceId = UUID.fromString(raw.strip());
            return serviceId.toString().equalsIgnoreCase(raw.strip()) ? serviceId : null;
        } catch (IllegalArgumentException invalid) {
            return null;
        }
    }

    private static void requireValidServiceId(String raw, UUID serviceId) {
        if (raw != null && !raw.isBlank() && serviceId == null) {
            throw new InquiryService.Rejected("inquiry.error.service");
        }
    }

    @GetMapping("/callback/confirmation/{submissionUuid}")
    String confirmation(@PathVariable UUID submissionUuid, Model model) {
        model.addAttribute("confirmation", service.confirmationFor(submissionUuid)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND)));
        return "inquiry-confirmation";
    }

    private static InquiryForm formFromRequest(String submissionKey, Long tourTemplateId, UUID tourPublicId,
                                               UUID serviceId, HttpServletRequest request, boolean consent,
                                               boolean keepAllContacts) {
        ContactMethod method = parseSelectableContactMethod(request.getParameter("contactMethod"));
        String subtype = method == ContactMethod.TELEGRAM
                ? parseTelegramSubtype(request.getParameter("telegramSubtype")) : null;
        String email = keepAllContacts || method == ContactMethod.EMAIL ? request.getParameter("email") : null;
        String telegram = keepAllContacts || (method == ContactMethod.TELEGRAM
                && (subtype == null || InquiryForm.TELEGRAM_USERNAME.equals(subtype)))
                ? request.getParameter("telegram") : null;
        String telegramPhone = keepAllContacts || (method == ContactMethod.TELEGRAM
                && InquiryForm.TELEGRAM_PHONE.equals(subtype))
                ? request.getParameter("telegramPhone") : null;
        String whatsapp = keepAllContacts || method == ContactMethod.WHATSAPP ? request.getParameter("whatsapp") : null;
        String phone = keepAllContacts || method == ContactMethod.PHONE ? request.getParameter("phone") : null;
        return new InquiryForm(
                submissionKey,
                request.getParameter("destination"),
                request.getParameter("travelerName"),
                request.getParameter("partySize"),
                parseLocalDate(request.getParameter("startDate")),
                parseLocalDate(request.getParameter("endDate")),
                parseYearMonth(request.getParameter("preferredMonth")),
                method,
                subtype,
                email,
                telegram,
                telegramPhone,
                whatsapp,
                phone,
                consent,
                tourTemplateId,
                serviceId,
                nonEmptyParams(request.getParameterValues("optionKeys")),
                keepAllContacts ? request.getParameter("itineraryReview") : null,
                tourPublicId
        );
    }

    private static ContactMethod parseSelectableContactMethod(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        try {
            ContactMethod parsed = ContactMethod.valueOf(raw.strip());
            return parsed.isFormOption() ? parsed : null;
        } catch (IllegalArgumentException invalid) {
            return null;
        }
    }

    private static String parseTelegramSubtype(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        String value = raw.strip();
        return InquiryForm.TELEGRAM_USERNAME.equals(value) || InquiryForm.TELEGRAM_PHONE.equals(value) ? value : null;
    }

    private static Long parsePositiveLong(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        try {
            long value = Long.parseLong(raw.strip());
            return value > 0 ? value : null;
        } catch (NumberFormatException invalid) {
            return null;
        }
    }

    private static UUID parseTourPublicId(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        UUID publicId;
        try {
            publicId = UUID.fromString(raw);
        } catch (IllegalArgumentException invalid) {
            throw new InquiryService.Rejected("inquiry.error.tour");
        }
        if (!publicId.toString().equalsIgnoreCase(raw)) {
            throw new InquiryService.Rejected("inquiry.error.tour");
        }
        return publicId;
    }

    private TourReference publicTourReference(UUID publicId, Locale locale) {
        if (publicId == null) {
            return new TourReference(null, null);
        }
        var tour = catalog.publicTour(publicId, locale)
                .orElseThrow(() -> new InquiryService.Rejected("inquiry.error.tour"));
        return new TourReference(tour.templateId(), tour.publicId());
    }

    private TourReference resolveInternalTourReference(UUID publicId) {
        if (publicId == null) {
            return new TourReference(null, null);
        }
        Long templateId = catalog.tourId(publicId)
                .orElseThrow(() -> new InquiryService.Rejected("inquiry.error.tour"));
        return new TourReference(templateId, publicId);
    }

    private TourReference submittedTourReference(HttpServletRequest request, SubmissionKeys.Key key) {
        return submittedTourReference(request, key, true);
    }

    private TourReference submittedTourReference(HttpServletRequest request, SubmissionKeys.Key key,
                                                 boolean validateAssistedContext) {
        UUID publicId = parseTourPublicId(request.getParameter("tourPublicId"));
        if (request.getParameter("tourTemplateId") != null) {
            throw new InquiryService.Rejected("inquiry.error.tour");
        }
        if (key.assisted()) {
            if (!validateAssistedContext) {
                return new TourReference(null, publicId);
            }
            var context = assisted.context(request.getSession(false), key, publicId);
            UUID expectedPublicId = context.tour() == null ? null : context.tour().publicId();
            if (!Objects.equals(publicId, expectedPublicId)) {
                throw new InquiryService.Rejected("inquiry.error.tour");
            }
            Long templateId = context.tour() == null ? null : context.tour().templateId();
            return new TourReference(templateId, expectedPublicId);
        }
        if (publicId == null) {
            return new TourReference(null, null);
        }
        return resolveInternalTourReference(publicId);
    }

    private static LocalDate parseLocalDate(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        try {
            return LocalDate.parse(raw.strip());
        } catch (RuntimeException invalid) {
            return null;
        }
    }

    private static YearMonth parseYearMonth(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        try {
            return YearMonth.parse(raw.strip());
        } catch (RuntimeException invalid) {
            return null;
        }
    }

    private void renderAssisted(Model model, AssistedInquiry.Context context) {
        model.addAttribute("questionnaireInquiry", true);
        if (context.tour() != null) {
            model.addAttribute("selectedTour", context.tour());
            model.addAttribute("baseItinerary", TourItinerary.renderHtml(context.tour().itinerary(), Map.of()));
            model.addAttribute("swapGroups", context.swapGroups());
            model.addAttribute("extras", context.extras());
        }
    }

    private void renderDirectEstimate(Model model, InquiryForm form, long tourTemplateId) {
        CatalogPricing.Result estimate = CatalogPricing.RequestQuote.INSTANCE;
        if (form.startDate() != null) {
            estimate = pricing.resolveForDate(tourTemplateId, form.startDate());
        } else if (form.preferredMonth() != null) {
            estimate = pricing.resolveForMonth(tourTemplateId, form.preferredMonth());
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

    private String callbackPath(UUID serviceId, InquiryForm form) {
        var path = UriComponentsBuilder.fromPath("/callback")
                .queryParamIfPresent("serviceId", Optional.ofNullable(serviceId));
        if (form != null && serviceId == null) {
            path.queryParamIfPresent("tourPublicId", Optional.ofNullable(form.tourPublicId()))
                    .queryParamIfPresent("startDate", Optional.ofNullable(form.startDate()))
                    .queryParamIfPresent("endDate", Optional.ofNullable(form.endDate()))
                    .queryParamIfPresent("preferredMonth", Optional.ofNullable(form.preferredMonth()));
        }
        return path.toUriString();
    }

    private static boolean parseBooleanParam(String raw) {
        return raw != null && ("true".equalsIgnoreCase(raw.strip()) || "on".equalsIgnoreCase(raw.strip())
                || "1".equals(raw.strip()));
    }

    private static List<String> nonEmptyParams(String[] values) {
        if (values == null) {
            return List.of();
        }
        return Arrays.stream(values).filter(value -> value != null && !value.isEmpty()).toList();
    }

    private static Locale switchLanguageLocale(String requested, Locale fallback) {
        if (requested == null || requested.isBlank()) {
            return fallback;
        }
        String tag = requested.strip().toLowerCase(Locale.ROOT);
        return switch (tag) {
            case "hy", "en", "ru" -> Locale.forLanguageTag(tag);
            default -> fallback;
        };
    }

    private String renderRejection(InquiryService.Rejected rejection, Model model, HttpServletResponse response) {
        String key = rejection.getMessage();
        model.addAttribute("inquiryError", key);
        return switch (key) {
            case "inquiry.error.conflict" -> {
                response.setStatus(HttpStatus.CONFLICT.value());
                yield "inquiry-refresh";
            }
            case "inquiry.error.refresh", "inquiry.error.shortlist", "inquiry.error.serviceSelection",
                 "questionnaire.definition.changed" -> {
                response.setStatus(HttpStatus.BAD_REQUEST.value());
                yield "inquiry-refresh";
            }
            case "inquiry.error.unavailable", "questionnaire.definition.unavailable" -> {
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

    @GetMapping("/callback")
    String form(@RequestParam(required = false) Long tourTemplateId,
                @RequestParam(required = false) String tourPublicId,
                @RequestParam(required = false) UUID serviceId,
                @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate startDate,
                @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate endDate,
                @RequestParam(required = false) @DateTimeFormat(pattern = "uuuu-MM") YearMonth preferredMonth,
                @RequestParam(required = false) UUID revision,
                @RequestParam(required = false) String selectionRevision,
                @RequestParam(name = "questionnaire", defaultValue = "false") boolean fromQuestionnaire,
                Locale locale, Model model, HttpServletRequest request, HttpServletResponse response) {
        if (serviceId != null) {
            requireDirectServiceFlow(tourTemplateId, tourPublicId, fromQuestionnaire);
            model.addAttribute("serviceId", serviceId);
            model.addAttribute("selectedService", showcase.detail(serviceId, locale)
                    .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND)));
        }
        if (fromQuestionnaire) {
            response.setHeader("Cache-Control", "no-store");
            try {
                if (tourTemplateId != null) {
                    throw new ResponseStatusException(HttpStatus.NOT_FOUND);
                }
                UUID selectedTourPublicId;
                try {
                    selectedTourPublicId = parseTourPublicId(tourPublicId);
                } catch (InquiryService.Rejected invalidTour) {
                    throw new ResponseStatusException(HttpStatus.NOT_FOUND);
                }
                var context = assisted.open(request.getSession(false), selectedTourPublicId, revision, selectionRevision);
                Long templateId = context.tour() == null ? null : context.tour().templateId();
                var shortlist = context.result().shortlist();
                var destinationOptions = catalog.destinationOptions(templateId, locale);
                var form = InquiryForm.empty(keys.issue(shortlist.revision(), selectedTourPublicId), templateId,
                                shortlist.date(), shortlist.date(), shortlist.month(),
                                templateId == null ? null : context.result().selection(templateId))
                        .withTour(templateId, selectedTourPublicId)
                        .withDestination(destinationOptions.prefilledKey());
                model.addAttribute("inquiryForm", form);
                renderAssisted(model, context);
                if (templateId != null) {
                    var preview = assisted.customize(context, form.selectedOptionKeys(), Integer.parseInt(form.partySize()));
                    model.addAttribute("reviewedItinerary", preview.itineraryHtml());
                    model.addAttribute("adjustedEstimate", preview.estimate());
                    model.addAttribute("reviewedChoices", preview.choices());
                }
                return renderForm(model, SubmissionKeys.CURRENT_NOTICE_VERSION, form, destinationOptions, locale, request);
            } catch (InquiryService.Rejected rejection) {
                if ("inquiry.error.shortlist".equals(rejection.getMessage())) {
                    return "redirect:/questionnaire";
                }
                boolean unavailable = "inquiry.error.unavailable".equals(rejection.getMessage())
                        || "questionnaire.definition.unavailable".equals(rejection.getMessage());
                response.setStatus(unavailable ? HttpStatus.SERVICE_UNAVAILABLE.value()
                        : HttpStatus.BAD_REQUEST.value());
                model.addAttribute("questionnaireInquiry", true);
                model.addAttribute("inquiryError", rejection.getMessage());
                return "inquiry-refresh";
            }
        }
        try {
            if (tourTemplateId != null) {
                throw new ResponseStatusException(HttpStatus.NOT_FOUND);
            }
            UUID publicId;
            try {
                publicId = parseTourPublicId(tourPublicId);
            } catch (InquiryService.Rejected invalidReference) {
                throw new ResponseStatusException(HttpStatus.NOT_FOUND);
            }
            TourReference tourReference;
            try {
                tourReference = publicTourReference(publicId, locale);
            } catch (InquiryService.Rejected unavailableTour) {
                throw new ResponseStatusException(HttpStatus.NOT_FOUND);
            }
            Long templateId = tourReference.templateId();
            if (templateId != null) {
                var tour = catalog.detail(templateId, locale)
                        .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
                model.addAttribute("selectedTour", tour);
            }
            var destinationOptions = catalog.destinationOptions(serviceId == null ? templateId : null, locale);
            var form = InquiryForm.emptyDirect(keys.issue(), templateId, serviceId, startDate, endDate, preferredMonth)
                    .withTour(templateId, tourReference.publicId())
                    .withDestination(destinationOptions.prefilledKey());
            model.addAttribute("inquiryForm", form);
            if (templateId != null) {
                renderDirectEstimate(model, form, templateId);
            }
            return renderForm(model, SubmissionKeys.CURRENT_NOTICE_VERSION, form, destinationOptions, locale, request);
        } catch (InquiryService.Rejected rejection) {
            return renderRejection(rejection, model, response);
        }
    }

    @PostMapping(value = "/callback", params = "updateContact")
    String updateContact(Locale locale, Model model, HttpServletRequest request, HttpServletResponse response) {
        response.setHeader("Cache-Control", "no-store");
        String rawKey = request.getParameter("submissionKey");
        UUID serviceId = parseServiceId(request.getParameter("serviceId"));
        Long tourTemplateId = parsePositiveLong(request.getParameter("tourTemplateId"));
        model.addAttribute("serviceId", serviceId);
        model.addAttribute("questionnaireRefresh", "true".equals(request.getParameter("questionnaire")));
        try {
            requireValidServiceId(request.getParameter("serviceId"), serviceId);
            var key = keys.read(rawKey);
            if (key.assisted() && request.getParameter("serviceId") != null) {
                throw new InquiryService.Rejected("inquiry.error.serviceSelection");
            }
            var submittedTour = submittedTourReference(request, key);
            var tourReference = key.assisted() ? submittedTour
                    : resolveInternalTourReference(submittedTour.publicId());
            tourTemplateId = tourReference.templateId();
            var form = formFromRequest(rawKey, tourTemplateId, tourReference.publicId(),
                    key.assisted() ? null : serviceId, request, parseBooleanParam(request.getParameter("consent")), true);
            model.addAttribute("inquiryForm", form);
            model.addAttribute("serviceId", form.serviceId());
            model.addAttribute("callbackPath", callbackPath(form.serviceId(), form));
            if (key.assisted()) {
                model.addAttribute("questionnaireInquiry", true);
            }
            applyContactFeedback(model, form);
            return redisplayForm(model, key, form, locale, request);
        } catch (InquiryService.Rejected rejection) {
            return renderRejectionWithRefresh(rejection, rawKey, serviceId, tourTemplateId, request, model, response);
        }
    }

    @PostMapping(value = "/callback", params = "switchLanguage")
    String switchLanguage(@RequestParam("switchLanguage") String switchLanguage, Locale locale, Model model,
                          HttpServletRequest request, HttpServletResponse response) {
        response.setHeader("Cache-Control", "no-store");
        Locale targetLocale = switchLanguageLocale(switchLanguage, locale);
        if (!targetLocale.equals(locale)) {
            localeResolver.setLocale(request, response, targetLocale);
            LocaleContextHolder.setLocale(targetLocale);
        }
        String rawKey = request.getParameter("submissionKey");
        UUID serviceId = parseServiceId(request.getParameter("serviceId"));
        Long tourTemplateId = parsePositiveLong(request.getParameter("tourTemplateId"));
        model.addAttribute("serviceId", serviceId);
        model.addAttribute("questionnaireRefresh", "true".equals(request.getParameter("questionnaire")));
        try {
            requireValidServiceId(request.getParameter("serviceId"), serviceId);
            var key = keys.read(rawKey);
            if (key.assisted() && request.getParameter("serviceId") != null) {
                throw new InquiryService.Rejected("inquiry.error.serviceSelection");
            }
            var submittedTour = submittedTourReference(request, key);
            var tourReference = key.assisted() ? submittedTour
                    : resolveInternalTourReference(submittedTour.publicId());
            tourTemplateId = tourReference.templateId();
            var form = formFromRequest(rawKey, tourTemplateId, tourReference.publicId(),
                    key.assisted() ? null : serviceId, request, parseBooleanParam(request.getParameter("consent")), true);
            model.addAttribute("inquiryForm", form);
            model.addAttribute("serviceId", form.serviceId());
            model.addAttribute("callbackPath", callbackPath(form.serviceId(), form));
            if (key.assisted()) {
                model.addAttribute("questionnaireInquiry", true);
            }
            return redisplayForm(model, key, form, targetLocale, request);
        } catch (InquiryService.Rejected rejection) {
            return renderRejectionWithRefresh(rejection, rawKey, serviceId, tourTemplateId, request, model, response);
        }
    }

    @PostMapping(value = "/callback", params = "refreshToken")
    String refreshToken(Locale locale, Model model, HttpServletRequest request, HttpServletResponse response) {
        response.setHeader("Cache-Control", "no-store");
        String rawKey = request.getParameter("submissionKey");
        UUID serviceId = parseServiceId(request.getParameter("serviceId"));
        Long tourTemplateId = parsePositiveLong(request.getParameter("tourTemplateId"));
        boolean questionnaireFlag = "true".equals(request.getParameter("questionnaire"));
        model.addAttribute("serviceId", serviceId);
        model.addAttribute("questionnaireRefresh", questionnaireFlag);
        try {
            requireValidServiceId(request.getParameter("serviceId"), serviceId);
            var previous = keys.readSigned(rawKey);
            boolean keepConsent = previous.isPresent()
                    && previous.get().noticeVersion() == SubmissionKeys.CURRENT_NOTICE_VERSION
                    && parseBooleanParam(request.getParameter("consent"));
            if (previous.isPresent() && previous.get().assisted()) {
                if (request.getParameter("serviceId") != null) {
                    throw new InquiryService.Rejected("inquiry.error.serviceSelection");
                }
                var prevKey = previous.get();
                var tourReference = submittedTourReference(request, prevKey);
                var context = assisted.context(request.getSession(false), prevKey, prevKey.tourPublicId());
                String freshKey = keys.issue(prevKey.shortlistRevision(), prevKey.tourPublicId());
                var form = formFromRequest(freshKey, tourReference.templateId(), tourReference.publicId(), null,
                        request, keepConsent, false);
                model.addAttribute("inquiryForm", form);
                model.addAttribute("serviceId", null);
                renderAssisted(model, context);
                Integer partySize = PartySize.parseNew(form.partySize());
                if (context.tour() != null && partySize != null) {
                    try {
                        var preview = assisted.customize(context, form.selectedOptionKeys(), partySize);
                        model.addAttribute("reviewedItinerary", preview.itineraryHtml());
                        model.addAttribute("adjustedEstimate", preview.estimate());
                        model.addAttribute("reviewedChoices", preview.choices());
                    } catch (InquiryService.Rejected invalidOptions) {
                        model.asMap().putIfAbsent("inquiryError", invalidOptions.getMessage());
                    }
                }
                return renderForm(model, SubmissionKeys.CURRENT_NOTICE_VERSION, form, locale, request);
            }
            if (questionnaireFlag) {
                model.addAttribute("questionnaireInquiry", true);
                throw new InquiryService.Rejected("inquiry.error.shortlist");
            }
            if (serviceId != null && (tourTemplateId != null || request.getParameter("tourPublicId") != null)) {
                throw new InquiryService.Rejected("inquiry.error.serviceSelection");
            }
            if (tourTemplateId != null) {
                throw new InquiryService.Rejected("inquiry.error.tour");
            }
            TourReference tourReference;
            try {
                tourReference = resolveInternalTourReference(parseTourPublicId(request.getParameter("tourPublicId")));
            } catch (InquiryService.Rejected invalidTour) {
                throw new InquiryService.Rejected("inquiry.error.tour");
            }
            tourTemplateId = tourReference.templateId();
            if (serviceId != null) {
                model.addAttribute("selectedService", showcase.detail(serviceId, locale)
                        .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND)));
            }
            String freshKey = keys.issue();
            var form = formFromRequest(freshKey, tourTemplateId, tourReference.publicId(), serviceId,
                    request, keepConsent, false);
            model.addAttribute("inquiryForm", form);
            if (tourTemplateId != null) {
                var tour = catalog.detail(tourTemplateId, locale)
                        .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
                model.addAttribute("selectedTour", tour);
                if (PartySize.parseNew(form.partySize()) != null) {
                    renderDirectEstimate(model, form, tourTemplateId);
                }
            }
            return renderForm(model, SubmissionKeys.CURRENT_NOTICE_VERSION, form, locale, request);
        } catch (InquiryService.Rejected rejection) {
            return renderRejection(rejection, model, response);
        }
    }

    @PostMapping(value = "/callback", params = {"!updateContact", "!refreshToken", "!switchLanguage"})
    Object submit(@ModelAttribute InquiryForm inquiryForm, BindingResult binding,
                  @RequestParam(name = "cf-turnstile-response", required = false) String turnstileResponse,
                  Locale locale, Model model, HttpServletRequest request, HttpServletResponse response) {
        response.setHeader("Cache-Control", "no-store");
        UUID serviceId = inquiryForm == null ? submittedServiceId(binding) : inquiryForm.serviceId();
        Long tourTemplateId = inquiryForm == null ? parsePositiveLong(request.getParameter("tourTemplateId"))
                : inquiryForm.tourTemplateId();
        String rawKey = (String) binding.getFieldValue("submissionKey");
        model.addAttribute("serviceId", serviceId);
        model.addAttribute("questionnaireRefresh", "true".equals(request.getParameter("questionnaire")));
        try {
            var key = keys.read(rawKey);
            if (key.assisted() && request.getParameter("serviceId") != null) {
                throw new InquiryService.Rejected("inquiry.error.serviceSelection");
            }
            TourReference tourReference;
            try {
                tourReference = submittedTourReference(request, key, false);
            } catch (InquiryService.Rejected invalidTour) {
                binding.rejectValue("tourPublicId", invalidTour.getMessage());
                tourReference = new TourReference(null, null);
            }
            tourTemplateId = tourReference.templateId();
            model.addAttribute("callbackPath", callbackPath(serviceId, inquiryForm));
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
                var confirmation = service.submit(inquiryForm.withTour(tourTemplateId, tourReference.publicId()), turnstileResponse, locale,
                        () -> request.getSession(false));
                var redirect = new RedirectView("/callback/confirmation/" + confirmation.submissionUuid(), true);
                redirect.setStatusCode(HttpStatus.SEE_OTHER);
                redirect.setExposeModelAttributes(false);
                return redirect;
            } catch (AssistedInquiry.ReviewRequired review) {
                renderAssisted(model, review.context);
                model.addAttribute("reviewedItinerary", review.itineraryHtml);
                model.addAttribute("adjustedEstimate", review.snapshot.adjustedEstimate());
                model.addAttribute("reviewedChoices", review.snapshot.choices());
                model.addAttribute("itineraryReview", review.token);
                return renderForm(model, noticeVersion, inquiryForm, locale, request);
            } catch (InquiryService.Rejected rejection) {
                String view = renderRejectionWithRefresh(rejection, rawKey, serviceId, tourTemplateId,
                        request, model, response);
                String field = switch (rejection.getMessage()) {
                    case "inquiry.error.destination", "inquiry.destination.invalid",
                         "inquiry.destination.unavailable" -> "destination";
                    case "inquiry.error.name" -> "travelerName";
                    case "inquiry.error.partySize" -> "partySize";
                    case "inquiry.error.method" -> "contactMethod";
                    case "inquiry.error.telegramSubtype" -> "telegramSubtype";
                    case "inquiry.error.consent" -> "consent";
                    default -> null;
                };
                if (field != null) {
                    binding.rejectValue(field, rejection.getMessage());
                    model.asMap().remove("inquiryError");
                }
                if ("inquiry.error.service".equals(rejection.getMessage())) {
                    return renderForm(model, noticeVersion, inquiryForm, locale, request);
                }
                return "inquiry-form".equals(view) ? redisplayForm(model, key, inquiryForm, locale, request) : view;
            }
        } catch (InquiryService.Rejected rejection) {
            return renderRejectionWithRefresh(rejection, rawKey, serviceId, tourTemplateId, request, model, response);
        }
    }

    private String redisplayForm(Model model, SubmissionKeys.Key key, InquiryForm form, Locale locale,
                                 HttpServletRequest request) {
        if (key.assisted()) {
            var context = assisted.context(request.getSession(false), key, key.tourPublicId());
            renderAssisted(model, context);
            Integer partySize = form == null ? null : PartySize.parseNew(form.partySize());
            if (context.tour() != null && partySize != null
                    && !"inquiry.error.options".equals(model.getAttribute("inquiryError"))) {
                try {
                    var preview = assisted.customize(context, form.selectedOptionKeys(), partySize);
                    model.addAttribute("reviewedItinerary", preview.itineraryHtml());
                    model.addAttribute("adjustedEstimate", preview.estimate());
                    model.addAttribute("reviewedChoices", preview.choices());
                    model.addAttribute("itineraryReview", form.itineraryReview());
                } catch (InquiryService.Rejected invalidOptions) {
                    model.asMap().putIfAbsent("inquiryError", invalidOptions.getMessage());
                }
            }
        } else if (form != null && form.serviceId() == null) {
            Long templateId = form.tourTemplateId();
            if (templateId == null && form.tourPublicId() != null) {
                templateId = catalog.publicTour(form.tourPublicId(), locale)
                        .map(CatalogService.PublicTour::templateId).orElse(null);
            }
            if (templateId != null) {
                long resolvedTemplateId = templateId;
                catalog.detail(resolvedTemplateId, locale).ifPresent(tour -> {
                    model.addAttribute("selectedTour", tour);
                    if (PartySize.parseNew(form.partySize()) != null) {
                        renderDirectEstimate(model, form, resolvedTemplateId);
                    }
                });
            }
        }
        if (model.getAttribute("serviceId") instanceof UUID id
                && (form == null || (form.tourTemplateId() == null && form.tourPublicId() == null))) {
            showcase.detail(id, locale).ifPresent(detail -> model.addAttribute("selectedService", detail));
        }
        return renderForm(model, key.noticeVersion(), form, locale, request);
    }

    private String renderForm(Model model, int noticeVersion, InquiryForm form, Locale locale,
                              HttpServletRequest request) {
        return renderForm(model, noticeVersion, form, null, locale, request);
    }

    private String renderForm(Model model, int noticeVersion, InquiryForm form,
                              CatalogService.DestinationOptions preloadedDestinations,
                              Locale locale, HttpServletRequest request) {
        ContactMethod selectedMethod = form != null
                ? (form.contactMethod() != null && form.contactMethod().isFormOption() ? form.contactMethod() : null)
                : parseSelectableContactMethod(request.getParameter("contactMethod"));
        String selectedSubtype = selectedMethod == ContactMethod.TELEGRAM
                ? parseTelegramSubtype(form != null ? form.telegramSubtype() : request.getParameter("telegramSubtype"))
                : null;
        Long destinationTourId = form != null && form.serviceId() == null
                ? (form.tourTemplateId() != null && form.tourTemplateId() > 0
                ? form.tourTemplateId()
                : form.tourPublicId() == null ? null : catalog.publicTour(form.tourPublicId(), locale)
                .map(CatalogService.PublicTour::templateId).orElse(null))
                : null;
        var destinationOptions = preloadedDestinations != null
                ? preloadedDestinations
                : catalog.destinationOptions(destinationTourId, locale);
        model.addAttribute("destinationOptions", destinationOptions);
        model.addAttribute("languagePath", model.containsAttribute("questionnaireInquiry")
                ? "/questionnaire/results" : callbackPath((UUID) model.getAttribute("serviceId"), form));
        model.addAttribute("languagePostForm", "inquiry-form");
        model.addAttribute("languagePostPath", "/callback");
        model.addAttribute("siteKey", siteKey);
        model.addAttribute("turnstileAction", Turnstile.ACTION);
        model.addAttribute("contactMethods", ContactMethod.formOptions());
        model.addAttribute("selectedContactMethod", selectedMethod);
        model.addAttribute("selectedTelegramSubtype", selectedSubtype);
        model.addAttribute("noticeMessage", "inquiry.consent.v" + noticeVersion);
        return "inquiry-form";
    }

    private String renderRejectionWithRefresh(InquiryService.Rejected rejection, String rawKey, UUID serviceId,
                                              Long tourTemplateId, HttpServletRequest request,
                                              Model model, HttpServletResponse response) {
        if ("inquiry.error.refresh".equals(rejection.getMessage())) {
            try {
                var refreshState = buildRefreshState(rawKey, serviceId, tourTemplateId, request);
                if (refreshState.assisted()) {
                    model.addAttribute("questionnaireInquiry", true);
                }
                model.addAttribute("refreshState", refreshState);
            } catch (InquiryService.Rejected unavailable) {
                return renderRejection(unavailable, model, response);
            }
        }
        return renderRejection(rejection, model, response);
    }

    private void applyContactFeedback(Model model, InquiryForm form) {
        ContactMethod method = form.contactMethod();
        if (method == null || !method.isFormOption()) {
            return;
        }
        switch (method) {
            case EMAIL -> {
                model.addAttribute("contactFocus", "email");
                model.addAttribute("contactAnnouncementKey", "inquiry.contact.EMAIL");
            }
            case WHATSAPP -> {
                model.addAttribute("contactFocus", "whatsapp");
                model.addAttribute("contactAnnouncementKey", "inquiry.contact.WHATSAPP");
            }
            case PHONE -> {
                model.addAttribute("contactFocus", "phone");
                model.addAttribute("contactAnnouncementKey", "inquiry.contact.PHONE");
            }
            case TELEGRAM -> {
                String subtype = parseTelegramSubtype(form.telegramSubtype());
                if (InquiryForm.TELEGRAM_USERNAME.equals(subtype)) {
                    model.addAttribute("contactFocus", "telegram");
                    model.addAttribute("contactAnnouncementKey", "inquiry.contact.username");
                } else if (InquiryForm.TELEGRAM_PHONE.equals(subtype)) {
                    model.addAttribute("contactFocus", "telegramPhone");
                    model.addAttribute("contactAnnouncementKey", "inquiry.contact.telegramPhone");
                } else {
                    model.addAttribute("contactFocus", "telegramSubtype-USERNAME");
                    model.addAttribute("contactAnnouncementKey", "inquiry.contact.subtype");
                }
            }
            case TELEGRAM_PHONE -> {
            }
        }
    }

    private RefreshState buildRefreshState(String rawKey, UUID serviceId, Long tourTemplateId,
                                           HttpServletRequest request) {
        var previous = keys.readSigned(rawKey);
        boolean assistedFlow = previous.isPresent() && previous.get().assisted();
        UUID tourPublicId;
        try {
            tourPublicId = parseTourPublicId(request.getParameter("tourPublicId"));
        } catch (InquiryService.Rejected invalidTour) {
            tourPublicId = null;
        }
        if (assistedFlow) {
            tourPublicId = previous.get().tourPublicId();
        }
        boolean keepConsent = previous.isPresent()
                && previous.get().noticeVersion() == SubmissionKeys.CURRENT_NOTICE_VERSION
                && parseBooleanParam(request.getParameter("consent"));
        ContactMethod method = parseSelectableContactMethod(request.getParameter("contactMethod"));
        String subtype = method == ContactMethod.TELEGRAM
                ? parseTelegramSubtype(request.getParameter("telegramSubtype")) : null;
        String email = method == ContactMethod.EMAIL ? request.getParameter("email") : null;
        String telegram = method == ContactMethod.TELEGRAM
                && (subtype == null || InquiryForm.TELEGRAM_USERNAME.equals(subtype))
                ? request.getParameter("telegram") : null;
        String telegramPhone = method == ContactMethod.TELEGRAM && InquiryForm.TELEGRAM_PHONE.equals(subtype)
                ? request.getParameter("telegramPhone") : null;
        String whatsapp = method == ContactMethod.WHATSAPP ? request.getParameter("whatsapp") : null;
        String phone = method == ContactMethod.PHONE ? request.getParameter("phone") : null;
        List<String> optionKeys = assistedFlow ? nonEmptyParams(request.getParameterValues("optionKeys")) : List.of();
        return new RefreshState(
                previous.isPresent() ? rawKey : null,
                InquiryForm.recognizedDestination(request.getParameter("destination")),
                request.getParameter("travelerName"),
                request.getParameter("partySize"),
                request.getParameter("startDate"),
                request.getParameter("endDate"),
                request.getParameter("preferredMonth"),
                method == null ? null : method.name(),
                subtype,
                email,
                telegram,
                telegramPhone,
                whatsapp,
                phone,
                keepConsent,
                tourPublicId,
                assistedFlow ? null : serviceId,
                optionKeys,
                assistedFlow
        );
    }

    record RefreshState(
            String submissionKey,
            String destination,
            String travelerName,
            String partySize,
            String startDate,
            String endDate,
            String preferredMonth,
            String contactMethod,
            String telegramSubtype,
            String email,
            String telegram,
            String telegramPhone,
            String whatsapp,
            String phone,
            boolean consent,
            UUID tourPublicId,
            UUID serviceId,
            List<String> optionKeys,
            boolean assisted
    ) {
    }

    private record TourReference(Long templateId, UUID publicId) {
    }
}
