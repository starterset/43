package am.mghon._43.blog;

import am.mghon._43.catalog.CatalogEditException;
import am.mghon._43.catalog.TourLanguage;
import am.mghon._43.foundation.DeleteConfirmationForm;
import am.mghon._43.foundation.RichText;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.WebDataBinder;
import org.springframework.web.bind.annotation.*;

import java.security.Principal;
import java.util.List;
import java.util.Locale;
import java.util.Set;

import static am.mghon._43.blog.BlogEditorForms.*;
import static am.mghon._43.blog.BlogEditorService.*;
import static am.mghon._43.catalog.CatalogEditException.Code.*;
import static am.mghon._43.catalog.TranslationStatus.PUBLISHED;
import static am.mghon._43.catalog.TranslationStatus.WITHDRAWN;

@Controller
@RequestMapping(BlogEditorController.ROOT)
class BlogEditorController {
    static final String ROOT = "/staff/editor/blog";
    private static final String TRANSLATION_PATH = "/{id}/translations/{language}";

    private final BlogEditorService editor;

    BlogEditorController(BlogEditorService editor) {
        this.editor = editor;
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

    private static String sharedPath(long id) {
        return ROOT + "/" + id;
    }

    private static String translationPath(long id, TourLanguage language) {
        return sharedPath(id) + "/translations/" + language.name();
    }

    @InitBinder
    void configureBinding(WebDataBinder binder) {
        binder.setDeclarativeBinding(true);
    }

    @GetMapping
    String list(Model model) {
        model.addAttribute("path", ROOT);
        model.addAttribute("createActionPath", ROOT + "/new");
        model.addAttribute("createActionLabel", "editor.blog.new");
        model.addAttribute("articles", editor.list());
        return "editor/blog";
    }

    @GetMapping("/new")
    String newArticle(Model model) {
        model.addAttribute("form", new Create(null));
        return sharedPage(null, model);
    }

    @PostMapping
    String create(@Valid @ModelAttribute("form") Create form, BindingResult binding,
                  Principal principal, Model model, HttpServletResponse response) {
        if (!binding.hasErrors()) {
            try {
                String creator = principal == null ? null : principal.getName();
                return "redirect:" + sharedPath(editor.create(form.articleDate(), creator));
            } catch (CatalogEditException error) {
                showError(error, model, response);
            }
        }
        return sharedPage(null, model);
    }

    @GetMapping("/{id}")
    String editShared(@PathVariable long id, Model model) {
        BlogArticle article = editor.article(id);
        model.addAttribute("form", new Shared(article.articleDate(), sharedRevision(article)));
        return sharedPage(article, model);
    }

    @PostMapping("/{id}")
    String updateShared(@PathVariable long id, @Valid @ModelAttribute("form") Shared form, BindingResult binding,
                        Model model, HttpServletResponse response) {
        if (!binding.hasFieldErrors("revision")) {
            try {
                // An invalid date still needs a revision check before the form is redisplayed.
                editor.updateShared(id, form.revision(), binding.hasErrors() ? null : form.articleDate());
                return "redirect:" + sharedPath(id);
            } catch (CatalogEditException error) {
                if (!binding.hasErrors() || error.code() != INVALID_VALUE) {
                    showError(error, model, response);
                }
            }
        }
        return sharedPage(editor.article(id), model);
    }

    @GetMapping("/{id}/delete")
    String confirmDelete(@PathVariable long id, Locale locale, Model model) {
        DeletePreview preview = editor.deletePreview(id, TourLanguage.fromLocale(locale));
        return deletePage(id, preview, model);
    }

    @PostMapping("/{id}/delete")
    String delete(@PathVariable long id,
                  @Valid @ModelAttribute("form") DeleteConfirmationForm form,
                  BindingResult binding, Locale locale, Model model, HttpServletResponse response) {
        if (binding.hasErrors()) {
            response.setStatus(HttpStatus.CONFLICT.value());
            model.addAttribute("domainError", "editor.delete.stale");
            model.addAttribute("reloadRequired", true);
        } else {
            try {
                editor.delete(id, form.revision());
                return "redirect:" + ROOT;
            } catch (CatalogEditException error) {
                if (error.code() == NOT_FOUND) {
                    throw error;
                }
                response.setStatus(HttpStatus.CONFLICT.value());
                if (error.code() == STALE_EDIT) {
                    model.addAttribute("domainError", "editor.delete.stale");
                    model.addAttribute("reloadRequired", true);
                } else {
                    showError(error, model, response);
                }
            }
        }
        return deletePage(id, editor.deletePreview(id, TourLanguage.fromLocale(locale)), model);
    }

    @GetMapping(TRANSLATION_PATH)
    String editTranslation(@PathVariable long id, @PathVariable TourLanguage language, Model model) {
        return translationPage(id, language, model);
    }

    @PostMapping(TRANSLATION_PATH)
    String saveTranslation(@PathVariable long id, @PathVariable TourLanguage language,
                           @Valid @ModelAttribute("form") Translation form, BindingResult binding,
                           Model model, HttpServletResponse response) {
        if (!binding.hasErrors()) {
            try {
                editor.saveTranslation(id, language, form.revision(), form.copy());
                return "redirect:" + translationPath(id, language);
            } catch (CatalogEditException error) {
                showError(error, model, response);
            }
        }
        return translationPage(id, language, model);
    }

    @PostMapping(TRANSLATION_PATH + "/{action:publish|withdraw}")
    String transition(@PathVariable long id, @PathVariable TourLanguage language, @PathVariable String action,
                      @Valid @ModelAttribute("transition") Transition form, BindingResult binding,
                      Model model, HttpServletResponse response) {
        if (!binding.hasErrors()) {
            try {
                editor.transition(id, language, form.revision(), "publish".equals(action) ? PUBLISHED : WITHDRAWN);
                return "redirect:" + translationPath(id, language);
            } catch (CatalogEditException error) {
                showError(error, model, response);
            }
        }
        return translationPage(id, language, model);
    }

    private String sharedPage(BlogArticle article, Model model) {
        model.addAttribute("article", article);
        model.addAttribute("path", article == null ? ROOT + "/new" : sharedPath(article.id()));
        model.addAttribute("action", article == null ? ROOT : sharedPath(article.id()));
        if (article != null) {
            model.addAttribute("creatorLogin", editor.creatorLogin(article.id()));
            model.addAttribute("deletePath", sharedPath(article.id()) + "/delete");
        }
        model.addAttribute("languages", TourLanguage.values());
        return "editor/blog-article";
    }

    private String deletePage(long id, DeletePreview preview, Model model) {
        model.addAttribute("path", sharedPath(id) + "/delete");
        model.addAttribute("itemTypeKey", "editor.delete.item.blogArticle");
        model.addAttribute("itemTitle", preview.title());
        model.addAttribute("creatorLogin", preview.creatorLogin());
        model.addAttribute("cancelPath", sharedPath(id));
        model.addAttribute("dependencies", List.of());
        model.addAttribute("canDelete", true);
        model.addAttribute("offerWithdrawal", false);
        model.addAttribute("withdrawalLinks", List.of());
        model.addAttribute("form", new DeleteConfirmationForm(preview.revision()));
        return "editor/delete-confirmation";
    }

    private String translationPage(long id, TourLanguage language, Model model) {
        var current = editor.translation(id, language);
        String revision = translationRevision(current);
        if (Boolean.TRUE.equals(model.getAttribute("reloadRequired"))
                && model.getAttribute("transition") instanceof Transition transition) {
            revision = transition.revision();
        }
        if (!model.containsAttribute("form")) {
            Copy copy = current.map(TranslationValues::copy).orElseGet(() -> new Copy(null, null, null));
            model.addAttribute("form", new Translation(copy.title(), copy.summary(),
                    RichText.sanitize(copy.body()), revision));
        } else if (model.getAttribute("form") instanceof Translation submitted) {
            model.addAttribute("form", new Translation(submitted.title(), submitted.summary(),
                    RichText.sanitize(submitted.body()), submitted.revision()));
        }
        model.addAttribute("templateId", id);
        model.addAttribute("templatePath", sharedPath(id));
        model.addAttribute("templateLabel", "editor.blog.identifier");
        model.addAttribute("copyFields", List.of("summary", "body"));
        model.addAttribute("richTextFields", Set.of("body"));
        model.addAttribute("language", language);
        model.addAttribute("path", translationPath(id, language));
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
        model.addAttribute("path", ROOT);
        model.addAttribute("domainError", "editor.error.NOT_FOUND");
        return "editor/blog";
    }
}
