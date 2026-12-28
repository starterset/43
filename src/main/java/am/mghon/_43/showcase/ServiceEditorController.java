package am.mghon._43.showcase;

import am.mghon._43.catalog.CatalogEditException;
import am.mghon._43.catalog.TourLanguage;
import am.mghon._43.foundation.DeleteConfirmationForm;
import am.mghon._43.foundation.EditorRevision;
import am.mghon._43.foundation.RichText;
import am.mghon._43.media.*;
import am.mghon._43.media.InlineImageService.GalleryAction;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.WebDataBinder;
import org.springframework.web.bind.annotation.*;

import java.security.Principal;
import java.util.*;

import static am.mghon._43.catalog.CatalogEditException.Code.*;
import static am.mghon._43.catalog.TranslationStatus.PUBLISHED;
import static am.mghon._43.catalog.TranslationStatus.WITHDRAWN;
import static am.mghon._43.showcase.ServiceEditorForms.*;
import static am.mghon._43.showcase.ServiceEditorService.*;

@Controller
@RequestMapping(ServiceEditorController.ROOT)
class ServiceEditorController {
    static final String ROOT = "/staff/editor/services";
    private static final String TRANSLATION_PATH = "/{id}/translations/{language}";

    private final ServiceEditorService editor;

    private final CoverEditor covers;
    private final InlineImageService inlineImages;
    private final InlineCaptionConflicts captionConflicts;

    ServiceEditorController(ServiceEditorService editor, CoverEditor covers, InlineImageService inlineImages,
                            InlineCaptionConflicts captionConflicts) {
        this.editor = editor;
        this.covers = covers;
        this.inlineImages = inlineImages;
        this.captionConflicts = captionConflicts;
    }

    private static void showError(CatalogEditException error, Model model, HttpServletResponse response) {
        if (error.code() == NOT_FOUND) {
            throw error;
        }
        if (error.code() == STALE_EDIT) {
            response.setStatus(HttpStatus.CONFLICT.value());
        }
        model.addAttribute("domainError", "editor.error." + error.code().name());
        model.addAttribute("errorFields", error.fields());
    }

    private static String sharedPath(UUID publicId) {
        return ROOT + "/" + publicId;
    }

    private static String translationPath(UUID publicId, TourLanguage language) {
        return sharedPath(publicId) + "/translations/" + language.name();
    }

    private static UUID parsePublicId(String reference) {
        try {
            UUID publicId = UUID.fromString(reference);
            if (publicId.toString().equalsIgnoreCase(reference)) {
                return publicId;
            }
        } catch (IllegalArgumentException invalid) {
            throw new CatalogEditException(NOT_FOUND);
        }
        throw new CatalogEditException(NOT_FOUND);
    }

    private long internalId(String reference) {
        return editor.template(parsePublicId(reference)).id();
    }

    @InitBinder
    void configureBinding(WebDataBinder binder) {
        binder.setDeclarativeBinding(true);
    }

    @GetMapping
    String list(Model model) {
        model.addAttribute("path", ROOT);
        model.addAttribute("createActionPath", ROOT + "/new");
        model.addAttribute("createActionLabel", "editor.service.new");
        model.addAttribute("templates", editor.list());
        return "editor/services";
    }

    @GetMapping("/new")
    String newService(Locale locale, Model model) {
        UUID formId = UUID.randomUUID();
        model.addAttribute("coverFormId", formId);
        model.addAttribute("form", new Create(null, null, null, null, null, formId));
        return sharedPage(null, locale, model);
    }

    @PostMapping
    String create(@Valid @ModelAttribute("form") Create form, BindingResult binding,
                  @RequestParam(required = false) String coverAction,
                  Principal principal, Locale locale, Model model, HttpServletResponse response) {
        String creator = principal.getName();
        try {
            var review = covers.reviewCreation(ROOT, form, binding,
                    List.of(Optional.ofNullable(form.serviceKey()), Optional.ofNullable(form.order())),
                    coverAction, creator, model, response);
            if (review.isPresent()) {
                long id = editor.create(form.serviceKey(), Objects.requireNonNull(form.order()), creator,
                        review.orElseThrow().approved());
                return "redirect:" + sharedPath(editor.template(id).publicId());
            }
        } catch (CatalogEditException error) {
            showError(error, model, response);
        }
        return sharedPage(null, locale, model);
    }

    @GetMapping("/{id}")
    String editShared(@PathVariable("id") String reference, Locale locale, Model model) {
        long id = internalId(reference);
        var current = editor.sharedPreview(id);
        model.addAttribute("form", new Shared(current.template().displayOrder(), current.revision(),
                null, null, null, null));
        covers.showCurrent(current.cover(), model);
        return sharedPage(current.template(), locale, model);
    }

    @PostMapping({"/{id}", "/{id}/media/cover", "/{id}/media/cover/{operation:remove}"})
    String updateShared(@PathVariable("id") String reference, @PathVariable(required = false) String operation,
                        @Valid @ModelAttribute("form") Shared form, BindingResult binding,
                        @RequestParam(required = false) String coverAction,
                        Principal principal, Locale locale, Model model, HttpServletResponse response) {
        UUID publicId = parsePublicId(reference);
        long id = editor.template(publicId).id();
        String creator = principal.getName();
        SharedPreview current;
        try {
            current = editor.sharedPreview(id);
            var change = covers.reviewUpdate(ROOT, id, form, binding, Optional.ofNullable(form.order()),
                    operation == null ? coverAction : operation, creator, current.revision(), current.cover(),
                    model, response);
            if (change.isPresent()) {
                editor.updateShared(id, form.revision(), Objects.requireNonNull(form.order()), change.orElseThrow());
                return "redirect:" + sharedPath(publicId);
            }
        } catch (CatalogEditException error) {
            covers.failed(form, creator, error, model);
            showError(error, model, response);
            current = editor.sharedPreview(id);
        }
        covers.showCurrent(current.cover(), model);
        return sharedPage(current.template(), locale, model);
    }

    @GetMapping("/{id}/delete")
    String confirmDelete(@PathVariable("id") String reference, Locale locale, Model model) {
        UUID publicId = parsePublicId(reference);
        long id = editor.template(publicId).id();
        DeletePreview preview = editor.deletePreview(id, TourLanguage.fromLocale(locale));
        return deletePage(publicId, preview, preview.dependencies(), model);
    }

    @PostMapping("/{id}/delete")
    String delete(@PathVariable("id") String reference,
                  @Valid @ModelAttribute("form") DeleteConfirmationForm form,
                  BindingResult binding, Locale locale, Model model, HttpServletResponse response) {
        UUID publicId = parsePublicId(reference);
        long id = editor.template(publicId).id();
        List<String> extraDependencies = List.of();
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
                } else if (error.code() == DELETE_BLOCKED) {
                    model.addAttribute("domainError", "editor.delete.blocked");
                    extraDependencies = error.fields();
                } else {
                    showError(error, model, response);
                }
            }
        }
        DeletePreview preview = editor.deletePreview(id, TourLanguage.fromLocale(locale));
        List<String> dependencies = preview.dependencies().isEmpty() ? extraDependencies : preview.dependencies();
        return deletePage(publicId, preview, dependencies, model);
    }

    @GetMapping(TRANSLATION_PATH)
    String editTranslation(@PathVariable("id") String reference, @PathVariable TourLanguage language, Principal principal,
                           HttpSession session, Model model) {
        UUID publicId = parsePublicId(reference);
        return translationPage(editor.template(publicId), language, principal, session, model);
    }

    @PostMapping(TRANSLATION_PATH)
    String saveTranslation(@PathVariable("id") String reference, @PathVariable TourLanguage language,
                           @Valid @ModelAttribute("form") Translation form, BindingResult binding,
                           Principal principal, HttpSession session, Model model, HttpServletResponse response) {
        UUID publicId = parsePublicId(reference);
        var template = editor.template(publicId);
        long id = template.id();
        if (!binding.hasErrors()) {
            try {
                var conflicts = captionConflicts.updateInput(session, principal.getName(), MediaService.CoverOwner.SERVICE,
                        id, language, form.inlineCaptions(), form.captionConflictChoices());
                editor.saveTranslation(id, language, form.revision(), form.copy(),
                        form.inlineAltTexts(), form.inlineCaptions(), conflicts, form.captionConflictChoices());
                captionConflicts.clear(session, principal.getName(), MediaService.CoverOwner.SERVICE, id, language);
                return "redirect:" + translationPath(publicId, language);
            } catch (InlineImageService.StaleCaptionConflictsException error) {
                response.setStatus(HttpStatus.CONFLICT.value());
                var current = editor.translation(id, language);
                String revision = editor.translationRevision(id, current);
                String bodyRevision = inlineImages.bodyRevision(MediaService.CoverOwner.SERVICE, id);
                var choices = new LinkedHashMap<>(form.captionConflictChoices());
                error.latestCaptions().keySet().forEach(choices::remove);
                captionConflicts.refresh(session, principal.getName(), MediaService.CoverOwner.SERVICE, id, language,
                        revision, bodyRevision, error.latestCaptions(), error.submittedCaptions(), choices);
                model.addAttribute("captionConflictStale", true);
                model.addAttribute("form", new Translation(form.title(), form.summary(), form.description(),
                        form.callToAction(), form.inlineAltTexts(), error.submittedCaptions(), choices, revision));
            } catch (CatalogEditException error) {
                showError(error, model, response);
            }
        }
        return translationPage(template, language, principal, session, model);
    }

    @PostMapping(TRANSLATION_PATH + "/media/{imageId}/replace")
    String replaceBodyImage(@PathVariable("id") String reference, @PathVariable TourLanguage language,
                            @PathVariable UUID imageId,
                            @Valid @ModelAttribute("form") Translation form, BindingResult binding,
                            @Valid @ModelAttribute("bodyReplacement") BodyReplacementForm replacement,
                            BindingResult replacementBinding, Principal principal, HttpSession session,
                            Model model, HttpServletResponse response) {
        UUID publicId = parsePublicId(reference);
        var template = editor.template(publicId);
        long id = template.id();
        response.setHeader("Cache-Control", "private, no-store");
        model.addAttribute("bodyReplacementImageId", imageId);
        if (binding.hasErrors() || replacementBinding.hasErrors()) {
            model.addAttribute("bodyReplacementError", "editor.mediaReplacement.invalid");
            return translationPage(template, language, principal, session, model);
        }
        try {
            var preview = inlineImages.reviewBodyReplacement(MediaService.CoverOwner.SERVICE, id, imageId,
                    replacement, principal.getName(), form.revision(),
                    Arrays.asList(form.title(), form.summary(), form.description(), form.callToAction(),
                            form.inlineAltTexts(), form.inlineCaptions(), form.captionConflictChoices()),
                    editor.publishedBodyFields(id));
            if (preview.cancelled()) {
                model.addAttribute("bodyReplacement", new BodyReplacementForm(null, null, "preview", Map.of()));
                model.addAttribute("bodyReplacementImageId", null);
                model.addAttribute("bodyReplacementLanguages", List.of());
                model.addAttribute("bodyReplacementPreviewUrl", null);
            } else {
                model.addAttribute("bodyReplacementPreview", preview.review());
                model.addAttribute("bodyReplacementLanguages", preview.languages());
                model.addAttribute("bodyReplacementPreviewUrl",
                        preview.review() == null ? null : preview.review().previewUrl());
                model.addAttribute("bodyReplacementError", preview.errorKey());
                model.addAttribute("bodyReplacementDuplicateImageId", preview.duplicateImageId());
                model.addAttribute("bodyReplacement", new BodyReplacementForm(null,
                        preview.review() == null ? null : preview.review().token(), "confirm",
                        replacement.bodyReplacementReview()));
                if ("confirm".equals(replacement.bodyReplacementAction())
                        && preview.review() != null && preview.review().approved() == null
                        && preview.review().previewUrl() != null) {
                    response.setStatus(HttpStatus.CONFLICT.value());
                }
                if (preview.review() != null && preview.review().approved() != null) {
                    var result = editor.replaceBodyImage(id, language, form.revision(), imageId,
                            preview.contextRevision(), preview.review().approved(), replacement.bodyReplacementReview());
                    String savedRevision = editor.translationRevision(id, editor.translation(id, language));
                    String savedBodyRevision = inlineImages.bodyRevision(MediaService.CoverOwner.SERVICE, id);
                    var changes = new LinkedHashMap<UUID, InlineCaptionConflicts.CaptionChange>();
                    var previous = result.commit().previous().get(language);
                    var reviewed = result.commit().reviewed().get(language);
                    if (previous != null && reviewed != null) {
                        changes.put(imageId, new InlineCaptionConflicts.CaptionChange(previous.caption(),
                                reviewed.caption()));
                    }
                    captionConflicts.recordReplacement(session, principal.getName(), MediaService.CoverOwner.SERVICE,
                            id, language, savedRevision, savedBodyRevision, changes,
                            form.inlineCaptions(), form.captionConflictChoices());
                    model.addAttribute("form", new Translation(form.title(), form.summary(), form.description(),
                            form.callToAction(), form.inlineAltTexts(), form.inlineCaptions(),
                            form.captionConflictChoices(), savedRevision));
                    model.addAttribute("bodyReplacement", new BodyReplacementForm(null, null, "preview", Map.of()));
                    model.addAttribute("bodyReplacementImageId", null);
                    model.addAttribute("bodyReplacementLanguages", List.of());
                    model.addAttribute("bodyReplacementPreviewUrl", null);
                    model.addAttribute("bodyReplacementPreview", null);
                    model.addAttribute("bodyReplacementComplete", true);
                }
            }
        } catch (MediaService.DuplicateBodyImage error) {
            response.setStatus(HttpStatus.CONFLICT.value());
            model.addAttribute("bodyReplacementError", "editor.blog.inline.duplicate");
            model.addAttribute("bodyReplacementDuplicateImageId", error.imageId());
        } catch (CatalogEditException error) {
            showError(error, model, response);
            if (error.code() == STALE_EDIT) {
                model.addAttribute("bodyReplacementError", "editor.error.STALE_EDIT");
            } else if (error.code() == CatalogEditException.Code.INVALID_VALUE
                    && "confirm".equals(replacement.bodyReplacementAction())) {
                model.addAttribute("bodyReplacementError", "editor.mediaReplacement.acknowledgmentRequired");
            }
        }
        return translationPage(template, language, principal, session, model);
    }

    @PostMapping(TRANSLATION_PATH + "/gallery/{imageId}/{action}")
    String manageGallery(@PathVariable("id") String reference, @PathVariable TourLanguage language,
                         @PathVariable UUID imageId,
                         @PathVariable GalleryAction action, @ModelAttribute("form") Translation form,
                         BindingResult binding, @RequestParam(required = false) String galleryConfirmation,
                         @RequestHeader(name = "HX-Request", defaultValue = "false") boolean htmx,
                         Principal principal, HttpSession session, Model model, HttpServletResponse response) {
        UUID publicId = parsePublicId(reference);
        var template = editor.template(publicId);
        long id = template.id();
        response.setHeader("Cache-Control", "private, no-store");
        if (!binding.hasErrors()) {
            try {
                var result = editor.manageGallery(id, language, form.revision(), action, imageId, galleryConfirmation,
                        Map.of("title", Objects.toString(form.title(), ""),
                                "summary", Objects.toString(form.summary(), ""),
                                "description", Objects.toString(form.description(), ""),
                                "callToAction", Objects.toString(form.callToAction(), "")),
                        form.inlineCaptions());
                String savedRevision = editor.translationRevision(id, editor.translation(id, language));
                model.addAttribute("form", new Translation(form.title(), form.summary(), form.description(), form.callToAction(), result.retained(form.inlineAltTexts(), imageId),
                        result.retained(form.inlineCaptions(), imageId), form.captionConflictChoices(), savedRevision));
                String bodyRevision = inlineImages.bodyRevision(MediaService.CoverOwner.SERVICE, id);
                if (result.deleted()) {
                    captionConflicts.removeImage(session, principal.getName(), MediaService.CoverOwner.SERVICE, id,
                            language, imageId, savedRevision, bodyRevision);
                } else {
                    captionConflicts.rebase(session, principal.getName(), MediaService.CoverOwner.SERVICE, id,
                            language, savedRevision, bodyRevision);
                }
                model.addAttribute("galleryResult", result);
                model.addAttribute("galleryImageId", imageId);
                if (action == GalleryAction.CONFIRM && !result.references().isEmpty()) {
                    response.setStatus(HttpStatus.CONFLICT.value());
                }
            } catch (CatalogEditException error) {
                if (error.code() != STALE_EDIT) {
                    throw error;
                }
                response.setStatus(HttpStatus.CONFLICT.value());
                model.addAttribute("reloadRequired", true);
            }
        } else {
            model.addAttribute("galleryInvalid", true);
        }
        model.addAttribute("galleryRequest", true);
        String page = translationPage(template, language, principal, session, model);
        return htmx ? page + " :: gallery" : page;
    }

    @PostMapping(TRANSLATION_PATH + "/{action:publish|withdraw}")
    String transition(@PathVariable("id") String reference, @PathVariable TourLanguage language,
                      @PathVariable String action,
                      @Valid @ModelAttribute("transition") Transition form, BindingResult binding,
                      Principal principal, HttpSession session, Model model, HttpServletResponse response) {
        UUID publicId = parsePublicId(reference);
        var template = editor.template(publicId);
        long id = template.id();
        if (!binding.hasErrors()) {
            try {
                editor.transition(id, language, form.revision(), "publish".equals(action) ? PUBLISHED : WITHDRAWN);
                return "redirect:" + translationPath(publicId, language);
            } catch (CatalogEditException error) {
                showError(error, model, response);
            }
        }
        return translationPage(template, language, principal, session, model);
    }

    private String sharedPage(ServiceTemplate template, Locale locale, Model model) {
        model.addAttribute("template", template);
        model.addAttribute("path", template == null ? ROOT + "/new" : sharedPath(template.publicId()));
        model.addAttribute("action", template == null ? ROOT : sharedPath(template.publicId()));
        model.addAttribute("coverActionPath", model.getAttribute("action"));
        model.addAttribute("coverSourcePath", ROOT + "/cover-source");
        if (template != null) {
            model.addAttribute("creatorLogin", editor.creatorLogin(template.id()));
            model.addAttribute("deletePath", sharedPath(template.publicId()) + "/delete");
            var editions = editor.languageEditions(template.id());
            model.addAttribute("editions", editions);
            TourLanguage currentLanguage = TourLanguage.fromLocale(locale);
            model.addAttribute("serviceTitle", editions.stream()
                    .filter(edition -> edition.language() == currentLanguage)
                    .map(ServiceEditorService.LanguageEdition::title)
                    .filter(title -> title != null && !title.isBlank())
                    .findFirst().orElse(null));
        }
        model.addAttribute("languages", TourLanguage.values());
        return "editor/service";
    }

    private String deletePage(UUID publicId, DeletePreview preview, List<String> dependencies, Model model) {
        model.addAttribute("path", sharedPath(publicId) + "/delete");
        model.addAttribute("itemTypeKey", "editor.delete.item.service");
        model.addAttribute("itemTitle", preview.title());
        model.addAttribute("creatorLogin", preview.creatorLogin());
        model.addAttribute("cancelPath", sharedPath(publicId));
        model.addAttribute("dependencies", dependencies);
        model.addAttribute("canDelete", dependencies.isEmpty());
        model.addAttribute("offerWithdrawal", dependencies.contains("inquiries"));
        model.addAttribute("withdrawalLinks", preview.publishedLanguages().stream()
                .map(lang -> new WithdrawalLink(lang, translationPath(publicId, lang)))
                .toList());
        model.addAttribute("form", new DeleteConfirmationForm(preview.revision()));
        return "editor/delete-confirmation";
    }

    private String translationPage(ServiceTemplate template, TourLanguage language, Principal principal,
                                   HttpSession session, Model model) {
        UUID publicId = template.publicId();
        long id = template.id();
        var current = editor.translation(id, language);
        String revision = editor.translationRevision(id, current);
        Translation form;
        if (model.getAttribute("form") instanceof Translation submitted) {
            form = submitted;
        } else {
            Copy copy = current.map(TranslationValues::copy).orElseGet(() -> new Copy(null, null, null, null));
            form = new Translation(copy.title(), copy.summary(), copy.description(), copy.callToAction(), revision);
            model.addAttribute("form", form);
        }
        model.addAttribute("templatePublicId", publicId);
        model.addAttribute("templatePath", sharedPath(publicId));
        model.addAttribute("templateTitle", template.serviceKey());
        model.addAttribute("templateLabel", "editor.service.identifier");
        model.addAttribute("copyFields", List.of("summary", "description", "callToAction"));
        var copy = form.copy();
        var richTextCopy = Map.of("summary", RichText.sanitizeForRender(copy.summary()),
                "description", RichText.sanitizeForRender(copy.description()),
                "callToAction", RichText.sanitizeForRender(copy.callToAction()));
        model.addAttribute("language", language);
        model.addAttribute("path", translationPath(publicId, language));
        model.addAttribute("bodyReplacementPath", translationPath(publicId, language) + "/media");
        if (!model.containsAttribute("bodyReplacement")) {
            model.addAttribute("bodyReplacement", new BodyReplacementForm(null, null, "preview", Map.of()));
        }
        model.addAttribute("translationStatus", current.map(TranslationValues::status).orElse(null));
        model.addAttribute("currentRevision", revision);
        model.addAttribute("richTextCopy", richTextCopy);
        model.addAttribute("richTextFields", richTextCopy.keySet());
        model.addAttribute("inlineMarkerFields", List.of("description"));
        model.addAttribute("inlineImages", inlineImages.editorImages(MediaService.CoverOwner.SERVICE, id, language,
                form.inlineAltTexts(), form.inlineCaptions()));
        var state = captionConflicts.current(session, principal.getName(), MediaService.CoverOwner.SERVICE,
                id, language);
        String bodyRevision = inlineImages.bodyRevision(MediaService.CoverOwner.SERVICE, id);
        if (state != null && EditorRevision.matches(state.bodyRevision(), bodyRevision)) {
            state = captionConflicts.rebase(session, principal.getName(), MediaService.CoverOwner.SERVICE,
                    id, language, revision, bodyRevision);
        }
        model.addAttribute("captionConflicts", state == null ? List.of() : state.conflicts().values());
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
        return "editor/services";
    }

    public record WithdrawalLink(TourLanguage language, String href) {
    }
}
