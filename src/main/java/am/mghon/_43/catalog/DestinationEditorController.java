package am.mghon._43.catalog;

import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import jakarta.validation.groups.Default;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.validation.BindingResult;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.WebDataBinder;
import org.springframework.web.bind.annotation.*;

import java.util.Locale;

import static am.mghon._43.catalog.CatalogEditException.Code.NOT_FOUND;
import static am.mghon._43.catalog.CatalogEditException.Code.STALE_EDIT;
import static am.mghon._43.catalog.DestinationEditorForms.*;

@Controller
@RequestMapping("/staff/editor")
class DestinationEditorController {
    private static final String DESTINATIONS = "/staff/editor/destinations";
    private final DestinationEditorService editor;

    DestinationEditorController(DestinationEditorService editor) {
        this.editor = editor;
    }

    private static void showError(CatalogEditException error, Model model, HttpServletResponse response) {
        if (error.code() == NOT_FOUND) {
            throw error;
        }
        if (error.code() == STALE_EDIT) {
            response.setStatus(HttpServletResponse.SC_CONFLICT);
            model.addAttribute("domainError", "editor.error.STALE_EDIT");
        } else {
            model.addAttribute("domainError", "editor.destination.invalidCountry");
        }
    }

    private static String editPath(long regionId, Long countryId) {
        return countryId == null ? regionPath(regionId) : countryPath(regionId, countryId);
    }

    private static String regionPath(long regionId) {
        return DESTINATIONS + "/" + regionId;
    }

    private static String countryPath(long regionId, Object countryId) {
        return regionPath(regionId) + "/countries/" + countryId;
    }

    private static String assignmentPath(long tourId) {
        return "/staff/editor/tours/" + tourId + "/countries";
    }

    private static TourLanguage language(Locale locale) {
        return TourLanguage.valueOf(locale.getLanguage().toUpperCase(Locale.ROOT));
    }

    @InitBinder
    void configureBinding(WebDataBinder binder) {
        binder.setDeclarativeBinding(true);
    }

    @GetMapping("/destinations")
    String index(Locale locale, Model model) {
        model.addAttribute("regions", editor.regions());
        model.addAttribute("language", language(locale));
        model.addAttribute("path", DESTINATIONS);
        return "editor/destinations";
    }

    @GetMapping({"/destinations/new", "/destinations/{regionId}/countries/new"})
    String newDestination(@PathVariable(required = false) Long regionId, Locale locale, Model model) {
        model.addAttribute("form", new DestinationForm(null, null, null, 0, null, false, null));
        return creationPage(regionId, locale, model);
    }

    @PostMapping({"/destinations/new", "/destinations/{regionId}/countries/new"})
    String create(@PathVariable(required = false) Long regionId, @Valid @ModelAttribute("form") DestinationForm form,
                  BindingResult binding, Locale locale, Model model) {
        if (!binding.hasErrors()) {
            try {
                var cover = DestinationCoverUpload.read(form.cover());
                return "redirect:" + (regionId == null
                        ? regionPath(editor.createRegion(form, cover))
                        : countryPath(regionId, editor.createCountry(regionId, form, cover)));
            } catch (DestinationCoverUpload.InvalidCover error) {
                binding.rejectValue("cover", error.messageKey());
            }
        }
        return creationPage(regionId, locale, model);
    }

    @GetMapping({"/destinations/{regionId}", "/destinations/{regionId}/countries/{countryId}"})
    String edit(@PathVariable long regionId, @PathVariable(required = false) Long countryId,
                Locale locale, Model model) {
        var state = state(regionId, countryId);
        var names = state.names();
        model.addAttribute("form", new DestinationForm(names.hy(), names.en(), names.ru(), state.displayOrder(),
                null, false, state.token()));
        return editPage(regionId, countryId, state, locale, model);
    }

    @PostMapping({"/destinations/{regionId}", "/destinations/{regionId}/countries/{countryId}"})
    String update(@PathVariable long regionId, @PathVariable(required = false) Long countryId,
                  @Validated({Default.class, Edit.class}) @ModelAttribute("form") DestinationForm form,
                  BindingResult binding, Locale locale, Model model, HttpServletResponse response) {
        if (!binding.hasErrors()) {
            try {
                var cover = DestinationCoverUpload.read(form.cover());
                if (countryId == null) {
                    editor.updateRegion(regionId, form, cover);
                } else {
                    editor.updateCountry(regionId, countryId, form, cover);
                }
                return "redirect:" + editPath(regionId, countryId);
            } catch (DestinationCoverUpload.InvalidCover error) {
                binding.rejectValue("cover", error.messageKey());
            } catch (CatalogEditException error) {
                showError(error, model, response);
                model.addAttribute("reselectCover", form.cover() != null && !form.cover().isEmpty());
            }
        }
        return editPage(regionId, countryId, state(regionId, countryId), locale, model);
    }

    @GetMapping("/tours/{tourId}/countries")
    String assignment(@PathVariable long tourId, Locale locale, Model model) {
        model.addAttribute("form", editor.assignment(tourId));
        return assignmentPage(tourId, locale, model);
    }

    @PostMapping("/tours/{tourId}/countries")
    String assign(@PathVariable long tourId, @Valid @ModelAttribute("form") AssignmentForm form,
                  BindingResult binding, Locale locale, Model model, HttpServletResponse response) {
        if (!binding.hasErrors()) {
            try {
                editor.assign(tourId, form);
                return "redirect:" + assignmentPath(tourId);
            } catch (CatalogEditException error) {
                showError(error, model, response);
            }
        }
        return assignmentPage(tourId, locale, model);
    }

    @ExceptionHandler(CatalogEditException.class)
    String missing(HttpServletResponse response, Model model) {
        response.setStatus(HttpServletResponse.SC_NOT_FOUND);
        model.addAttribute("domainError", "editor.error.NOT_FOUND");
        model.addAttribute("path", DESTINATIONS);
        return "editor/destinations";
    }

    private String creationPage(Long regionId, Locale locale, Model model) {
        model.addAttribute("path", regionId == null ? DESTINATIONS + "/new" : countryPath(regionId, "new"));
        model.addAttribute("titleKey", regionId == null ? "editor.destination.newRegion" : "editor.destination.newCountry");
        if (regionId != null) {
            model.addAttribute("parentPath", regionPath(regionId));
            model.addAttribute("parentName", editor.region(regionId).names().in(language(locale)));
        }
        return "editor/destination";
    }

    private String editPage(long regionId, Long countryId, DestinationEditorService.State state,
                            Locale locale, Model model) {
        model.addAttribute("path", editPath(regionId, countryId));
        model.addAttribute("editing", true);
        model.addAttribute("hasCover", state.cover() != null);
        model.addAttribute("titleKey", countryId == null ? "editor.destination.editRegion" : "editor.destination.editCountry");
        var language = language(locale);
        model.addAttribute("language", language);
        if (countryId == null) {
            model.addAttribute("regionId", regionId);
            model.addAttribute("countries", editor.countries(regionId));
        } else {
            model.addAttribute("parentPath", regionPath(regionId));
            model.addAttribute("parentName", editor.region(regionId).names().in(language));
        }
        return "editor/destination";
    }

    private String assignmentPage(long tourId, Locale locale, Model model) {
        model.addAttribute("path", assignmentPath(tourId));
        model.addAttribute("tourId", tourId);
        model.addAttribute("choices", editor.choices());
        model.addAttribute("language", language(locale));
        return "editor/tour-countries";
    }

    private DestinationEditorService.State state(long regionId, Long countryId) {
        return countryId == null ? editor.region(regionId) : editor.country(regionId, countryId);
    }
}
