package am.mghon._43.pages;

import am.mghon._43.catalog.CatalogEditException;
import am.mghon._43.catalog.TourLanguage;
import am.mghon._43.foundation.LanguageEditionReferenceField;
import am.mghon._43.foundation.LanguageEditionSummary;
import am.mghon._43.foundation.LanguageEditionWorkbenchLabels;
import am.mghon._43.foundation.PublicationReadiness;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import org.springframework.context.MessageSource;
import org.springframework.context.i18n.LocaleContextHolder;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.WebDataBinder;
import org.springframework.web.bind.annotation.*;

import java.util.List;

import static am.mghon._43.catalog.CatalogEditException.Code.NOT_FOUND;
import static am.mghon._43.catalog.CatalogEditException.Code.STALE_EDIT;
import static am.mghon._43.catalog.LanguageEditionStatus.PUBLISHED;
import static am.mghon._43.catalog.LanguageEditionStatus.WITHDRAWN;
import static am.mghon._43.pages.SitePage.ABOUT;
import static am.mghon._43.pages.SitePage.CONTACTS;
import static am.mghon._43.pages.SitePageEditorForms.LanguageEditionForm;
import static am.mghon._43.pages.SitePageEditorForms.SharedContacts;
import static am.mghon._43.pages.SitePageEditorForms.Transition;
import static am.mghon._43.pages.SitePageEditorService.*;

@Controller
@RequestMapping(SitePageEditorController.ROOT)
class SitePageEditorController {
    static final String ROOT = "/staff/editor/pages";
    private static final String CONTACTS_PATH = ROOT + "/contacts";
    private static final String LANGUAGE_EDITION_PATH = "/{key}/editions/{language}";

    private final SitePageEditorService editor;
    private final MessageSource messages;

    SitePageEditorController(SitePageEditorService editor, MessageSource messages) {
        this.editor = editor;
        this.messages = messages;
    }

    private static String contactsPage(Model model) {
        model.addAttribute("path", CONTACTS_PATH);
        model.addAttribute("contactFields", List.of("email", "phone", "telegram", "whatsapp"));
        return "editor/page-contacts";
    }

    private static String languageEditionPath(String key, TourLanguage language) {
        return languageEditionPathBase(key) + "/" + language.name();
    }

    private static String languageEditionPathBase(String key) {
        return ROOT + "/" + key + "/editions";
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
        model.addAttribute("savedEditions", editor.fixedPageSavedLanguages());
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

    @GetMapping(LANGUAGE_EDITION_PATH)
    String editLanguageEdition(@PathVariable String key, @PathVariable TourLanguage language, Model model,
                               @RequestParam(required = false) TourLanguage copyFromLanguage) {
        return languageEditionPage(key, language, model, copyFromLanguage);
    }

    @GetMapping(LANGUAGE_EDITION_PATH + "/reference/{referenceLanguage}")
    String readOnlyLanguageEditionReference(@PathVariable String key, @PathVariable TourLanguage language,
                                            @PathVariable TourLanguage referenceLanguage, Model model,
                                            HttpServletResponse response) {
        if (language == referenceLanguage) {
            throw new CatalogEditException(NOT_FOUND);
        }
        var source = editor.languageEdition(key, referenceLanguage)
                .orElseThrow(() -> new CatalogEditException(NOT_FOUND));
        var editions = editor.languageEditionSummaries(key);
        var labels = LanguageEditionWorkbenchLabels.resolve(messages,
                LanguageEditionSummary.titleFor(editions, referenceLanguage), "pages.nav." + key,
                referenceLanguage, LocaleContextHolder.getLocale());
        var copy = source.copy();
        response.setHeader("Cache-Control", "private, no-store");
        model.addAttribute("sectionPath", ROOT);
        model.addAttribute("sectionLabelKey", "editor.pages");
        model.addAttribute("templatePath", ROOT);
        model.addAttribute("parentTitle", labels.parentTitle());
        model.addAttribute("languageName", labels.languageName());
        model.addAttribute("path", languageEditionPath(key, language));
        model.addAttribute("referenceBackPath", languageEditionPath(key, language));
        model.addAttribute("referenceLanguage", referenceLanguage);
        model.addAttribute("referenceLanguageName", labels.languageName());
        model.addAttribute("referenceStatusKey", source.status().name());
        model.addAttribute("referenceTitle", labels.parentTitle());
        model.addAttribute("referenceFields", ABOUT.equals(key)
                ? List.of(new LanguageEditionReferenceField("editor.field.title", copy.title(), false),
                        new LanguageEditionReferenceField("editor.field.curators", copy.curators(), false),
                        new LanguageEditionReferenceField("editor.field.selection", copy.selection(), false))
                : List.of(new LanguageEditionReferenceField("editor.field.title", copy.title(), false),
                        new LanguageEditionReferenceField("editor.field.intro", copy.intro(), false),
                        new LanguageEditionReferenceField("editor.field.address", copy.address(), false),
                        new LanguageEditionReferenceField("editor.field.hours", copy.hours(), false)));
        model.addAttribute("referenceImages", List.of());
        model.addAttribute("pageTitle", messages.getMessage("editor.languageEdition.reference.pageTitle",
                new Object[]{labels.parentTitle(), labels.languageName()}, LocaleContextHolder.getLocale()));
        return "editor/language-edition-reference";
    }

    @PostMapping(LANGUAGE_EDITION_PATH)
    String saveLanguageEdition(@PathVariable String key, @PathVariable TourLanguage language,
                           @Valid @ModelAttribute("form") LanguageEditionForm form, BindingResult binding,
                           @RequestParam(required = false) TourLanguage switchToLanguage,
                           Model model, HttpServletResponse response) {
        return saveLanguageEdition(key, language, form, binding, switchToLanguage, model, response, false);
    }

    @PostMapping(value = LANGUAGE_EDITION_PATH + "/publish", params = "title")
    String publishLanguageEdition(@PathVariable String key, @PathVariable TourLanguage language,
                                  @Valid @ModelAttribute("form") LanguageEditionForm form, BindingResult binding,
                                  Model model, HttpServletResponse response) {
        return saveLanguageEdition(key, language, form, binding, null, model, response, true);
    }

    private String saveLanguageEdition(String key, TourLanguage language, LanguageEditionForm form,
                                       BindingResult binding, TourLanguage switchToLanguage,
                                       Model model, HttpServletResponse response, boolean publish) {
        if (!binding.hasErrors()) {
            try {
                if (publish) {
                    editor.saveAndPublishLanguageEdition(key, language, form.revision(), form.copy(key));
                } else {
                    editor.saveLanguageEdition(key, language, form.revision(), form.copy(key));
                }
                return "redirect:" + languageEditionPath(key,
                        switchToLanguage == null ? language : switchToLanguage);
            } catch (CatalogEditException error) {
                showError(error, model, response);
            }
        }
        return languageEditionPage(key, language, model);
    }

    @PostMapping(value = LANGUAGE_EDITION_PATH + "/{action:publish|withdraw}", params = "!title")
    String transition(@PathVariable String key, @PathVariable TourLanguage language, @PathVariable String action,
                      @Valid @ModelAttribute("transition") Transition form, BindingResult binding,
                      Model model, HttpServletResponse response) {
        if ("withdraw".equals(action) && !binding.hasErrors()
                && editor.languageEdition(key, language).filter(values -> values.status() == PUBLISHED).isPresent()) {
            model.addAttribute("withdrawalConfirmation", true);
            model.addAttribute("withdrawalHasPendingChanges", false);
            return languageEditionPage(key, language, model);
        }
        if (!binding.hasErrors()) {
            try {
                editor.transition(key, language, form.revision(), "publish".equals(action) ? PUBLISHED : WITHDRAWN);
                return "redirect:" + languageEditionPath(key, language);
            } catch (CatalogEditException error) {
                showError(error, model, response);
            }
        }
        return languageEditionPage(key, language, model);
    }

    @PostMapping(value = LANGUAGE_EDITION_PATH + "/withdraw", params = "title")
    String withdrawLanguageEdition(@PathVariable String key, @PathVariable TourLanguage language,
                                   @Valid @ModelAttribute("form") LanguageEditionForm form, BindingResult binding,
                                   @RequestParam(required = false) String withdrawalChoice,
                                   Model model, HttpServletResponse response) {
        var current = editor.languageEdition(key, language);
        if (current.isEmpty() || current.orElseThrow().status() != PUBLISHED) {
            if (!binding.hasErrors()) {
                try {
                    editor.transition(key, language, form.revision(), WITHDRAWN);
                } catch (CatalogEditException error) {
                    showError(error, model, response);
                }
            }
            return languageEditionPage(key, language, model);
        }

        boolean hasPendingChanges = !form.copy(key).equals(current.orElseThrow().copy());
        model.addAttribute("withdrawalHasPendingChanges", hasPendingChanges);
        if ("cancel".equals(withdrawalChoice)) {
            model.addAttribute("withdrawalConfirmation", false);
            return languageEditionPage(key, language, model);
        }
        boolean explicitConfirmation = "discard".equals(withdrawalChoice)
                || "keep".equals(withdrawalChoice)
                || "confirm".equals(withdrawalChoice) && !hasPendingChanges;
        if (!explicitConfirmation || binding.hasErrors()) {
            model.addAttribute("withdrawalConfirmation", true);
            return languageEditionPage(key, language, model);
        }

        try {
            editor.transition(key, language, form.revision(), WITHDRAWN);
            if ("keep".equals(withdrawalChoice)) {
                current = editor.languageEdition(key, language);
                model.addAttribute("form", new LanguageEditionForm(form.title(), form.curators(), form.selection(),
                        form.intro(), form.address(), form.hours(), languageEditionRevision(current)));
                model.addAttribute("withdrawalConfirmation", false);
                return languageEditionPage(key, language, model);
            }
            return "redirect:" + languageEditionPath(key, language);
        } catch (CatalogEditException error) {
            showError(error, model, response);
            model.addAttribute("withdrawalConfirmation", error.code() == STALE_EDIT);
            model.addAttribute("withdrawalHasPendingChanges", hasPendingChanges);
            return languageEditionPage(key, language, model);
        }
    }

    private String languageEditionPage(String key, TourLanguage language, Model model) {
        return languageEditionPage(key, language, model, null);
    }

    private String languageEditionPage(String key, TourLanguage language, Model model,
                                       TourLanguage copyFromLanguage) {
        var current = editor.languageEdition(key, language);
        String revision = languageEditionRevision(current);
        if (Boolean.TRUE.equals(model.getAttribute("reloadRequired"))
                && model.getAttribute("transition") instanceof Transition transition) {
            revision = transition.revision();
        }
        LanguageEditionForm form;
        if (!model.containsAttribute("form")) {
            var copy = current.map(LanguageEditionValues::copy)
                    .orElseGet(() -> new SitePageLanguageEdition.Copy(null, null, null, null, null, null));
            if (current.isEmpty() && copyFromLanguage != null && copyFromLanguage != language) {
                var source = editor.languageEdition(key, copyFromLanguage);
                if (source.isPresent()) {
                    copy = source.orElseThrow().copy();
                    model.addAttribute("copiedFromLanguage", copyFromLanguage);
                }
            }
            form = new LanguageEditionForm(copy.title(), copy.curators(), copy.selection(), copy.intro(),
                    copy.address(), copy.hours(), revision);
            model.addAttribute("form", form);
        } else {
            form = (LanguageEditionForm) model.getAttribute("form");
        }
        var editions = editor.languageEditionSummaries(key);
        model.addAttribute("sectionPath", ROOT);
        model.addAttribute("sectionLabelKey", "editor.pages");
        model.addAttribute("templatePath", ROOT);
        model.addAttribute("languagePathBase", languageEditionPathBase(key));
        var labels = LanguageEditionWorkbenchLabels.resolve(messages,
                LanguageEditionSummary.titleFor(editions, language), "pages.nav." + key,
                language, LocaleContextHolder.getLocale());
        model.addAttribute("parentTitle", labels.parentTitle());
        model.addAttribute("languageName", labels.languageName());
        model.addAttribute("pageTitle", labels.pageTitle());
        model.addAttribute("languageEditions", editions);
        model.addAttribute("copySources", editions.stream()
                .filter(edition -> edition.language() != language && edition.status() != null).toList());
        model.addAttribute("copyFields", ABOUT.equals(key) ? List.of("curators", "selection")
                : List.of("intro", "address", "hours"));
        model.addAttribute("language", language);
        model.addAttribute("path", languageEditionPath(key, language));
        model.addAttribute("translationStatus", current.map(LanguageEditionValues::status).orElse(null));
        model.addAttribute("currentRevision", revision);
        model.addAttribute("publicationReadiness", new PublicationReadiness(
                editor.publicationBlockers(key, form.copy(key)), List.of()));
        return "editor/language-edition";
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
