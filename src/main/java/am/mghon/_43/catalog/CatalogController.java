package am.mghon._43.catalog;

import am.mghon._43.media.InlineImageService;
import am.mghon._43.media.MediaService;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.server.ResponseStatusException;

import java.time.Duration;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.format.DateTimeParseException;
import java.util.Locale;

@Controller
@RequestMapping("/tours")
public class CatalogController {
    private final CatalogService catalog;
    private final CatalogPricing pricing;
    private final InlineImageService inlineImages;
    private final MediaService media;

    public CatalogController(CatalogService catalog, CatalogPricing pricing, InlineImageService inlineImages,
                             MediaService media) {
        this.catalog = catalog;
        this.pricing = pricing;
        this.inlineImages = inlineImages;
        this.media = media;
    }

    private static ResponseEntity<byte[]> cover(DestinationCover cover) {
        return ResponseEntity.ok()
                .cacheControl(CacheControl.maxAge(Duration.ofHours(1)).cachePublic())
                .contentType(MediaType.parseMediaType(cover.contentType()))
                .body(cover.bytes());
    }

    private static ResponseStatusException notFound() {
        return new ResponseStatusException(HttpStatus.NOT_FOUND);
    }

    @GetMapping
    String regions(Locale locale, Model model) {
        model.addAttribute("tiles", catalog.regions(locale));
        model.addAttribute("path", "/tours");
        return "catalog";
    }

    @GetMapping("/all")
    String all(Locale locale, Model model) {
        model.addAttribute("tours", catalog.list(locale));
        model.addAttribute("path", "/tours/all");
        return "catalog";
    }

    @GetMapping("/regions/{regionId}")
    String region(@PathVariable long regionId, Locale locale, Model model) {
        var region = catalog.region(regionId, locale).orElseThrow(CatalogController::notFound);
        model.addAttribute("regionId", regionId);
        model.addAttribute("regionName", region.name());
        model.addAttribute("tiles", region.countries());
        model.addAttribute("path", "/tours/regions/" + regionId);
        return "catalog";
    }

    @GetMapping("/regions/{regionId}/countries/{countryId}")
    String country(@PathVariable long regionId, @PathVariable long countryId, Locale locale, Model model) {
        var country = catalog.country(regionId, countryId, locale).orElseThrow(CatalogController::notFound);
        model.addAttribute("regionId", regionId);
        model.addAttribute("regionName", country.regionName());
        model.addAttribute("countryName", country.name());
        model.addAttribute("tours", country.tours());
        model.addAttribute("path", "/tours/regions/" + regionId + "/countries/" + countryId);
        return "catalog";
    }

    @GetMapping("/regions/{regionId}/cover")
    ResponseEntity<byte[]> regionCover(@PathVariable long regionId) {
        return cover(catalog.regionCover(regionId).orElseThrow(CatalogController::notFound));
    }

    @GetMapping("/regions/{regionId}/countries/{countryId}/cover")
    ResponseEntity<byte[]> countryCover(@PathVariable long regionId, @PathVariable long countryId) {
        return cover(catalog.countryCover(regionId, countryId).orElseThrow(CatalogController::notFound));
    }

    @GetMapping("/{id}")
    String detail(@PathVariable long id, Locale locale, Model model,
                  @RequestParam(defaultValue = "") String date, @RequestParam(defaultValue = "") String month) {
        var tour = catalog.detail(id, locale)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
        var language = TourLanguage.fromLocale(locale);
        var galleryCover = media.tourCover(id);
        model.addAttribute("galleryCover", galleryCover.orElse(null));
        galleryCover.ifPresent(cover -> {
            model.addAttribute("galleryCoverAlt", media.altText(cover.imageId(), language));
            model.addAttribute("galleryCoverCaption", media.coverCaption(cover.imageId(), language));
        });
        model.addAttribute("tour", new CatalogService.TourDetail(tour.id(), tour.title(), tour.summary(),
                tour.whomItSuits(), tour.pace(),
                inlineImages.renderTourField(id, language, tour.signatureExperience()),
                inlineImages.renderTourField(id, language, tour.itinerary()), tour.tags(), tour.suitableMonths(),
                tour.cover()));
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
