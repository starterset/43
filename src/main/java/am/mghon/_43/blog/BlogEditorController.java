package am.mghon._43.blog;

import am.mghon._43.catalog.CatalogEditException;
import am.mghon._43.catalog.TourLanguage;
import am.mghon._43.foundation.DeleteConfirmationForm;
import am.mghon._43.foundation.EditorRevision;
import am.mghon._43.foundation.RichText;
import am.mghon._43.media.ImageUpload;
import am.mghon._43.media.MediaPreviewConfirmation;
import am.mghon._43.media.MediaUpload;
import am.mghon._43.media.MediaUpload.PreparedImage;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.WebDataBinder;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.security.Principal;
import java.time.LocalDate;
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
    private final MediaUpload uploads;
    private final MediaPreviewConfirmation confirmation;

    BlogEditorController(BlogEditorService editor, MediaUpload uploads,
                         MediaPreviewConfirmation confirmation) {
        this.editor = editor;
        this.uploads = uploads;
        this.confirmation = confirmation;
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
        model.addAttribute("form", new Create(null, null, null));
        return sharedPage(null, model);
    }

    @PostMapping
    String create(@Valid @ModelAttribute("form") Create form, BindingResult binding,
                  Principal principal, Model model, HttpServletResponse response) {
        if (!binding.hasErrors()) {
            try {
                String creator = principal == null ? null : principal.getName();
                PreparedImage cover = prepareCover(form.cover(), form.coverConfirmation(), creator,
                        null, null, form.articleDate(), model, response);
                if (!model.containsAttribute("coverPreview") && !model.containsAttribute("coverError")) {
                    long id = editor.create(form.articleDate(), creator, cover);
                    confirmation.discard(form.coverConfirmation(), creator);
                    return "redirect:" + sharedPath(id);
                }
            } catch (CatalogEditException error) {
                showError(error, model, response);
            }
        }
        return sharedPage(null, model);
    }

    @PostMapping("/cover-preview/cancel")
    String cancelNewCoverPreview(@Valid @ModelAttribute CancelCoverPreview form, Principal principal) {
        confirmation.discard(form.coverConfirmation(), principal.getName());
        return "redirect:" + ROOT + "/new";
    }

    @PostMapping("/{id}/cover-preview/cancel")
    String cancelSharedCoverPreview(@PathVariable long id, @Valid @ModelAttribute CancelCoverPreview form,
                                    Principal principal) {
        confirmation.discard(form.coverConfirmation(), principal.getName());
        return "redirect:" + sharedPath(id);
    }

    @GetMapping("/{id}")
    String editShared(@PathVariable long id, Model model) {
        var preview = editor.sharedPreview(id);
        model.addAttribute("form", new Shared(preview.article().articleDate(), preview.revision(), null, null));
        model.addAttribute("cover", preview.cover().orElse(null));
        return sharedPage(preview.article(), model);
    }

    @PostMapping("/{id}")
    String updateShared(@PathVariable long id, @Valid @ModelAttribute("form") Shared form, BindingResult binding,
                        Principal principal, Model model, HttpServletResponse response) {
        String creator = principal == null ? null : principal.getName();
        if (!binding.hasFieldErrors("revision")) {
            try {
                // An invalid date still needs a revision check before the form is redisplayed.
                PreparedImage cover = binding.hasErrors() ? null : prepareCover(form.cover(),
                        form.coverConfirmation(), creator,
                        id, form.revision(), form.articleDate(), model, response);
                if (!model.containsAttribute("coverPreview") && !model.containsAttribute("coverError")) {
                    editor.updateShared(id, form.revision(), binding.hasErrors() ? null : form.articleDate(), cover);
                    confirmation.discard(form.coverConfirmation(), creator);
                    return "redirect:" + sharedPath(id);
                }
                editor.checkSharedRevision(id, form.revision());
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
        model.addAttribute("cancelCoverPreviewPath", (article == null ? ROOT : sharedPath(article.id()))
                + "/cover-preview/cancel");
        if (article != null) {
            model.addAttribute("creatorLogin", editor.creatorLogin(article.id()));
            if (!model.containsAttribute("cover")) {
                editor.cover(article.id()).ifPresent(cover -> model.addAttribute("cover", cover));
            }
            model.addAttribute("deletePath", sharedPath(article.id()) + "/delete");
        }
        model.addAttribute("languages", TourLanguage.values());
        return "editor/blog-article";
    }

    private PreparedImage prepareCover(MultipartFile file, String submittedConfirmation, String principal,
                                       Long id, String revision, LocalDate date, Model model,
                                       HttpServletResponse response) {
        try {
            PreparedImage cover = uploads.prepareCover(file);
            if (cover == null) {
                if (submittedConfirmation != null && !submittedConfirmation.isBlank()) {
                    model.addAttribute("coverError", "editor.blog.cover.reselect");
                }
                return null;
            }
            if (cover.needsPreview() || (submittedConfirmation != null && !submittedConfirmation.isBlank())) {
                String token = confirmation.issue(principal, id, revision, date, cover);
                if (!EditorRevision.matches(submittedConfirmation, token) || !confirmation.hasPreview(token, principal)) {
                    response.setHeader("Cache-Control", "private, no-store");
                    model.addAttribute("coverConfirmation", token);
                    model.addAttribute("coverPreview", confirmation.show(token, principal, cover));
                    return null;
                }
            }
            return cover;
        } catch (ImageUpload.InvalidImage error) {
            model.addAttribute("coverError", "editor.blog.cover." + error.reason());
            return null;
        } catch (MediaUpload.ProcessingBusy error) {
            response.setStatus(503);
            response.setHeader("Retry-After", Integer.toString(error.retrySeconds()));
            model.addAttribute("coverError", "editor.blog.cover.busy");
            return null;
        }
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
        var preview = editor.translationPreview(id, language);
        var current = preview.values();
        String revision = preview.revision();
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
