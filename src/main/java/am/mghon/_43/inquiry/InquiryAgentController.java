package am.mghon._43.inquiry;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.server.ResponseStatusException;

@Controller
class InquiryAgentController {
    static final String DETAIL_PATH = "/staff/agent/inquiries/";
    private final InquiryService service;

    InquiryAgentController(InquiryService service) {
        this.service = service;
    }

    @GetMapping(DETAIL_PATH + "{id}")
    String detail(@PathVariable long id, Model model) {
        var inquiry = service.detail(id).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
        model.addAttribute("inquiry", inquiry);
        return "inquiry-detail";
    }
}
