package am.mghon._43.catalog;

import am.mghon._43.media.CoverResolver;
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
import java.time.Month;
import java.time.YearMonth;
import java.time.format.DateTimeParseException;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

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

    private static UUID destinationReference(String reference) {
        try {
            return UUID.fromString(reference);
        } catch (IllegalArgumentException invalidReference) {
            throw notFound();
        }
    }

    private static UUID tourReference(String reference) {
        UUID publicId;
        try {
            publicId = UUID.fromString(reference);
        } catch (IllegalArgumentException invalidReference) {
            throw notFound();
        }
        if (!publicId.toString().equalsIgnoreCase(reference)) {
            throw notFound();
        }
        return publicId;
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

    @GetMapping("/regions/{regionReference}")
    String region(@PathVariable String regionReference, Locale locale, Model model) {
        UUID regionPublicId = destinationReference(regionReference);
        var region = catalog.region(regionPublicId, locale).orElseThrow(CatalogController::notFound);
        model.addAttribute("regionId", regionPublicId);
        model.addAttribute("regionName", region.name());
        model.addAttribute("tiles", region.countries());
        model.addAttribute("path", "/tours/regions/" + regionPublicId);
        return "catalog";
    }

    @GetMapping("/regions/{regionReference}/countries/{countryReference}")
    String country(@PathVariable String regionReference, @PathVariable String countryReference,
                   Locale locale, Model model) {
        UUID regionPublicId = destinationReference(regionReference);
        UUID countryPublicId = destinationReference(countryReference);
        var country = catalog.country(regionPublicId, countryPublicId, locale)
                .orElseThrow(CatalogController::notFound);
        model.addAttribute("regionId", regionPublicId);
        model.addAttribute("regionName", country.regionName());
        model.addAttribute("countryName", country.name());
        model.addAttribute("tours", country.tours());
        model.addAttribute("path", "/tours/regions/" + regionPublicId + "/countries/" + countryPublicId);
        return "catalog";
    }

    @GetMapping("/regions/{regionReference}/cover")
    ResponseEntity<byte[]> regionCover(@PathVariable String regionReference) {
        return cover(catalog.regionCover(destinationReference(regionReference))
                .orElseThrow(CatalogController::notFound));
    }

    @GetMapping("/regions/{regionReference}/countries/{countryReference}/cover")
    ResponseEntity<byte[]> countryCover(@PathVariable String regionReference,
                                        @PathVariable String countryReference) {
        UUID regionPublicId = destinationReference(regionReference);
        UUID countryPublicId = destinationReference(countryReference);
        return cover(catalog.countryCover(regionPublicId, countryPublicId)
                .orElseThrow(CatalogController::notFound));
    }

    @GetMapping("/{reference}")
    String detail(@PathVariable String reference, Locale locale, Model model,
                  @RequestParam(defaultValue = "") String date, @RequestParam(defaultValue = "") String month) {
        UUID publicId = tourReference(reference);
        var tour = catalog.detail(publicId, locale).orElseThrow(CatalogController::notFound);
        long id = tour.id();
        var language = TourLanguage.fromLocale(locale);
        var galleryCover = media.tourCover(id);
        model.addAttribute("galleryCover", galleryCover.orElse(null));
        galleryCover.ifPresent(cover -> {
            model.addAttribute("galleryCoverAlt", media.altText(cover.imageId(), language));
            model.addAttribute("galleryCoverCaption", media.coverCaption(cover.imageId(), language));
        });
        model.addAttribute("tour", new TourView(tour.publicId(), tour.title(), tour.summary(), tour.whomItSuits(),
                tour.pace(), inlineImages.renderTourField(id, language, tour.signatureExperience()),
                inlineImages.renderTourField(id, language, tour.itinerary()), tour.tags(), tour.suitableMonths(),
                tour.cover()));
        model.addAttribute("panel", panel(id, publicId, date, month));
        return "tour-detail";
    }

    @GetMapping("/{reference}/price")
    String price(@PathVariable String reference, Locale locale, Model model,
                 @RequestParam(defaultValue = "") String date, @RequestParam(defaultValue = "") String month) {
        UUID publicId = tourReference(reference);
        var tour = catalog.publicTour(publicId, locale).orElseThrow(CatalogController::notFound);
        model.addAttribute("panel", panel(tour.templateId(), publicId, date, month));
        return "tour-price :: panel";
    }

    private PricePanel panel(long id, UUID publicId, String date, String month) {
        try {
            if (date.matches("[0-9]{4}-[0-9]{2}-[0-9]{2}") && month.isEmpty()) {
                var departure = LocalDate.parse(date);
                return new PricePanel(publicId, departure, null, pricing.resolveForDate(id, departure), false);
            }
            if (date.isEmpty() && month.matches("[0-9]{4}-[0-9]{2}")) {
                var preferred = YearMonth.parse(month);
                return new PricePanel(publicId, null, preferred, pricing.resolveForMonth(id, preferred), false);
            }
        } catch (DateTimeParseException ignored) {
            // Unusable selections are shown with the same localized guidance as conflicting inputs.
        }
        return new PricePanel(publicId, null, null, null, !date.isEmpty() || !month.isEmpty());
    }

    public record PricePanel(UUID publicId, LocalDate date, YearMonth month, CatalogPricing.Result result,
                             boolean invalid) {
        public Long amount() {
            return result instanceof CatalogPricing.Price price ? price.amd() : null;
        }

        public boolean requestQuote() {
            return result == CatalogPricing.RequestQuote.INSTANCE;
        }
    }

    private record TourView(UUID publicId, String title, String summary, String whomItSuits, TourPace pace,
                            String signatureExperience, String itinerary, List<String> tags,
                            List<Month> suitableMonths, CoverResolver.ResolvedCover cover) {
    }
}
