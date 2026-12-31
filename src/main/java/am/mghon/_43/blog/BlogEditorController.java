package am.mghon._43.blog;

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
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.multipart.MultipartFile;

import java.security.Principal;
import java.util.*;

import static am.mghon._43.blog.BlogEditorForms.*;
import static am.mghon._43.blog.BlogEditorService.*;
import static am.mghon._43.catalog.CatalogEditException.Code.NOT_FOUND;
import static am.mghon._43.catalog.CatalogEditException.Code.STALE_EDIT;
import static am.mghon._43.catalog.LanguageEditionStatus.PUBLISHED;
import static am.mghon._43.catalog.LanguageEditionStatus.WITHDRAWN;

@Controller
@RequestMapping(BlogEditorController.ROOT)
class BlogEditorController {
    static final String ROOT = "/staff/editor/blog";
    private static final String LANGUAGE_EDITION_PATH = "/{publicId}/article/{language}";

    private final BlogEditorService editor;
    private final CoverEditor covers;
    private final InlineImageService inlineImages;
    private final InlineCaptionConflicts captionConflicts;
    private final MediaRetryList retryLists;
    private final BlogInlineUploads inlineUploads;
    private final MessageSource messages;

    BlogEditorController(BlogEditorService editor, CoverEditor covers, InlineImageService inlineImages,
                         InlineCaptionConflicts captionConflicts, MediaRetryList retryLists,
                         BlogInlineUploads inlineUploads, MessageSource messages) {
        this.editor = editor;
        this.covers = covers;
        this.inlineImages = inlineImages;
        this.captionConflicts = captionConflicts;
        this.retryLists = retryLists;
        this.inlineUploads = inlineUploads;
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

    private String sharedPath(long id) {
        return ROOT + "/" + editor.article(id).publicId();
    }

    private String languageEditionPath(long id, TourLanguage language) {
        return languageEditionPathBase(id) + "/" + language.name();
    }

    private String languageEditionPathBase(long id) {
        return sharedPath(id) + "/article";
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
    String newArticle(Locale locale, Model model) {
        UUID formId = UUID.randomUUID();
        model.addAttribute("coverFormId", formId);
        model.addAttribute("form", new Create(null, null, null, null, formId));
        return sharedPage(null, locale, model);
    }

    @PostMapping
    String create(@Valid @ModelAttribute("form") Create form, BindingResult binding,
                  @RequestParam(required = false) String coverAction,
                  Principal principal, Locale locale, Model model, HttpServletResponse response) {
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
        return sharedPage(null, locale, model);
    }

    @GetMapping("/{publicId}")
    String editShared(@PathVariable UUID publicId, Locale locale, Model model) {
        long id = editor.internalId(publicId);
        var preview = editor.sharedPreview(id);
        model.addAttribute("form", new Shared(preview.article().articleDate(), preview.revision(), null, null, null, null));
        covers.showCurrent(preview.cover(), model);
        return sharedPage(preview, locale, model);
    }

    @PostMapping({"/{publicId}", "/{publicId}/media/cover", "/{publicId}/media/cover/{operation:remove}"})
    String updateShared(@PathVariable UUID publicId, @PathVariable(required = false) String operation,
                        @Valid @ModelAttribute("form") Shared form, BindingResult binding,
                        @RequestParam(required = false) String coverAction,
                        Principal principal, Locale locale, Model model, HttpServletResponse response) {
        long id = editor.internalId(publicId);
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
        return sharedPage(current, locale, model);
    }

    @GetMapping("/{publicId}/delete")
    String confirmDelete(@PathVariable UUID publicId, Locale locale, Model model) {
        long id = editor.internalId(publicId);
        DeletePreview preview = editor.deletePreview(id, TourLanguage.fromLocale(locale));
        return deletePage(id, preview, model);
    }

    @PostMapping("/{publicId}/delete")
    String delete(@PathVariable UUID publicId,
                  @Valid @ModelAttribute("form") DeleteConfirmationForm form,
                  BindingResult binding, Locale locale, Principal principal, Model model,
                  HttpServletResponse response) {
        long id = editor.internalId(publicId);
        if (binding.hasErrors()) {
            response.setStatus(HttpStatus.CONFLICT.value());
            model.addAttribute("domainError", "editor.delete.stale");
            model.addAttribute("reloadRequired", true);
        } else {
            try {
                editor.delete(id, form.revision());
                covers.discardOwnerPreviews(principal.getName(), id);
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

    private static BlogInlineUploads.Submission uploadSubmission(MultiValueMap<String, String> parameters,
                                                                 List<MultipartFile> files, String action,
                                                                 String alt, String caption) {
        return new BlogInlineUploads.Submission(files, parameters.get("inlineImageConfirmation"),
                parameters.get("inlineImageFilenames"), parameters.get("inlineImageConfirmationPosition"),
                parameters.get("inlineImageRetryConfirmation"), parameters.get("inlineImageRetryPosition"),
                parameters.get("inlineImageErrors"), parameters.getFirst("inlineImageRetryId"), action, alt, caption);
    }

    private static void addUploadResults(Model model, InlineImageService.BatchReview review) {
        model.addAttribute("inlineUploadResults", review.outcomes());
        model.addAttribute("inlineBatchHasConfirmation", review.outcomes().stream()
                .anyMatch(outcome -> outcome.status().equals("preview")));
        model.addAttribute("inlineBatchHasRetry", review.outcomes().stream()
                .anyMatch(outcome -> outcome.status().equals("unprocessed")));
        if (review.errorKey() != null) {
            model.addAttribute("inlineBatchError", review.errorKey());
        }
    }

    @GetMapping(LANGUAGE_EDITION_PATH)
    String editLanguageEdition(@PathVariable UUID publicId, @PathVariable TourLanguage language, Principal principal,
                           HttpSession session, Model model,
                           @RequestParam(required = false) TourLanguage copyFromLanguage) {
        long id = editor.internalId(publicId);
        return languageEditionPage(id, language, principal, session, model, copyFromLanguage);
    }

    @GetMapping(LANGUAGE_EDITION_PATH + "/reference/{referenceLanguage}")
    String readOnlyLanguageEditionReference(@PathVariable UUID publicId, @PathVariable TourLanguage language,
                                            @PathVariable TourLanguage referenceLanguage, Model model,
                                            HttpServletResponse response) {
        if (language == referenceLanguage) {
            throw new CatalogEditException(NOT_FOUND);
        }
        long id = editor.internalId(publicId);
        var preview = editor.languageEditionPreview(id, referenceLanguage);
        var source = preview.values().orElseThrow(() -> new CatalogEditException(NOT_FOUND));
        Copy copy = source.copy();
        var labels = LanguageEditionWorkbenchLabels.resolve(messages,
                LanguageEditionSummary.titleFor(preview.editions(), referenceLanguage),
                "editor.languageEdition.untitledArticle", referenceLanguage, LocaleContextHolder.getLocale());
        response.setHeader("Cache-Control", "private, no-store");
        model.addAttribute("sectionPath", ROOT);
        model.addAttribute("sectionLabelKey", "editor.blog");
        model.addAttribute("templatePath", sharedPath(id));
        model.addAttribute("parentTitle", labels.parentTitle());
        model.addAttribute("languageName", labels.languageName());
        model.addAttribute("path", languageEditionPath(id, language));
        model.addAttribute("referenceBackPath", languageEditionPath(id, language));
        model.addAttribute("referenceLanguage", referenceLanguage);
        model.addAttribute("referenceLanguageName", labels.languageName());
        model.addAttribute("referenceStatusKey", source.status().name());
        model.addAttribute("referenceTitle", labels.parentTitle());
        model.addAttribute("referenceFields", List.of(
                new LanguageEditionReferenceField("editor.field.title", copy.title(), false),
                new LanguageEditionReferenceField("editor.field.summary", copy.summary(), false),
                new LanguageEditionReferenceField("editor.field.body", RichText.sanitizeForRender(copy.body()), true)));
        model.addAttribute("referenceImages", inlineImages.editorImages(id, referenceLanguage, Map.of(), Map.of()));
        model.addAttribute("pageTitle", messages.getMessage("editor.languageEdition.reference.pageTitle",
                new Object[]{labels.parentTitle(), labels.languageName()}, LocaleContextHolder.getLocale()));
        return "editor/language-edition-reference";
    }

    @PostMapping(LANGUAGE_EDITION_PATH)
    String saveLanguageEdition(@PathVariable UUID publicId, @PathVariable TourLanguage language,
                           @Valid @ModelAttribute("form") LanguageEditionForm form, BindingResult binding,
                           @RequestParam(required = false) TourLanguage switchToLanguage,
                           Principal principal, HttpSession session, Model model, HttpServletResponse response) {
        return saveLanguageEdition(publicId, language, form, binding, switchToLanguage, principal, session, model,
                response, false);
    }

    @PostMapping(value = LANGUAGE_EDITION_PATH + "/publish", params = "title")
    String publishLanguageEdition(@PathVariable UUID publicId, @PathVariable TourLanguage language,
                                  @Valid @ModelAttribute("form") LanguageEditionForm form, BindingResult binding,
                                  Principal principal, HttpSession session, Model model, HttpServletResponse response) {
        return saveLanguageEdition(publicId, language, form, binding, null, principal, session, model, response, true);
    }

    @PostMapping(value = LANGUAGE_EDITION_PATH + "/withdraw", params = "title")
    String withdrawLanguageEdition(@PathVariable UUID publicId, @PathVariable TourLanguage language,
                                   @Valid @ModelAttribute("form") LanguageEditionForm form, BindingResult binding,
                                   @RequestParam(required = false) String withdrawalChoice,
                                   Principal principal, HttpSession session, Model model, HttpServletResponse response) {
        long id = editor.internalId(publicId);
        var current = editor.languageEditionPreview(id, language).values();
        if (current.isEmpty() || current.orElseThrow().status() != PUBLISHED) {
            if (!binding.hasErrors()) {
                try {
                    editor.transition(id, language, form.revision(), WITHDRAWN);
                } catch (CatalogEditException error) {
                    showError(error, model, response);
                }
            }
            return languageEditionPage(id, language, principal, session, model);
        }

        var conflicts = captionConflicts.updateInput(session, principal.getName(), MediaService.CoverOwner.ARTICLE,
                id, language, form.inlineCaptions(), form.captionConflictChoices());
        boolean hasPendingChanges = !form.copy().equals(current.orElseThrow().copy())
                || inlineImages.hasPendingText(MediaService.CoverOwner.ARTICLE, id, language,
                form.inlineAltTexts(), form.inlineCaptions())
                || conflicts != null && !conflicts.conflicts().isEmpty();
        model.addAttribute("withdrawalHasPendingChanges", hasPendingChanges);

        if ("cancel".equals(withdrawalChoice)) {
            model.addAttribute("withdrawalConfirmation", false);
            return languageEditionPage(id, language, principal, session, model);
        }
        boolean explicitConfirmation = "discard".equals(withdrawalChoice)
                || "keep".equals(withdrawalChoice)
                || "confirm".equals(withdrawalChoice) && !hasPendingChanges;
        if (!explicitConfirmation || binding.hasErrors()) {
            model.addAttribute("withdrawalConfirmation", true);
            return languageEditionPage(id, language, principal, session, model);
        }

        try {
            editor.transition(id, language, form.revision(), WITHDRAWN);
            if ("keep".equals(withdrawalChoice)) {
                String revision = editor.languageEditionPreview(id, language).revision();
                captionConflicts.rebase(session, principal.getName(), MediaService.CoverOwner.ARTICLE,
                        id, language, revision, inlineImages.bodyRevision(MediaService.CoverOwner.ARTICLE, id));
                model.addAttribute("form", new LanguageEditionForm(form.title(), form.summary(), form.body(),
                        revision, form.inlineAltTexts(), form.inlineCaptions(), form.captionConflictChoices()));
                model.addAttribute("withdrawalConfirmation", false);
                return languageEditionPage(id, language, principal, session, model);
            }
            captionConflicts.clear(session, principal.getName(), MediaService.CoverOwner.ARTICLE, id, language);
            return "redirect:" + languageEditionPath(id, language);
        } catch (CatalogEditException error) {
            showError(error, model, response);
            model.addAttribute("withdrawalConfirmation", error.code() == STALE_EDIT);
            return languageEditionPage(id, language, principal, session, model);
        }
    }

    private String saveLanguageEdition(UUID publicId, TourLanguage language, LanguageEditionForm form,
                                       BindingResult binding, TourLanguage switchToLanguage, Principal principal,
                                       HttpSession session, Model model, HttpServletResponse response,
                                       boolean publish) {
        long id = editor.internalId(publicId);
        if (!binding.hasErrors()) {
            try {
                var conflicts = captionConflicts.updateInput(session, principal.getName(), MediaService.CoverOwner.ARTICLE,
                        id, language, form.inlineCaptions(), form.captionConflictChoices());
                if (publish) {
                    editor.saveAndPublishLanguageEdition(id, language, form.revision(), form.copy(),
                            form.inlineAltTexts(), form.inlineCaptions(), conflicts, form.captionConflictChoices());
                } else {
                    editor.saveLanguageEdition(id, language, form.revision(), form.copy(), form.inlineAltTexts(),
                            form.inlineCaptions(), conflicts, form.captionConflictChoices());
                }
                captionConflicts.clear(session, principal.getName(), MediaService.CoverOwner.ARTICLE, id, language);
                return "redirect:" + languageEditionPath(id,
                        switchToLanguage == null ? language : switchToLanguage);
            } catch (InlineImageService.StaleCaptionConflictsException error) {
                response.setStatus(HttpStatus.CONFLICT.value());
                var preview = editor.languageEditionPreview(id, language);
                String bodyRevision = inlineImages.bodyRevision(MediaService.CoverOwner.ARTICLE, id);
                var choices = new LinkedHashMap<>(form.captionConflictChoices());
                error.latestCaptions().keySet().forEach(choices::remove);
                captionConflicts.refresh(session, principal.getName(), MediaService.CoverOwner.ARTICLE, id, language,
                        preview.revision(), bodyRevision, error.latestCaptions(), error.submittedCaptions(), choices);
                model.addAttribute("captionConflictStale", true);
                model.addAttribute("form", new LanguageEditionForm(form.title(), form.summary(), form.body(),
                        preview.revision(), form.inlineAltTexts(), error.submittedCaptions(), choices));
            } catch (CatalogEditException error) {
                showError(error, model, response);
            }
        }
        return languageEditionPage(id, language, principal, session, model);
    }

    @PostMapping(LANGUAGE_EDITION_PATH + "/media/{imageId}/replace")
    String replaceBodyImage(@PathVariable UUID publicId, @PathVariable TourLanguage language, @PathVariable UUID imageId,
                            @Valid @ModelAttribute("form") LanguageEditionForm form, BindingResult binding,
                            @Valid @ModelAttribute("bodyReplacement") BodyReplacementForm replacement,
                            BindingResult replacementBinding,
                            @RequestParam MultiValueMap<String, MultipartFile> bodyReplacementFiles,
                            Principal principal, HttpSession session,
                            Model model, HttpServletResponse response) {
        long id = editor.internalId(publicId);
        response.setHeader("Cache-Control", "private, no-store");
        model.addAttribute("bodyReplacementImageId", imageId);
        if (binding.hasErrors() || replacementBinding.hasErrors()) {
            model.addAttribute("bodyReplacementError", "editor.mediaReplacement.invalid");
            return languageEditionPage(id, language, principal, session, model);
        }
        try {
            var preview = inlineImages.reviewBodyReplacement(MediaService.CoverOwner.ARTICLE, id, imageId,
                    replacement, bodyReplacementFiles.getFirst("bodyReplacementFiles[" + imageId + "]"),
                    principal.getName(), form.revision(),
                    Arrays.asList(form.title(), form.summary(), form.body(), form.inlineAltTexts(),
                            form.inlineCaptions(), form.captionConflictChoices()), editor.publishedBodyFields(id));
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
                    String savedRevision = editor.languageEditionPreview(id, language).revision();
                    String savedBodyRevision = inlineImages.bodyRevision(MediaService.CoverOwner.ARTICLE, id);
                    var changes = new LinkedHashMap<UUID, InlineCaptionConflicts.CaptionChange>();
                    var previous = result.commit().previous().get(language);
                    var reviewed = result.commit().reviewed().get(language);
                    if (previous != null && reviewed != null) {
                        changes.put(imageId, new InlineCaptionConflicts.CaptionChange(previous.caption(),
                                reviewed.caption()));
                    }
                    captionConflicts.recordReplacement(session, principal.getName(), MediaService.CoverOwner.ARTICLE,
                            id, language, savedRevision, savedBodyRevision, changes,
                            form.inlineCaptions(), form.captionConflictChoices());
                    model.addAttribute("form", new LanguageEditionForm(form.title(), form.summary(), form.body(),
                            savedRevision, form.inlineAltTexts(), form.inlineCaptions(),
                            form.captionConflictChoices()));
                    model.addAttribute("bodyReplacement", new BodyReplacementForm(null, "preview", Map.of()));
                    model.addAttribute("bodyReplacementImageId", null);
                    model.addAttribute("bodyReplacementLanguages", List.of());
                    model.addAttribute("bodyReplacementPreviewUrl", null);
                    model.addAttribute("bodyReplacementPreview", null);
                    model.addAttribute("bodyReplacementComplete", true);
                }
            }
        } catch (InlineImageService.StaleCaptionConflictsException error) {
            response.setStatus(HttpStatus.CONFLICT.value());
            model.addAttribute("captionConflictStale", true);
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
        return languageEditionPage(id, language, principal, session, model);
    }

    @PostMapping(LANGUAGE_EDITION_PATH + "/inline-image")
    String uploadBodyImage(@PathVariable UUID publicId, @PathVariable TourLanguage language,
                           @Valid @ModelAttribute("form") LanguageEditionForm form, BindingResult binding,
                           @RequestParam(name = "inlineImage", required = false) List<MultipartFile> inlineImageFiles,
                           @RequestParam(required = false) String inlineImageAlt,
                           @RequestParam(required = false) String inlineImageCaption,
                           @RequestParam MultiValueMap<String, String> parameters,
                           @RequestParam(required = false) String inlineImageAction,
                           @RequestHeader(name = "HX-Request", defaultValue = "false") boolean htmx,
                           Principal principal, HttpSession session, Model model, HttpServletResponse response) {
        long id = editor.internalId(publicId);
        response.setHeader("Cache-Control", "private, no-store");
        model.addAttribute("inlineImageAlt", inlineImageAlt == null ? "" : inlineImageAlt);
        model.addAttribute("inlineImageCaption", inlineImageCaption == null ? "" : inlineImageCaption);
        var upload = uploadSubmission(parameters, inlineImageFiles, inlineImageAction, inlineImageAlt, inlineImageCaption);
        model.addAttribute("inlineRetryTokenId", upload.retryId());
        if (binding.hasErrors() && !"cancel".equals(inlineImageAction)) {
            addUploadResults(model, inlineUploads.restore(id, session, upload, principal.getName()));
        } else {
            try {
                var result = inlineUploads.submit(id, language, form, upload, session, principal.getName());
                if (result.revision() != null) {
                    String savedRevision = editor.languageEditionPreview(id, language).revision();
                    model.addAttribute("form", new LanguageEditionForm(form.title(), form.summary(), form.body(),
                            savedRevision, form.inlineAltTexts(), form.inlineCaptions(),
                            form.captionConflictChoices()));
                    captionConflicts.rebase(session, principal.getName(), MediaService.CoverOwner.ARTICLE, id,
                            language, savedRevision, inlineImages.bodyRevision(MediaService.CoverOwner.ARTICLE, id));
                }
                if (result.retryAfter() > 0) {
                    response.setStatus(HttpStatus.SERVICE_UNAVAILABLE.value());
                    response.setHeader("Retry-After", Integer.toString(result.retryAfter()));
                } else if (result.conflict()) {
                    response.setStatus(HttpStatus.CONFLICT.value());
                }
                addUploadResults(model, result.review());
                model.addAttribute("inlineImageError", result.feedback());
                model.addAttribute("inlineRetryReset", result.resetRetryFiles());
                model.addAttribute("inlineRetryFilesId", result.retryFilesId());
                if (result.retryFilesId() != null || result.resetRetryFiles()) {
                    model.addAttribute("inlineRetryTokenId", result.retryFilesId());
                }
                model.addAttribute("inlineUploadPreviewPrefix", result.previewPrefix());
            } catch (CatalogEditException error) {
                showError(error, model, response);
                addUploadResults(model, inlineUploads.restore(id, session, upload, principal.getName()));
                if (htmx && error.code() == CatalogEditException.Code.INVALID_VALUE) {
                    model.addAttribute("inlineImageError", "editor.gallery.invalid");
                }
            }
        }
        model.addAttribute("galleryRequest", htmx);
        String page = languageEditionPage(id, language, principal, session, model);
        return htmx ? page + " :: gallery" : page;
    }

    @PostMapping(LANGUAGE_EDITION_PATH + "/gallery/{imageId}/{action}")
    String manageGallery(@PathVariable UUID publicId, @PathVariable TourLanguage language, @PathVariable UUID imageId,
                         @PathVariable GalleryAction action, @ModelAttribute("form") LanguageEditionForm form,
                         BindingResult binding, @RequestParam(required = false) String galleryConfirmation,
                         @RequestParam(required = false) String inlineImageAlt,
                         @RequestParam(required = false) String inlineImageCaption,
                         @RequestParam MultiValueMap<String, String> parameters, Principal principal,
                         HttpSession session,
                         @RequestHeader(name = "HX-Request", defaultValue = "false") boolean htmx,
                         Model model, HttpServletResponse response) {
        long id = editor.internalId(publicId);
        response.setHeader("Cache-Control", "private, no-store");
        if (!binding.hasErrors()) {
            try {
                var result = editor.manageGallery(id, language, form.revision(), action, imageId, galleryConfirmation,
                        Map.of("title", Objects.toString(form.title(), ""),
                                "summary", Objects.toString(form.summary(), ""),
                                "body", Objects.toString(form.body(), "")),
                        form.inlineCaptions());
                String savedRevision = editor.languageEditionPreview(id, language).revision();
                model.addAttribute("form", new LanguageEditionForm(form.title(), form.summary(), form.body(), savedRevision,
                        result.retained(form.inlineAltTexts(), imageId),
                        result.retained(form.inlineCaptions(), imageId), form.captionConflictChoices()));
                String bodyRevision = inlineImages.bodyRevision(MediaService.CoverOwner.ARTICLE, id);
                if (result.deleted()) {
                    captionConflicts.removeImage(session, principal.getName(), MediaService.CoverOwner.ARTICLE, id,
                            language, imageId, savedRevision, bodyRevision);
                } else {
                    captionConflicts.rebase(session, principal.getName(), MediaService.CoverOwner.ARTICLE, id,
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
        model.addAttribute("galleryActionRequest", true);
        model.addAttribute("inlineImageAlt", inlineImageAlt);
        model.addAttribute("inlineImageCaption", inlineImageCaption);
        var upload = uploadSubmission(parameters, null, null, inlineImageAlt, inlineImageCaption);
        model.addAttribute("inlineRetryTokenId", upload.retryId());
        addUploadResults(model, inlineUploads.restore(id, session, upload, principal.getName()));
        String page = languageEditionPage(id, language, principal, session, model);
        return htmx ? page + " :: gallery" : page;
    }

    @PostMapping(value = LANGUAGE_EDITION_PATH + "/{action:publish|withdraw}", params = "!title")
    String transition(@PathVariable UUID publicId, @PathVariable TourLanguage language, @PathVariable String action,
                      @Valid @ModelAttribute("transition") Transition form, BindingResult binding,
                      Principal principal, HttpSession session, Model model, HttpServletResponse response) {
        long id = editor.internalId(publicId);
        if ("withdraw".equals(action) && !binding.hasErrors()
                && editor.languageEditionPreview(id, language).values()
                .filter(values -> values.status() == PUBLISHED).isPresent()) {
            model.addAttribute("withdrawalConfirmation", true);
            model.addAttribute("withdrawalHasPendingChanges", false);
            return languageEditionPage(id, language, principal, session, model);
        }
        if (!binding.hasErrors()) {
            try {
                editor.transition(id, language, form.revision(), "publish".equals(action) ? PUBLISHED : WITHDRAWN);
                return "redirect:" + languageEditionPath(id, language);
            } catch (CatalogEditException error) {
                showError(error, model, response);
            }
        }
        return languageEditionPage(id, language, principal, session, model);
    }

    private String sharedPage(SharedPreview preview, Locale locale, Model model) {
        BlogArticle article = preview == null ? null : preview.article();
        model.addAttribute("article", article);
        model.addAttribute("path", article == null ? ROOT + "/new" : sharedPath(article.id()));
        model.addAttribute("action", article == null ? ROOT : sharedPath(article.id()));
        model.addAttribute("coverActionPath", model.getAttribute("action"));
        model.addAttribute("coverSourcePath", ROOT + "/cover-source");
        model.addAttribute("editions", preview == null ? List.of() : preview.editions());
        model.addAttribute("articleTitle", preview == null ? null
                : LanguageEditionSummary.titleFor(preview.editions(), TourLanguage.fromLocale(locale)));
        if (article != null) {
            model.addAttribute("creatorLogin", editor.creatorLogin(article.id()));
            model.addAttribute("deletePath", sharedPath(article.id()) + "/delete");
        }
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

    private String languageEditionPage(long id, TourLanguage language, Principal principal, HttpSession session,
                                   Model model) {
        return languageEditionPage(id, language, principal, session, model, null);
    }

    private String languageEditionPage(long id, TourLanguage language, Principal principal, HttpSession session,
                                       Model model, TourLanguage copyFromLanguage) {
        var preview = editor.languageEditionPreview(id, language);
        var current = preview.values();
        String revision = preview.revision();
        if (Boolean.TRUE.equals(model.getAttribute("reloadRequired"))
                && model.getAttribute("transition") instanceof Transition transition) {
            revision = transition.revision();
        }
        if (!model.containsAttribute("form")) {
            Copy copy = current.map(LanguageEditionValues::copy).orElseGet(() -> new Copy(null, null, null));
            if (current.isEmpty() && copyFromLanguage != null && copyFromLanguage != language) {
                var source = editor.languageEditionPreview(id, copyFromLanguage).values();
                if (source.isPresent()) {
                    copy = source.orElseThrow().copy();
                    model.addAttribute("copiedFromLanguage", copyFromLanguage);
                }
            }
            model.addAttribute("form", new LanguageEditionForm(copy.title(), copy.summary(),
                    RichText.sanitize(copy.body()), revision));
        } else if (model.getAttribute("form") instanceof LanguageEditionForm submitted) {
            model.addAttribute("form", new LanguageEditionForm(submitted.title(), submitted.summary(),
                    RichText.sanitize(submitted.body()), submitted.revision(), submitted.inlineAltTexts(),
                    submitted.inlineCaptions(), submitted.captionConflictChoices()));
        }
        String templatePath = sharedPath(id);
        model.addAttribute("sectionPath", ROOT);
        model.addAttribute("sectionLabelKey", "editor.blog");
        model.addAttribute("templatePath", templatePath);
        model.addAttribute("languagePathBase", languageEditionPathBase(id));
        var labels = LanguageEditionWorkbenchLabels.resolve(messages,
                LanguageEditionSummary.titleFor(preview.editions(), language),
                "editor.languageEdition.untitledArticle", language, LocaleContextHolder.getLocale());
        model.addAttribute("parentTitle", labels.parentTitle());
        model.addAttribute("languageName", labels.languageName());
        model.addAttribute("pageTitle", labels.pageTitle());
        model.addAttribute("languageEditions", preview.editions());
        model.addAttribute("copySources", preview.editions().stream()
                .filter(edition -> edition.language() != language && edition.status() != null).toList());
        model.addAttribute("copyFields", List.of("summary", "body"));
        model.addAttribute("richTextFields", Set.of("body"));
        model.addAttribute("language", language);
        model.addAttribute("path", languageEditionPath(id, language));
        model.addAttribute("inlineImagePath", languageEditionPath(id, language) + "/inline-image");
        model.addAttribute("bodyReplacementPath", languageEditionPath(id, language) + "/media");
        if (!model.containsAttribute("bodyReplacement")) {
            model.addAttribute("bodyReplacement", new BodyReplacementForm(null, "preview", Map.of()));
        }
        var imageForm = (LanguageEditionForm) model.getAttribute("form");
        model.addAttribute("inlineImages", inlineImages.editorImages(id, language, imageForm.inlineAltTexts(),
                imageForm.inlineCaptions()));
        var retryList = retryLists.current(session, principal.getName(), MediaService.CoverOwner.ARTICLE, id);
        model.addAttribute("inlineRetryList", retryList.orElse(null));
        model.addAttribute("inlineRetryId", retryList.map(MediaRetryList.Pending::retryId).orElse(null));
        model.addAttribute("inlineRetryDelaySeconds", retryList.map(retryLists::remainingSeconds).orElse(0));
        var state = captionConflicts.current(session, principal.getName(), MediaService.CoverOwner.ARTICLE,
                id, language);
        String currentBodyRevision = inlineImages.bodyRevision(MediaService.CoverOwner.ARTICLE, id);
        if (state != null && EditorRevision.matches(state.bodyRevision(), currentBodyRevision)) {
            state = captionConflicts.rebase(session, principal.getName(), MediaService.CoverOwner.ARTICLE,
                    id, language, revision, currentBodyRevision);
        }
        model.addAttribute("captionConflicts", state == null ? List.of() : state.conflicts().values());
        var blockers = new LinkedHashSet<>(editor.publicationBlockers(id, language, imageForm.copy(),
                imageForm.inlineAltTexts(), imageForm.inlineCaptions()));
        if (hasUnresolvedCaptionConflicts(state, imageForm.captionConflictChoices())) {
            blockers.add("editor.readiness.captionConflicts");
        }
        var advisories = new LinkedHashSet<String>();
        if (inlineImages.hasMissingDetailCoverAltText(MediaService.CoverOwner.ARTICLE, id, language)) {
            advisories.add("editor.readiness.coverAlt");
        }
        Set<UUID> placedImages = placedImages(imageForm.body());
        if (inlineImages.editorImages(id, language, imageForm.inlineAltTexts(), imageForm.inlineCaptions()).stream()
                .anyMatch(image -> image.altMissing() && !placedImages.contains(image.publicId()))) {
            advisories.add("editor.readiness.unplacedAlt");
        }
        model.addAttribute("publicationReadiness", new PublicationReadiness(List.copyOf(blockers),
                List.copyOf(advisories)));
        model.addAttribute("translationStatus", current.map(LanguageEditionValues::status).orElse(null));
        model.addAttribute("currentRevision", revision);
        return "editor/language-edition";
    }

    private static boolean hasUnresolvedCaptionConflicts(InlineCaptionConflicts.State state,
                                                         Map<UUID, String> choices) {
        return state != null && state.conflicts().values().stream().anyMatch(conflict -> {
            String choice = choices == null ? conflict.choice() : choices.getOrDefault(conflict.imageId(), conflict.choice());
            return choice == null || choice.isBlank();
        });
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
        return "editor/blog";
    }

    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    String missingReference(Model model, HttpServletResponse response) {
        response.setStatus(HttpStatus.NOT_FOUND.value());
        model.addAttribute("path", ROOT);
        model.addAttribute("domainError", "editor.error.NOT_FOUND");
        return "editor/blog";
    }
}
