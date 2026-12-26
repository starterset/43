package am.mghon._43.inquiry;

import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.servlet.ModelAndView;
import org.springframework.web.servlet.view.RedirectView;

import java.security.Principal;
import java.util.UUID;

@Controller
class InquiryAgentController {
    private static final String QUEUE_PATH = "/staff/agent/inquiries";
    static final String DETAIL_PATH = QUEUE_PATH + "/";
    private final InquiryHandlingService service;

    InquiryAgentController(InquiryHandlingService service) {
        this.service = service;
    }

    @GetMapping(QUEUE_PATH)
    String queue(Principal principal, Model model) {
        model.addAttribute("inquiries", service.queue(principal.getName()));
        return "inquiry-queue";
    }

    @GetMapping(DETAIL_PATH + "{publicId}")
    String detail(@PathVariable UUID publicId, Principal principal, Model model) {
        var detail = service.detail(publicId, principal.getName());
        model.addAttribute("inquiry", detail.inquiry());
        model.addAttribute("workflow", detail);
        return "inquiry-detail";
    }

    @PostMapping(DETAIL_PATH + "{publicId}/claim")
    ModelAndView claim(@PathVariable UUID publicId, Principal principal, Model model,
                       @RequestHeader(name = "HX-Request", defaultValue = "false") boolean htmx,
                       HttpServletResponse response) {
        return actionResult(publicId, principal, service.claim(publicId, principal.getName()), htmx, model, response);
    }

    @PostMapping(DETAIL_PATH + "{publicId}/transition")
    ModelAndView transition(@PathVariable UUID publicId, @Valid TransitionForm form, BindingResult errors,
                            Principal principal, Model model,
                            @RequestHeader(name = "HX-Request", defaultValue = "false") boolean htmx,
                            HttpServletResponse response) {
        if (errors.hasErrors()) {
            if (!htmx && errors.getFieldValue("from") == null && errors.getFieldValue("to") == null) {
                return new ModelAndView("error", HttpStatus.BAD_REQUEST)
                        .addObject("status", HttpStatus.BAD_REQUEST.value());
            }
            return redisplay(publicId, principal, htmx, model, response, HttpStatus.BAD_REQUEST)
                    .addObject("workflowInvalid", true);
        }
        return actionResult(publicId, principal, service.transition(publicId, principal.getName(), form.from(), form.to()),
                htmx, model, response);
    }

    private ModelAndView actionResult(UUID publicId, Principal principal, InquiryHandlingService.Result result,
                                      boolean htmx, Model model, HttpServletResponse response) {
        return switch (result) {
            case SUCCESS -> {
                var redirect = new RedirectView(DETAIL_PATH + publicId, true);
                redirect.setStatusCode(HttpStatus.SEE_OTHER);
                redirect.setExposeModelAttributes(false);
                yield new ModelAndView(redirect);
            }
            case CONFLICT -> redisplay(publicId, principal, htmx, model, response, HttpStatus.CONFLICT)
                    .addObject("workflowConflict", true);
            case MISSING, FORBIDDEN -> throw new InquiryHandlingService.Rejected(result);
        };
    }

    private ModelAndView redisplay(UUID publicId, Principal principal, boolean htmx, Model model,
                                   HttpServletResponse response, HttpStatus status) {
        detail(publicId, principal, model);
        response.addHeader("Vary", "HX-Request");
        return new ModelAndView(htmx ? "inquiry-detail :: detail" : "inquiry-detail", model.asMap(), status);
    }

    @ExceptionHandler(InquiryHandlingService.Rejected.class)
    ModelAndView rejected(InquiryHandlingService.Rejected rejection, Principal principal) {
        HttpStatus status = rejection.result == InquiryHandlingService.Result.MISSING
                ? HttpStatus.NOT_FOUND : HttpStatus.FORBIDDEN;
        return new ModelAndView("error", status)
                .addObject("status", status.value())
                .addObject("staffAccountName", principal == null ? null : principal.getName());
    }

    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    ModelAndView missingReference(MethodArgumentTypeMismatchException failure) {
        if (!"publicId".equals(failure.getName())) {
            throw failure;
        }
        return new ModelAndView("error", HttpStatus.NOT_FOUND)
                .addObject("status", HttpStatus.NOT_FOUND.value());
    }

    record TransitionForm(@NotNull InquiryStatus from, @NotNull InquiryStatus to) {
    }
}
