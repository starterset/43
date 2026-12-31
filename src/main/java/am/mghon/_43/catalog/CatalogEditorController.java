package am.mghon._43.catalog;

import am.mghon._43.foundation.*;
import am.mghon._43.media.*;
import am.mghon._43.media.InlineImageService.GalleryAction;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import jakarta.validation.Valid;
import jakarta.validation.groups.Default;
import org.springframework.context.MessageSource;
import org.springframework.context.i18n.LocaleContextHolder;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.util.MultiValueMap;
import org.springframework.validation.BindingResult;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.WebDataBinder;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.multipart.MultipartFile;

import java.security.Principal;
import java.time.Month;
import java.util.*;

import static am.mghon._43.catalog.CatalogEditException.Code.*;
import static am.mghon._43.catalog.CatalogEditorForms.*;
import static am.mghon._43.catalog.LanguageEditionStatus.PUBLISHED;
import static am.mghon._43.catalog.SeasonalRateEditorService.RateValues;
import static am.mghon._43.catalog.TagEditorService.TagLabels;
import static am.mghon._43.catalog.TourEditorService.*;
import static am.mghon._43.foundation.EditorRevision.revision;

@Controller
@RequestMapping("/staff/editor")
class CatalogEditorController {
    private static final String TOUR_URL = "/staff/editor/tours";
    private static final String TAG_URL = "/staff/editor/tags";
    private static final String NEW_TAG_TYPE_URL = TAG_URL + "/types/new";
    private final CatalogEditorQueries queries;
    private final TagEditorService tags;
    private final TourEditorService tours;
    private final SeasonalRateEditorService rates;
    private final TourOptionEditorService options;
    private final CoverEditor covers;
    private final InlineImageService inlineImages;
    private final InlineCaptionConflicts captionConflicts;
    private final MessageSource messages;

    CatalogEditorController(CatalogEditorQueries queries, TagEditorService tags,
                            TourEditorService tours, SeasonalRateEditorService rates,
                            TourOptionEditorService options, CoverEditor covers, InlineImageService inlineImages,
                            InlineCaptionConflicts captionConflicts, MessageSource messages) {
        this.queries = queries;
        this.tags = tags;
        this.tours = tours;
        this.rates = rates;
        this.options = options;
        this.covers = covers;
        this.inlineImages = inlineImages;
        this.captionConflicts = captionConflicts;
        this.messages = messages;
    }

    private static LanguageEditionForm languageEditionForm(Optional<LanguageEditionValues> current, String revision) {
        LanguageEditionCopy copy = current.map(LanguageEditionValues::copy)
                .orElseGet(() -> new LanguageEditionCopy("", "", "", "", ""));
        return new LanguageEditionForm(copy.title(), copy.summary(), copy.whomItSuits(),
                copy.signatureExperience(), copy.itinerary(), revision);
    }

    private static TourLanguage editorLanguage(Locale locale) {
        return TourLanguage.valueOf(locale.getLanguage().toUpperCase(Locale.ROOT));
    }

    private static String tourPath(UUID publicId) {
        return TOUR_URL + "/" + publicId;
    }

    private static String languageEditionPath(UUID publicId, TourLanguage language) {
        return languageEditionPathBase(publicId) + "/" + language.name();
    }

    private static String languageEditionPathBase(UUID publicId) {
        return tourPath(publicId) + "/editions";
    }

    private static String ratesPath(UUID publicId) {
        return tourPath(publicId) + "/rates";
    }

    private static String optionsPath(UUID publicId) {
        return tourPath(publicId) + "/options";
    }

    private static String tagPath(UUID publicId) {
        return TAG_URL + "/" + publicId;
    }

    private static String redirect(String path) {
        return "redirect:" + path;
    }

    private static void showError(CatalogEditException error, Model model) {
        if (error.code() == NOT_FOUND) {
            throw error;
        }
        model.addAttribute("domainError", "editor.error." + error.code().name());
        model.addAttribute("errorFields", error.fields());
    }

    // Compare the form's revision before passing the original values to the service's locked comparison.
    private static void requireRevision(String submitted, String current) {
        if (!current.equals(submitted)) {
            throw new CatalogEditException(STALE_EDIT);
        }
    }

    private String languageEditionRevision(long id, Optional<LanguageEditionValues> current) {
        return InlineImageService.withBodyRevision(copyRevision(current),
                inlineImages.bodyRevision(MediaService.CoverOwner.TOUR, id));
    }

    private static String rateRevision(RateValues values) {
        return revision(values.startDate(), values.endDate(), values.amountAmd());
    }

    @InitBinder
    void configureBinding(WebDataBinder binder) {
        binder.setDeclarativeBinding(true);
    }

    private static String tagTypePage(Model model) {
        model.addAttribute("path", NEW_TAG_TYPE_URL);
        return "editor/tag-type";
    }

    @GetMapping("/tags")
    String tags(Locale locale, Model model) {
        model.addAttribute("tags", queries.tags());
        addTagTypeLabels(locale, model);
        model.addAttribute("path", TAG_URL);
        return "editor/tags";
    }

    @GetMapping("/tags/types/new")
    String newTagType(Model model) {
        model.addAttribute("form", new TagTypeForm(null, null, null, null));
        return tagTypePage(model);
    }

    @PostMapping("/tags/types/new")
    String createTagType(@Valid @ModelAttribute("form") TagTypeForm form, BindingResult binding, Model model) {
        if (!binding.hasErrors()) {
            try {
                tags.createTagType(form.code(), form.labels());
                return redirect(TAG_URL);
            } catch (CatalogEditException error) {
                showError(error, model);
            }
        }
        return tagTypePage(model);
    }

    @GetMapping("/tags/new")
    String newTag(Locale locale, Model model) {
        model.addAttribute("form", new TagForm(null, null, null, null, null, null));
        return tagPage(null, locale, model);
    }

    @PostMapping("/tags/new")
    String createTag(@Valid @ModelAttribute("form") TagForm form, BindingResult binding, Locale locale, Model model) {
        if (!binding.hasErrors()) {
            try {
                long id = tags.createTagInCategory(form.code(), form.category(), form.labels());
                return redirect(tagPath(queries.tagPublicId(id)));
            } catch (CatalogEditException error) {
                showError(error, model);
            }
        }
        return tagPage(null, locale, model);
    }

    @GetMapping("/tags/{publicId}")
    String editTag(@PathVariable UUID publicId, Locale locale, Model model) {
        Tag tag = queries.tag(publicId);
        TagLabels labels = TagLabels.from(tag);
        model.addAttribute("form", new TagForm(tag.code(), tag.categoryCode(), labels.hy(), labels.en(), labels.ru(),
                revision(labels.hy(), labels.en(), labels.ru())));
        return tagPage(tag, locale, model);
    }

    @PostMapping("/tags/{publicId}")
    String updateTag(@PathVariable UUID publicId,
                     @Validated({Default.class, Edit.class}) @ModelAttribute("form") TagForm form,
                     BindingResult binding, Locale locale, Model model) {
        Tag tag = queries.tag(publicId);
        if (!binding.hasErrors()) {
            try {
                if (!tag.code().equals(form.code())) {
                    throw new CatalogEditException(INVALID_VALUE, "code");
                }
                if (!tag.categoryCode().equals(form.category())) {
                    throw new CatalogEditException(INVALID_VALUE, "category");
                }
                TagLabels original = TagLabels.from(tag);
                requireRevision(form.revision(), revision(original.hy(), original.en(), original.ru()));
                tags.updateTag(tag.id(), original, form.labels());
                return redirect(tagPath(publicId));
            } catch (CatalogEditException error) {
                showError(error, model);
            }
        }
        return tagPage(tag, locale, model);
    }

    @GetMapping("/tags/{publicId}/delete")
    String confirmDeleteTag(@PathVariable UUID publicId, Locale locale, Model model) {
        var preview = tags.deletePreview(queries.tag(publicId).id(), editorLanguage(locale));
        return deleteTagPage(publicId, preview, preview.dependencies(), model);
    }

    @PostMapping("/tags/{publicId}/delete")
    String deleteTag(@PathVariable UUID publicId,
                     @Valid @ModelAttribute("form") DeleteConfirmationForm form,
                     BindingResult binding, Locale locale, Model model, HttpServletResponse response) {
        long id = queries.tag(publicId).id();
        List<String> extraDependencies = List.of();
        if (binding.hasErrors()) {
            response.setStatus(HttpStatus.CONFLICT.value());
            model.addAttribute("domainError", "editor.delete.stale");
            model.addAttribute("reloadRequired", true);
        } else {
            try {
                tags.deleteTag(id, form.revision());
                return redirect(TAG_URL);
            } catch (CatalogEditException error) {
                if (error.code() == NOT_FOUND) {
                    throw error;
                }
                response.setStatus(HttpStatus.CONFLICT.value());
                if (error.code() == STALE_EDIT) {
                    model.addAttribute("domainError", "editor.delete.stale");
                    model.addAttribute("reloadRequired", true);
                } else if (error.code() == DELETE_BLOCKED) {
                    boolean fixed = error.fields().contains("fixedTag");
                    model.addAttribute("domainError", fixed ? "editor.delete.fixedTag" : "editor.delete.inUse");
                    extraDependencies = error.fields().stream().filter(dep -> !"fixedTag".equals(dep)).toList();
                } else {
                    showError(error, model);
                }
            }
        }
        var preview = tags.deletePreview(id, editorLanguage(locale));
        List<String> dependencies = preview.dependencies().isEmpty() ? extraDependencies : preview.dependencies();
        return deleteTagPage(publicId, preview, dependencies, model);
    }

    private String deleteTagPage(UUID publicId, TagEditorService.TagDeletePreview preview,
                                 List<String> dependencies, Model model) {
        model.addAttribute("path", tagPath(publicId) + "/delete");
        model.addAttribute("itemTypeKey", "editor.delete.item.tag");
        model.addAttribute("itemTitle", preview.label() + " (" + preview.code() + ")");
        model.addAttribute("hideCreator", true);
        model.addAttribute("cancelPath", tagPath(publicId));
        model.addAttribute("dependencies", dependencies);
        model.addAttribute("fixedTag", preview.fixedPace());
        model.addAttribute("blockedMessageKey", "editor.delete.inUse");
        model.addAttribute("canDelete", !preview.fixedPace() && dependencies.isEmpty());
        model.addAttribute("form", new DeleteConfirmationForm(preview.revision()));
        return "editor/delete-confirmation";
    }

    private String tagPage(Tag tag, Locale locale, Model model) {
        model.addAttribute("tag", tag);
        var customTypes = addTagTypeLabels(locale, model);
        model.addAttribute("categories", CatalogEditorQueries.editableTagTypes(customTypes));
        model.addAttribute("path", tag == null ? TAG_URL + "/new" : tagPath(tag.publicId()));
        if (tag != null) {
            model.addAttribute("deletePath", tagPath(tag.publicId()) + "/delete");
        }
        return "editor/tag";
    }

    private Map<String, String> addTagTypeLabels(Locale locale, Model model) {
        var language = editorLanguage(locale);
        var labels = queries.customTagTypeLabels(language);
        model.addAttribute("language", language);
        model.addAttribute("customTagTypes", labels);
        return labels;
    }

    @GetMapping("/tours")
    String tours(Locale locale, Model model) {
        model.addAttribute("templates", queries.templates(editorLanguage(locale)));
        model.addAttribute("path", TOUR_URL);
        model.addAttribute("createActionPath", TOUR_URL + "/new");
        model.addAttribute("createActionLabel", "editor.tour.new");
        return "editor/tours";
    }

    private static List<?> coverValues(TemplateForm form) {
        return List.of(Optional.ofNullable(form.pace()),
                form.suitableMonths() == null ? List.of() : form.suitableMonths().stream().filter(Objects::nonNull).sorted().toList(),
                form.tagIds() == null ? List.of() : form.tagIds().stream().filter(Objects::nonNull).sorted().toList(),
                Boolean.TRUE.equals(form.featured()));
    }

    @GetMapping("/tours/new")
    String newTour(Locale locale, Model model) {
        UUID formId = UUID.randomUUID();
        model.addAttribute("coverFormId", formId);
        model.addAttribute("form", new TemplateForm(null, null, null, false, null, null, null, null, formId, null));
        return tourPage(null, null, null, locale, model);
    }

    @PostMapping("/tours/new")
    String createTour(@Valid @ModelAttribute("form") TemplateForm form, BindingResult binding,
                      @RequestParam(required = false) String coverAction, Principal principal,
                      Locale locale, Model model, HttpServletResponse response) {
        String creator = principal.getName();
        try {
            var review = covers.reviewCreation(TOUR_URL, form, binding, coverValues(form),
                    coverAction, creator, model, response);
            if (review.isPresent()) {
                var values = form.values();
                long id = tours.createTemplate(values.details(), values.tagIds(), creator,
                        review.orElseThrow().approved());
                return redirect(tourPath(queries.templatePublicId(id)));
            }
        } catch (CatalogEditException error) {
            showError(error, model);
        }
        return tourPage(null, null, null, locale, model);
    }

    @GetMapping("/tours/{publicId}")
    String editTour(@PathVariable UUID publicId, Locale locale, Model model) {
        long id = queries.templateId(publicId);
        var current = tours.sharedPreview(id);
        var values = current.values();
        model.addAttribute("form", new TemplateForm(values.details().pace(), values.details().suitableMonths(),
                values.tagIds(), values.details().featured(), current.revision(), null, null, null, null, null));
        covers.showCurrent(current.cover(), model);
        return tourPage(publicId, id, current, locale, model);
    }

    @PostMapping({"/tours/{publicId}", "/tours/{publicId}/media/cover", "/tours/{publicId}/media/cover/{operation:remove}"})
    String updateTour(@PathVariable UUID publicId, @PathVariable(required = false) String operation,
                      @Validated({Default.class, Edit.class}) @ModelAttribute("form") TemplateForm form,
                      BindingResult binding, @RequestParam(required = false) String coverAction,
                      Principal principal, Locale locale, Model model, HttpServletResponse response) {
        long id = queries.templateId(publicId);
        String creator = principal.getName();
        SharedPreview current;
        try {
            current = tours.sharedPreview(id);
            var change = covers.reviewUpdate(TOUR_URL, id, form, binding, coverValues(form),
                    operation == null ? coverAction : operation, creator, current.revision(), current.cover(),
                    model, response);
            if (change.isPresent()) {
                tours.updateTemplate(id, form.revision(), form.values(), change.orElseThrow());
                return redirect(tourPath(publicId));
            }
        } catch (CatalogEditException error) {
            covers.failed(form, creator, error, model);
            if (error.code() == STALE_EDIT) {
                response.setStatus(HttpStatus.CONFLICT.value());
            }
            showError(error, model);
            current = tours.sharedPreview(id);
        }
        covers.showCurrent(current.cover(), model);
        return tourPage(publicId, id, current, locale, model);
    }

    @GetMapping("/tours/{publicId}/delete")
    String confirmDeleteTour(@PathVariable UUID publicId, Locale locale, Model model) {
        long id = queries.templateId(publicId);
        DeletePreview preview = tours.deletePreview(id, editorLanguage(locale));
        return deleteTourPage(publicId, preview, preview.dependencies(), model);
    }

    @PostMapping("/tours/{publicId}/delete")
    String deleteTour(@PathVariable UUID publicId,
                      @Valid @ModelAttribute("form") DeleteConfirmationForm form,
                      BindingResult binding, Locale locale, Model model, HttpServletResponse response) {
        long id = queries.templateId(publicId);
        List<String> extraDependencies = List.of();
        if (binding.hasErrors()) {
            response.setStatus(HttpStatus.CONFLICT.value());
            model.addAttribute("domainError", "editor.delete.stale");
            model.addAttribute("reloadRequired", true);
        } else {
            try {
                tours.deleteTemplate(id, form.revision());
                return redirect(TOUR_URL);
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
                    showError(error, model);
                }
            }
        }
        DeletePreview preview = tours.deletePreview(id, editorLanguage(locale));
        List<String> dependencies = preview.dependencies().isEmpty() ? extraDependencies : preview.dependencies();
        return deleteTourPage(publicId, preview, dependencies, model);
    }

    private String deleteTourPage(UUID publicId, DeletePreview preview, List<String> dependencies, Model model) {
        model.addAttribute("path", tourPath(publicId) + "/delete");
        model.addAttribute("itemTypeKey", "editor.delete.item.tour");
        model.addAttribute("itemTitle", preview.title() == null || preview.title().isBlank()
                ? publicId.toString() : preview.title());
        model.addAttribute("creatorLogin", preview.creatorLogin());
        model.addAttribute("cancelPath", tourPath(publicId));
        model.addAttribute("dependencies", dependencies);
        model.addAttribute("canDelete", dependencies.isEmpty());
        model.addAttribute("offerWithdrawal", dependencies.contains("inquiries"));
        model.addAttribute("withdrawalLinks", preview.publishedLanguages().stream()
                .map(lang -> new WithdrawalLink(lang, languageEditionPath(publicId, lang)))
                .toList());
        model.addAttribute("form", new DeleteConfirmationForm(preview.revision()));
        return "editor/delete-confirmation";
    }

    private String localizedTourTitle(long id, Locale locale) {
        String title = queries.templateTitle(id, editorLanguage(locale));
        return title == null || title.isBlank() ? null : title;
    }

    private String tourPage(UUID publicId, Long id, SharedPreview preview, Locale locale, Model model) {
        List<LanguageEditionSummary> editions = preview == null ? List.of() : preview.editions();
        model.addAttribute("templatePublicId", publicId);
        model.addAttribute("tourTitle", preview == null ? null
                : LanguageEditionSummary.titleFor(editions, editorLanguage(locale)));
        model.addAttribute("path", publicId == null ? TOUR_URL + "/new" : tourPath(publicId));
        model.addAttribute("coverActionPath", model.getAttribute("path"));
        model.addAttribute("coverSourcePath", TOUR_URL + "/cover-source");
        if (publicId != null) {
            model.addAttribute("creatorLogin", queries.creatorLogin(id));
            model.addAttribute("deletePath", tourPath(publicId) + "/delete");
            model.addAttribute("editions", editions);
            model.addAttribute("rateCount", queries.rates(id).size());
            model.addAttribute("optionCount", options.list(id).size());
            model.addAttribute("countryCount", queries.assignedCountryCount(id));
        }
        model.addAttribute("paces", TourPace.values());
        model.addAttribute("months", Month.values());
        model.addAttribute("tagGroups", queries.tagGroups());
        addTagTypeLabels(locale, model);
        return "editor/tour";
    }

    @GetMapping("/tours/{publicId}/editions/{language}")
    String editLanguageEdition(@PathVariable UUID publicId, @PathVariable TourLanguage language, Principal principal,
                           HttpSession session, Model model,
                           @RequestParam(required = false) TourLanguage copyFromLanguage) {
        long id = queries.templateId(publicId);
        var current = queries.languageEdition(id, language);
        return languageEditionPage(publicId, id, language, current, principal, session, model, copyFromLanguage);
    }

    @GetMapping("/tours/{publicId}/editions/{language}/reference/{referenceLanguage}")
    String readOnlyLanguageEditionReference(@PathVariable UUID publicId, @PathVariable TourLanguage language,
                                            @PathVariable TourLanguage referenceLanguage, Model model,
                                            HttpServletResponse response) {
        if (language == referenceLanguage) {
            throw new CatalogEditException(NOT_FOUND);
        }
        long id = queries.templateId(publicId);
        var source = queries.languageEdition(id, referenceLanguage)
                .orElseThrow(() -> new CatalogEditException(NOT_FOUND));
        var editions = queries.languageEditionSummaries(id);
        var labels = LanguageEditionWorkbenchLabels.resolve(messages,
                LanguageEditionSummary.titleFor(editions, referenceLanguage),
                "editor.languageEdition.untitledTour", referenceLanguage, LocaleContextHolder.getLocale());
        var copy = source.copy().sanitized();
        response.setHeader("Cache-Control", "private, no-store");
        model.addAttribute("sectionPath", TOUR_URL);
        model.addAttribute("sectionLabelKey", "editor.tours");
        model.addAttribute("templatePath", tourPath(publicId));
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
                new LanguageEditionReferenceField("editor.field.summary", copy.summary(), true),
                new LanguageEditionReferenceField("editor.field.whomItSuits", copy.whomItSuits(), true),
                new LanguageEditionReferenceField("editor.field.signatureExperience", copy.signatureExperience(), true),
                new LanguageEditionReferenceField("editor.field.itinerary", copy.itinerary(), true)));
        model.addAttribute("referenceImages", inlineImages.editorImages(MediaService.CoverOwner.TOUR, id,
                referenceLanguage, Map.of(), Map.of()));
        model.addAttribute("pageTitle", messages.getMessage("editor.languageEdition.reference.pageTitle",
                new Object[]{labels.parentTitle(), labels.languageName()}, LocaleContextHolder.getLocale()));
        return "editor/language-edition-reference";
    }

    @PostMapping("/tours/{publicId}/editions/{language}")
    String saveLanguageEdition(@PathVariable UUID publicId, @PathVariable TourLanguage language,
                           @Valid @ModelAttribute("form") LanguageEditionForm form, BindingResult binding, Model model,
                           @RequestParam(required = false) TourLanguage switchToLanguage,
                           Principal principal, HttpSession session, HttpServletResponse response) {
        return saveLanguageEdition(publicId, language, form, binding, model, switchToLanguage, principal, session,
                response, false);
    }

    @PostMapping(value = "/tours/{publicId}/editions/{language}/publish", params = "title")
    String publishLanguageEdition(@PathVariable UUID publicId, @PathVariable TourLanguage language,
                                  @Valid @ModelAttribute("form") LanguageEditionForm form, BindingResult binding,
                                  Model model, Principal principal, HttpSession session, HttpServletResponse response) {
        return saveLanguageEdition(publicId, language, form, binding, model, null, principal, session, response, true);
    }

    private String saveLanguageEdition(UUID publicId, TourLanguage language, LanguageEditionForm form,
                                       BindingResult binding, Model model, TourLanguage switchToLanguage,
                                       Principal principal, HttpSession session, HttpServletResponse response,
                                       boolean publish) {
        long id = queries.templateId(publicId);
        var current = queries.languageEdition(id, language);
        if (!binding.hasErrors()) {
            try {
                var conflicts = captionConflicts.updateInput(session, principal.getName(), MediaService.CoverOwner.TOUR,
                        id, language, form.inlineCaptions(), form.captionConflictChoices());
                if (publish) {
                    tours.saveAndPublishLanguageEdition(id, language, form.revision(), form.copy(),
                            form.inlineAltTexts(), form.inlineCaptions(), conflicts, form.captionConflictChoices());
                } else {
                    tours.saveLanguageEdition(id, language, form.revision(), form.copy(), form.inlineAltTexts(),
                            form.inlineCaptions(), conflicts, form.captionConflictChoices());
                }
                captionConflicts.clear(session, principal.getName(), MediaService.CoverOwner.TOUR, id, language);
                return redirect(languageEditionPath(publicId,
                        switchToLanguage == null ? language : switchToLanguage));
            } catch (InlineImageService.StaleCaptionConflictsException error) {
                response.setStatus(HttpStatus.CONFLICT.value());
                current = queries.languageEdition(id, language);
                String revision = languageEditionRevision(id, current);
                String bodyRevision = inlineImages.bodyRevision(MediaService.CoverOwner.TOUR, id);
                var choices = new LinkedHashMap<>(form.captionConflictChoices());
                error.latestCaptions().keySet().forEach(choices::remove);
                captionConflicts.refresh(session, principal.getName(), MediaService.CoverOwner.TOUR, id, language,
                        revision, bodyRevision, error.latestCaptions(), error.submittedCaptions(), choices);
                model.addAttribute("captionConflictStale", true);
                model.addAttribute("form", new LanguageEditionForm(form.title(), form.summary(), form.whomItSuits(),
                        form.signatureExperience(), form.itinerary(), form.inlineAltTexts(),
                        error.submittedCaptions(), choices, revision));
            } catch (CatalogEditException error) {
                showError(error, model);
                if (error.code() == STALE_EDIT) {
                    response.setStatus(HttpStatus.CONFLICT.value());
                    model.addAttribute("reloadRequired", true);
                }
            }
        }
        return languageEditionPage(publicId, id, language, current, principal, session, model);
    }

    @PostMapping("/tours/{publicId}/editions/{language}/media/{imageId}/replace")
    String replaceBodyImage(@PathVariable UUID publicId, @PathVariable TourLanguage language, @PathVariable UUID imageId,
                            @Valid @ModelAttribute("form") LanguageEditionForm form, BindingResult binding,
                            @Valid @ModelAttribute("bodyReplacement") BodyReplacementForm replacement,
                            BindingResult replacementBinding,
                            @RequestParam MultiValueMap<String, MultipartFile> bodyReplacementFiles,
                            Principal principal, HttpSession session,
                            Model model, HttpServletResponse response) {
        long id = queries.templateId(publicId);
        response.setHeader("Cache-Control", "private, no-store");
        model.addAttribute("bodyReplacementImageId", imageId);
        if (binding.hasErrors() || replacementBinding.hasErrors()) {
            model.addAttribute("bodyReplacementError", "editor.mediaReplacement.invalid");
            return languageEditionPage(publicId, id, language, queries.languageEdition(id, language), principal, session, model);
        }
        try {
            var preview = inlineImages.reviewBodyReplacement(MediaService.CoverOwner.TOUR, id, imageId,
                    replacement, bodyReplacementFiles.getFirst("bodyReplacementFiles[" + imageId + "]"),
                    principal.getName(), form.revision(),
                    Arrays.asList(form.title(), form.summary(), form.whomItSuits(), form.signatureExperience(),
                            form.itinerary(), form.inlineAltTexts(), form.inlineCaptions(),
                            form.captionConflictChoices()), tours.publishedBodyFields(id));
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
                    var result = tours.replaceBodyImage(id, language, form.revision(), imageId,
                            preview.contextRevision(), preview.review().approved(), replacement.bodyReplacementReview());
                    String savedRevision = languageEditionRevision(id, queries.languageEdition(id, language));
                    String savedBodyRevision = inlineImages.bodyRevision(MediaService.CoverOwner.TOUR, id);
                    var changes = new LinkedHashMap<UUID, InlineCaptionConflicts.CaptionChange>();
                    var previous = result.commit().previous().get(language);
                    var reviewed = result.commit().reviewed().get(language);
                    if (previous != null && reviewed != null) {
                        changes.put(imageId, new InlineCaptionConflicts.CaptionChange(previous.caption(),
                                reviewed.caption()));
                    }
                    captionConflicts.recordReplacement(session, principal.getName(), MediaService.CoverOwner.TOUR,
                            id, language, savedRevision, savedBodyRevision, changes,
                            form.inlineCaptions(), form.captionConflictChoices());
                    model.addAttribute("form", new LanguageEditionForm(form.title(), form.summary(), form.whomItSuits(),
                            form.signatureExperience(), form.itinerary(), form.inlineAltTexts(),
                            form.inlineCaptions(), form.captionConflictChoices(), savedRevision));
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
            showError(error, model);
            if (error.code() == STALE_EDIT) {
                response.setStatus(HttpStatus.CONFLICT.value());
                model.addAttribute("bodyReplacementError", "editor.error.STALE_EDIT");
            } else if (error.code() == CatalogEditException.Code.INVALID_VALUE
                    && "confirm".equals(replacement.bodyReplacementAction())) {
                model.addAttribute("bodyReplacementError", "editor.mediaReplacement.acknowledgmentRequired");
            }
        }
        return languageEditionPage(publicId, id, language, queries.languageEdition(id, language), principal, session, model);
    }

    @PostMapping("/tours/{publicId}/editions/{language}/gallery/{imageId}/{action}")
    String manageGallery(@PathVariable UUID publicId, @PathVariable TourLanguage language, @PathVariable UUID imageId,
                         @PathVariable GalleryAction action, @ModelAttribute("form") LanguageEditionForm form,
                         BindingResult binding, @RequestParam(required = false) String galleryConfirmation,
                         @RequestHeader(name = "HX-Request", defaultValue = "false") boolean htmx,
                         Principal principal, HttpSession session, Model model, HttpServletResponse response) {
        long id = queries.templateId(publicId);
        response.setHeader("Cache-Control", "private, no-store");
        if (!binding.hasErrors()) {
            try {
                var result = tours.manageGallery(id, language, form.revision(), action, imageId, galleryConfirmation,
                        Map.of("title", Objects.toString(form.title(), ""),
                                "summary", Objects.toString(form.summary(), ""),
                                "whomItSuits", Objects.toString(form.whomItSuits(), ""),
                                "signatureExperience", Objects.toString(form.signatureExperience(), ""),
                                "itinerary", Objects.toString(form.itinerary(), "")),
                        form.inlineCaptions());
                String savedRevision = languageEditionRevision(id, queries.languageEdition(id, language));
                model.addAttribute("form", new LanguageEditionForm(form.title(), form.summary(), form.whomItSuits(),
                        form.signatureExperience(), form.itinerary(), result.retained(form.inlineAltTexts(), imageId),
                        result.retained(form.inlineCaptions(), imageId), form.captionConflictChoices(), savedRevision));
                String bodyRevision = inlineImages.bodyRevision(MediaService.CoverOwner.TOUR, id);
                if (result.deleted()) {
                    captionConflicts.removeImage(session, principal.getName(), MediaService.CoverOwner.TOUR, id,
                            language, imageId, savedRevision, bodyRevision);
                } else {
                    captionConflicts.rebase(session, principal.getName(), MediaService.CoverOwner.TOUR, id,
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
        String page = languageEditionPage(publicId, id, language, queries.languageEdition(id, language), principal, session, model);
        return htmx ? page + " :: gallery" : page;
    }

    @PostMapping(value = "/tours/{publicId}/editions/{language}/{action:publish|withdraw}", params = "!title")
    String transition(@PathVariable UUID publicId, @PathVariable TourLanguage language, @PathVariable String action,
                      @Valid @ModelAttribute("transition") RevisionForm form, BindingResult binding,
                      Principal principal, HttpSession session, Model model, HttpServletResponse response) {
        long id = queries.templateId(publicId);
        var current = queries.languageEdition(id, language);
        if ("withdraw".equals(action) && !binding.hasErrors()
                && current.filter(values -> values.status() == PUBLISHED).isPresent()) {
            model.addAttribute("withdrawalConfirmation", true);
            model.addAttribute("withdrawalHasPendingChanges", false);
            return languageEditionPage(publicId, id, language, current, principal, session, model);
        }
        if (!binding.hasErrors()) {
            try {
                requireRevision(form.revision(), languageEditionRevision(id, current));
                current.orElseThrow(() -> new CatalogEditException(INVALID_TRANSITION));
                tours.transitionLanguageEdition(id, language, form.revision(), "publish".equals(action));
                return redirect(languageEditionPath(publicId, language));
            } catch (CatalogEditException error) {
                showError(error, model);
                if (error.code() == STALE_EDIT) {
                    response.setStatus(HttpStatus.CONFLICT.value());
                    model.addAttribute("reloadRequired", true);
                    current = queries.languageEdition(id, language);
                }
            }
        }
        return languageEditionPage(publicId, id, language, current, principal, session, model);
    }

    @PostMapping(value = "/tours/{publicId}/editions/{language}/withdraw", params = "title")
    String withdrawLanguageEdition(@PathVariable UUID publicId, @PathVariable TourLanguage language,
                                   @Valid @ModelAttribute("form") LanguageEditionForm form, BindingResult binding,
                                   @RequestParam(required = false) String withdrawalChoice,
                                   Principal principal, HttpSession session, Model model, HttpServletResponse response) {
        long id = queries.templateId(publicId);
        var current = queries.languageEdition(id, language);
        if (current.isEmpty() || current.orElseThrow().status() != PUBLISHED) {
            if (!binding.hasErrors()) {
                try {
                    requireRevision(form.revision(), languageEditionRevision(id, current));
                    current.orElseThrow(() -> new CatalogEditException(INVALID_TRANSITION));
                    tours.transitionLanguageEdition(id, language, form.revision(), false);
                } catch (CatalogEditException error) {
                    showError(error, model);
                    if (error.code() == STALE_EDIT) {
                        response.setStatus(HttpStatus.CONFLICT.value());
                        model.addAttribute("reloadRequired", true);
                        current = queries.languageEdition(id, language);
                    }
                }
            }
            return languageEditionPage(publicId, id, language, current, principal, session, model);
        }

        var conflicts = captionConflicts.updateInput(session, principal.getName(), MediaService.CoverOwner.TOUR,
                id, language, form.inlineCaptions(), form.captionConflictChoices());
        boolean hasPendingChanges = !form.copy().equals(current.orElseThrow().copy())
                || inlineImages.hasPendingText(MediaService.CoverOwner.TOUR, id, language,
                form.inlineAltTexts(), form.inlineCaptions())
                || conflicts != null && !conflicts.conflicts().isEmpty();
        model.addAttribute("withdrawalHasPendingChanges", hasPendingChanges);

        if ("cancel".equals(withdrawalChoice)) {
            model.addAttribute("withdrawalConfirmation", false);
            return languageEditionPage(publicId, id, language, current, principal, session, model);
        }
        boolean explicitConfirmation = "discard".equals(withdrawalChoice)
                || "keep".equals(withdrawalChoice)
                || "confirm".equals(withdrawalChoice) && !hasPendingChanges;
        if (!explicitConfirmation || binding.hasErrors()) {
            model.addAttribute("withdrawalConfirmation", true);
            return languageEditionPage(publicId, id, language, current, principal, session, model);
        }

        try {
            requireRevision(form.revision(), languageEditionRevision(id, current));
            tours.transitionLanguageEdition(id, language, form.revision(), false);
            if ("keep".equals(withdrawalChoice)) {
                current = queries.languageEdition(id, language);
                String revision = languageEditionRevision(id, current);
                captionConflicts.rebase(session, principal.getName(), MediaService.CoverOwner.TOUR, id, language,
                        revision, inlineImages.bodyRevision(MediaService.CoverOwner.TOUR, id));
                model.addAttribute("form", new LanguageEditionForm(form.title(), form.summary(), form.whomItSuits(),
                        form.signatureExperience(), form.itinerary(), form.inlineAltTexts(), form.inlineCaptions(),
                        form.captionConflictChoices(), revision));
                model.addAttribute("withdrawalConfirmation", false);
                return languageEditionPage(publicId, id, language, current, principal, session, model);
            }
            captionConflicts.clear(session, principal.getName(), MediaService.CoverOwner.TOUR, id, language);
            return redirect(languageEditionPath(publicId, language));
        } catch (CatalogEditException error) {
            showError(error, model);
            if (error.code() == STALE_EDIT) {
                response.setStatus(HttpStatus.CONFLICT.value());
                model.addAttribute("reloadRequired", true);
                current = queries.languageEdition(id, language);
            }
            model.addAttribute("withdrawalConfirmation", error.code() == STALE_EDIT);
            model.addAttribute("withdrawalHasPendingChanges", hasPendingChanges);
            return languageEditionPage(publicId, id, language, current, principal, session, model);
        }
    }

    private static boolean hasUnresolvedCaptionConflicts(InlineCaptionConflicts.State state,
                                                         Map<UUID, String> choices) {
        return state != null && state.conflicts().values().stream().anyMatch(conflict -> {
            String choice = choices == null ? conflict.choice() : choices.getOrDefault(conflict.imageId(), conflict.choice());
            return choice == null || choice.isBlank();
        });
    }

    private String languageEditionPage(UUID publicId, long id, TourLanguage language, Optional<LanguageEditionValues> current,
                                   Principal principal, HttpSession session, Model model) {
        return languageEditionPage(publicId, id, language, current, principal, session, model, null);
    }

    private String languageEditionPage(UUID publicId, long id, TourLanguage language,
                                       Optional<LanguageEditionValues> current, Principal principal,
                                       HttpSession session, Model model, TourLanguage copyFromLanguage) {
        model.addAttribute("language", language);
        var editions = queries.languageEditionSummaries(id);
        model.addAttribute("sectionPath", TOUR_URL);
        model.addAttribute("sectionLabelKey", "editor.tours");
        model.addAttribute("templatePath", tourPath(publicId));
        model.addAttribute("languagePathBase", languageEditionPathBase(publicId));
        var labels = LanguageEditionWorkbenchLabels.resolve(messages,
                LanguageEditionSummary.titleFor(editions, language),
                "editor.languageEdition.untitledTour", language, LocaleContextHolder.getLocale());
        model.addAttribute("parentTitle", labels.parentTitle());
        model.addAttribute("languageName", labels.languageName());
        model.addAttribute("pageTitle", labels.pageTitle());
        model.addAttribute("languageEditions", editions);
        model.addAttribute("copySources", editions.stream()
                .filter(edition -> edition.language() != language && edition.status() != null).toList());
        model.addAttribute("path", languageEditionPath(publicId, language));
        model.addAttribute("bodyReplacementPath", languageEditionPath(publicId, language) + "/media");
        if (!model.containsAttribute("bodyReplacement")) {
            model.addAttribute("bodyReplacement", new BodyReplacementForm(null, "preview", Map.of()));
        }
        model.addAttribute("translationStatus", current.map(LanguageEditionValues::status).orElse(null));
        String revision = languageEditionRevision(id, current);
        model.addAttribute("currentRevision", revision);
        LanguageEditionForm form;
        if (model.getAttribute("form") instanceof LanguageEditionForm submitted) {
            form = submitted;
        } else {
            Optional<LanguageEditionValues> initial = current;
            if (current.isEmpty() && copyFromLanguage != null && copyFromLanguage != language) {
                initial = queries.languageEdition(id, copyFromLanguage);
                if (initial.isPresent()) {
                    model.addAttribute("copiedFromLanguage", copyFromLanguage);
                }
            }
            form = languageEditionForm(initial, revision);
            model.addAttribute("form", form);
        }
        var copy = form.copy().sanitized();
        var richTextCopy = Map.of("summary", copy.summary(), "whomItSuits", copy.whomItSuits(),
                "signatureExperience", copy.signatureExperience(), "itinerary", copy.itinerary());
        model.addAttribute("richTextCopy", richTextCopy);
        model.addAttribute("richTextFields", richTextCopy.keySet());
        model.addAttribute("inlineMarkerFields", List.of("signatureExperience", "itinerary"));
        var substitutions = options.list(id).stream()
                .filter(option -> option.values().kind() == TourOption.Kind.SUBSTITUTION
                        && option.values().activityKey() != null)
                .toList();
        model.addAttribute("itinerarySwaps", substitutions.stream()
                .map(option -> {
                    var values = option.values();
                    String label = option.label(language);
                    return new ItinerarySwap("[[" + values.activityKey() + "|" + label + "]]", label);
                })
                .toList());
        model.addAttribute("inlineImages", inlineImages.editorImages(MediaService.CoverOwner.TOUR, id, language,
                form.inlineAltTexts(), form.inlineCaptions()));
        var state = captionConflicts.current(session, principal.getName(), MediaService.CoverOwner.TOUR,
                id, language);
        String bodyRevision = inlineImages.bodyRevision(MediaService.CoverOwner.TOUR, id);
        if (state != null && EditorRevision.matches(state.bodyRevision(), bodyRevision)) {
            state = captionConflicts.rebase(session, principal.getName(), MediaService.CoverOwner.TOUR,
                    id, language, revision, bodyRevision);
        }
        model.addAttribute("captionConflicts", state == null ? List.of() : state.conflicts().values());
        var blockers = new LinkedHashSet<>(tours.publicationBlockers(id, language, copy,
                form.inlineAltTexts(), form.inlineCaptions()));
        if (hasUnresolvedCaptionConflicts(state, form.captionConflictChoices())) {
            blockers.add("editor.readiness.captionConflicts");
        }
        var advisories = new LinkedHashSet<String>();
        if (inlineImages.hasMissingDetailCoverAltText(MediaService.CoverOwner.TOUR, id, language)) {
            advisories.add("editor.readiness.coverAlt");
        }
        Set<UUID> placedImages = placedImages(copy.signatureExperience(), copy.itinerary());
        if (inlineImages.editorImages(MediaService.CoverOwner.TOUR, id, language,
                        form.inlineAltTexts(), form.inlineCaptions()).stream()
                .anyMatch(image -> image.altMissing() && !placedImages.contains(image.publicId()))) {
            advisories.add("editor.readiness.unplacedAlt");
        }
        Set<String> mappedActivities = substitutions.stream()
                .map(option -> option.values().activityKey()).collect(java.util.stream.Collectors.toSet());
        try {
            if (TourItinerary.activities(copy.itinerary()).keySet().stream()
                    .anyMatch(key -> !mappedActivities.contains(key))) {
                advisories.add("editor.readiness.unmappedSwaps");
            }
        } catch (CatalogEditException invalidItinerary) {
            blockers.add("editor.readiness.itineraryReferences");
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

    public record ItinerarySwap(String marker, String label) {
    }

    @GetMapping("/tours/{publicId}/rates")
    String listRates(@PathVariable UUID publicId, Locale locale, Model model) {
        long id = queries.templateId(publicId);
        model.addAttribute("form", new RateForm(null, null, null, null));
        return ratesPage(id, publicId, null, locale, model);
    }

    @PostMapping("/tours/{publicId}/rates")
    String createRate(@PathVariable UUID publicId, @Valid @ModelAttribute("form") RateForm form,
                      BindingResult binding, Locale locale, Model model) {
        long id = queries.templateId(publicId);
        if (!binding.hasErrors()) {
            try {
                rates.createRate(id, form.values());
                return redirect(ratesPath(publicId));
            } catch (CatalogEditException error) {
                showError(error, model);
            }
        }
        return ratesPage(id, publicId, null, locale, model);
    }

    @GetMapping("/tours/{publicId}/rates/{ratePublicId}")
    String editRate(@PathVariable UUID publicId, @PathVariable UUID ratePublicId, Locale locale, Model model) {
        long id = queries.templateId(publicId);
        RateValues rate = queries.rate(id, ratePublicId).map(RateValues::from)
                .orElseThrow(() -> new CatalogEditException(NOT_FOUND));
        model.addAttribute("form", new RateForm(rate.startDate(), rate.endDate(), rate.amountAmd(), rateRevision(rate)));
        return ratesPage(id, publicId, ratePublicId, locale, model);
    }

    @PostMapping("/tours/{publicId}/rates/{ratePublicId}")
    String updateRate(@PathVariable UUID publicId, @PathVariable UUID ratePublicId,
                      @Validated({Default.class, Edit.class}) @ModelAttribute("form") RateForm form,
                      BindingResult binding, Locale locale, Model model) {
        long id = queries.templateId(publicId);
        if (!binding.hasErrors()) {
            try {
                RateValues original = currentRate(id, ratePublicId, form.revision());
                rates.updateRate(id, ratePublicId, original, form.values());
                return redirect(ratesPath(publicId));
            } catch (CatalogEditException error) {
                showError(error, model);
            }
        }
        return ratesPage(id, publicId, ratePublicId, locale, model);
    }

    @PostMapping("/tours/{publicId}/rates/{ratePublicId}/remove")
    String removeRate(@PathVariable UUID publicId, @PathVariable UUID ratePublicId,
                      @Valid @ModelAttribute("removal") RevisionForm form, BindingResult binding,
                      Locale locale, Model model) {
        long id = queries.templateId(publicId);
        if (!binding.hasErrors()) {
            try {
                rates.deleteRate(id, ratePublicId, currentRate(id, ratePublicId, form.revision()));
                return redirect(ratesPath(publicId));
            } catch (CatalogEditException error) {
                showError(error, model);
            }
        }
        model.addAttribute("form", new RateForm(null, null, null, null));
        return ratesPage(id, publicId, null, locale, model);
    }

    private RateValues currentRate(long id, UUID ratePublicId, String submittedRevision) {
        RateValues original = queries.rate(id, ratePublicId).map(RateValues::from)
                .orElseThrow(() -> new CatalogEditException(NOT_FOUND));
        requireRevision(submittedRevision, rateRevision(original));
        return original;
    }

    private String ratesPage(long id, UUID publicId, UUID ratePublicId, Locale locale, Model model) {
        model.addAttribute("templatePublicId", publicId);
        model.addAttribute("tourTitle", localizedTourTitle(id, locale));
        model.addAttribute("rateId", ratePublicId);
        model.addAttribute("rates", queries.rates(id).stream().map(rate -> {
            RateValues values = RateValues.from(rate);
            return new RateRow(rate.publicId(), values, rateRevision(values));
        }).toList());
        model.addAttribute("path", ratePublicId == null ? ratesPath(publicId) : ratesPath(publicId) + "/" + ratePublicId);
        return "editor/rates";
    }

    private static void showOptionError(CatalogEditException error, Model model, HttpServletResponse response) {
        showError(error, model);
        if (error.code() == STALE_EDIT) {
            response.setStatus(HttpStatus.CONFLICT.value());
        }
    }

    private static String optionRevision(TourOption.Values values) {
        return revision(values.kind(), values.activityKey(), values.hy(), values.en(), values.ru(), values.deltaAmd());
    }

    @GetMapping("/tours/{publicId}/options")
    String listOptions(@PathVariable UUID publicId, Locale locale, Model model) {
        long id = queries.templateId(publicId);
        model.addAttribute("form", new OptionForm(null, null, null, null, null, null, null, null));
        return optionsPage(id, publicId, null, locale, model);
    }

    @PostMapping("/tours/{publicId}/options")
    String createOption(@PathVariable UUID publicId,
                        @Validated({Default.class, CreateOption.class}) @ModelAttribute("form") OptionForm form,
                        BindingResult binding, Locale locale, Model model) {
        long id = queries.templateId(publicId);
        if (!binding.hasErrors()) {
            try {
                options.create(id, form.optionKey(), form.values());
                return redirect(optionsPath(publicId));
            } catch (CatalogEditException error) {
                showError(error, model);
            }
        }
        return optionsPage(id, publicId, null, locale, model);
    }

    @GetMapping("/tours/{publicId}/options/{optionPublicId}")
    String editOption(@PathVariable UUID publicId, @PathVariable UUID optionPublicId, Locale locale, Model model) {
        long id = queries.templateId(publicId);
        TourOption option = options.find(id, optionPublicId).orElseThrow(() -> new CatalogEditException(NOT_FOUND));
        var values = option.values();
        model.addAttribute("form", new OptionForm(option.optionKey(), values.kind(), values.activityKey(),
                values.hy(), values.en(), values.ru(), values.deltaAmd(), optionRevision(values)));
        return optionsPage(id, publicId, optionPublicId, locale, model);
    }

    @PostMapping("/tours/{publicId}/options/{optionPublicId}")
    String updateOption(@PathVariable UUID publicId, @PathVariable UUID optionPublicId,
                        @Validated({Default.class, Edit.class}) @ModelAttribute("form") OptionForm form,
                        BindingResult binding, Locale locale, Model model, HttpServletResponse response) {
        long id = queries.templateId(publicId);
        if (!binding.hasErrors()) {
            try {
                options.update(id, optionPublicId, currentOption(id, optionPublicId, form.revision()), form.values());
                return redirect(optionsPath(publicId));
            } catch (CatalogEditException error) {
                showOptionError(error, model, response);
            }
        }
        return optionsPage(id, publicId, optionPublicId, locale, model);
    }

    @PostMapping("/tours/{publicId}/options/{optionPublicId}/remove")
    String removeOption(@PathVariable UUID publicId, @PathVariable UUID optionPublicId,
                        @Valid @ModelAttribute("removal") RevisionForm form, BindingResult binding,
                        Locale locale, Model model, HttpServletResponse response) {
        long id = queries.templateId(publicId);
        if (!binding.hasErrors()) {
            try {
                options.remove(id, optionPublicId, currentOption(id, optionPublicId, form.revision()));
                return redirect(optionsPath(publicId));
            } catch (CatalogEditException error) {
                showOptionError(error, model, response);
            }
        }
        model.addAttribute("form", new OptionForm(null, null, null, null, null, null, null, null));
        return optionsPage(id, publicId, null, locale, model);
    }

    private TourOption.Values currentOption(long id, UUID optionPublicId, String submittedRevision) {
        var values = options.find(id, optionPublicId).map(TourOption::values)
                .orElseThrow(() -> new CatalogEditException(NOT_FOUND));
        requireRevision(submittedRevision, optionRevision(values));
        return values;
    }

    private String optionsPage(long id, UUID publicId, UUID optionPublicId, Locale locale, Model model) {
        var entries = options.list(id);
        model.addAttribute("unmappedSwaps", options.unmappedSwaps(id, entries));
        model.addAttribute("templatePublicId", publicId);
        model.addAttribute("tourTitle", localizedTourTitle(id, locale));
        model.addAttribute("optionId", optionPublicId);
        model.addAttribute("optionKey", entries.stream().filter(option -> option.publicId().equals(optionPublicId))
                .findFirst().map(TourOption::optionKey).orElse(null));
        model.addAttribute("options", entries.stream().map(option ->
                new OptionRow(option, optionRevision(option.values()))).toList());
        model.addAttribute("language", editorLanguage(locale));
        model.addAttribute("kinds", TourOption.Kind.values());
        model.addAttribute("path", optionPublicId == null ? optionsPath(publicId)
                : optionsPath(publicId) + "/" + optionPublicId);
        return "editor/options";
    }

    public record OptionRow(TourOption option, String revision) {
    }

    @ExceptionHandler(CatalogEditException.class)
    String missing(HttpServletResponse response, Model model) {
        response.setStatus(HttpStatus.NOT_FOUND.value());
        model.addAttribute("domainError", "editor.error.NOT_FOUND");
        model.addAttribute("path", TOUR_URL);
        return "editor/tours";
    }

    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    String invalidReference(HttpServletResponse response, Model model) {
        return missing(response, model);
    }

    public record RateRow(UUID publicId, RateValues values, String revision) {
    }

    public record WithdrawalLink(TourLanguage language, String href) {
    }
}
