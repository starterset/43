package am.mghon._43.showcase;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.server.ResponseStatusException;

import java.util.Locale;
import java.util.regex.Pattern;

@Controller
@RequestMapping("/services")
class ServiceShowcaseController {
    private static final Pattern PARAGRAPH_BREAK = Pattern.compile("\\r?\\n(?:[ \\t]*\\r?\\n)+");

    private final ServiceShowcaseService showcase;

    ServiceShowcaseController(ServiceShowcaseService showcase) {
        this.showcase = showcase;
    }

    @GetMapping
    String list(Locale locale, Model model) {
        model.addAttribute("services", showcase.list(locale));
        return "services";
    }

    @GetMapping("/{id}")
    String detail(@PathVariable long id, Locale locale, Model model) {
        var service = showcase.detail(id, locale)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
        model.addAttribute("service", service);
        model.addAttribute("paragraphs", PARAGRAPH_BREAK.split(service.description().strip()));
        return "service-detail";
    }
}
