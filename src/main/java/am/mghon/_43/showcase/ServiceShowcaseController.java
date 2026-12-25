package am.mghon._43.showcase;

import am.mghon._43.media.InlineImageService;
import am.mghon._43.media.MediaService;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.server.ResponseStatusException;

import java.util.Locale;
import java.util.UUID;

@Controller
@RequestMapping("/services")
class ServiceShowcaseController {
    private final ServiceShowcaseService showcase;
    private final InlineImageService inlineImages;
    private final MediaService media;

    ServiceShowcaseController(ServiceShowcaseService showcase, InlineImageService inlineImages,
                              MediaService media) {
        this.showcase = showcase;
        this.inlineImages = inlineImages;
        this.media = media;
    }

    @GetMapping
    String list(Locale locale, Model model) {
        model.addAttribute("services", showcase.list(locale));
        return "services";
    }

    @GetMapping("/{id}")
    String detail(@PathVariable String id, Locale locale, Model model) {
        UUID publicId;
        try {
            publicId = UUID.fromString(id);
        } catch (IllegalArgumentException invalid) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        }
        if (!publicId.toString().equalsIgnoreCase(id)) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        }
        var service = showcase.detail(publicId, locale)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
        media.serviceCover(service.templateId()).ifPresent(cover -> {
            model.addAttribute("cover", cover);
            model.addAttribute("coverAlt", media.altText(cover.imageId(), service.language()));
            model.addAttribute("coverCaption", media.coverCaption(cover.imageId(), service.language()));
        });
        model.addAttribute("service", new ServiceShowcaseService.ServiceDetail(service.publicId(), service.templateId(),
                service.language(), service.title(),
                inlineImages.renderServiceDescription(service.templateId(), service.language(), service.description()),
                service.callToAction()));
        return "service-detail";
    }
}
