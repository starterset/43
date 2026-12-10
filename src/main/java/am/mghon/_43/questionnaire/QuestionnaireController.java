package am.mghon._43.questionnaire;

import am.mghon._43.catalog.CatalogPricing;
import am.mghon._43.catalog.TourLanguage;
import am.mghon._43.foundation.PartySize;
import am.mghon._43.questionnaire.QuestionnaireEditorForms.Mapping;
import am.mghon._43.questionnaire.QuestionnaireEditorForms.Option;
import am.mghon._43.questionnaire.QuestionnaireEditorForms.Question;
import am.mghon._43.questionnaire.QuestionnaireEditorForms.Weight;
import am.mghon._43.questionnaire.QuestionnaireItinerary.SelectionForm;
import am.mghon._43.questionnaire.QuestionnaireService.EditorError;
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
import java.util.List;
import java.util.Locale;

@Controller
class QuestionnaireController {
    private static final String ENTRY = "/questionnaire";
    private static final String RESULTS = ENTRY + "/results";
    private static final String EDITOR = "/staff/editor/questionnaire";
    private static final String QUESTIONS = EDITOR + "/questions/{id}";
    private static final String OPTIONS = EDITOR + "/questions/{questionId}/options/{id}";
    private static final String MAPPINGS = EDITOR + "/questions/{questionId}/options/{optionId}/mappings/{id}";
    private static final String WEIGHTS = EDITOR + "/weights/{id}";
    private final QuestionnaireService service;

    private final QuestionnaireItinerary itinerary;

    QuestionnaireController(QuestionnaireService service, QuestionnaireItinerary itinerary) {
        this.service = service;
        this.itinerary = itinerary;
    }

    private static QuestionnaireSession state(HttpSession session) {
        return (QuestionnaireSession) session.getAttribute(QuestionnaireSession.ATTRIBUTE);
    }

    private static QuestionnaireSession initializeSession(HttpSession session) {
        var state = state(session);
        if (state == null) {
            state = new QuestionnaireSession();
            session.setAttribute(QuestionnaireSession.ATTRIBUTE, state);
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

    @GetMapping("/")
    String home(HttpSession session, Locale locale, Model model) {
        synchronized (WebUtils.getSessionMutex(session)) {
            var questions = service.questions();
            var state = state(session);
            boolean resume = state != null && state.opaqueId != null;
            model.addAttribute("resumeQuestionnaire", resume);
            model.addAttribute("questionnaireUnavailable", questions.isEmpty());
            if (!resume && !questions.isEmpty()) {
                var question = questions.getFirst();
                addQuestionFields(question, locale, blankForm(question), List.of(), model);
            }
            return "home";
        }
    }

    @GetMapping(ENTRY)
    String enter(HttpSession session, Model model) {
        synchronized (WebUtils.getSessionMutex(session)) {
            var questions = service.questions();
            if (questions.isEmpty()) {
                model.addAttribute("path", ENTRY);
                return "questionnaire/step";
            }
            return advance(questions, service.firstPending(questions, initializeSession(session), false));
        }
    }

    @GetMapping(ENTRY + "/steps/{number}")
    String step(@PathVariable int number, HttpSession session, Locale locale, Model model) {
        synchronized (WebUtils.getSessionMutex(session)) {
            var state = state(session);
            var questions = service.questions();
            var redirect = guard(questions, state, number);
            if (redirect != null) {
                return redirect;
            }
            var question = questions.get(number - 1);
            var form = state.answers.getOrDefault(question.key(),
                    blankForm(question));
            return renderStep(questions, state, number, locale, form, List.of(), model);
        }
    }

    @PostMapping(ENTRY + "/steps/{number}")
    String submit(@PathVariable int number, @ModelAttribute("submission") QuestionnaireForm form,
                  BindingResult binding, @RequestParam(defaultValue = "false") boolean skip,
                  HttpSession session, Locale locale, Model model) {
        synchronized (WebUtils.getSessionMutex(session)) {
            var state = state(session);
            var questions = service.questions();
            var redirect = state == null && number == 1 && !questions.isEmpty()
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
                return renderStep(questions, state, number, locale, form, errors, model);
            }
            service.saveAnswer(initializeSession(session), number, form);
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

    private String renderResults(HttpSession session, Locale locale, HttpServletRequest request, HttpServletResponse response, Model model,
                                 SelectionForm form, boolean invalid) {
        synchronized (WebUtils.getSessionMutex(session)) {
            var state = state(session);
            if (state == null) {
                return "redirect:" + ENTRY;
            }
            var questions = service.questions();
            if (questions.isEmpty()) {
                return "redirect:" + ENTRY;
            }
            int pending = service.firstPending(questions, state, true);
            if (pending <= questions.size()) {
                return advance(questions, pending);
            }
            if (state.opaqueId == null) {
                return advance(questions, 1);
            }

            service.lockJourney(state.opaqueId);
            var shortlist = service.shortlist(questions, state, locale);
            if (form != null && !shortlist.revision().equals(form.revision())) {
                if ("true".equals(request.getHeader("HX-Request"))) {
                    response.setHeader("HX-Redirect", request.getContextPath() + RESULTS);
                    return null;
                }
                return "redirect:" + RESULTS;
            }
            Integer partySize = form == null ? null : PartySize.parseNew(form.partySize());
            if (form != null && (invalid || partySize == null || !itinerary.update(state, shortlist, form, partySize))) {
                model.addAttribute("selectionError", true);
                boolean listed = shortlist.tours().stream().anyMatch(tour -> form.templateId() != null
                        && tour.templateId() == form.templateId());
                if (listed) {
                    model.addAttribute("errorTemplate", form.templateId());
                    if (partySize == null) {
                        model.addAttribute("partySizeError", true);
                        model.addAttribute("rawPartySize", form.partySize());
                    }
                } else if ("true".equals(request.getHeader("HX-Request"))) {
                    response.setHeader("HX-Retarget", "#questionnaire-content");
                    response.setHeader("HX-Reselect", "#questionnaire-content");
                }
            }
            var tours = shortlist.tours().stream().map(tour -> {
                var preview = itinerary.preview(state, shortlist, tour);
                var base = tour.indicativePrice().orElse(null);
                return new TourCard(tour.templateId(), tour.title(),
                        tour.reasons().stream().map(reason -> reason.label()).toList(),
                        base instanceof CatalogPricing.Price price ? price.amd() : null, preview);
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
        model.addAttribute("path", EDITOR);
        model.addAttribute("questions", service.editorQuestions());
        model.addAttribute("weights", service.editorWeights());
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
    String editQuestion(@PathVariable long id, HttpServletRequest request, Model model) {
        model.addAttribute("form", service.questionForm(id));
        return editorForm("question", id, request, model);
    }

    @PostMapping(QUESTIONS)
    String saveQuestion(@PathVariable long id,
                        @Valid @ModelAttribute("form") Question form, BindingResult binding,
                        HttpServletRequest request, HttpServletResponse response, Model model) {
        return saveEditorForm("question", id, binding, request, response, model,
                () -> service.saveQuestion(id, form));
    }

    @GetMapping(OPTIONS)
    String editOption(@PathVariable long questionId, @PathVariable long id, Locale locale,
                      HttpServletRequest request, Model model) {
        model.addAttribute("form", service.optionForm(questionId, id));
        model.addAttribute("regionQuestion", service.isRegionQuestion(questionId));
        tagFields(locale, model);
        return editorForm("option", id, request, model);
    }

    @PostMapping(OPTIONS)
    String saveOption(@PathVariable long questionId, @PathVariable long id,
                      @Valid @ModelAttribute("form") Option form, BindingResult binding, Locale locale,
                      HttpServletRequest request, HttpServletResponse response, Model model) {
        model.addAttribute("regionQuestion", service.isRegionQuestion(questionId));
        tagFields(locale, model);
        return saveEditorForm("option", id, binding, request, response, model,
                () -> service.saveOption(questionId, id, form));
    }

    @GetMapping(MAPPINGS)
    String editMapping(@PathVariable long questionId, @PathVariable long optionId, @PathVariable long id,
                       Locale locale, HttpServletRequest request, Model model) {
        model.addAttribute("form", service.mappingForm(questionId, optionId, id));
        tagFields(locale, model);
        return editorForm("mapping", id, request, model);
    }

    @PostMapping(MAPPINGS)
    String saveMapping(@PathVariable long questionId, @PathVariable long optionId, @PathVariable long id,
                       @Valid @ModelAttribute("form") Mapping form, BindingResult binding, Locale locale,
                       HttpServletRequest request, HttpServletResponse response, Model model) {
        tagFields(locale, model);
        return saveEditorForm("mapping", id, binding, request, response, model,
                () -> service.saveMapping(questionId, optionId, id, form));
    }

    @GetMapping(WEIGHTS)
    String editWeight(@PathVariable long id, HttpServletRequest request, Model model) {
        model.addAttribute("form", service.weightForm(id));
        return editorForm("weight", id, request, model);
    }

    @PostMapping(WEIGHTS)
    String saveWeight(@PathVariable long id,
                      @Valid @ModelAttribute("form") Weight form, BindingResult binding,
                      HttpServletRequest request, HttpServletResponse response, Model model) {
        return saveEditorForm("weight", id, binding, request, response, model,
                () -> service.saveWeight(id, form));
    }

    private void tagFields(Locale locale, Model model) {
        model.addAttribute("tags", service.editorTags());
        model.addAttribute("regions", service.editorRegions());
        model.addAttribute("countries", service.editorCountries());
        model.addAttribute("subregions", service.editorSubregions());
        model.addAttribute("language", TourLanguage.fromLocale(locale));
    }

    private String saveEditorForm(String kind, long id, BindingResult binding, HttpServletRequest request,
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
        return editorForm(kind, id, request, model);
    }

    private String editorForm(String kind, long id, HttpServletRequest request, Model model) {
        model.addAttribute("kind", kind);
        model.addAttribute("creating", id == 0);
        model.addAttribute("path", request.getRequestURI().substring(request.getContextPath().length()));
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
                              Locale locale, QuestionnaireForm form, List<String> errors, Model model) {
        addQuestionFields(questions.get(number - 1), locale, form, errors, model);
        model.addAttribute("number", number);
        model.addAttribute("total", questions.size());
        model.addAttribute("last", number == questions.size());
        model.addAttribute("path", ENTRY + "/steps/" + number);
        for (int index = number - 2; index >= 0; index--) {
            var answer = state.answers.get(questions.get(index).key());
            if (answer != null && (!answer.choices().isEmpty() || answer.isDateSelected())) {
                model.addAttribute("previous", index + 1);
                break;
            }
        }
        return "questionnaire/step";
    }

    private void addQuestionFields(QuestionnaireQuestion question, Locale locale, QuestionnaireForm form,
                                   List<String> errors, Model model) {
        model.addAttribute("question", question);
        model.addAttribute("language", TourLanguage.fromLocale(locale));
        model.addAttribute("dates", question.answerType() == QuestionnaireAnswerType.DATE_OR_MONTH);
        model.addAttribute("multiple", question.answerType() == QuestionnaireAnswerType.MULTIPLE_CHOICE);
        model.addAttribute("form", form);
        model.addAttribute("errors", errors);
    }

    record TourCard(long id, String title, List<String> reasons, Long baseAmd,
                    QuestionnaireItinerary.Preview preview) {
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
