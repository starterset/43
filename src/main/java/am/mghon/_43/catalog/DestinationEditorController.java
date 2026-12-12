package am.mghon._43.catalog;

import am.mghon._43.foundation.DeleteConfirmationForm;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import jakarta.validation.groups.Default;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.validation.BindingResult;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.WebDataBinder;
import org.springframework.web.bind.annotation.*;

import java.security.Principal;
import java.util.List;
import java.util.Locale;

import static am.mghon._43.catalog.CatalogEditException.Code.*;
import static am.mghon._43.catalog.DestinationEditorForms.*;

@Controller
@RequestMapping("/staff/editor")
class DestinationEditorController {
    private static final String DESTINATIONS = "/staff/editor/destinations";
    private static final String RECONCILIATION = DESTINATIONS + "/reconciliation";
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
        } else if (error.code() == REQUIRED_FOR_PUBLICATION || error.fields().contains("countries")) {
            model.addAttribute("domainError", "editor.error.countryRequired");
        } else if (error.fields().contains("subregionIds")) {
            model.addAttribute("domainError", "editor.destination.invalidSubregion");
        } else if (error.fields().contains("target")) {
            model.addAttribute("domainError", "editor.destination.reconciliation.invalidTarget");
        } else {
            model.addAttribute("domainError", "editor.destination.invalidCountry");
        }
    }

    private static String editPath(long regionId, Long countryId, Long subregionId) {
        if (countryId == null) {
            return regionPath(regionId);
        }
        return subregionId == null ? countryPath(regionId, countryId) : subregionPath(regionId, countryId, subregionId);
    }

    private static String regionPath(long regionId) {
        return DESTINATIONS + "/" + regionId;
    }

    private static String countryPath(long regionId, Object countryId) {
        return regionPath(regionId) + "/countries/" + countryId;
    }

    private static String subregionPath(long regionId, long countryId, Object subregionId) {
        return countryPath(regionId, countryId) + "/subregions/" + subregionId;
    }

    private static String assignmentPath(long tourId) {
        return "/staff/editor/tours/" + tourId + "/countries";
    }

    private static String deleteSuccessRedirect(long regionId, Long countryId, Long subregionId) {
        if (countryId == null) {
            return DESTINATIONS;
        }
        return subregionId == null ? regionPath(regionId) : countryPath(regionId, countryId);
    }

    private static String deleteItemTypeKey(Long countryId, Long subregionId) {
        if (countryId == null) {
            return "editor.delete.item.region";
        }
        return subregionId == null ? "editor.delete.item.country" : "editor.delete.item.subregion";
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

    @GetMapping("/destinations/reconciliation")
    String reconciliation(Locale locale, Model model) {
        return reconciliationPage(locale, model);
    }

    @PostMapping("/destinations/reconciliation/{tagId}")
    String reconcile(@PathVariable long tagId, @Valid @ModelAttribute("form") ReconciliationForm form,
                     BindingResult binding, Locale locale, Model model, HttpServletResponse response) {
        if (!binding.hasErrors()) {
            try {
                editor.reconcile(tagId, form);
                return "redirect:" + RECONCILIATION;
            } catch (CatalogEditException error) {
                showError(error, model, response);
            }
        } else {
            model.addAttribute("targetError", "editor.destination.reconciliation.targetRequired");
        }
        model.addAttribute("failedTagId", tagId);
        model.addAttribute("submittedTarget", form.target());
        model.addAttribute("submittedRevision", form.revision());
        return reconciliationPage(locale, model);
    }

    @GetMapping({
            "/destinations/new",
            "/destinations/{regionId}/countries/new",
            "/destinations/{regionId}/countries/{countryId}/subregions/new"
    })
    String newDestination(@PathVariable(required = false) Long regionId,
                          @PathVariable(required = false) Long countryId,
                          Locale locale, Model model) {
        model.addAttribute("form", new DestinationForm(null, null, null, 0, null, false, null));
        return creationPage(regionId, countryId, locale, model);
    }

    @PostMapping({
            "/destinations/new",
            "/destinations/{regionId}/countries/new",
            "/destinations/{regionId}/countries/{countryId}/subregions/new"
    })
    String create(@PathVariable(required = false) Long regionId,
                  @PathVariable(required = false) Long countryId,
                  @Valid @ModelAttribute("form") DestinationForm form,
                  BindingResult binding, Principal principal, Locale locale, Model model) {
        if (!binding.hasErrors()) {
            try {
                String creator = principal == null ? null : principal.getName();
                if (countryId != null) {
                    return "redirect:" + subregionPath(regionId, countryId,
                            editor.createSubregion(regionId, countryId, form, creator));
                }
                var cover = DestinationCoverUpload.read(form.cover());
                return "redirect:" + (regionId == null
                        ? regionPath(editor.createRegion(form, cover, creator))
                        : countryPath(regionId, editor.createCountry(regionId, form, cover, creator)));
            } catch (DestinationCoverUpload.InvalidCover error) {
                binding.rejectValue("cover", error.messageKey());
            }
        }
        return creationPage(regionId, countryId, locale, model);
    }

    @GetMapping({
            "/destinations/{regionId}",
            "/destinations/{regionId}/countries/{countryId}",
            "/destinations/{regionId}/countries/{countryId}/subregions/{subregionId}"
    })
    String edit(@PathVariable long regionId,
                @PathVariable(required = false) Long countryId,
                @PathVariable(required = false) Long subregionId,
                Locale locale, Model model) {
        var state = state(regionId, countryId, subregionId);
        var names = state.names();
        model.addAttribute("form", new DestinationForm(names.hy(), names.en(), names.ru(), state.displayOrder(),
                null, false, state.token()));
        return editPage(regionId, countryId, subregionId, state, locale, model);
    }

    @PostMapping({
            "/destinations/{regionId}",
            "/destinations/{regionId}/countries/{countryId}",
            "/destinations/{regionId}/countries/{countryId}/subregions/{subregionId}"
    })
    String update(@PathVariable long regionId,
                  @PathVariable(required = false) Long countryId,
                  @PathVariable(required = false) Long subregionId,
                  @Validated({Default.class, Edit.class}) @ModelAttribute("form") DestinationForm form,
                  BindingResult binding, Locale locale, Model model, HttpServletResponse response) {
        if (!binding.hasErrors()) {
            try {
                if (subregionId != null) {
                    editor.updateSubregion(regionId, countryId, subregionId, form);
                } else {
                    var cover = DestinationCoverUpload.read(form.cover());
                    if (countryId == null) {
                        editor.updateRegion(regionId, form, cover);
                    } else {
                        editor.updateCountry(regionId, countryId, form, cover);
                    }
                }
                return "redirect:" + editPath(regionId, countryId, subregionId);
            } catch (DestinationCoverUpload.InvalidCover error) {
                binding.rejectValue("cover", error.messageKey());
            } catch (CatalogEditException error) {
                showError(error, model, response);
                model.addAttribute("reselectCover",
                        subregionId == null && form.cover() != null && !form.cover().isEmpty());
            }
        }
        return editPage(regionId, countryId, subregionId, state(regionId, countryId, subregionId), locale, model);
    }

    @GetMapping({
            "/destinations/{regionId}/delete",
            "/destinations/{regionId}/countries/{countryId}/delete",
            "/destinations/{regionId}/countries/{countryId}/subregions/{subregionId}/delete"
    })
    String confirmDelete(@PathVariable long regionId,
                         @PathVariable(required = false) Long countryId,
                         @PathVariable(required = false) Long subregionId,
                         Locale locale, Model model) {
        var preview = deletePreview(regionId, countryId, subregionId, language(locale));
        return deletePage(regionId, countryId, subregionId, preview, preview.dependencies(), model);
    }

    @PostMapping({
            "/destinations/{regionId}/delete",
            "/destinations/{regionId}/countries/{countryId}/delete",
            "/destinations/{regionId}/countries/{countryId}/subregions/{subregionId}/delete"
    })
    String delete(@PathVariable long regionId,
                  @PathVariable(required = false) Long countryId,
                  @PathVariable(required = false) Long subregionId,
                  @Valid @ModelAttribute("form") DeleteConfirmationForm form,
                  BindingResult binding, Locale locale, Model model, HttpServletResponse response) {
        List<String> extraDependencies = List.of();
        if (binding.hasErrors()) {
            response.setStatus(HttpServletResponse.SC_CONFLICT);
            model.addAttribute("domainError", "editor.delete.stale");
            model.addAttribute("reloadRequired", true);
        } else {
            try {
                if (countryId == null) {
                    editor.deleteRegion(regionId, form.revision());
                } else if (subregionId == null) {
                    editor.deleteCountry(regionId, countryId, form.revision());
                } else {
                    editor.deleteSubregion(regionId, countryId, subregionId, form.revision());
                }
                return "redirect:" + deleteSuccessRedirect(regionId, countryId, subregionId);
            } catch (CatalogEditException error) {
                if (error.code() == NOT_FOUND) {
                    throw error;
                }
                response.setStatus(HttpServletResponse.SC_CONFLICT);
                if (error.code() == STALE_EDIT) {
                    model.addAttribute("domainError", "editor.delete.stale");
                    model.addAttribute("reloadRequired", true);
                } else if (error.code() == DELETE_BLOCKED) {
                    model.addAttribute("domainError", "editor.delete.blocked");
                    extraDependencies = error.fields();
                } else {
                    showError(error, model, response);
                }
            }
        }
        var preview = deletePreview(regionId, countryId, subregionId, language(locale));
        List<String> dependencies = preview.dependencies().isEmpty() ? extraDependencies : preview.dependencies();
        return deletePage(regionId, countryId, subregionId, preview, dependencies, model);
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

    private DestinationEditorService.DeletePreview deletePreview(long regionId, Long countryId, Long subregionId,
                                                                 TourLanguage language) {
        if (countryId == null) {
            return editor.regionDeletePreview(regionId, language);
        }
        return subregionId == null
                ? editor.countryDeletePreview(regionId, countryId, language)
                : editor.subregionDeletePreview(regionId, countryId, subregionId, language);
    }

    private String deletePage(long regionId, Long countryId, Long subregionId,
                              DestinationEditorService.DeletePreview preview,
                              List<String> dependencies, Model model) {
        String itemPath = editPath(regionId, countryId, subregionId);
        model.addAttribute("path", itemPath + "/delete");
        model.addAttribute("itemTypeKey", deleteItemTypeKey(countryId, subregionId));
        model.addAttribute("itemTitle", preview.name());
        model.addAttribute("creatorLogin", preview.creatorLogin());
        model.addAttribute("cancelPath", itemPath);
        model.addAttribute("dependencies", dependencies);
        model.addAttribute("canDelete", dependencies.isEmpty());
        model.addAttribute("offerWithdrawal", false);
        model.addAttribute("withdrawalLinks", List.of());
        model.addAttribute("form", new DeleteConfirmationForm(preview.revision()));
        return "editor/delete-confirmation";
    }

    private String reconciliationPage(Locale locale, Model model) {
        var language = language(locale);
        model.addAttribute("reconciliation", editor.reconciliation(language));
        model.addAttribute("regions", editor.regions());
        model.addAttribute("countries", editor.choices());
        model.addAttribute("subregions", editor.subregionChoices());
        model.addAttribute("language", language);
        model.addAttribute("path", RECONCILIATION);
        return "editor/destination-reconciliation";
    }

    private String creationPage(Long regionId, Long countryId, Locale locale, Model model) {
        var language = language(locale);
        if (countryId != null) {
            model.addAttribute("path", subregionPath(regionId, countryId, "new"));
            model.addAttribute("titleKey", "editor.destination.newSubregion");
            model.addAttribute("isSubregion", true);
            model.addAttribute("parentPath", countryPath(regionId, countryId));
            model.addAttribute("parentName", editor.country(regionId, countryId).names().in(language));
        } else {
            model.addAttribute("path", regionId == null ? DESTINATIONS + "/new" : countryPath(regionId, "new"));
            model.addAttribute("titleKey", regionId == null ? "editor.destination.newRegion" : "editor.destination.newCountry");
            if (regionId != null) {
                model.addAttribute("parentPath", regionPath(regionId));
                model.addAttribute("parentName", editor.region(regionId).names().in(language));
            }
        }
        return "editor/destination";
    }

    private String editPage(long regionId, Long countryId, Long subregionId, DestinationEditorService.State state,
                            Locale locale, Model model) {
        String itemPath = editPath(regionId, countryId, subregionId);
        model.addAttribute("path", itemPath);
        model.addAttribute("deletePath", itemPath + "/delete");
        model.addAttribute("creatorLogin", state.creatorLogin());
        model.addAttribute("editing", true);
        model.addAttribute("hasCover", state.cover() != null);
        var language = language(locale);
        model.addAttribute("language", language);
        if (subregionId != null) {
            model.addAttribute("isSubregion", true);
            model.addAttribute("titleKey", "editor.destination.editSubregion");
            model.addAttribute("parentPath", countryPath(regionId, countryId));
            model.addAttribute("parentName", editor.country(regionId, countryId).names().in(language));
        } else if (countryId == null) {
            model.addAttribute("titleKey", "editor.destination.editRegion");
            model.addAttribute("regionId", regionId);
            model.addAttribute("countries", editor.countries(regionId));
        } else {
            model.addAttribute("titleKey", "editor.destination.editCountry");
            model.addAttribute("regionId", regionId);
            model.addAttribute("countryId", countryId);
            model.addAttribute("subregions", editor.subregions(countryId));
            model.addAttribute("parentPath", regionPath(regionId));
            model.addAttribute("parentName", editor.region(regionId).names().in(language));
        }
        return "editor/destination";
    }

    private String assignmentPage(long tourId, Locale locale, Model model) {
        model.addAttribute("path", assignmentPath(tourId));
        model.addAttribute("tourId", tourId);
        model.addAttribute("choices", editor.choices());
        model.addAttribute("subregionChoices", editor.subregionChoices());
        model.addAttribute("language", language(locale));
        return "editor/tour-countries";
    }

    private DestinationEditorService.State state(long regionId, Long countryId, Long subregionId) {
        if (countryId == null) {
            return editor.region(regionId);
        }
        return subregionId == null
                ? editor.country(regionId, countryId)
                : editor.subregion(regionId, countryId, subregionId);
    }
}
