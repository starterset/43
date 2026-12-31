package am.mghon._43.showcase;

import am.mghon._43.catalog.CatalogEditException;
import am.mghon._43.catalog.TourLanguage;
import am.mghon._43.foundation.*;
import am.mghon._43.media.*;
import am.mghon._43.media.InlineImageService.GalleryAction;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import jakarta.validation.Valid;
import org.springframework.context.MessageSource;
import org.springframework.context.i18n.LocaleContextHolder;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.util.MultiValueMap;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.WebDataBinder;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.security.Principal;
import java.util.*;

import static am.mghon._43.catalog.CatalogEditException.Code.*;
import static am.mghon._43.catalog.LanguageEditionStatus.PUBLISHED;
import static am.mghon._43.catalog.LanguageEditionStatus.WITHDRAWN;
import static am.mghon._43.showcase.ServiceEditorForms.*;
import static am.mghon._43.showcase.ServiceEditorService.*;

@Controller
@RequestMapping(ServiceEditorController.ROOT)
class ServiceEditorController {
    static final String ROOT = "/staff/editor/services";
    private static final String LANGUAGE_EDITION_PATH = "/{id}/editions/{language}";

    private final ServiceEditorService editor;

    private final CoverEditor covers;
    private final InlineImageService inlineImages;
    private final InlineCaptionConflicts captionConflicts;
    private final MessageSource messages;

    ServiceEditorController(ServiceEditorService editor, CoverEditor covers, InlineImageService inlineImages,
                            InlineCaptionConflicts captionConflicts, MessageSource messages) {
        this.editor = editor;
        this.covers = covers;
        this.inlineImages = inlineImages;
        this.captionConflicts = captionConflicts;
        this.messages = messages;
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

    private static String sharedPath(UUID publicId) {
        return ROOT + "/" + publicId;
    }

    private static String languageEditionPath(UUID publicId, TourLanguage language) {
        return languageEditionPathBase(publicId) + "/" + language.name();
    }

    private static String languageEditionPathBase(UUID publicId) {
        return sharedPath(publicId) + "/editions";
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
        return sharedPage(current, locale, model);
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
        return sharedPage(current, locale, model);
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

    @GetMapping(LANGUAGE_EDITION_PATH)
    String editLanguageEdition(@PathVariable("id") String reference, @PathVariable TourLanguage language, Principal principal,
                           HttpSession session, Model model,
                           @RequestParam(required = false) TourLanguage copyFromLanguage) {
        UUID publicId = parsePublicId(reference);
        return languageEditionPage(editor.template(publicId), language, principal, session, model, copyFromLanguage);
    }

    @GetMapping(LANGUAGE_EDITION_PATH + "/reference/{referenceLanguage}")
    String readOnlyLanguageEditionReference(@PathVariable("id") String reference, @PathVariable TourLanguage language,
                                            @PathVariable TourLanguage referenceLanguage, Model model,
                                            HttpServletResponse response) {
        if (language == referenceLanguage) {
            throw new CatalogEditException(NOT_FOUND);
        }
        UUID publicId = parsePublicId(reference);
        var template = editor.template(publicId);
        var source = editor.languageEdition(template.id(), referenceLanguage)
                .orElseThrow(() -> new CatalogEditException(NOT_FOUND));
        var editions = editor.languageEditionSummaries(template.id());
        var labels = LanguageEditionWorkbenchLabels.resolve(messages,
                LanguageEditionSummary.titleFor(editions, referenceLanguage),
                "editor.languageEdition.untitledService", referenceLanguage, LocaleContextHolder.getLocale());
        var copy = source.copy().sanitized();
        response.setHeader("Cache-Control", "private, no-store");
        model.addAttribute("sectionPath", ROOT);
        model.addAttribute("sectionLabelKey", "editor.services");
        model.addAttribute("templatePath", sharedPath(publicId));
        model.addAttribute("parentTitle", labels.parentTitle());
        model.addAttribute("languageName", labels.languageName());
        model.addAttribute("path", languageEditionPath(publicId, language));
        model.addAttribute("referenceBackPath", languageEditionPath(publicId, language));
        model.addAttribute("referenceLanguage", referenceLanguage);
        model.addAttribute("referenceLanguageName", labels.languageName());
        model.addAttribute("referenceStatusKey", source.status().name());
        model.addAttribute("referenceTitle", labels.parentTitle());
        model.addAttribute("referenceFields", List.of(
                new LanguageEditionReferenceField("editor.field.title", copy.title(), false),
                new LanguageEditionReferenceField("editor.field.summary", RichText.sanitizeForRender(copy.summary()), true),
                new LanguageEditionReferenceField("editor.field.description", RichText.sanitizeForRender(copy.description()), true),
                new LanguageEditionReferenceField("editor.field.callToAction",
                        RichText.sanitizeForRender(copy.callToAction()), true)));
        model.addAttribute("referenceImages", inlineImages.editorImages(MediaService.CoverOwner.SERVICE, template.id(),
                referenceLanguage, Map.of(), Map.of()));
        model.addAttribute("pageTitle", messages.getMessage("editor.languageEdition.reference.pageTitle",
                new Object[]{labels.parentTitle(), labels.languageName()}, LocaleContextHolder.getLocale()));
        return "editor/language-edition-reference";
    }

    @PostMapping(LANGUAGE_EDITION_PATH)
    String saveLanguageEdition(@PathVariable("id") String reference, @PathVariable TourLanguage language,
                           @Valid @ModelAttribute("form") LanguageEditionForm form, BindingResult binding,
                           @RequestParam(required = false) TourLanguage switchToLanguage,
                           Principal principal, HttpSession session, Model model, HttpServletResponse response) {
        return saveLanguageEdition(reference, language, form, binding, switchToLanguage, principal, session, model,
                response, false);
    }

    @PostMapping(value = LANGUAGE_EDITION_PATH + "/publish", params = "title")
    String publishLanguageEdition(@PathVariable("id") String reference, @PathVariable TourLanguage language,
                                  @Valid @ModelAttribute("form") LanguageEditionForm form, BindingResult binding,
                                  Principal principal, HttpSession session, Model model, HttpServletResponse response) {
        return saveLanguageEdition(reference, language, form, binding, null, principal, session, model, response, true);
    }

    private String saveLanguageEdition(String reference, TourLanguage language, LanguageEditionForm form,
                                       BindingResult binding, TourLanguage switchToLanguage, Principal principal,
                                       HttpSession session, Model model, HttpServletResponse response,
                                       boolean publish) {
        UUID publicId = parsePublicId(reference);
        var template = editor.template(publicId);
        long id = template.id();
        if (!binding.hasErrors()) {
            try {
                var conflicts = captionConflicts.updateInput(session, principal.getName(), MediaService.CoverOwner.SERVICE,
                        id, language, form.inlineCaptions(), form.captionConflictChoices());
                if (publish) {
                    editor.saveAndPublishLanguageEdition(id, language, form.revision(), form.copy(),
                            form.inlineAltTexts(), form.inlineCaptions(), conflicts, form.captionConflictChoices());
                } else {
                    editor.saveLanguageEdition(id, language, form.revision(), form.copy(),
                            form.inlineAltTexts(), form.inlineCaptions(), conflicts, form.captionConflictChoices());
                }
                captionConflicts.clear(session, principal.getName(), MediaService.CoverOwner.SERVICE, id, language);
                return "redirect:" + languageEditionPath(publicId,
                        switchToLanguage == null ? language : switchToLanguage);
            } catch (InlineImageService.StaleCaptionConflictsException error) {
                response.setStatus(HttpStatus.CONFLICT.value());
                var current = editor.languageEdition(id, language);
                String revision = editor.languageEditionRevision(id, current);
                String bodyRevision = inlineImages.bodyRevision(MediaService.CoverOwner.SERVICE, id);
                var choices = new LinkedHashMap<>(form.captionConflictChoices());
                error.latestCaptions().keySet().forEach(choices::remove);
                captionConflicts.refresh(session, principal.getName(), MediaService.CoverOwner.SERVICE, id, language,
                        revision, bodyRevision, error.latestCaptions(), error.submittedCaptions(), choices);
                model.addAttribute("captionConflictStale", true);
                model.addAttribute("form", new LanguageEditionForm(form.title(), form.summary(), form.description(),
                        form.callToAction(), form.inlineAltTexts(), error.submittedCaptions(), choices, revision));
            } catch (CatalogEditException error) {
                showError(error, model, response);
            }
        }
        return languageEditionPage(template, language, principal, session, model);
    }

    @PostMapping(LANGUAGE_EDITION_PATH + "/media/{imageId}/replace")
    String replaceBodyImage(@PathVariable("id") String reference, @PathVariable TourLanguage language,
                            @PathVariable UUID imageId,
                            @Valid @ModelAttribute("form") LanguageEditionForm form, BindingResult binding,
                            @Valid @ModelAttribute("bodyReplacement") BodyReplacementForm replacement,
                            BindingResult replacementBinding,
                            @RequestParam MultiValueMap<String, MultipartFile> bodyReplacementFiles,
                            Principal principal, HttpSession session,
                            Model model, HttpServletResponse response) {
        UUID publicId = parsePublicId(reference);
        var template = editor.template(publicId);
        long id = template.id();
        response.setHeader("Cache-Control", "private, no-store");
        model.addAttribute("bodyReplacementImageId", imageId);
        if (binding.hasErrors() || replacementBinding.hasErrors()) {
            model.addAttribute("bodyReplacementError", "editor.mediaReplacement.invalid");
            return languageEditionPage(template, language, principal, session, model);
        }
        try {
            var preview = inlineImages.reviewBodyReplacement(MediaService.CoverOwner.SERVICE, id, imageId,
                    replacement, bodyReplacementFiles.getFirst("bodyReplacementFiles[" + imageId + "]"),
                    principal.getName(), form.revision(),
                    Arrays.asList(form.title(), form.summary(), form.description(), form.callToAction(),
                            form.inlineAltTexts(), form.inlineCaptions(), form.captionConflictChoices()),
                    editor.publishedBodyFields(id));
            if (preview.cancelled()) {
                model.addAttribute("bodyReplacement", new BodyReplacementForm(null, "preview", Map.of()));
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
                model.addAttribute("bodyReplacement", new BodyReplacementForm(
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
                    String savedRevision = editor.languageEditionRevision(id, editor.languageEdition(id, language));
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
                    model.addAttribute("form", new LanguageEditionForm(form.title(), form.summary(), form.description(),
                            form.callToAction(), form.inlineAltTexts(), form.inlineCaptions(),
                            form.captionConflictChoices(), savedRevision));
                    model.addAttribute("bodyReplacement", new BodyReplacementForm(null, "preview", Map.of()));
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
        return languageEditionPage(template, language, principal, session, model);
    }

    @PostMapping(LANGUAGE_EDITION_PATH + "/gallery/{imageId}/{action}")
    String manageGallery(@PathVariable("id") String reference, @PathVariable TourLanguage language,
                         @PathVariable UUID imageId,
                         @PathVariable GalleryAction action, @ModelAttribute("form") LanguageEditionForm form,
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
                String savedRevision = editor.languageEditionRevision(id, editor.languageEdition(id, language));
                model.addAttribute("form", new LanguageEditionForm(form.title(), form.summary(), form.description(), form.callToAction(), result.retained(form.inlineAltTexts(), imageId),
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
        String page = languageEditionPage(template, language, principal, session, model);
        return htmx ? page + " :: gallery" : page;
    }

    @PostMapping(value = LANGUAGE_EDITION_PATH + "/{action:publish|withdraw}", params = "!title")
    String transition(@PathVariable("id") String reference, @PathVariable TourLanguage language,
                      @PathVariable String action,
                      @Valid @ModelAttribute("transition") Transition form, BindingResult binding,
                      Principal principal, HttpSession session, Model model, HttpServletResponse response) {
        UUID publicId = parsePublicId(reference);
        var template = editor.template(publicId);
        long id = template.id();
        if ("withdraw".equals(action) && !binding.hasErrors()
                && editor.languageEdition(id, language).filter(values -> values.status() == PUBLISHED).isPresent()) {
            model.addAttribute("withdrawalConfirmation", true);
            model.addAttribute("withdrawalHasPendingChanges", false);
            return languageEditionPage(template, language, principal, session, model);
        }
        if (!binding.hasErrors()) {
            try {
                editor.transition(id, language, form.revision(), "publish".equals(action) ? PUBLISHED : WITHDRAWN);
                return "redirect:" + languageEditionPath(publicId, language);
            } catch (CatalogEditException error) {
                showError(error, model, response);
            }
        }
        return languageEditionPage(template, language, principal, session, model);
    }

    @PostMapping(value = LANGUAGE_EDITION_PATH + "/withdraw", params = "title")
    String withdrawLanguageEdition(@PathVariable("id") String reference, @PathVariable TourLanguage language,
                                   @Valid @ModelAttribute("form") LanguageEditionForm form, BindingResult binding,
                                   @RequestParam(required = false) String withdrawalChoice,
                                   Principal principal, HttpSession session, Model model, HttpServletResponse response) {
        UUID publicId = parsePublicId(reference);
        var template = editor.template(publicId);
        long id = template.id();
        var current = editor.languageEdition(id, language);
        if (current.isEmpty() || current.orElseThrow().status() != PUBLISHED) {
            if (!binding.hasErrors()) {
                try {
                    editor.transition(id, language, form.revision(), WITHDRAWN);
                } catch (CatalogEditException error) {
                    showError(error, model, response);
                }
            }
            return languageEditionPage(template, language, principal, session, model);
        }

        var conflicts = captionConflicts.updateInput(session, principal.getName(), MediaService.CoverOwner.SERVICE,
                id, language, form.inlineCaptions(), form.captionConflictChoices());
        boolean hasPendingChanges = !form.copy().equals(current.orElseThrow().copy())
                || inlineImages.hasPendingText(MediaService.CoverOwner.SERVICE, id, language,
                form.inlineAltTexts(), form.inlineCaptions())
                || conflicts != null && !conflicts.conflicts().isEmpty();
        model.addAttribute("withdrawalHasPendingChanges", hasPendingChanges);

        if ("cancel".equals(withdrawalChoice)) {
            model.addAttribute("withdrawalConfirmation", false);
            return languageEditionPage(template, language, principal, session, model);
        }
        boolean explicitConfirmation = "discard".equals(withdrawalChoice)
                || "keep".equals(withdrawalChoice)
                || "confirm".equals(withdrawalChoice) && !hasPendingChanges;
        if (!explicitConfirmation || binding.hasErrors()) {
            model.addAttribute("withdrawalConfirmation", true);
            return languageEditionPage(template, language, principal, session, model);
        }

        try {
            editor.transition(id, language, form.revision(), WITHDRAWN);
            if ("keep".equals(withdrawalChoice)) {
                current = editor.languageEdition(id, language);
                String revision = editor.languageEditionRevision(id, current);
                captionConflicts.rebase(session, principal.getName(), MediaService.CoverOwner.SERVICE, id, language,
                        revision, inlineImages.bodyRevision(MediaService.CoverOwner.SERVICE, id));
                model.addAttribute("form", new LanguageEditionForm(form.title(), form.summary(), form.description(),
                        form.callToAction(), form.inlineAltTexts(), form.inlineCaptions(),
                        form.captionConflictChoices(), revision));
                model.addAttribute("withdrawalConfirmation", false);
                return languageEditionPage(template, language, principal, session, model);
            }
            captionConflicts.clear(session, principal.getName(), MediaService.CoverOwner.SERVICE, id, language);
            return "redirect:" + languageEditionPath(publicId, language);
        } catch (CatalogEditException error) {
            showError(error, model, response);
            model.addAttribute("withdrawalConfirmation", error.code() == STALE_EDIT);
            model.addAttribute("withdrawalHasPendingChanges", hasPendingChanges);
            return languageEditionPage(template, language, principal, session, model);
        }
    }

    private String sharedPage(SharedPreview preview, Locale locale, Model model) {
        ServiceTemplate template = preview == null ? null : preview.template();
        model.addAttribute("template", template);
        model.addAttribute("path", template == null ? ROOT + "/new" : sharedPath(template.publicId()));
        model.addAttribute("action", template == null ? ROOT : sharedPath(template.publicId()));
        model.addAttribute("coverActionPath", model.getAttribute("action"));
        model.addAttribute("coverSourcePath", ROOT + "/cover-source");
        if (preview != null) {
            model.addAttribute("creatorLogin", editor.creatorLogin(template.id()));
            model.addAttribute("deletePath", sharedPath(template.publicId()) + "/delete");
            model.addAttribute("editions", preview.editions());
            model.addAttribute("serviceTitle",
                    LanguageEditionSummary.titleFor(preview.editions(), TourLanguage.fromLocale(locale)));
        }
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
                .map(lang -> new WithdrawalLink(lang, languageEditionPath(publicId, lang)))
                .toList());
        model.addAttribute("form", new DeleteConfirmationForm(preview.revision()));
        return "editor/delete-confirmation";
    }

    private static boolean hasUnresolvedCaptionConflicts(InlineCaptionConflicts.State state,
                                                         Map<UUID, String> choices) {
        return state != null && state.conflicts().values().stream().anyMatch(conflict -> {
            String choice = choices == null ? conflict.choice() : choices.getOrDefault(conflict.imageId(), conflict.choice());
            return choice == null || choice.isBlank();
        });
    }

    private String languageEditionPage(ServiceTemplate template, TourLanguage language, Principal principal,
                                   HttpSession session, Model model) {
        return languageEditionPage(template, language, principal, session, model, null);
    }

    private String languageEditionPage(ServiceTemplate template, TourLanguage language, Principal principal,
                                       HttpSession session, Model model, TourLanguage copyFromLanguage) {
        UUID publicId = template.publicId();
        long id = template.id();
        var current = editor.languageEdition(id, language);
        String revision = editor.languageEditionRevision(id, current);
        LanguageEditionForm form;
        if (model.getAttribute("form") instanceof LanguageEditionForm submitted) {
            form = submitted;
        } else {
            Copy copy = current.map(LanguageEditionValues::copy).orElseGet(() -> new Copy(null, null, null, null));
            if (current.isEmpty() && copyFromLanguage != null && copyFromLanguage != language) {
                var source = editor.languageEdition(id, copyFromLanguage);
                if (source.isPresent()) {
                    copy = source.orElseThrow().copy();
                    model.addAttribute("copiedFromLanguage", copyFromLanguage);
                }
            }
            form = new LanguageEditionForm(copy.title(), copy.summary(), copy.description(), copy.callToAction(), revision);
            model.addAttribute("form", form);
        }
        var editions = editor.languageEditionSummaries(id);
        model.addAttribute("sectionPath", ROOT);
        model.addAttribute("sectionLabelKey", "editor.services");
        model.addAttribute("templatePath", sharedPath(publicId));
        model.addAttribute("languagePathBase", languageEditionPathBase(publicId));
        String editionTitle = LanguageEditionSummary.titleFor(editions, language);
        var labels = LanguageEditionWorkbenchLabels.resolve(messages,
                editionTitle == null ? template.serviceKey() : editionTitle,
                "editor.languageEdition.untitledService", language, LocaleContextHolder.getLocale());
        model.addAttribute("parentTitle", labels.parentTitle());
        model.addAttribute("languageName", labels.languageName());
        model.addAttribute("pageTitle", labels.pageTitle());
        model.addAttribute("languageEditions", editions);
        model.addAttribute("copySources", editions.stream()
                .filter(edition -> edition.language() != language && edition.status() != null).toList());
        model.addAttribute("copyFields", List.of("summary", "description", "callToAction"));
        var copy = form.copy();
        var richTextCopy = Map.of("summary", RichText.sanitizeForRender(copy.summary()),
                "description", RichText.sanitizeForRender(copy.description()),
                "callToAction", RichText.sanitizeForRender(copy.callToAction()));
        model.addAttribute("language", language);
        model.addAttribute("path", languageEditionPath(publicId, language));
        model.addAttribute("bodyReplacementPath", languageEditionPath(publicId, language) + "/media");
        if (!model.containsAttribute("bodyReplacement")) {
            model.addAttribute("bodyReplacement", new BodyReplacementForm(null, "preview", Map.of()));
        }
        model.addAttribute("translationStatus", current.map(LanguageEditionValues::status).orElse(null));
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
        var blockers = new LinkedHashSet<>(editor.publicationBlockers(id, language, form.copy(),
                form.inlineAltTexts(), form.inlineCaptions()));
        if (hasUnresolvedCaptionConflicts(state, form.captionConflictChoices())) {
            blockers.add("editor.readiness.captionConflicts");
        }
        var advisories = new LinkedHashSet<String>();
        if (inlineImages.hasMissingDetailCoverAltText(MediaService.CoverOwner.SERVICE, id, language)) {
            advisories.add("editor.readiness.coverAlt");
        }
        Set<UUID> placedImages = placedImages(form.description());
        if (inlineImages.editorImages(MediaService.CoverOwner.SERVICE, id, language,
                        form.inlineAltTexts(), form.inlineCaptions()).stream()
                .anyMatch(image -> image.altMissing() && !placedImages.contains(image.publicId()))) {
            advisories.add("editor.readiness.unplacedAlt");
        }
        model.addAttribute("publicationReadiness", new PublicationReadiness(List.copyOf(blockers),
                List.copyOf(advisories)));
        return "editor/language-edition";
    }

    private static Set<UUID> placedImages(String... fields) {
        var imageIds = new HashSet<UUID>();
        for (String field : fields) {
            try {
                imageIds.addAll(ImageMarkers.parse(field, "readiness").imageIds());
            } catch (CatalogEditException ignored) {
                continue;
            }
        }
        return imageIds;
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
