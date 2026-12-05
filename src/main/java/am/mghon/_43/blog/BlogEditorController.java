package am.mghon._43.blog;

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

    private static String sharedPage(BlogArticle article, Model model) {
        model.addAttribute("article", article);
        model.addAttribute("path", article == null ? ROOT + "/new" : sharedPath(article.id()));
        model.addAttribute("action", article == null ? ROOT : sharedPath(article.id()));
        model.addAttribute("languages", TourLanguage.values());
        return "editor/blog-article";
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
                  Model model, HttpServletResponse response) {
        if (!binding.hasErrors()) {
            try {
                return "redirect:" + sharedPath(editor.create(form.articleDate()));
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

    private String translationPage(long id, TourLanguage language, Model model) {
        var current = editor.translation(id, language);
        String revision = translationRevision(current);
        if (Boolean.TRUE.equals(model.getAttribute("reloadRequired"))
                && model.getAttribute("transition") instanceof Transition transition) {
            revision = transition.revision();
        }
        if (!model.containsAttribute("form")) {
            Copy copy = current.map(TranslationValues::copy).orElseGet(() -> new Copy(null, null, null));
            model.addAttribute("form", new Translation(copy.title(), copy.summary(), copy.body(), revision));
        }
        model.addAttribute("templateId", id);
        model.addAttribute("templatePath", sharedPath(id));
        model.addAttribute("templateLabel", "editor.blog.identifier");
        model.addAttribute("copyFields", List.of("summary", "body"));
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
