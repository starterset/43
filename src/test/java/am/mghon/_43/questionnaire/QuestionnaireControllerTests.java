package am.mghon._43.questionnaire;

import am.mghon._43.catalog.*;
import am.mghon._43.questionnaire.QuestionnaireService.JourneyCounts;
import am.mghon._43.recommendation.RecommendationService;
import am.mghon._43.recommendation.TravelerProfile;
import am.mghon._43.staff.StaffAccountFixtures;
import am.mghon._43.staff.StaffAccountRepository;
import jakarta.persistence.EntityManager;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.annotation.Transactional;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.*;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties = {
        "inquiry.retention.cron=-",
        "inquiry.notifications.scheduled=false"
})
@AutoConfigureMockMvc
@Testcontainers
@Transactional
class QuestionnaireControllerTests {
    @Container
    static final PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:17-alpine");
    private static final String ENTRY = "/questionnaire";
    private static final String RESULTS = ENTRY + "/results";
    private static final Cookie ENGLISH = new Cookie("language", "en");
    @Autowired
    MockMvc mvc;
    @Autowired
    QuestionnaireService service;
    @Autowired
    QuestionnaireJourneyRepository journeys;
    @Autowired
    TourTemplateRepository templates;
    @Autowired
    TourTranslationRepository translations;
    @Autowired
    TagRepository tags;
    @Autowired
    SeasonalRateRepository rates;
    @Autowired
    StaffAccountRepository accounts;
    @Autowired
    QuestionnaireQuestionRepository questions;
    @Autowired
    RecommendationService recommendations;
    @Autowired
    EntityManager entities;

    @DynamicPropertySource
    static void databaseProperties(DynamicPropertyRegistry properties) {
        properties.add("spring.datasource.url", postgres::getJdbcUrl);
        properties.add("spring.datasource.username", postgres::getUsername);
        properties.add("spring.datasource.password", postgres::getPassword);
    }

    private static MockHttpServletRequestBuilder requiredChoice(String path) {
        return editorPost(path).param("key", "required-choice").param("category", "INTEREST")
                .param("answerType", "SINGLE_CHOICE").param("order", "99").param("required", "true")
                .param("hy", "HY").param("en", "EN").param("ru", "RU");
    }

    private static String editorQuestionPath(QuestionnaireQuestion question) {
        return "/staff/editor/questionnaire/questions/" + question.id();
    }

    private static MockHttpServletRequestBuilder editorPost(String path) {
        return post(path).with(user("editor")).with(csrf()).cookie(ENGLISH);
    }

    private static MockHttpServletRequestBuilder optionPost(String path) {
        return editorPost(path).param("key", "test-option").param("order", "42")
                .param("hy", "HY").param("en", "Test").param("ru", "RU");
    }

    private static QuestionnaireSession state(MockHttpSession session) {
        return (QuestionnaireSession) session.getAttribute(QuestionnaireSession.ATTRIBUTE);
    }

    private static MockHttpServletRequestBuilder answer(MockHttpSession session, int number, String question) {
        return post(step(number)).session(session).cookie(ENGLISH).with(csrf())
                .param("questionKey", "traveler-" + question);
    }

    private static String step(int number) {
        return ENTRY + "/steps/" + number;
    }

    @Test
    void shouldRenderAndSubmitEachStepWithoutJavaScriptAndDisplayPrivatePackagePricing() throws Exception {
        var tour = publish("Heritage day trip", "cultural-heritage", TourLanguage.EN);
        rates.save(new SeasonalRate(tour, LocalDate.of(2028, 5, 1), LocalDate.of(2028, 5, 31), 42000));
        publish("Second heritage trip", "cultural-heritage", TourLanguage.EN);

        mvc.perform(get("/").cookie(ENGLISH))
                .andExpect(content().string(containsString("href=\"/questionnaire\"")))
                .andExpect(content().string(containsString("Find my tour")));
        var session = enter();
        assertThat(state(session).opaqueId).isNull();
        mvc.perform(get(RESULTS).session(session)).andExpect(redirectedUrl(step(1)));
        assertThat(service.journeyCounts()).isEqualTo(new JourneyCounts(0, 0, 0));

        String[] questions = {"What do you enjoy", "What pace", "What budget", "Who are you traveling with",
                "Which region", "When would you like"};
        for (int number = 1; number <= questions.length; number++) {
            mvc.perform(get(step(number)).session(session).cookie(ENGLISH))
                    .andExpect(status().isOk())
                    .andExpect(content().string(containsString("Question " + number + " of 6")))
                    .andExpect(content().string(containsString(questions[number - 1])))
                    .andExpect(content().string(containsString("action=\"" + step(number) + "\"")))
                    .andExpect(content().string(containsString("name=\"_csrf\"")));
            submitDefault(session, number);
        }

        UUID id = state(session).opaqueId;
        assertThat(journeys.findByOpaqueId(id).orElseThrow().completedAt()).isNull();
        assertThat(service.journeyCounts()).isEqualTo(new JourneyCounts(1, 0, 0));
        mvc.perform(get(RESULTS).session(session).cookie(ENGLISH))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(content().string(containsString("Heritage day trip")))
                .andExpect(content().string(containsString("Cultural heritage")))
                .andExpect(content().string(containsString("42,000 AMD")))
                .andExpect(content().string(containsString("Request a quote")))
                .andExpect(content().string(not(containsString(id.toString()))));
        var completed = journeys.findByOpaqueId(id).orElseThrow();
        assertThat(completed.completedAt()).isNotNull();
        assertThat(completed.zeroMatch()).isFalse();
        mvc.perform(get(RESULTS).session(session).cookie(ENGLISH))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Heritage day trip")));
        assertThat(journeys.findByOpaqueId(id).orElseThrow().completedAt()).isEqualTo(completed.completedAt());
        assertThat(service.journeyCounts()).isEqualTo(new JourneyCounts(1, 1, 0));
        mvc.perform(get(RESULTS)).andExpect(redirectedUrl(ENTRY));
    }

    @Test
    void shouldKeepTheFirstCompletionWhenAnAnswerIsRevisedOrTheLanguageChanges() throws Exception {
        var heritage = publish("Heritage day trip", "cultural-heritage", TourLanguage.EN);
        publishTranslation(heritage, "Поездка к памятникам", TourLanguage.RU);
        publish("Nature day trip", "natural-landscapes", TourLanguage.EN);
        var session = enter();
        for (int number = 1; number <= 6; number++) {
            submitDefault(session, number);
        }
        mvc.perform(get(RESULTS).session(session).cookie(ENGLISH))
                .andExpect(content().string(containsString("Heritage day trip")))
                .andExpect(content().string(not(containsString("Nature day trip"))));
        var id = state(session).opaqueId;
        var first = journeys.findByOpaqueId(id).orElseThrow().completedAt();
        mvc.perform(get(RESULTS).session(session).param("lang", "ru"))
                .andExpect(content().string(containsString("Поездка к памятникам")));
        mvc.perform(get(step(2)).session(session).cookie(ENGLISH))
                .andExpect(content().string(containsString("href=\"" + step(1) + "\"")));
        mvc.perform(get(step(1)).session(session).cookie(ENGLISH))
                .andExpect(content().string(containsString("checked=\"checked\"")));
        mvc.perform(answer(session, 1, "interests").param("choices", "natural-landscapes")
                        .header("HX-Request", "true"))
                .andExpect(redirectedUrl(step(2)));
        mvc.perform(get(RESULTS).session(session).cookie(ENGLISH).header("HX-Request", "true"))
                .andExpect(content().string(containsString("Nature day trip")))
                .andExpect(content().string(not(containsString("Heritage day trip"))));
        mvc.perform(get(RESULTS).session(session).param("lang", "hy"))
                .andExpect(content().string(containsString("Ձեզ համապատասխան տուրեր")));
        assertThat(state(session).opaqueId).isEqualTo(id);
        var completed = journeys.findByOpaqueId(id).orElseThrow();
        assertThat(completed.completedAt()).isEqualTo(first);
        assertThat(completed.zeroMatch()).isFalse();
        assertThat(service.journeyCounts()).isEqualTo(new JourneyCounts(1, 1, 0));
    }

    @Test
    void shouldValidateRequiredAnswersChoicesAndDatesWithLocalizedErrors() throws Exception {
        var session = enter();
        mvc.perform(answer(session, 1, "interests").header("HX-Request", "true"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Please answer this question to continue.")));
        mvc.perform(answer(session, 1, "interests").with(request -> {
                    request.setCookies(new Cookie("language", "ru"));
                    return request;
                }))
                .andExpect(content().string(containsString("Ответьте на этот вопрос, чтобы продолжить.")));
        mvc.perform(answer(session, 1, "interests").param("choices", "fake"))
                .andExpect(content().string(containsString("Choose from the available options.")));
        assertThat(state(session).opaqueId).isNull();
        assertThat(service.journeyCounts()).isEqualTo(new JourneyCounts(0, 0, 0));

        submitDefault(session, 1);
        mvc.perform(get(RESULTS).session(session))
                .andExpect(redirectedUrl(step(4)));
        for (int number = 2; number <= 5; number++) {
            submitDefault(session, number);
        }
        mvc.perform(answer(session, 6, "dates").param("departureDate", "2028-02-30"))
                .andExpect(content().string(containsString("Enter a valid departure date or preferred month.")));
        mvc.perform(answer(session, 6, "dates").param("departureDate", "2028-02-29")
                        .param("preferredMonth", "2028-02"))
                .andExpect(content().string(containsString("Enter a valid departure date or preferred month.")));
    }

    @Test
    void shouldRefreshAnIneligibleStoredShortlistAndOfferTheDirectInquiry() throws Exception {
        var tour = publish("Heritage day trip", "cultural-heritage", TourLanguage.EN);
        var session = enter();
        for (int number = 1; number <= 6; number++) {
            submitDefault(session, number);
        }
        mvc.perform(get(RESULTS).session(session).cookie(ENGLISH))
                .andExpect(content().string(containsString("Heritage day trip")));
        translations.delete(translations.findByTemplateIdAndLanguage(tour.id(), TourLanguage.EN).orElseThrow());
        mvc.perform(get(RESULTS).session(session).cookie(ENGLISH))
                .andExpect(content().string(containsString("Revise answers")))
                .andExpect(content().string(containsString("Request a callback")))
                .andExpect(content().string(containsString("href=\"/callback\"")))
                .andExpect(content().string(not(containsString("Heritage day trip"))));
    }

    @Test
    void shouldRecordAnEmptyFirstResultAndAllowSkippingADate() throws Exception {
        var session = enter();
        for (int number = 1; number <= 5; number++) {
            submitDefault(session, number);
        }
        mvc.perform(answer(session, 6, "dates").param("skip", "true").param("departureDate", "2028-05-01"))
                .andExpect(redirectedUrl(RESULTS));
        mvc.perform(get(RESULTS).session(session).cookie(ENGLISH))
                .andExpect(content().string(containsString("Request a callback")));
        assertThat(state(session).shortlist.date()).isNull();
        var id = state(session).opaqueId;
        var first = journeys.findByOpaqueId(id).orElseThrow();
        assertThat(first.zeroMatch()).isTrue();
        mvc.perform(get(RESULTS).session(session).cookie(ENGLISH))
                .andExpect(content().string(containsString("Request a callback")));
        assertThat(service.journeyCounts()).isEqualTo(new JourneyCounts(1, 1, 1));

        publish("Nature day trip", "natural-landscapes", TourLanguage.EN);
        mvc.perform(answer(session, 1, "interests").param("choices", "natural-landscapes"))
                .andExpect(redirectedUrl(step(2)));
        mvc.perform(get(RESULTS).session(session).cookie(ENGLISH))
                .andExpect(content().string(containsString("Nature day trip")));
        var completed = journeys.findByOpaqueId(id).orElseThrow();
        assertThat(completed.completedAt()).isEqualTo(first.completedAt());
        assertThat(completed.zeroMatch()).isTrue();
        assertThat(service.journeyCounts()).isEqualTo(new JourneyCounts(1, 1, 1));
    }

    @Test
    void shouldUseOnlyTheDesignatedRegionAnswerAfterEachRevision(
            @Autowired QuestionnaireQuestionRepository questions) throws Exception {
        var extra = new QuestionnaireQuestion("traveler-extra", QuestionnaireQuestion.Category.INTEREST,
                QuestionnaireAnswerType.MULTIPLE_CHOICE, 70, true, false, "Extra", "Extra", "Extra");
        extra.addOption("excursion", 1, "Excursion", "Excursion", "Excursion")
                .addMapping(new QuestionnaireTagKey(TagCategory.REGION, "tavush-region"), BigDecimal.ONE);
        questions.saveAndFlush(extra);

        var session = enter();
        for (int number = 1; number <= 4; number++) {
            submitDefault(session, number);
        }
        mvc.perform(answer(session, 5, "region").param("choices", "lori-region"))
                .andExpect(redirectedUrl(step(6)));
        mvc.perform(answer(session, 7, "extra").param("choices", "excursion"))
                .andExpect(redirectedUrl(RESULTS));

        var filters = new ArrayList<Optional<String>>();
        for (var choice : List.of("lori-region", "no-preference", "tavush-region")) {
            mvc.perform(answer(session, 5, "region").param("choices", choice))
                    .andExpect(redirectedUrl(step(6)));
            mvc.perform(get(RESULTS).session(session)).andExpect(status().isOk());
            filters.add(state(session).shortlist.profile().requestedRegionKey());
        }
        assertThat(filters).containsExactly(Optional.of("lori-region"), Optional.empty(), Optional.of("tavush-region"));
    }

    @Test
    void shouldLocalizeTheCallbackLink() throws Exception {
        var session = enter();
        for (int number = 1; number <= 6; number++) {
            submitDefault(session, number);
        }
        for (var label : Map.of("hy", "Զանգի հայտ ուղարկել", "en", "Request a callback",
                "ru", "Заказать обратный звонок").entrySet()) {
            mvc.perform(get(RESULTS).session(session).param("lang", label.getKey()))
                    .andExpect(content().string(containsString("href=\"/callback\"")))
                    .andExpect(content().string(containsString(label.getValue())));
        }
    }

    @Test
    void shouldAllowQuestionnaireEditingOnlyForEditors() throws Exception {
        accounts.save(StaffAccountFixtures.editor());
        accounts.save(StaffAccountFixtures.editorAndAgent());
        accounts.save(StaffAccountFixtures.agent());
        String path = "/staff/editor/questionnaire";
        mvc.perform(get(path)).andExpect(status().is3xxRedirection());
        mvc.perform(post(path + "/questions/0").with(csrf())).andExpect(status().is3xxRedirection());
        mvc.perform(get(path).with(user("agent"))).andExpect(status().isForbidden());
        mvc.perform(post(path + "/questions/0").with(user("editor"))).andExpect(status().isForbidden());
        mvc.perform(post(path + "/questions/0").with(user("agent")).with(csrf())).andExpect(status().isForbidden());
        for (String login : List.of("editor", "both")) {
            mvc.perform(get(path).with(user(login))).andExpect(status().isOk());
            mvc.perform(post(path + "/questions/0").with(user(login)).with(csrf())
                            .param("key", "draft-" + login).param("category", "INTEREST")
                            .param("answerType", "SINGLE_CHOICE").param("order", "99")
                            .param("hy", "HY").param("en", "EN").param("ru", "RU"))
                    .andExpect(redirectedUrl(path));
        }
    }

    @Test
    void shouldValidateOptionsAndMappingsAndFlagMissingWeights() throws Exception {
        accounts.save(StaffAccountFixtures.editor());
        var interests = questions.findByKey("traveler-interests").orElseThrow();
        var region = questions.findByKey("traveler-region").orElseThrow();
        var lori = tags.findByCodeIn(Set.of("lori-region")).getFirst();
        var heritage = tags.findByCodeIn(Set.of("cultural-heritage")).getFirst();
        var unmapped = tags.save(new Tag("editor-fixture"));
        String options = editorQuestionPath(interests) + "/options";
        String mappings = options + "/" + interests.options().getFirst().id() + "/mappings";
        String regionOption = editorQuestionPath(region) + "/options/0";

        mvc.perform(editorPost(options + "/0").param("key", "test-option").param("order", "42")
                        .param("hy", " ").param("en", "Test").param("ru", "Test"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Complete this field with a valid value.")));
        mvc.perform(optionPost(regionOption).param("regionTagId", heritage.id().toString()))
                .andExpect(content().string(containsString("Only the designated single-choice region question")));
        mvc.perform(optionPost(regionOption))
                .andExpect(content().string(containsString("Each choice needs a region")));
        mvc.perform(optionPost(regionOption).param("regionTagId", lori.id().toString()))
                .andExpect(redirectedUrl("/staff/editor/questionnaire"));

        mvc.perform(editorPost(mappings + "/0").param("tagId", lori.id().toString()).param("weight", "1"))
                .andExpect(content().string(containsString("Only the designated single-choice region question")));
        mvc.perform(editorPost(mappings + "/0").param("tagId", "9999999"))
                .andExpect(content().string(containsString("Choose an existing tag.")));
        mvc.perform(editorPost(mappings + "/0").param("tagId", unmapped.id().toString()).param("weight", "-1"))
                .andExpect(content().string(containsString("Enter a weight of zero or more.")));
        mvc.perform(editorPost(mappings + "/0").param("tagId", unmapped.id().toString()).param("weight", "1e150000"))
                .andExpect(content().string(containsString("Use a weight within the supported decimal range.")));
        mvc.perform(editorPost(mappings + "/0").param("tagId", unmapped.id().toString()))
                .andExpect(redirectedUrl("/staff/editor/questionnaire"));
        entities.flush();
        entities.clear();
        mvc.perform(get("/staff/editor/questionnaire").with(user("editor")).cookie(ENGLISH))
                .andExpect(content().string(containsString("A mapping with no weight contributes zero")))
                .andExpect(content().string(containsString("No scoring weight is configured.")));

        var saved = questions.findByKey("traveler-interests").orElseThrow().options().getFirst().mappings().stream()
                .filter(mapping -> mapping.tagKey().key().equals(unmapped.code())).findFirst().orElseThrow();
        String mappingPath = mappings + "/" + saved.id();
        mvc.perform(editorPost(mappingPath).param("tagId", unmapped.id().toString())
                        .param("weight", "0.5").param("revision", editorRevision(mappingPath)))
                .andExpect(redirectedUrl("/staff/editor/questionnaire"));
        entities.flush();
        assertThat(saved.weight()).isEqualByComparingTo("0.5");
    }

    @Test
    void shouldKeepFirstWeightSaveAndRankSubsequentResultsWithTheNewWeight() throws Exception {
        accounts.save(StaffAccountFixtures.editor());
        var heritage = publish("Heritage day trip", "cultural-heritage", TourLanguage.EN);
        var nature = publish("Nature day trip", "natural-landscapes", TourLanguage.EN);
        var tag = tags.findByCodeIn(Set.of("natural-landscapes")).getFirst();
        var profile = new TravelerProfile(List.of(
                new TravelerProfile.AnswerMapping(new TravelerProfile.TagKey(TagCategory.INTEREST, "cultural-heritage"), BigDecimal.ONE),
                new TravelerProfile.AnswerMapping(new TravelerProfile.TagKey(TagCategory.INTEREST, tag.code()), BigDecimal.ONE)),
                Optional.empty());
        assertThat(recommendations.recommend(profile, Locale.ENGLISH, null, null))
                .extracting(RecommendationService.Recommendation::templateId).containsExactly(heritage.id(), nature.id());

        String path = "/staff/editor/questionnaire/weights/" + tag.id();
        String firstRevision = editorRevision(path);
        String secondRevision = editorRevision(path);
        mvc.perform(editorPost(path).param("weight", "2").param("revision", firstRevision))
                .andExpect(redirectedUrl("/staff/editor/questionnaire"));
        entities.flush();
        entities.clear();
        mvc.perform(editorPost(path).param("weight", "0.25").param("revision", secondRevision))
                .andExpect(status().isConflict())
                .andExpect(content().string(containsString("Reload the page before trying again.")))
                .andExpect(content().string(containsString("value=\"0.25\"")));
        assertThat(service.weightForm(tag.id()).weight()).isEqualByComparingTo("2");
        assertThat(recommendations.recommend(profile, Locale.ENGLISH, null, null))
                .extracting(RecommendationService.Recommendation::templateId).containsExactly(nature.id(), heritage.id());
    }

    @Test
    void shouldEditExistingQuestionAndOptionCopyWithoutChangingTheirKeys() throws Exception {
        accounts.save(StaffAccountFixtures.editor());
        var question = questions.findByKey("traveler-interests").orElseThrow();
        String path = editorQuestionPath(question);
        var option = question.options().getFirst();
        String optionPath = path + "/options/" + option.id();

        mvc.perform(editorPost(path).param("key", question.key()).param("category", "INTEREST")
                        .param("answerType", "MULTIPLE_CHOICE").param("order", "10").param("active", "true")
                        .param("required", "true").param("hy", "Նոր հարց").param("en", "New question")
                        .param("ru", "Новый вопрос").param("revision", editorRevision(path)).header("HX-Request", "true"))
                .andExpect(redirectedUrl("/staff/editor/questionnaire"));
        mvc.perform(editorPost(optionPath).param("key", option.key()).param("order", "10")
                        .param("hy", "Նոր տարբերակ").param("en", "New option").param("ru", "Новый вариант")
                        .param("revision", editorRevision(optionPath)))
                .andExpect(redirectedUrl("/staff/editor/questionnaire"));
        entities.flush();
        entities.clear();
        var saved = questions.findByKey(question.key()).orElseThrow();
        assertThat(saved.active()).isTrue();
        assertThat(saved.required()).isTrue();
        assertThat(saved.prompt(TourLanguage.HY)).isEqualTo("Նոր հարց");
        assertThat(saved.prompt(TourLanguage.EN)).isEqualTo("New question");
        assertThat(saved.prompt(TourLanguage.RU)).isEqualTo("Новый вопрос");
        assertThat(saved.options().getFirst().key()).isEqualTo(option.key());
        assertThat(saved.options().getFirst().label(TourLanguage.HY)).isEqualTo("Նոր տարբերակ");
        assertThat(saved.options().getFirst().label(TourLanguage.EN)).isEqualTo("New option");
        assertThat(saved.options().getFirst().label(TourLanguage.RU)).isEqualTo("Новый вариант");
    }

    @Test
    void shouldRequireOptionsBeforeActivatingARequiredChoiceQuestion() throws Exception {
        accounts.save(StaffAccountFixtures.editor());
        String newQuestion = "/staff/editor/questionnaire/questions/0";
        mvc.perform(requiredChoice(newQuestion).param("active", "true"))
                .andExpect(content().string(containsString("Add an answer option before activating")));
        assertThat(questions.findByKey("required-choice")).isEmpty();

        mvc.perform(requiredChoice(newQuestion)).andExpect(redirectedUrl("/staff/editor/questionnaire"));
        String path = editorQuestionPath(questions.findByKey("required-choice").orElseThrow());
        mvc.perform(requiredChoice(path).param("active", "true").param("revision", editorRevision(path)))
                .andExpect(content().string(containsString("Add an answer option before activating")));
        assertThat(questions.findByKey("required-choice").orElseThrow().active()).isFalse();

        mvc.perform(optionPost(path + "/options/0")).andExpect(redirectedUrl("/staff/editor/questionnaire"));
        mvc.perform(requiredChoice(path).param("active", "true").param("revision", editorRevision(path)))
                .andExpect(redirectedUrl("/staff/editor/questionnaire"));
        assertThat(questions.findByKey("required-choice").orElseThrow().active()).isTrue();
    }

    private String editorRevision(String path) throws Exception {
        var result = mvc.perform(get(path).with(user("editor")).cookie(ENGLISH))
                .andExpect(status().isOk()).andReturn();
        var revision = Pattern.compile("name=\"revision\"[^>]*value=\"([^\"]+)\"")
                .matcher(result.getResponse().getContentAsString());
        assertThat(revision.find()).isTrue();
        return revision.group(1);
    }

    private MockHttpSession enter() throws Exception {
        var result = mvc.perform(get(ENTRY)).andExpect(redirectedUrl(step(1))).andReturn();
        return (MockHttpSession) result.getRequest().getSession(false);
    }

    private void submitDefault(MockHttpSession session, int number) throws Exception {
        var request = switch (number) {
            case 1 -> answer(session, number, "interests").param("choices", "cultural-heritage");
            case 2 -> answer(session, number, "pace").param("skip", "true");
            case 3 -> answer(session, number, "budget");
            case 4 -> answer(session, number, "group").param("choices", "no-preference");
            case 5 -> answer(session, number, "region").param("choices", "no-preference");
            case 6 -> answer(session, number, "dates").param("preferredMonth", "2028-05");
            default -> throw new IllegalArgumentException("Unknown test step");
        };
        mvc.perform(request).andExpect(redirectedUrl(number == 6 ? RESULTS : step(number + 1)));
    }

    private TourTemplate publish(String title, String tag, TourLanguage language) {
        var template = templates.save(new TourTemplate(TourPace.RELAXED, Set.copyOf(tags.findByCodeIn(Set.of(tag))),
                Set.of(5)));
        publishTranslation(template, title, language);
        return template;
    }

    private void publishTranslation(TourTemplate template, String title, TourLanguage language) {
        translations.save(new TourTranslation(template, language, TranslationStatus.PUBLISHED,
                title, "Summary", "Travelers", "Experience", "Itinerary"));
    }
}
