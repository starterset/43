package am.mghon._43.questionnaire;

import am.mghon._43.blog.BlogService;
import am.mghon._43.catalog.CatalogPricing;
import am.mghon._43.catalog.CatalogService;
import am.mghon._43.catalog.TourLanguage;
import am.mghon._43.foundation.DeleteConfirmationForm;
import am.mghon._43.foundation.PartySize;
import am.mghon._43.media.CoverResolver;
import am.mghon._43.pages.SitePageService;
import am.mghon._43.questionnaire.QuestionnaireEditorForms.*;
import am.mghon._43.questionnaire.QuestionnaireEditorForms.Mapping;
import am.mghon._43.questionnaire.QuestionnaireItinerary.SelectionForm;
import am.mghon._43.questionnaire.QuestionnaireService.EditorError;
import am.mghon._43.recommendation.RecommendationService.MatchReason;
import am.mghon._43.recommendation.RecommendationService.Recommendation;
import am.mghon._43.showcase.ServiceShowcaseService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import jakarta.validation.Valid;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.WebDataBinder;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.util.HttpSessionMutexListener;
import org.springframework.web.util.WebUtils;

import java.io.IOException;
import java.util.*;

@Controller
class QuestionnaireController {
    private static final String ENTRY = "/questionnaire";
    private static final String RESULTS = ENTRY + "/results";
    private static final String EDITOR = "/staff/editor/questionnaire";
    private static final String QUESTIONS = EDITOR + "/questions/{id}";
    private static final String OPTIONS = EDITOR + "/questions/{questionId}/options/{id}";
    private static final String MAPPINGS = EDITOR + "/questions/{questionId}/options/{optionId}/mappings/{id}";
    private static final String WEIGHTS = EDITOR + "/weights/{id}";
    private static final String DELETE_DEFINITION = EDITOR + "/delete";
    private static final String REOPEN_DEFINITION = EDITOR + "/reopen";
    private static final String DELETE_QUESTION = QUESTIONS + "/delete";
    private static final String DELETE_OPTION = OPTIONS + "/delete";
    private final QuestionnaireService service;

    private final QuestionnaireItinerary itinerary;
    private final SitePageService sitePages;
    private final CatalogService catalog;
    private final ServiceShowcaseService showcase;
    private final BlogService blog;

    QuestionnaireController(QuestionnaireService service, QuestionnaireItinerary itinerary, SitePageService sitePages,
                            CatalogService catalog, ServiceShowcaseService showcase, BlogService blog) {
        this.service = service;
        this.itinerary = itinerary;
        this.sitePages = sitePages;
        this.catalog = catalog;
        this.showcase = showcase;
        this.blog = blog;
    }

    private static QuestionnaireSession state(HttpSession session) {
        return (QuestionnaireSession) session.getAttribute(QuestionnaireSession.ATTRIBUTE);
    }

    private static QuestionnaireSession initializeSession(HttpSession session, long definitionRevision) {
        var state = state(session);
        if (state == null) {
            state = new QuestionnaireSession();
            state.definitionRevision = definitionRevision;
            session.setAttribute(QuestionnaireSession.ATTRIBUTE, state);
        } else if (state.definitionRevision == null) {
            state.definitionRevision = definitionRevision;
        }
        return state;
    }

    private static QuestionnaireForm blankForm(QuestionnaireQuestion question) {
        return new QuestionnaireForm(question.key(), List.of(), "", "");
    }

    private static String advance(List<QuestionnaireQuestion> questions, int step) {
        return "redirect:" + (step > questions.size() ? RESULTS : ENTRY + "/steps/" + step);
    }

    @ModelAttribute
    void preventCaching(HttpServletResponse response) {
        response.setHeader("Cache-Control", "no-store");
    }

    private static UUID publicId(String reference) {
        try {
            var publicId = UUID.fromString(reference);
            if (!publicId.toString().equalsIgnoreCase(reference)) {
                throw EditorError.missing();
            }
            return publicId;
        } catch (IllegalArgumentException error) {
            throw EditorError.missing();
        }
    }

    private static UUID optionalPublicId(String reference) {
        return "new".equals(reference) ? null : publicId(reference);
    }

    @GetMapping("/")
    String home(@RequestParam(name = "interest", required = false) String interest,
                HttpSession session, Locale locale, Model model) {
        model.addAttribute("publishedPageKeys", sitePages.publishedKeys(locale));
        model.addAttribute("stories", List.of());
        model.addAttribute("homeTours", catalog.homeTours(locale, interest));
        model.addAttribute("homeServices", showcase.homepagePreview(locale));
        model.addAttribute("homeArticles", blog.homepagePreview(locale));
        synchronized (WebUtils.getSessionMutex(session)) {
            var definition = service.definition();
            var questions = service.questions();
            boolean available = definition.available() && service.isDefinitionValid(questions);
            var state = state(session);
            boolean currentSession = state != null && Objects.equals(state.definitionRevision, definition.revision());
            boolean resume = available && currentSession && state.opaqueId != null;
            model.addAttribute("resumeQuestionnaire", resume);
            model.addAttribute("questionnaireUnavailable", !available);
            if (!resume && available) {
                var question = questions.getFirst();
                addStepFields(questions, 1, definition.revision(), locale, blankForm(question), List.of(), model);
            }
            return "home";
        }
    }

    @GetMapping(ENTRY)
    String enter(HttpSession session, Model model) {
        synchronized (WebUtils.getSessionMutex(session)) {
            var definition = service.definition();
            var questions = service.questions();
            if (!definition.available() || !service.isDefinitionValid(questions)) {
                model.addAttribute("path", ENTRY);
                return "questionnaire/step";
            }
            var state = initializeSession(session, definition.revision());
            if (!Objects.equals(state.definitionRevision, definition.revision())) {
                state.reset(definition.revision());
            }
            return advance(questions, service.firstPending(questions, state, false));
        }
    }

    @GetMapping(ENTRY + "/steps/{number}")
    String step(@PathVariable int number, HttpSession session, Locale locale, Model model) {
        synchronized (WebUtils.getSessionMutex(session)) {
            var definition = service.definition();
            var questions = service.questions();
            if (!definition.available() || !service.isDefinitionValid(questions)) {
                return "redirect:" + ENTRY;
            }
            var state = state(session);
            if (state != null && state.definitionRevision != null
                    && !state.definitionRevision.equals(definition.revision())) {
                state.reset(definition.revision());
                return renderStep(questions, state, 1, definition.revision(), locale,
                        blankForm(questions.getFirst()), List.of("questionnaire.definition.changed"), model);
            }
            var redirect = guard(questions, state, number);
            if (redirect != null) {
                return redirect;
            }
            var question = questions.get(number - 1);
            var form = state.answers.getOrDefault(question.key(),
                    blankForm(question));
            return renderStep(questions, state, number, definition.revision(), locale, form, List.of(), model);
        }
    }

    @PostMapping(ENTRY + "/steps/{number}")
    String submit(@PathVariable int number, @ModelAttribute("submission") QuestionnaireForm form,
                  BindingResult binding, @RequestParam(defaultValue = "false") boolean skip,
                  @RequestParam(required = false) Long definitionRevision,
                  HttpSession session, Locale locale, Model model) {
        synchronized (WebUtils.getSessionMutex(session)) {
            var definition = service.definition();
            var questions = service.questions();
            if (!definition.available() || !service.isDefinitionValid(questions)) {
                return "redirect:" + ENTRY;
            }
            var state = state(session);
            boolean staleSession = state != null && state.definitionRevision != null
                    && !state.definitionRevision.equals(definition.revision());
            boolean staleSubmission = definitionRevision != null
                    && !definitionRevision.equals(definition.revision());
            if (staleSession || staleSubmission) {
                if (state != null) {
                    state.reset(definition.revision());
                }
                return renderStep(questions, state, 1, definition.revision(), locale,
                        blankForm(questions.getFirst()), List.of("questionnaire.definition.changed"), model);
            }
            var redirect = state == null && number == 1
                    ? null : guard(questions, state, number);
            if (redirect != null) {
                return redirect;
            }
            var question = questions.get(number - 1);
            if (skip && !question.required()) {
                form = new QuestionnaireForm(form.questionKey(), List.of(), "", "");
            }
            var errors = binding.hasErrors() ? List.of("questionnaire.error.choice")
                    : service.errors(question, form);
            if (!errors.isEmpty()) {
                return renderStep(questions, state, number, definition.revision(), locale, form, errors, model);
            }
            service.saveAnswer(initializeSession(session, definition.revision()), number, form);
            return advance(questions, number + 1);
        }
    }

    @GetMapping(RESULTS)
    String results(HttpSession session, Locale locale, HttpServletRequest request, HttpServletResponse response, Model model) {
        return renderResults(session, locale, request, response, model, null, false);
    }

    @PostMapping(RESULTS)
    String selectItinerary(@Valid @ModelAttribute("selection") SelectionForm form, BindingResult binding,
                           HttpSession session, Locale locale, HttpServletRequest request, HttpServletResponse response, Model model) {
        return renderResults(session, locale, request, response, model, form, binding.hasErrors());
    }

    private static String redirectFromResults(String path, HttpServletRequest request, HttpServletResponse response) {
        // An itinerary form selects only its own editor, which may be absent on the recovery page.
        if ("true".equals(request.getHeader("HX-Request"))) {
            response.setHeader("HX-Redirect", request.getContextPath() + path);
            return null;
        }
        return "redirect:" + path;
    }

    private static Long selectedTemplateId(HttpServletRequest request, QuestionnaireSession.Shortlist shortlist) {
        // Binding to a scalar UUID can silently discard a second submitted value.
        var references = request.getParameterValues("tourPublicId");
        if (references == null || references.length != 1) {
            return null;
        }
        return shortlist.tours().stream()
                .filter(tour -> tour.publicId().toString().equalsIgnoreCase(references[0]))
                .map(Recommendation::templateId).findFirst().orElse(null);
    }

    private String renderResults(HttpSession session, Locale locale, HttpServletRequest request, HttpServletResponse response, Model model,
                                 SelectionForm form, boolean invalid) {
        synchronized (WebUtils.getSessionMutex(session)) {
            var state = state(session);
            if (state == null) {
                return redirectFromResults(ENTRY, request, response);
            }
            var definition = service.definition();
            var questions = service.questions();
            if (!definition.available() || !service.isDefinitionValid(questions)) {
                return redirectFromResults(ENTRY, request, response);
            }
            boolean staleDefinition = state.definitionRevision != null
                    && !state.definitionRevision.equals(definition.revision());
            if (staleDefinition && form != null) {
                return redirectFromResults(RESULTS, request, response);
            }
            int pending = service.firstPending(questions, state, true);
            if (pending <= questions.size()) {
                if (staleDefinition) {
                    state.reset(definition.revision());
                    return redirectFromResults(ENTRY, request, response);
                }
                return redirectFromResults(ENTRY + "/steps/" + pending, request, response);
            }
            if (state.opaqueId == null) {
                return redirectFromResults(ENTRY + "/steps/1", request, response);
            }

            service.lockJourney(state.opaqueId);
            var shortlist = service.shortlist(questions, state, definition.revision(), locale);
            state.definitionRevision = definition.revision();
            if (form != null && !shortlist.revision().equals(form.revision())) {
                return redirectFromResults(RESULTS, request, response);
            }
            Long templateId = form == null ? null : selectedTemplateId(request, shortlist);
            Integer partySize = form == null ? null : PartySize.parseNew(form.partySize());
            if (form != null && (invalid || partySize == null || templateId == null
                    || !itinerary.update(state, shortlist, templateId, form, partySize))) {
                model.addAttribute("selectionError", true);
                if (templateId != null) {
                    model.addAttribute("errorTemplate", form.tourPublicId());
                    if (partySize == null) {
                        model.addAttribute("partySizeError", true);
                        model.addAttribute("rawPartySize", form.partySize());
                    }
                } else if ("true".equals(request.getHeader("HX-Request"))) {
                    response.setHeader("HX-Retarget", "#questionnaire-content");
                    response.setHeader("HX-Reselect", "#questionnaire-content");
                }
            }
            var covers = catalog.resolveCovers(shortlist.tours().stream()
                    .map(Recommendation::templateId).toList());
            var tours = shortlist.tours().stream().map(tour -> {
                var preview = itinerary.preview(state, shortlist, tour);
                var base = tour.indicativePrice().orElse(null);
                return new TourCard(tour.publicId(), tour.title(),
                        tour.reasons().stream().map(MatchReason::label).toList(),
                        base instanceof CatalogPricing.Price price ? price.amd() : null, preview,
                        covers.get(tour.templateId()));
            }).toList();
            model.addAttribute("tours", tours);
            model.addAttribute("hasDepartureDate", shortlist.date() != null);
            model.addAttribute("hasTravelDates", shortlist.date() != null || shortlist.month() != null);
            model.addAttribute("revision", shortlist.revision());
            model.addAttribute("path", RESULTS);
            request.setAttribute(QuestionnaireResultsFilter.ATTRIBUTE,
                    new QuestionnaireResultsFilter.Displayed(state.opaqueId, tours.isEmpty()));
            return "questionnaire/results";
        }
    }

    @GetMapping(EDITOR)
    String editor(Locale locale, Model model) {
        var status = service.editorDefinitionStatus();
        model.addAttribute("path", EDITOR);
        model.addAttribute("questions", service.editorQuestions());
        model.addAttribute("weights", service.editorWeights());
        model.addAttribute("definitionStatus", status);
        model.addAttribute("reopenForm", new Reopen(status.revision()));
        model.addAttribute("reopenPath", REOPEN_DEFINITION);
        model.addAttribute("deletePath", DELETE_DEFINITION);
        tagFields(locale, model);
        return "questionnaire/editor";
    }

    @InitBinder("form")
    void bindEditorForm(WebDataBinder binder) {
        binder.setDeclarativeBinding(true);
    }

    @ExceptionHandler(EditorError.class)
    void missingEditorRecord(HttpServletResponse response) throws IOException {
        response.sendError(HttpServletResponse.SC_NOT_FOUND);
    }

    @GetMapping(QUESTIONS)
    String editQuestion(@PathVariable String id, HttpServletRequest request, Model model) {
        var questionPublicId = optionalPublicId(id);
        model.addAttribute("form", service.questionForm(questionPublicId));
        return editorForm("question", questionPublicId == null, request, model);
    }

    @PostMapping(QUESTIONS)
    String saveQuestion(@PathVariable String id,
                        @Valid @ModelAttribute("form") Question form, BindingResult binding,
                        HttpServletRequest request, HttpServletResponse response, Model model) {
        var questionPublicId = optionalPublicId(id);
        return saveEditorForm("question", questionPublicId == null, binding, request, response, model,
                () -> service.saveQuestion(questionPublicId, form));
    }

    @GetMapping(DELETE_QUESTION)
    String confirmDeleteQuestion(@PathVariable String id, Locale locale, Model model) {
        var questionPublicId = publicId(id);
        var preview = service.questionDeletePreview(questionPublicId, TourLanguage.fromLocale(locale));
        String questionPath = EDITOR + "/questions/" + questionPublicId;
        return deleteConfirmationPage(questionPath + "/delete",
                questionPath, "editor.delete.item.question", preview.title(),
                "editor.delete.question", true, preview.revision(), model);
    }

    @PostMapping(DELETE_QUESTION)
    String deleteQuestion(@PathVariable String id,
                          @Valid @ModelAttribute("form") DeleteConfirmationForm form, BindingResult binding,
                          Locale locale, HttpServletResponse response, Model model) {
        var questionPublicId = publicId(id);
        if (!binding.hasErrors()) {
            try {
                service.deleteQuestion(questionPublicId, form.revision());
                return "redirect:" + EDITOR;
            } catch (EditorError error) {
                if ("missing".equals(error.getMessage())) {
                    throw error;
                }
                applyDeleteError(error, response, model);
            }
        } else {
            applyStaleDeleteError(response, model);
        }
        return confirmDeleteQuestion(questionPublicId.toString(), locale, model);
    }

    @GetMapping(OPTIONS)
    String editOption(@PathVariable String questionId, @PathVariable String id, Locale locale,
                      HttpServletRequest request, Model model) {
        var questionPublicId = publicId(questionId);
        var optionPublicId = optionalPublicId(id);
        model.addAttribute("form", service.optionForm(questionPublicId, optionPublicId));
        model.addAttribute("regionQuestion", service.isRegionQuestion(questionPublicId));
        tagFields(locale, model);
        return editorForm("option", optionPublicId == null, request, model);
    }

    @PostMapping(OPTIONS)
    String saveOption(@PathVariable String questionId, @PathVariable String id,
                      @Valid @ModelAttribute("form") Option form, BindingResult binding, Locale locale,
                      HttpServletRequest request, HttpServletResponse response, Model model) {
        var questionPublicId = publicId(questionId);
        var optionPublicId = optionalPublicId(id);
        model.addAttribute("regionQuestion", service.isRegionQuestion(questionPublicId));
        tagFields(locale, model);
        return saveEditorForm("option", optionPublicId == null, binding, request, response, model,
                () -> service.saveOption(questionPublicId, optionPublicId, form));
    }

    @GetMapping(DELETE_OPTION)
    String confirmDeleteOption(@PathVariable String questionId, @PathVariable String id, Locale locale, Model model) {
        var questionPublicId = publicId(questionId);
        var optionPublicId = publicId(id);
        var preview = service.optionDeletePreview(questionPublicId, optionPublicId, TourLanguage.fromLocale(locale));
        String optionPath = EDITOR + "/questions/" + questionPublicId + "/options/" + optionPublicId;
        return deleteConfirmationPage(optionPath + "/delete", optionPath,
                "editor.delete.item.option", preview.title(), "editor.delete.option",
                true, preview.revision(), model);
    }

    @PostMapping(DELETE_OPTION)
    String deleteOption(@PathVariable String questionId, @PathVariable String id,
                        @Valid @ModelAttribute("form") DeleteConfirmationForm form, BindingResult binding,
                        Locale locale, HttpServletResponse response, Model model) {
        var questionPublicId = publicId(questionId);
        var optionPublicId = publicId(id);
        if (!binding.hasErrors()) {
            try {
                service.deleteOption(questionPublicId, optionPublicId, form.revision());
                return "redirect:" + EDITOR;
            } catch (EditorError error) {
                if ("missing".equals(error.getMessage())) {
                    throw error;
                }
                applyDeleteError(error, response, model);
            }
        } else {
            applyStaleDeleteError(response, model);
        }
        return confirmDeleteOption(questionPublicId.toString(), optionPublicId.toString(), locale, model);
    }

    @GetMapping(DELETE_DEFINITION)
    String confirmDeleteDefinition(Model model) {
        var preview = service.definitionDeletePreview();
        return deleteConfirmationPage(DELETE_DEFINITION, EDITOR,
                "editor.delete.item.questionnaire", null, "editor.delete.questionnaire",
                preview.canDelete(), preview.revision(), model);
    }

    @PostMapping(DELETE_DEFINITION)
    String deleteDefinition(@Valid @ModelAttribute("form") DeleteConfirmationForm form, BindingResult binding,
                            HttpServletResponse response, Model model) {
        if (!binding.hasErrors()) {
            try {
                service.deleteDefinition(form.revision());
                return "redirect:" + EDITOR;
            } catch (EditorError error) {
                if ("missing".equals(error.getMessage())) {
                    throw error;
                }
                applyDeleteError(error, response, model);
            }
        } else {
            applyStaleDeleteError(response, model);
        }
        return confirmDeleteDefinition(model);
    }

    @PostMapping(REOPEN_DEFINITION)
    String reopenDefinition(@Valid @ModelAttribute("form") Reopen form, BindingResult binding,
                            Locale locale, HttpServletResponse response, Model model) {
        if (!binding.hasErrors()) {
            try {
                service.reopenDefinition(form.revision());
                return "redirect:" + EDITOR;
            } catch (EditorError error) {
                if ("missing".equals(error.getMessage())) {
                    throw error;
                }
                applyDeleteError(error, response, model);
            }
        } else {
            applyStaleDeleteError(response, model);
        }
        return editor(locale, model);
    }

    @GetMapping(MAPPINGS)
    String editMapping(@PathVariable String questionId, @PathVariable String optionId, @PathVariable String id,
                       Locale locale, HttpServletRequest request, Model model) {
        var questionPublicId = publicId(questionId);
        var optionPublicId = publicId(optionId);
        var mappingPublicId = optionalPublicId(id);
        model.addAttribute("form", service.mappingForm(questionPublicId, optionPublicId, mappingPublicId));
        tagFields(locale, model);
        return editorForm("mapping", mappingPublicId == null, request, model);
    }

    @PostMapping(MAPPINGS)
    String saveMapping(@PathVariable String questionId, @PathVariable String optionId, @PathVariable String id,
                       @Valid @ModelAttribute("form") Mapping form, BindingResult binding, Locale locale,
                       HttpServletRequest request, HttpServletResponse response, Model model) {
        var questionPublicId = publicId(questionId);
        var optionPublicId = publicId(optionId);
        var mappingPublicId = optionalPublicId(id);
        tagFields(locale, model);
        return saveEditorForm("mapping", mappingPublicId == null, binding, request, response, model,
                () -> service.saveMapping(questionPublicId, optionPublicId, mappingPublicId, form));
    }

    @GetMapping(WEIGHTS)
    String editWeight(@PathVariable String id, HttpServletRequest request, Model model) {
        var tagPublicId = publicId(id);
        model.addAttribute("form", service.weightForm(tagPublicId));
        return editorForm("weight", false, request, model);
    }

    @PostMapping(WEIGHTS)
    String saveWeight(@PathVariable String id,
                      @Valid @ModelAttribute("form") Weight form, BindingResult binding,
                      HttpServletRequest request, HttpServletResponse response, Model model) {
        var tagPublicId = publicId(id);
        return saveEditorForm("weight", false, binding, request, response, model,
                () -> service.saveWeight(tagPublicId, form));
    }

    private void applyDeleteError(EditorError error, HttpServletResponse response, Model model) {
        response.setStatus(HttpServletResponse.SC_CONFLICT);
        if ("stale".equals(error.getMessage())) {
            model.addAttribute("domainError", "editor.delete.stale");
            model.addAttribute("reloadRequired", true);
        } else {
            model.addAttribute("domainError", "editor.questionnaire.validation." + error.getMessage());
        }
    }

    private void applyStaleDeleteError(HttpServletResponse response, Model model) {
        response.setStatus(HttpServletResponse.SC_CONFLICT);
        model.addAttribute("domainError", "editor.delete.stale");
        model.addAttribute("reloadRequired", true);
    }

    private String deleteConfirmationPage(String path, String cancelPath, String itemTypeKey, String itemTitle,
                                          String warningMessageKey, boolean canDelete, String revision, Model model) {
        model.addAttribute("path", path);
        model.addAttribute("cancelPath", cancelPath);
        model.addAttribute("itemTypeKey", itemTypeKey);
        model.addAttribute("itemTitle", itemTitle);
        model.addAttribute("hideCreator", true);
        model.addAttribute("warningMessageKey", warningMessageKey);
        model.addAttribute("dependencies", List.of());
        model.addAttribute("canDelete", canDelete);
        model.addAttribute("form", new DeleteConfirmationForm(revision));
        return "editor/delete-confirmation";
    }

    private void tagFields(Locale locale, Model model) {
        model.addAttribute("tags", service.editorTags());
        model.addAttribute("regions", service.editorRegions());
        model.addAttribute("countries", service.editorCountries());
        model.addAttribute("subregions", service.editorSubregions());
        model.addAttribute("language", TourLanguage.fromLocale(locale));
    }

    private String saveEditorForm(String kind, boolean creating, BindingResult binding, HttpServletRequest request,
                                  HttpServletResponse response, Model model, Runnable save) {
        if (!binding.hasErrors()) {
            try {
                save.run();
                return "redirect:" + EDITOR;
            } catch (EditorError error) {
                if (error.getMessage().equals("missing")) {
                    throw error;
                }
                if (error.getMessage().equals("stale")) {
                    model.addAttribute("domainError", "editor.error.STALE_EDIT");
                    response.setStatus(HttpServletResponse.SC_CONFLICT);
                } else {
                    model.addAttribute("domainError", "editor.questionnaire.validation." + error.getMessage());
                }
            }
        }
        return editorForm(kind, creating, request, model);
    }

    private String editorForm(String kind, boolean creating, HttpServletRequest request, Model model) {
        String path = request.getRequestURI().substring(request.getContextPath().length());
        model.addAttribute("kind", kind);
        model.addAttribute("creating", creating);
        model.addAttribute("path", path);
        if (!creating && ("question".equals(kind) || "option".equals(kind))) {
            model.addAttribute("deletePath", path + "/delete");
        }
        model.addAttribute("categories", QuestionnaireQuestion.Category.values());
        model.addAttribute("answerTypes", QuestionnaireAnswerType.values());
        return "questionnaire/editor-form";
    }

    private String guard(List<QuestionnaireQuestion> questions, QuestionnaireSession state, int step) {
        if (state == null || step < 1 || step > questions.size()) {
            return "redirect:" + ENTRY;
        }
        int pending = service.firstPending(questions, state, true);
        return step > pending ? advance(questions, pending) : null;
    }

    private String renderStep(List<QuestionnaireQuestion> questions, QuestionnaireSession state, int number,
                              long definitionRevision, Locale locale, QuestionnaireForm form,
                              List<String> errors, Model model) {
        addStepFields(questions, number, definitionRevision, locale, form, errors, model);
        model.addAttribute("path", ENTRY + "/steps/" + number);
        if (state != null) {
            for (int index = number - 2; index >= 0; index--) {
                var answer = state.answers.get(questions.get(index).key());
                if (answer != null && (!answer.choices().isEmpty() || answer.isDateSelected())) {
                    model.addAttribute("previous", index + 1);
                    break;
                }
            }
        }
        return "questionnaire/step";
    }

    private void addStepFields(List<QuestionnaireQuestion> questions, int number, long definitionRevision,
                               Locale locale, QuestionnaireForm form, List<String> errors, Model model) {
        var question = questions.get(number - 1);
        model.addAttribute("number", number);
        model.addAttribute("total", questions.size());
        model.addAttribute("last", number == questions.size());
        model.addAttribute("question", question);
        model.addAttribute("definitionRevision", definitionRevision);
        model.addAttribute("language", TourLanguage.fromLocale(locale));
        model.addAttribute("dates", question.answerType() == QuestionnaireAnswerType.DATE_OR_MONTH);
        model.addAttribute("multiple", question.answerType() == QuestionnaireAnswerType.MULTIPLE_CHOICE);
        model.addAttribute("form", form);
        model.addAttribute("errors", errors);
    }

    record TourCard(UUID publicId, String title, List<String> reasons, Long baseAmd,
                    QuestionnaireItinerary.Preview preview, CoverResolver.ResolvedCover cover) {
    }
}

@Configuration(proxyBeanMethods = false)
class QuestionnaireWebConfiguration {
    @Bean
    HttpSessionMutexListener questionnaireSessionMutex() {
        return new HttpSessionMutexListener();
    }

    @Bean
    FilterRegistrationBean<QuestionnaireResultsFilter> questionnaireResultsTransaction(QuestionnaireResultsFilter filter) {
        var registration = new FilterRegistrationBean<>(filter);
        registration.addUrlPatterns("/questionnaire/results");
        return registration;
    }
}
