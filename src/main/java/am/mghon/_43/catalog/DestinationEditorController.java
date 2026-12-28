package am.mghon._43.catalog;

import am.mghon._43.foundation.DeleteConfirmationForm;
import am.mghon._43.media.MediaUpload;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import jakarta.validation.groups.Default;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.validation.BindingResult;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.WebDataBinder;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

import java.security.Principal;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

import static am.mghon._43.catalog.CatalogEditException.Code.*;
import static am.mghon._43.catalog.DestinationEditorForms.*;

@Controller
@RequestMapping("/staff/editor")
class DestinationEditorController {
    private static final String DESTINATIONS = "/staff/editor/destinations";
    private final DestinationEditorService editor;
    private final CatalogEditorQueries queries;

    DestinationEditorController(DestinationEditorService editor, CatalogEditorQueries queries) {
        this.editor = editor;
        this.queries = queries;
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
        } else {
            model.addAttribute("domainError", "editor.destination.invalidCountry");
        }
    }

    private static String editPath(UUID regionId, UUID countryId, UUID subregionId) {
        if (countryId == null) {
            return regionPath(regionId);
        }
        return subregionId == null ? countryPath(regionId, countryId) : subregionPath(regionId, countryId, subregionId);
    }

    private static String regionPath(UUID regionId) {
        return DESTINATIONS + "/" + regionId;
    }

    private static String countryPath(UUID regionId, Object countryId) {
        return regionPath(regionId) + "/countries/" + countryId;
    }

    private static String subregionPath(UUID regionId, UUID countryId, Object subregionId) {
        return countryPath(regionId, countryId) + "/subregions/" + subregionId;
    }

    private static String assignmentPath(UUID tourPublicId) {
        return "/staff/editor/tours/" + tourPublicId + "/countries";
    }

    private static String deleteSuccessRedirect(UUID regionId, UUID countryId, UUID subregionId) {
        if (countryId == null) {
            return DESTINATIONS;
        }
        return subregionId == null ? regionPath(regionId) : countryPath(regionId, countryId);
    }

    private static String deleteItemTypeKey(UUID countryId, UUID subregionId) {
        if (countryId == null) {
            return "editor.delete.item.region";
        }
        return subregionId == null ? "editor.delete.item.country" : "editor.delete.item.subregion";
    }

    private static TourLanguage language(Locale locale) {
        return TourLanguage.valueOf(locale.getLanguage().toUpperCase(Locale.ROOT));
    }

    private static UUID destinationReference(String reference) {
        if (reference == null) {
            return null;
        }
        try {
            return UUID.fromString(reference);
        } catch (IllegalArgumentException invalidReference) {
            throw new CatalogEditException(NOT_FOUND);
        }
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
        model.addAttribute("createActionPath", DESTINATIONS + "/new");
        model.addAttribute("createActionLabel", "editor.destination.newRegion");
        return "editor/destinations";
    }

    @GetMapping({
            "/destinations/new",
            "/destinations/{regionId}/countries/new",
            "/destinations/{regionId}/countries/{countryId}/subregions/new"
    })
    String newDestination(@PathVariable(required = false) String regionId,
                          @PathVariable(required = false) String countryId,
                          Locale locale, Model model) {
        model.addAttribute("form", new DestinationForm(null, null, null, 0, null, false, null));
        return creationPage(destinationReference(regionId), destinationReference(countryId), locale, model);
    }

    private static void showUploadBusy(MediaUpload.ProcessingBusy error, BindingResult binding,
                                       HttpServletResponse response) {
        response.setStatus(HttpServletResponse.SC_SERVICE_UNAVAILABLE);
        response.setHeader("Retry-After", Integer.toString(error.retrySeconds()));
        binding.rejectValue("cover", "editor.destination.cover.busy");
    }

    @GetMapping({
            "/destinations/{regionId}",
            "/destinations/{regionId}/countries/{countryId}",
            "/destinations/{regionId}/countries/{countryId}/subregions/{subregionId}"
    })
    String edit(@PathVariable String regionId,
                @PathVariable(required = false) String countryId,
                @PathVariable(required = false) String subregionId,
                Locale locale, Model model) {
        UUID regionPublicId = destinationReference(regionId);
        UUID countryPublicId = destinationReference(countryId);
        UUID subregionPublicId = destinationReference(subregionId);
        var state = state(regionPublicId, countryPublicId, subregionPublicId);
        var names = state.names();
        model.addAttribute("form", new DestinationForm(names.hy(), names.en(), names.ru(), state.displayOrder(),
                null, false, state.token()));
        return editPage(regionPublicId, countryPublicId, subregionPublicId, state, locale, model);
    }

    @PostMapping({
            "/destinations/new",
            "/destinations/{regionId}/countries/new",
            "/destinations/{regionId}/countries/{countryId}/subregions/new"
    })
    String create(@PathVariable(required = false) String regionId,
                  @PathVariable(required = false) String countryId,
                  @Valid @ModelAttribute("form") DestinationForm form,
                  BindingResult binding, Principal principal, Locale locale, Model model, HttpServletResponse response) {
        UUID regionPublicId = destinationReference(regionId);
        UUID countryPublicId = destinationReference(countryId);
        if (!binding.hasErrors()) {
            try {
                String creator = principal == null ? null : principal.getName();
                if (countryPublicId != null) {
                    return "redirect:" + subregionPath(regionPublicId, countryPublicId,
                            editor.createSubregion(regionPublicId, countryPublicId, form, creator));
                }
                return "redirect:" + (regionPublicId == null
                        ? regionPath(editor.createRegion(form, editor.prepareRegionUpload(form), creator))
                        : countryPath(regionPublicId, editor.createCountry(regionPublicId, form,
                        editor.prepareCountryUpload(form), creator)));
            } catch (MediaUpload.ProcessingBusy error) {
                showUploadBusy(error, binding, response);
            } catch (DestinationCoverUpload.InvalidCover error) {
                binding.rejectValue("cover", error.messageKey());
            }
        }
        return creationPage(regionPublicId, countryPublicId, locale, model);
    }

    @PostMapping({
            "/destinations/{regionId}",
            "/destinations/{regionId}/countries/{countryId}",
            "/destinations/{regionId}/countries/{countryId}/subregions/{subregionId}"
    })
    String update(@PathVariable String regionId,
                  @PathVariable(required = false) String countryId,
                  @PathVariable(required = false) String subregionId,
                  @Validated({Default.class, Edit.class}) @ModelAttribute("form") DestinationForm form,
                  BindingResult binding, Locale locale, Model model, HttpServletResponse response) {
        UUID regionPublicId = destinationReference(regionId);
        UUID countryPublicId = destinationReference(countryId);
        UUID subregionPublicId = destinationReference(subregionId);
        if (!binding.hasErrors()) {
            try {
                if (subregionPublicId != null) {
                    editor.updateSubregion(regionPublicId, countryPublicId, subregionPublicId, form);
                } else {
                    if (countryPublicId == null) {
                        editor.updateRegion(regionPublicId, form, editor.prepareRegionUpload(form));
                    } else {
                        editor.updateCountry(regionPublicId, countryPublicId, form, editor.prepareCountryUpload(form));
                    }
                }
                return "redirect:" + editPath(regionPublicId, countryPublicId, subregionPublicId);
            } catch (MediaUpload.ProcessingBusy error) {
                showUploadBusy(error, binding, response);
            } catch (DestinationCoverUpload.InvalidCover error) {
                binding.rejectValue("cover", error.messageKey());
            } catch (CatalogEditException error) {
                showError(error, model, response);
                model.addAttribute("reselectCover",
                        subregionPublicId == null && form.cover() != null && !form.cover().isEmpty());
            }
        }
        return editPage(regionPublicId, countryPublicId, subregionPublicId,
                state(regionPublicId, countryPublicId, subregionPublicId), locale, model);
    }

    @GetMapping({
            "/destinations/{regionId}/delete",
            "/destinations/{regionId}/countries/{countryId}/delete",
            "/destinations/{regionId}/countries/{countryId}/subregions/{subregionId}/delete"
    })
    String confirmDelete(@PathVariable String regionId,
                         @PathVariable(required = false) String countryId,
                         @PathVariable(required = false) String subregionId,
                         Locale locale, Model model) {
        UUID regionPublicId = destinationReference(regionId);
        UUID countryPublicId = destinationReference(countryId);
        UUID subregionPublicId = destinationReference(subregionId);
        var preview = deletePreview(regionPublicId, countryPublicId, subregionPublicId, language(locale));
        return deletePage(regionPublicId, countryPublicId, subregionPublicId, preview, preview.dependencies(), model);
    }

    @PostMapping({
            "/destinations/{regionId}/delete",
            "/destinations/{regionId}/countries/{countryId}/delete",
            "/destinations/{regionId}/countries/{countryId}/subregions/{subregionId}/delete"
    })
    String delete(@PathVariable String regionId,
                  @PathVariable(required = false) String countryId,
                  @PathVariable(required = false) String subregionId,
                  @Valid @ModelAttribute("form") DeleteConfirmationForm form,
                  BindingResult binding, Locale locale, Model model, HttpServletResponse response) {
        UUID regionPublicId = destinationReference(regionId);
        UUID countryPublicId = destinationReference(countryId);
        UUID subregionPublicId = destinationReference(subregionId);
        List<String> extraDependencies = List.of();
        if (binding.hasErrors()) {
            response.setStatus(HttpServletResponse.SC_CONFLICT);
            model.addAttribute("domainError", "editor.delete.stale");
            model.addAttribute("reloadRequired", true);
        } else {
            try {
                if (countryPublicId == null) {
                    editor.deleteRegion(regionPublicId, form.revision());
                } else if (subregionPublicId == null) {
                    editor.deleteCountry(regionPublicId, countryPublicId, form.revision());
                } else {
                    editor.deleteSubregion(regionPublicId, countryPublicId, subregionPublicId, form.revision());
                }
                return "redirect:" + deleteSuccessRedirect(regionPublicId, countryPublicId, subregionPublicId);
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
        var preview = deletePreview(regionPublicId, countryPublicId, subregionPublicId, language(locale));
        List<String> dependencies = preview.dependencies().isEmpty() ? extraDependencies : preview.dependencies();
        return deletePage(regionPublicId, countryPublicId, subregionPublicId, preview, dependencies, model);
    }

    @GetMapping("/tours/{tourPublicId}/countries")
    String assignment(@PathVariable UUID tourPublicId, Locale locale, Model model) {
        long tourId = queries.templateId(tourPublicId);
        model.addAttribute("form", editor.assignment(tourId));
        return assignmentPage(tourPublicId, tourId, locale, model);
    }

    @PostMapping("/tours/{tourPublicId}/countries")
    String assign(@PathVariable UUID tourPublicId, @Valid @ModelAttribute("form") AssignmentForm form,
                  BindingResult binding, Locale locale, Model model, HttpServletResponse response) {
        long tourId = queries.templateId(tourPublicId);
        if (!binding.hasErrors()) {
            try {
                editor.assign(tourId, form);
                return "redirect:" + assignmentPath(tourPublicId);
            } catch (CatalogEditException error) {
                showError(error, model, response);
            }
        }
        return assignmentPage(tourPublicId, tourId, locale, model);
    }

    @ExceptionHandler(CatalogEditException.class)
    String missing(HttpServletResponse response, Model model) {
        response.setStatus(HttpServletResponse.SC_NOT_FOUND);
        model.addAttribute("domainError", "editor.error.NOT_FOUND");
        model.addAttribute("path", DESTINATIONS);
        return "editor/destinations";
    }

    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    String invalidReference(HttpServletResponse response, Model model) {
        return missing(response, model);
    }

    private DestinationEditorService.DeletePreview deletePreview(UUID regionId, UUID countryId, UUID subregionId,
                                                                 TourLanguage language) {
        if (countryId == null) {
            return editor.regionDeletePreview(regionId, language);
        }
        return subregionId == null
                ? editor.countryDeletePreview(regionId, countryId, language)
                : editor.subregionDeletePreview(regionId, countryId, subregionId, language);
    }

    private String deletePage(UUID regionId, UUID countryId, UUID subregionId,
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

    private static String localizedTitle(DestinationForm form, TourLanguage language,
                                         DestinationNames existingNames) {
        String submittedName = form == null ? null : switch (language) {
            case HY -> form.hy();
            case EN -> form.en();
            case RU -> form.ru();
        };
        if (submittedName != null && !submittedName.isBlank()) {
            return submittedName.strip();
        }
        return existingNames == null ? null : existingNames.in(language);
    }

    private static DestinationForm destinationForm(Model model) {
        return model.getAttribute("form") instanceof DestinationForm form ? form : null;
    }

    private String creationPage(UUID regionId, UUID countryId, Locale locale, Model model) {
        var language = language(locale);
        model.addAttribute("regionId", regionId);
        model.addAttribute("countryId", countryId);
        model.addAttribute("editing", false);
        model.addAttribute("isSubregion", countryId != null);
        if (countryId != null) {
            model.addAttribute("path", subregionPath(regionId, countryId, "new"));
            model.addAttribute("titleKey", "editor.destination.newSubregion");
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
        model.addAttribute("cancelPath", countryId != null ? countryPath(regionId, countryId)
                : regionId != null ? regionPath(regionId) : DESTINATIONS);
        model.addAttribute("breadcrumbs", breadcrumbs(regionId, countryId, language));
        model.addAttribute("destinationTitle", localizedTitle(destinationForm(model), language, null));
        return "editor/destination";
    }

    private String editPage(UUID regionId, UUID countryId, UUID subregionId, DestinationEditorService.State state,
                            Locale locale, Model model) {
        String itemPath = editPath(regionId, countryId, subregionId);
        model.addAttribute("path", itemPath);
        model.addAttribute("deletePath", itemPath + "/delete");
        model.addAttribute("creatorLogin", state.creatorLogin());
        model.addAttribute("editing", true);
        model.addAttribute("hasCover", state.cover() != null);
        var language = language(locale);
        model.addAttribute("language", language);
        model.addAttribute("regionId", regionId);
        model.addAttribute("countryId", countryId);
        model.addAttribute("isSubregion", subregionId != null);
        model.addAttribute("cancelPath", subregionId != null ? countryPath(regionId, countryId)
                : countryId != null ? regionPath(regionId) : DESTINATIONS);
        model.addAttribute("breadcrumbs", breadcrumbs(regionId, countryId, language));
        model.addAttribute("destinationTitle", localizedTitle(destinationForm(model), language, state.names()));
        if (subregionId != null) {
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
            model.addAttribute("countryDetailMissing", state.cover() != null && !editor.hasCountryDetail(countryId));
            model.addAttribute("subregions", editor.subregions(regionId, countryId));
            model.addAttribute("parentPath", regionPath(regionId));
            model.addAttribute("parentName", editor.region(regionId).names().in(language));
        }
        return "editor/destination";
    }

    private List<Breadcrumb> breadcrumbs(UUID regionId, UUID countryId, TourLanguage language) {
        var result = new java.util.ArrayList<Breadcrumb>();
        if (regionId != null) {
            result.add(new Breadcrumb(regionPath(regionId), editor.region(regionId).names().in(language)));
        }
        if (countryId != null) {
            result.add(new Breadcrumb(countryPath(regionId, countryId),
                    editor.country(regionId, countryId).names().in(language)));
        }
        return List.copyOf(result);
    }

    private String assignmentPage(UUID tourPublicId, long tourId, Locale locale, Model model) {
        model.addAttribute("path", assignmentPath(tourPublicId));
        model.addAttribute("tourPublicId", tourPublicId);
        model.addAttribute("tourTitle", queries.templateTitle(tourId, language(locale)));
        if (!model.containsAttribute("form")) {
            model.addAttribute("form", editor.assignment(tourId));
        }
        model.addAttribute("choices", editor.choices());
        model.addAttribute("subregionChoices", editor.subregionChoices());
        model.addAttribute("language", language(locale));
        return "editor/tour-countries";
    }

    private DestinationEditorService.State state(UUID regionId, UUID countryId, UUID subregionId) {
        if (countryId == null) {
            return editor.region(regionId);
        }
        return subregionId == null
                ? editor.country(regionId, countryId)
                : editor.subregion(regionId, countryId, subregionId);
    }

    record Breadcrumb(String href, String label) {
    }
}
