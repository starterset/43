package am.mghon._43.blog;

import am.mghon._43.catalog.CatalogEditException;
import am.mghon._43.catalog.TourLanguage;
import am.mghon._43.foundation.DeleteConfirmationForm;
import am.mghon._43.foundation.RichText;
import am.mghon._43.media.CoverEditor;
import am.mghon._43.media.ImageUpload;
import am.mghon._43.media.InlineImageService;
import am.mghon._43.media.MediaUpload;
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
import java.util.*;

import static am.mghon._43.blog.BlogEditorForms.*;
import static am.mghon._43.blog.BlogEditorService.*;
import static am.mghon._43.catalog.CatalogEditException.Code.NOT_FOUND;
import static am.mghon._43.catalog.CatalogEditException.Code.STALE_EDIT;
import static am.mghon._43.catalog.TranslationStatus.PUBLISHED;
import static am.mghon._43.catalog.TranslationStatus.WITHDRAWN;

@Controller
@RequestMapping(BlogEditorController.ROOT)
class BlogEditorController {
    static final String ROOT = "/staff/editor/blog";
    private static final String TRANSLATION_PATH = "/{id}/translations/{language}";

    private final BlogEditorService editor;
    private final CoverEditor covers;
    private final InlineImageService inlineImages;

    BlogEditorController(BlogEditorService editor, CoverEditor covers, InlineImageService inlineImages) {
        this.editor = editor;
        this.covers = covers;
        this.inlineImages = inlineImages;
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
        UUID formId = UUID.randomUUID();
        model.addAttribute("coverFormId", formId);
        model.addAttribute("form", new Create(null, null, null, null, formId));
        return sharedPage(null, model);
    }

    @PostMapping
    String create(@Valid @ModelAttribute("form") Create form, BindingResult binding,
                  @RequestParam(required = false) String coverAction,
                  Principal principal, Model model, HttpServletResponse response) {
        try {
            var review = covers.reviewCreation(ROOT, form, binding, Optional.ofNullable(form.articleDate()),
                    coverAction, principal.getName(), model, response);
            if (review.isPresent()) {
                long id = editor.create(form.articleDate(), principal.getName(), review.orElseThrow().approved());
                return "redirect:" + sharedPath(id);
            }
        } catch (CatalogEditException error) {
            showError(error, model, response);
        }
        return sharedPage(null, model);
    }

    @GetMapping("/{id}")
    String editShared(@PathVariable long id, Model model) {
        var preview = editor.sharedPreview(id);
        model.addAttribute("form", new Shared(preview.article().articleDate(), preview.revision(), null, null, null, null));
        covers.showCurrent(preview.cover(), model);
        return sharedPage(preview.article(), model);
    }

    @PostMapping({"/{id}", "/{id}/media/cover", "/{id}/media/cover/{operation:remove}"})
    String updateShared(@PathVariable long id, @PathVariable(required = false) String operation,
                        @Valid @ModelAttribute("form") Shared form, BindingResult binding,
                        @RequestParam(required = false) String coverAction,
                        Principal principal, Model model, HttpServletResponse response) {
        String creator = principal.getName();
        SharedPreview current;
        try {
            current = editor.sharedPreview(id);
            var change = covers.reviewUpdate(ROOT, id, form, binding, Optional.ofNullable(form.articleDate()),
                    operation == null ? coverAction : operation, creator, current.revision(), current.cover(),
                    model, response);
            if (change.isPresent()) {
                editor.updateShared(id, form.revision(), form.articleDate(), change.orElseThrow());
                return "redirect:" + sharedPath(id);
            }
        } catch (CatalogEditException error) {
            covers.failed(form, creator, error, model);
            showError(error, model, response);
            current = editor.sharedPreview(id);
        }
        covers.showCurrent(current.cover(), model);
        return sharedPage(current.article(), model);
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
                editor.saveTranslation(id, language, form.revision(), form.copy(), form.inlineAltTexts(),
                        form.inlineCaptions());
                return "redirect:" + translationPath(id, language);
            } catch (CatalogEditException error) {
                showError(error, model, response);
            }
        }
        return translationPage(id, language, model);
    }

    @PostMapping(TRANSLATION_PATH + "/inline-image")
    String uploadBodyImage(@PathVariable long id, @PathVariable TourLanguage language,
                           @Valid @ModelAttribute("form") Translation form, BindingResult binding,
                           @RequestParam(required = false) MultipartFile inlineImage,
                           @RequestParam(required = false) String inlineImageAlt,
                           @RequestParam(required = false) String inlineImageCaption,
                           @RequestParam(required = false) String inlineImageConfirmation,
                           @RequestParam(required = false) String inlineImageAction,
                           Principal principal, Model model, HttpServletResponse response) {
        response.setHeader("Cache-Control", "private, no-store");
        model.addAttribute("inlineImageAlt", inlineImageAlt == null ? "" : inlineImageAlt);
        model.addAttribute("inlineImageCaption", inlineImageCaption == null ? "" : inlineImageCaption);
        model.addAttribute("inlineImageConfirmation", inlineImageConfirmation);
        if (binding.hasErrors()) {
            inlineImages.previewUrl(inlineImageConfirmation, principal.getName())
                    .ifPresent(url -> model.addAttribute("inlineImagePreview", url));
        } else if ("cancel".equals(inlineImageAction)) {
            inlineImages.discardPreview(inlineImageConfirmation, principal.getName());
            model.addAttribute("inlineImageConfirmation", null);
        } else {
            try {
                var review = inlineImages.reviewUpload(inlineImage, inlineImageConfirmation, principal.getName(), id,
                        form.revision(), Arrays.asList(form.title(), form.summary(), form.body(),
                                form.inlineAltTexts(), form.inlineCaptions(), inlineImageAlt, inlineImageCaption),
                        !"confirm".equals(inlineImageAction));
                if (review.readyToSave() && review.approved() != null) {
                    editor.addArticleBodyImage(id, language, form.revision(), review.approved(), inlineImageAlt,
                            inlineImageCaption);
                    String revision = editor.translationPreview(id, language).revision();
                    model.addAttribute("form", new Translation(form.title(), form.summary(), form.body(), revision,
                            form.inlineAltTexts(), form.inlineCaptions()));
                    model.addAttribute("inlineImageConfirmation", null);
                } else if (review.previewUrl() != null) {
                    model.addAttribute("inlineImageConfirmation", review.token());
                    model.addAttribute("inlineImagePreview", review.previewUrl());
                }
            } catch (ImageUpload.InvalidImage error) {
                model.addAttribute("inlineImageError", "editor.blog.inline." + error.reason());
                inlineImages.previewUrl(inlineImageConfirmation, principal.getName())
                        .ifPresent(url -> model.addAttribute("inlineImagePreview", url));
            } catch (MediaUpload.ProcessingBusy error) {
                response.setStatus(HttpStatus.SERVICE_UNAVAILABLE.value());
                response.setHeader("Retry-After", Integer.toString(error.retrySeconds()));
                model.addAttribute("inlineImageError", "editor.blog.inline.busy");
                inlineImages.previewUrl(inlineImageConfirmation, principal.getName())
                        .ifPresent(url -> model.addAttribute("inlineImagePreview", url));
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
        model.addAttribute("coverActionPath", model.getAttribute("action"));
        model.addAttribute("coverSourcePath", ROOT + "/cover-source");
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
                    RichText.sanitize(submitted.body()), submitted.revision(), submitted.inlineAltTexts(),
                    submitted.inlineCaptions()));
        }
        model.addAttribute("templateId", id);
        model.addAttribute("templatePath", sharedPath(id));
        model.addAttribute("templateLabel", "editor.blog.identifier");
        model.addAttribute("copyFields", List.of("summary", "body"));
        model.addAttribute("richTextFields", Set.of("body"));
        model.addAttribute("language", language);
        model.addAttribute("path", translationPath(id, language));
        model.addAttribute("inlineImagePath", translationPath(id, language) + "/inline-image");
        var imageForm = (Translation) model.getAttribute("form");
        model.addAttribute("inlineImages", inlineImages.editorImages(id, language, imageForm.inlineAltTexts(),
                imageForm.inlineCaptions()));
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
