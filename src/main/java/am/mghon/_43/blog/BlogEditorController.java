package am.mghon._43.blog;

import am.mghon._43.catalog.CatalogEditException;
import am.mghon._43.catalog.TourLanguage;
import am.mghon._43.foundation.DeleteConfirmationForm;
import am.mghon._43.foundation.EditorRevision;
import am.mghon._43.foundation.RichText;
import am.mghon._43.media.CoverCrop;
import am.mghon._43.media.ImageUpload;
import am.mghon._43.media.MediaPreviewConfirmation;
import am.mghon._43.media.MediaPreviewConfirmation.Review;
import am.mghon._43.media.MediaService.CoverText;
import am.mghon._43.media.MediaUpload;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.WebDataBinder;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.security.Principal;
import java.time.LocalDate;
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
        UUID formId = UUID.randomUUID();
        model.addAttribute("coverFormId", formId);
        model.addAttribute("form", new Create(null, null, null, null, formId));
        return sharedPage(null, model);
    }

    @PostMapping
    String create(@Valid @ModelAttribute("form") Create form, BindingResult binding,
                  @RequestParam(required = false) String coverAction,
                  Principal principal, Model model, HttpServletResponse response) {
        String creator = principal.getName();
        UUID formId = form.coverFormId() == null ? UUID.randomUUID() : form.coverFormId();
        model.addAttribute("coverFormId", formId);
        if (cancelCover(coverAction, form.coverConfirmation(), creator, model)) {
            return sharedPage(null, model);
        }
        if (!binding.hasErrors()) {
            try {
                Review review = reviewCover(form.cover(), form.crop(), form.coverConfirmation(), creator,
                        null, null, List.of(formId, form.articleDate()), coverAction, model, response);
                if (review != null && review.readyToSave()) {
                    long id = editor.create(form.articleDate(), creator, review.approved());
                    return "redirect:" + sharedPath(id);
                }
            } catch (CatalogEditException error) {
                showError(error, model, response);
            }
        }
        return sharedPage(null, model);
    }

    private static void showCurrentCover(SharedPreview preview, Model model) {
        preview.cover().ifPresent(cover -> model.addAttribute("cover", cover));
        model.addAttribute("coverAltMissing", preview.publishedCoverText().isEmpty()
                || preview.publishedCoverText().stream().anyMatch(text -> text.altText().isBlank()));
    }

    private static boolean hasCoverUpload(Shared form) {
        return (form.cover() != null && !form.cover().isEmpty())
                || (form.coverConfirmation() != null && !form.coverConfirmation().isBlank());
    }

    private static List<?> coverReviewValues(LocalDate date, List<CoverText> reviewed) {
        return List.of(date, reviewed.stream()
                .map(text -> List.of(text.language(), text.altText(), text.caption())).toList());
    }

    @GetMapping("/{id}")
    String editShared(@PathVariable long id, Model model) {
        var preview = editor.sharedPreview(id);
        model.addAttribute("form", new Shared(preview.article().articleDate(), preview.revision(), null, null, null, null));
        showCurrentCover(preview, model);
        return sharedPage(preview.article(), model);
    }

    @PostMapping({"/{id}", "/{id}/media/cover", "/{id}/media/cover/{operation:remove}"})
    String updateShared(@PathVariable long id, @PathVariable(required = false) String operation,
                        @Valid @ModelAttribute("form") Shared form, BindingResult binding,
                        @RequestParam(required = false) String coverAction,
                        Principal principal, Model model, HttpServletResponse response) {
        String creator = principal.getName();
        boolean remove = operation != null || "remove".equals(coverAction);
        boolean canceled = !remove && cancelCover(coverAction, form.coverConfirmation(), creator, model);
        SharedPreview current;
        try {
            current = editor.sharedPreview(id);
        } catch (CatalogEditException error) {
            confirmation.discard(form.coverConfirmation(), creator);
            throw error;
        }
        var submitted = form.coverReview() == null ? Map.<TourLanguage, CoverLanguage>of() : form.coverReview();
        var reviewed = current.publishedCoverText().stream()
                .map(text -> submitted.containsKey(text.language())
                        ? submitted.get(text.language()).text(text.language()) : text)
                .toList();
        boolean acknowledged = "confirm".equals(coverAction) && reviewed.stream()
                .allMatch(text -> submitted.containsKey(text.language()) && submitted.get(text.language()).isAcknowledged());
        var coverReview = new CoverReview(reviewed, acknowledged);

        try {
            if (!binding.hasFieldErrors("revision") && !EditorRevision.matches(form.revision(), current.revision())) {
                throw new CatalogEditException(STALE_EDIT);
            }
            if (!canceled && !binding.hasErrors()) {
                if (remove) {
                    if (hasCoverUpload(form) || !submitted.isEmpty()) {
                        model.addAttribute("coverError", "editor.blog.cover.conflictingActions");
                    } else {
                        editor.updateShared(id, form.revision(), form.articleDate(), null, coverReview, true);
                        return "redirect:" + sharedPath(id);
                    }
                } else {
                    boolean confirming = "confirm".equals(coverAction);
                    boolean previewOnly = current.cover().isPresent() && hasCoverUpload(form)
                            && (!confirming || coverReview.needsAcknowledgment());
                    if (previewOnly && confirming) {
                        model.addAttribute("coverError", "editor.blog.cover.acknowledgmentRequired");
                    }
                    Review review = reviewCover(form.cover(), form.crop(), form.coverConfirmation(), creator,
                            id, form.revision(), coverReviewValues(form.articleDate(), reviewed),
                            previewOnly ? "preview" : coverAction, model, response);
                    if (review != null && review.readyToSave()) {
                        editor.updateShared(id, form.revision(), form.articleDate(), review.approved(),
                                coverReview, false);
                        return "redirect:" + sharedPath(id);
                    }
                }
            }
        } catch (CatalogEditException error) {
            confirmation.discard((String) model.getAttribute("coverConfirmation"), creator);
            confirmation.discard(form.coverConfirmation(), creator);
            showError(error, model, response);
        }
        if (!canceled && !remove && !model.containsAttribute("coverPreview")) {
            confirmation.previewUrl(form.coverConfirmation(), creator).ifPresent(url -> {
                response.setHeader("Cache-Control", "private, no-store");
                model.addAttribute("coverPreview", url);
            });
        }
        if (!canceled && Boolean.TRUE.equals(model.getAttribute("reloadRequired"))) {
            model.addAttribute("publishedCoverReview", submitted.entrySet().stream()
                    .sorted(Map.Entry.comparingByKey()).map(entry -> entry.getValue().text(entry.getKey())).toList());
        } else if (!canceled && (model.containsAttribute("coverPreview") || !submitted.isEmpty())) {
            model.addAttribute("publishedCoverReview", reviewed);
        }
        showCurrentCover(current, model);
        return sharedPage(current.article(), model);
    }

    @PostMapping("/cover-source")
    ResponseEntity<byte[]> coverSource(@RequestParam("cover") MultipartFile file) {
        try {
            var guide = uploads.coverGuide(file);
            if (guide == null) {
                return ResponseEntity.badRequest().cacheControl(CacheControl.noStore()).build();
            }
            return ResponseEntity.ok().cacheControl(CacheControl.noStore().cachePrivate())
                    .contentType(MediaType.IMAGE_JPEG)
                    .header("Cover-Width", Integer.toString(guide.width()))
                    .header("Cover-Height", Integer.toString(guide.height()))
                    .body(guide.jpeg());
        } catch (ImageUpload.InvalidImage error) {
            return ResponseEntity.badRequest().cacheControl(CacheControl.noStore()).build();
        } catch (MediaUpload.ProcessingBusy error) {
            return ResponseEntity.status(503).cacheControl(CacheControl.noStore())
                    .header("Retry-After", Integer.toString(error.retrySeconds())).build();
        }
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

    private boolean cancelCover(String action, String token, String editor, Model model) {
        if (!"cancel".equals(action)) {
            model.addAttribute("submittedCoverConfirmation", token);
            return false;
        }
        confirmation.discard(token, editor);
        model.addAttribute("coverCanceled", true);
        return true;
    }

    private Review reviewCover(MultipartFile file, CoverCrop crop, String submittedConfirmation,
                               String principal, Long id, String revision, Object formValues, String action,
                               Model model, HttpServletResponse response) {
        try {
            Review review = confirmation.review(file, crop, submittedConfirmation, principal, id, revision,
                    formValues, "preview".equals(action));
            if (!review.readyToSave()) {
                response.setHeader("Cache-Control", "private, no-store");
                model.addAttribute("coverConfirmation", review.token());
                model.addAttribute("coverPreview", review.previewUrl());
            }
            return review;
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
