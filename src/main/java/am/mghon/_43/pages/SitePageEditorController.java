package am.mghon._43.pages;

import am.mghon._43.catalog.CatalogEditException;
import am.mghon._43.catalog.TourLanguage;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.WebDataBinder;
import org.springframework.web.bind.annotation.*;

import java.util.List;

import static am.mghon._43.catalog.CatalogEditException.Code.NOT_FOUND;
import static am.mghon._43.catalog.CatalogEditException.Code.STALE_EDIT;
import static am.mghon._43.catalog.TranslationStatus.PUBLISHED;
import static am.mghon._43.catalog.TranslationStatus.WITHDRAWN;
import static am.mghon._43.pages.SitePage.ABOUT;
import static am.mghon._43.pages.SitePage.CONTACTS;
import static am.mghon._43.pages.SitePageEditorForms.*;
import static am.mghon._43.pages.SitePageEditorService.*;

@Controller
@RequestMapping(SitePageEditorController.ROOT)
class SitePageEditorController {
    static final String ROOT = "/staff/editor/pages";
    private static final String CONTACTS_PATH = ROOT + "/contacts";
    private static final String TRANSLATION_PATH = "/{key}/translations/{language}";

    private final SitePageEditorService editor;

    SitePageEditorController(SitePageEditorService editor) {
        this.editor = editor;
    }

    private static String contactsPage(Model model) {
        model.addAttribute("path", CONTACTS_PATH);
        model.addAttribute("contactFields", List.of("email", "phone", "telegram", "whatsapp"));
        return "editor/page-contacts";
    }

    private static String translationPath(String key, TourLanguage language) {
        return ROOT + "/" + key + "/translations/" + language.name();
    }

    private static void showError(CatalogEditException error, Model model, HttpServletResponse response) {
        if (error.code() == NOT_FOUND) {
            throw error;
        }
        if (error.code() == STALE_EDIT) {
            response.setStatus(HttpStatus.CONFLICT.value());
            model.addAttribute("reloadRequired", true);
        }
        model.addAttribute("domainError", "editor.error." + error.code().name());
        model.addAttribute("errorFields", error.fields());
    }

    @InitBinder
    void configureBinding(WebDataBinder binder) {
        binder.setDeclarativeBinding(true);
    }

    @GetMapping
    String list(Model model) {
        model.addAttribute("path", ROOT);
        model.addAttribute("pageKeys", List.of(ABOUT, CONTACTS));
        model.addAttribute("languages", TourLanguage.values());
        return "editor/pages";
    }

    @GetMapping("/contacts")
    String editContacts(Model model) {
        var contacts = editor.contacts();
        model.addAttribute("form", new SharedContacts(contacts.email(), contacts.phone(), contacts.telegram(),
                contacts.whatsapp(), contactsRevision(contacts)));
        return contactsPage(model);
    }

    @PostMapping("/contacts")
    String updateContacts(@Valid @ModelAttribute("form") SharedContacts form, BindingResult binding,
                          Model model, HttpServletResponse response) {
        if (!binding.hasErrors()) {
            try {
                editor.updateContacts(form.revision(), form.contacts());
                return "redirect:" + CONTACTS_PATH;
            } catch (CatalogEditException error) {
                showError(error, model, response);
            }
        }
        return contactsPage(model);
    }

    @GetMapping(TRANSLATION_PATH)
    String editTranslation(@PathVariable String key, @PathVariable TourLanguage language, Model model) {
        return translationPage(key, language, model);
    }

    @PostMapping(TRANSLATION_PATH)
    String saveTranslation(@PathVariable String key, @PathVariable TourLanguage language,
                           @Valid @ModelAttribute("form") Translation form, BindingResult binding,
                           Model model, HttpServletResponse response) {
        if (!binding.hasErrors()) {
            try {
                editor.saveTranslation(key, language, form.revision(), form.copy(key));
                return "redirect:" + translationPath(key, language);
            } catch (CatalogEditException error) {
                showError(error, model, response);
            }
        }
        return translationPage(key, language, model);
    }

    @PostMapping(TRANSLATION_PATH + "/{action:publish|withdraw}")
    String transition(@PathVariable String key, @PathVariable TourLanguage language, @PathVariable String action,
                      @Valid @ModelAttribute("transition") Transition form, BindingResult binding,
                      Model model, HttpServletResponse response) {
        if (!binding.hasErrors()) {
            try {
                editor.transition(key, language, form.revision(), "publish".equals(action) ? PUBLISHED : WITHDRAWN);
                return "redirect:" + translationPath(key, language);
            } catch (CatalogEditException error) {
                showError(error, model, response);
            }
        }
        return translationPage(key, language, model);
    }

    private String translationPage(String key, TourLanguage language, Model model) {
        var current = editor.translation(key, language);
        String revision = translationRevision(current);
        if (Boolean.TRUE.equals(model.getAttribute("reloadRequired"))
                && model.getAttribute("transition") instanceof Transition transition) {
            revision = transition.revision();
        }
        if (!model.containsAttribute("form")) {
            var copy = current.map(TranslationValues::copy)
                    .orElseGet(() -> new SitePageTranslation.Copy(null, null, null, null, null, null));
            model.addAttribute("form", new Translation(copy.title(), copy.curators(), copy.selection(), copy.intro(),
                    copy.address(), copy.hours(), revision));
        }
        model.addAttribute("templatePath", ROOT);
        model.addAttribute("pageLabel", "pages.nav." + key);
        model.addAttribute("copyFields", ABOUT.equals(key) ? List.of("curators", "selection")
                : List.of("intro", "address", "hours"));
        model.addAttribute("language", language);
        model.addAttribute("path", translationPath(key, language));
        model.addAttribute("translationStatus", current.map(TranslationValues::status).orElse(null));
        model.addAttribute("currentRevision", revision);
        return "editor/translation";
    }

    @ExceptionHandler(CatalogEditException.class)
    String missing(CatalogEditException error, Model model, HttpServletResponse response) {
        if (error.code() != NOT_FOUND) {
            throw error;
        }
        response.setStatus(HttpStatus.NOT_FOUND.value());
        model.addAttribute("domainError", "editor.error.NOT_FOUND");
        return list(model);
    }
}
