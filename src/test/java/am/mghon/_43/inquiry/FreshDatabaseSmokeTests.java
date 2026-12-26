package am.mghon._43.inquiry;

import am.mghon._43.PostgresIntegrationTest;
import am.mghon._43.catalog.*;
import am.mghon._43.questionnaire.QuestionnaireJourneyRepository;
import am.mghon._43.questionnaire.QuestionnaireQuestion;
import am.mghon._43.questionnaire.QuestionnaireQuestionRepository;
import am.mghon._43.questionnaire.QuestionnaireScoringWeightRepository;
import am.mghon._43.staff.StaffAccountFixtures;
import am.mghon._43.staff.StaffAccountRepository;
import jakarta.servlet.http.Cookie;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.postgresql.PostgreSQLContainer;
import tools.jackson.databind.json.JsonMapper;

import java.time.YearMonth;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties = {
        "inquiry.retention.cron=-",
        "inquiry.notifications.scheduled=false",
        "inquiry.submission-secret=test-only-key-with-at-least-32-bytes",
        "inquiry.turnstile.site-key=test-site-key"
})
@AutoConfigureMockMvc
@PostgresIntegrationTest
class FreshDatabaseSmokeTests {
    @Container
    static final PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:17-alpine");
    private static final Cookie ENGLISH = new Cookie("language", "en");
    private static final String ENTRY = "/questionnaire";
    private static final String EDITOR = "/staff/editor/questionnaire";
    private static final String CONFIRMATION = "/callback/confirmation/";
    @Autowired
    MockMvc mvc;
    @Autowired
    RegionRepository regions;
    @Autowired
    CountryRepository countries;
    @Autowired
    TourTemplateRepository tours;
    @Autowired
    StaffAccountRepository accounts;
    @Autowired
    TagRepository tags;
    @Autowired
    QuestionnaireQuestionRepository questions;
    @Autowired
    QuestionnaireScoringWeightRepository weights;
    @Autowired
    QuestionnaireJourneyRepository journeys;
    @Autowired
    InquiryDetailsRepository inquiries;
    @Autowired
    JsonMapper json;
    @MockitoBean
    Turnstile turnstile;

    @DynamicPropertySource
    static void databaseProperties(DynamicPropertyRegistry properties) {
        properties.add("spring.datasource.url", postgres::getJdbcUrl);
        properties.add("spring.datasource.username", postgres::getUsername);
        properties.add("spring.datasource.password", postgres::getPassword);
    }

    private static String step(int number) {
        return ENTRY + "/steps/" + number;
    }

    private static MockHttpServletRequestBuilder editorPost(String path) {
        return post(path).with(user("editor")).with(csrf()).cookie(ENGLISH);
    }

    private static Document page(MvcResult result) throws Exception {
        return Jsoup.parse(result.getResponse().getContentAsString());
    }

    private static String formValue(Document page, String selector) {
        var input = page.selectFirst(selector);
        assertThat(input).as("form field %s", selector).isNotNull();
        return input.val();
    }

    private static MockHttpServletRequestBuilder rebuildQuestion(String path, String key, String category,
                                                                 String answerType, int number, boolean active,
                                                                 boolean required) {
        return editorPost(path).param("key", key).param("category", category).param("answerType", answerType)
                .param("order", Integer.toString(number * 10)).param("active", Boolean.toString(active))
                .param("required", Boolean.toString(required)).param("hy", "Հարց " + number)
                .param("en", "Question " + number).param("ru", "Вопрос " + number);
    }

    @Test
    void shouldAcceptCallbackAndCompleteAnEditorBuiltQuestionnaireFromTheBaseline() throws Exception {
        assertThat(regions.count()).isZero();
        assertThat(countries.count()).isZero();
        assertThat(tours.count()).isZero();
        assertQuestionnaireUnavailable();
        submitDirectCallback();

        accounts.save(StaffAccountFixtures.editor());
        String regionPath = "/staff/editor/destinations";
        mvc.perform(editorPost(regionPath + "/new").param("hy", "Կովկաս").param("en", "Caucasus")
                        .param("ru", "Кавказ").param("displayOrder", "1"))
                .andExpect(status().is3xxRedirection());
        var region = regions.findAll().getFirst();
        mvc.perform(editorPost(regionPath + "/" + region.publicId() + "/countries/new")
                        .param("hy", "Հայաստան").param("en", "Armenia")
                        .param("ru", "Армения").param("displayOrder", "1"))
                .andExpect(status().is3xxRedirection());
        var country = countries.findAll().getFirst();
        assertThat(country.names().en()).isEqualTo("Armenia");
        completeAsTraveler(buildAndReopenQuestionnaire(country.publicId().toString()));
    }

    private void submitDirectCallback() throws Exception {
        var form = page(mvc.perform(get("/callback").cookie(ENGLISH)).andExpect(status().isOk()).andReturn());
        var options = form.select("select[name=destination] option");
        assertThat(options.eachAttr("value")).containsExactly("", "discuss");
        assertThat(options.eachText()).last().isEqualTo("Destination to discuss");
        when(turnstile.verify("smoke-challenge")).thenReturn(true);

        var response = mvc.perform(post("/callback").cookie(ENGLISH).with(csrf())
                        .param("submissionKey", formValue(form, "input[name=submissionKey]"))
                        .param("destination", "discuss").param("travelerName", "Smoke Traveler")
                        .param("partySize", "2").param("preferredMonth", YearMonth.now().plusMonths(2).toString())
                        .param("contactMethod", "EMAIL").param("email", "smoke@example.com")
                        .param("consent", "true").param("cf-turnstile-response", "smoke-challenge"))
                .andExpect(status().isSeeOther()).andReturn().getResponse();
        String confirmation = Objects.requireNonNull(response.getRedirectedUrl());
        assertThat(confirmation).startsWith(CONFIRMATION);
        mvc.perform(get(confirmation).cookie(ENGLISH)).andExpect(status().isOk())
                .andExpect(content().string(containsString("Callback request received")));

        var detail = inquiries.findBySubmissionUuid(UUID.fromString(confirmation.substring(CONFIRMATION.length())))
                .orElseThrow().detail(json);
        assertThat(detail.schemaVersion()).isEqualTo(5);
        assertThat(detail.snapshot().destinationKey()).isEqualTo("discuss");
        assertThat(detail.snapshot().destination()).isEqualTo("Destination to discuss");
    }

    private void assertQuestionnaireUnavailable() throws Exception {
        mvc.perform(get(ENTRY).cookie(ENGLISH)).andExpect(status().isOk())
                .andExpect(content().string(containsString("The questionnaire is currently unavailable.")));
    }

    private void completeAsTraveler(List<String> questionKeys) throws Exception {
        var session = (MockHttpSession) mvc.perform(get(ENTRY).cookie(ENGLISH))
                .andExpect(redirectedUrl(step(1))).andReturn().getRequest().getSession(false);
        assertThat(session).isNotNull();
        var choices = List.of("editor-interest", "relaxed", "editor-budget", "editor-group", "armenia");

        for (int index = 0; index < questionKeys.size(); index++) {
            int number = index + 1;
            mvc.perform(get(step(number)).session(session).cookie(ENGLISH))
                    .andExpect(status().isOk()).andExpect(content().string(containsString("Question " + number)));
            var answer = post(step(number)).session(session).cookie(ENGLISH).with(csrf())
                    .param("questionKey", questionKeys.get(index));
            if (index < choices.size()) {
                mvc.perform(answer.param("choices", choices.get(index))).andExpect(redirectedUrl(step(number + 1)));
            } else {
                mvc.perform(answer.param("preferredMonth", YearMonth.now().plusMonths(2).toString()))
                        .andExpect(redirectedUrl(ENTRY + "/results"));
            }
        }

        mvc.perform(get(ENTRY + "/results").session(session).cookie(ENGLISH)).andExpect(status().isOk())
                .andExpect(content().string(containsString("Send my preferences to an agent")));
        assertThat(journeys.countByOutcome()).singleElement().satisfies(outcome -> {
            assertThat(outcome.getZeroMatch()).isTrue();
            assertThat(outcome.getTotal()).isEqualTo(1L);
        });
    }

    private String editorRevision(String path) throws Exception {
        return formValue(page(mvc.perform(get(path).with(user("editor")).cookie(ENGLISH))
                .andExpect(status().isOk()).andReturn()), "input[name=revision]");
    }

    private List<String> buildAndReopenQuestionnaire(String countryPublicId) throws Exception {
        assertThat(questions.count()).isZero();
        assertThat(weights.count()).isZero();
        assertThat(tags.findAll()).extracting(Tag::code).containsExactlyInAnyOrder("relaxed", "moderate", "active");

        var scoringCategories = List.of(TagCategory.INTEREST, TagCategory.PACE,
                TagCategory.BUDGET_BAND, TagCategory.GROUP_TYPE);
        var tagCodes = List.of("editor-interest", "relaxed", "editor-budget", "editor-group");
        for (int index : List.of(0, 2, 3)) {
            mvc.perform(editorPost("/staff/editor/tags/new")
                            .param("code", tagCodes.get(index)).param("category", scoringCategories.get(index).name())
                            .param("hy", "Պիտակ " + index).param("en", "Tag " + index).param("ru", "Тег " + index))
                    .andExpect(status().is3xxRedirection());
        }

        var questionKeys = List.of("editor-interests", "editor-pace", "editor-budget",
                "editor-group", "traveler-region", "editor-dates");
        var categories = List.of("INTEREST", "PACE", "BUDGET_BAND", "GROUP_TYPE", "REGION", "TRAVEL_DATES");
        var answerTypes = List.of("MULTIPLE_CHOICE", "SINGLE_CHOICE", "SINGLE_CHOICE",
                "SINGLE_CHOICE", "SINGLE_CHOICE", "DATE_OR_MONTH");
        for (int index = 0; index < questionKeys.size(); index++) {
            String key = questionKeys.get(index);
            String category = categories.get(index);
            String answerType = answerTypes.get(index);
            int number = index + 1;
            boolean choice = !"DATE_OR_MONTH".equals(answerType);
            mvc.perform(rebuildQuestion(EDITOR + "/questions/new", key, category,
                            answerType, number, false, choice))
                    .andExpect(redirectedUrl(EDITOR));
            String path = EDITOR + "/questions/" + questions.findByKey(key).orElseThrow().publicId();
            if (choice) {
                boolean geographic = "REGION".equals(category);
                var option = editorPost(path + "/options/new").param("key", geographic ? "armenia" : tagCodes.get(index))
                        .param("order", "10").param("active", "true")
                        .param("hy", "Տարբերակ").param("en", "Option").param("ru", "Вариант");
                if (geographic) {
                    option.param("target", "country:" + countryPublicId);
                }
                mvc.perform(option).andExpect(redirectedUrl(EDITOR));
            }
            if (index < tagCodes.size()) {
                var tag = tags.findByCodeIn(Set.of(tagCodes.get(index))).getFirst();
                var optionPublicId = questions.findByKey(key).orElseThrow().options().getFirst().publicId();
                mvc.perform(editorPost(path + "/options/" + optionPublicId + "/mappings/new")
                                .param("tagId", tag.publicId().toString()).param("weight", "1"))
                        .andExpect(redirectedUrl(EDITOR));
            }
            mvc.perform(rebuildQuestion(path, key, category, answerType, number, true, choice)
                            .param("revision", editorRevision(path)))
                    .andExpect(redirectedUrl(EDITOR));
        }
        for (var tag : tags.findByCodeIn(tagCodes)) {
            String path = EDITOR + "/weights/" + tag.publicId();
            mvc.perform(editorPost(path).param("weight", "2").param("revision", editorRevision(path)))
                    .andExpect(redirectedUrl(EDITOR));
        }
        assertQuestionnaireUnavailable();
        String reopenPath = EDITOR + "/reopen";
        var page = page(mvc.perform(get(EDITOR).with(user("editor")).cookie(ENGLISH))
                .andExpect(status().isOk()).andReturn());
        assertThat(page.text()).contains("Reopen questionnaire");
        String revision = formValue(page, "form[action='" + reopenPath + "'] input[name=revision]");
        mvc.perform(editorPost(reopenPath).param("revision", revision)).andExpect(redirectedUrl(EDITOR));

        var active = questions.findByActiveTrueOrderByDisplayOrderAscIdAsc();
        assertThat(active).extracting(QuestionnaireQuestion::key).containsExactlyElementsOf(questionKeys);
        assertThat(active.stream().flatMap(question -> question.activeOptions().stream())
                .flatMap(option -> option.mappings().stream()).map(mapping -> mapping.tagKey().key()))
                .containsExactlyElementsOf(tagCodes);
        assertThat(weights.findAll()).hasSize(4)
                .allSatisfy(weight -> assertThat(weight.weight()).isEqualByComparingTo("2"));
        assertThat(active.get(4).activeOptions()).singleElement()
                .satisfies(option -> assertThat(option.targetKey()).isEqualTo("country:" + countryPublicId));
        mvc.perform(get("/").cookie(ENGLISH))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Question 1")));
        return questionKeys;
    }
}
