package am.mghon._43.catalog;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDate;
import java.time.YearMonth;
import java.time.format.DateTimeParseException;
import java.util.Locale;

@Controller
@RequestMapping("/tours")
public class CatalogController {
    private final CatalogService catalog;
    private final CatalogPricing pricing;

    public CatalogController(CatalogService catalog, CatalogPricing pricing) {
        this.catalog = catalog;
        this.pricing = pricing;
    }

    @GetMapping
    String list(Locale locale, Model model) {
        model.addAttribute("tours", catalog.list(locale));
        return "catalog";
    }

    @GetMapping("/{id}")
    String detail(@PathVariable long id, Locale locale, Model model,
                  @RequestParam(defaultValue = "") String date, @RequestParam(defaultValue = "") String month) {
        var tour = catalog.detail(id, locale)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
        model.addAttribute("tour", tour);
        model.addAttribute("panel", panel(id, date, month));
        return "tour-detail";
    }

    @GetMapping("/{id}/price")
    String price(@PathVariable long id, Locale locale, Model model,
                 @RequestParam(defaultValue = "") String date, @RequestParam(defaultValue = "") String month) {
        if (!catalog.isPublished(id, locale)) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        }
        model.addAttribute("panel", panel(id, date, month));
        return "tour-price :: panel";
    }

    private PricePanel panel(long id, String date, String month) {
        try {
            if (date.matches("[0-9]{4}-[0-9]{2}-[0-9]{2}") && month.isEmpty()) {
                var departure = LocalDate.parse(date);
                return new PricePanel(id, departure, null, pricing.resolveForDate(id, departure), false);
            }
            if (date.isEmpty() && month.matches("[0-9]{4}-[0-9]{2}")) {
                var preferred = YearMonth.parse(month);
                return new PricePanel(id, null, preferred, pricing.resolveForMonth(id, preferred), false);
            }
        } catch (DateTimeParseException ignored) {
            // Unusable selections are shown with the same localized guidance as conflicting inputs.
        }
        return new PricePanel(id, null, null, null, !date.isEmpty() || !month.isEmpty());
    }

    public record PricePanel(long id, LocalDate date, YearMonth month, CatalogPricing.Result result,
                             boolean invalid) {
        public Long amount() {
            return result instanceof CatalogPricing.Price price ? price.amd() : null;
        }

        public boolean requestQuote() {
            return result == CatalogPricing.RequestQuote.INSTANCE;
        }
    }
}
