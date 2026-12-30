package am.mghon._43.questionnaire;

import am.mghon._43.PostgresIntegrationTest;
import am.mghon._43.catalog.*;
import am.mghon._43.questionnaire.QuestionnaireService.JourneyCounts;
import am.mghon._43.recommendation.RecommendationService;
import am.mghon._43.recommendation.TravelerProfile;
import am.mghon._43.staff.StaffAccountFixtures;
import am.mghon._43.staff.StaffAccountRepository;
import jakarta.persistence.EntityManager;
import jakarta.servlet.http.Cookie;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Element;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.annotation.Transactional;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.postgresql.PostgreSQLContainer;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.*;
import java.util.regex.Pattern;

import static am.mghon._43.HtmlMatchers.hasElement;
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
        "inquiry.notifications.scheduled=false",
        "inquiry.submission-secret=test-only-key-with-at-least-32-bytes"
})
@AutoConfigureMockMvc
@PostgresIntegrationTest
@Import(QuestionnaireFixtureLoader.class)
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
    QuestionnaireFixtureLoader fixture;
    @Autowired
    QuestionnaireService service;
    @Autowired
    QuestionnaireJourneyRepository journeys;
    @Autowired
    TourTemplateRepository templates;
    @Autowired
    TourEditorService tourEditor;
    @Autowired
    TourLanguageEditionRepository translations;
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
    @Autowired
    TourOptionEditorService tourOptions;
    @Autowired
    RegionRepository regions;
    @Autowired
    CountryRepository countries;
    @Autowired
    SubregionRepository subregions;
    private Country defaultDestination;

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
        return "/staff/editor/questionnaire/questions/" + question.publicId();
    }

    private static MockHttpServletRequestBuilder editorPost(String path) {
        return post(path).with(user("editor")).with(csrf()).cookie(ENGLISH);
    }

    private static MockHttpServletRequestBuilder optionPost(String path) {
        return editorPost(path).param("key", "test-option").param("order", "42").param("active", "true")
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

    private static String packageCallbackLink(String html) {
        var link = Pattern.compile("href=\"(/callback\\?[^\"]*tourPublicId=[^\"]*)\"").matcher(html);
        assertThat(link.find()).isTrue();
        return link.group(1).replace("&amp;", "&");
    }

    @Test
    void shouldStartFromHomeAndResumeThroughCompletion() throws Exception {
        fixture.load();
        var session = loadHomeQuestion();
        assertThat(state(session)).isNull();
        assertThat(service.journeyCounts()).isEqualTo(new JourneyCounts(0, 0, 0));

        mvc.perform(post(step(1)).session(session).param("questionKey", "traveler-interests")
                        .param("choices", "cultural-heritage", "natural-landscapes"))
                .andExpect(status().isForbidden());
        mvc.perform(answer(session, 1, "interests").param("choices", "cultural-heritage", "natural-landscapes")
                        .param("definitionRevision", Long.toString(service.definition().revision())))
                .andExpect(redirectedUrl(step(2)));
        assertThat(state(session).answers.get("traveler-interests").choices())
                .containsExactly("cultural-heritage", "natural-landscapes");
        mvc.perform(answer(session, 1, "interests").param("choices", "cultural-heritage", "natural-landscapes"))
                .andExpect(redirectedUrl(step(2)));
        assertThat(service.journeyCounts()).isEqualTo(new JourneyCounts(1, 0, 0));

        mvc.perform(get("/").session(session).cookie(ENGLISH))
                .andExpect(hasElement("#tailor a[href=/questionnaire]"))
                .andExpect(content().string(containsString("href=\"/questionnaire\"")))
                .andExpect(content().string(containsString("Resume questionnaire")))
                .andExpect(content().string(not(containsString("action=\"" + step(1) + "\""))));
        mvc.perform(get(ENTRY).session(session)).andExpect(redirectedUrl(step(2)));

        for (int number = 2; number <= 6; number++) {
            submitDefault(session, number);
        }
        mvc.perform(get(ENTRY).session(session)).andExpect(redirectedUrl(RESULTS));
        mvc.perform(get(RESULTS).session(session)).andExpect(status().isOk());
        mvc.perform(get("/").session(session).cookie(ENGLISH))
                .andExpect(content().string(containsString("Resume questionnaire")))
                .andExpect(content().string(not(containsString("action=\"" + step(1) + "\""))));
        assertThat(service.journeyCounts()).isEqualTo(new JourneyCounts(1, 1, 1));
    }

    @Test
    void shouldRejectAnOutdatedHomeQuestionAfterReordering() throws Exception {
        fixture.load();
        var session = loadHomeQuestion();
        long renderedRevision = service.definition().revision();
        var pace = service.questions().stream().filter(question -> question.key().equals("traveler-pace"))
                .findFirst().orElseThrow();
        updateQuestion(pace, 0, true);

        mvc.perform(answer(session, 1, "interests").param("choices", "cultural-heritage")
                        .param("definitionRevision", Long.toString(renderedRevision)))
                .andExpect(status().isOk())
                .andExpect(view().name("questionnaire/step"))
                .andExpect(content().string(containsString("This question has changed. Please answer it again.")))
                .andExpect(content().string(containsString("value=\"traveler-pace\"")));
        mvc.perform(get("/").session(session).cookie(ENGLISH))
                .andExpect(content().string(containsString("value=\"traveler-pace\"")))
                .andExpect(content().string(containsString("type=\"radio\"")));
        assertThat(service.journeyCounts()).isEqualTo(new JourneyCounts(0, 0, 0));
    }

    @Test
    void shouldKeepTheHomeCatalogAndFiltersFreeOfQuestionnaireStarts() throws Exception {
        fixture.load();
        var session = loadHomeQuestion();
        mvc.perform(get("/").session(session).cookie(ENGLISH).param("interest", "stale"))
                .andExpect(status().isOk())
                .andExpect(hasElement("#tours a[href='/#tours']:containsOwn(Reset filters)"))
                .andExpect(hasElement("#tours a[href=/questionnaire]"));
        feature(publish("Cultural tour", "cultural-heritage", TourLanguage.EN));
        mvc.perform(get("/").session(session).cookie(ENGLISH).param("interest", "cultural-heritage"))
                .andExpect(status().isOk())
                .andExpect(hasElement("#tours [aria-current=true][href='/?interest=cultural-heritage#tours']"))
                .andExpect(hasElement("#tours article h3:containsOwn(Cultural tour)"));
        assertThat(state(session)).isNull();
        assertThat(service.journeyCounts()).isEqualTo(new JourneyCounts(0, 0, 0));
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void shouldValidateAndAdvanceFromHomeWithOrWithoutHtmx(boolean htmx) throws Exception {
        fixture.load();
        var session = loadHomeQuestion();
        String revision = Long.toString(service.definition().revision());
        var invalid = answer(session, 1, "interests").param("definitionRevision", revision);
        var valid = answer(session, 1, "interests").param("definitionRevision", revision)
                .param("choices", "cultural-heritage");
        var next = get(step(2)).session(session).cookie(ENGLISH);
        if (htmx) {
            invalid.header("HX-Request", "true");
            valid.header("HX-Request", "true");
            next.header("HX-Request", "true");
        }
        mvc.perform(invalid)
                .andExpect(status().isOk())
                .andExpect(view().name("questionnaire/step"))
                .andExpect(hasElement("#questionnaire-content .questionnaire-panel progress[value=1][max=6]"))
                .andExpect(hasElement("#questionnaire-errors[role=alert][tabindex='-1']"))
                .andExpect(hasElement("#questionnaire-errors a[href='#questionnaire-choice-0']"))
                .andExpect(hasElement("input[aria-invalid=true][aria-describedby=questionnaire-errors]"))
                .andExpect(hasElement("#language-switch a[hreflang=ru][href='" + step(1) + "?lang=ru']"))
                .andExpect(content().string(containsString("Please answer this question to continue.")));
        assertThat(state(session)).isNull();
        assertThat(service.journeyCounts()).isEqualTo(new JourneyCounts(0, 0, 0));

        mvc.perform(valid).andExpect(redirectedUrl(step(2)));
        mvc.perform(next)
                .andExpect(status().isOk())
                .andExpect(hasElement("#questionnaire-content .questionnaire-panel progress[value=2][max=6]"))
                .andExpect(hasElement("legend[data-questionnaire-focus][tabindex='-1']"))
                .andExpect(hasElement("#language-switch a[hreflang=ru][href='" + step(2) + "?lang=ru']"));
        assertThat(service.journeyCounts()).isEqualTo(new JourneyCounts(1, 0, 0));
    }

    @Test
    void shouldKeepHomeAlternativesAvailableOnTheEmptyBaseline() throws Exception {
        var session = new MockHttpSession();

        mvc.perform(get("/").session(session).cookie(ENGLISH))
                .andExpect(status().isOk())
                .andExpect(hasElement("#tailor a[href=/callback]"))
                .andExpect(hasElement("#tailor a[href=/tours]"))
                .andExpect(hasElement(".landing-hero a[href='#tours'] span:containsOwn(Browse Signature Tours)"))
                .andExpect(content().string(containsString("The questionnaire is currently unavailable.")))
                .andExpect(content().string(not(containsString("action=\"" + step(1) + "\""))))
                .andExpect(content().string(containsString("href=\"/tours\"")))
                .andExpect(content().string(containsString("Browse destinations")))
                .andExpect(content().string(containsString("href=\"/callback\"")))
                .andExpect(content().string(containsString("Request a callback")));
        mvc.perform(get(ENTRY).session(session).cookie(ENGLISH))
                .andExpect(status().isOk())
                .andExpect(hasElement("#questionnaire-content .questionnaire-panel a[href=/tours]"))
                .andExpect(hasElement("#questionnaire-content .questionnaire-panel a[href=/callback]"))
                .andExpect(content().string(not(containsString("id=\"questionnaire-progress\""))));
        mvc.perform(answer(session, 1, "interests").param("choices", "cultural-heritage"))
                .andExpect(redirectedUrl(ENTRY));
        assertThat(service.journeyCounts()).isEqualTo(new JourneyCounts(0, 0, 0));
    }

    private int responseBytes(String path) throws Exception {
        return mvc.perform(get(path)).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsByteArray().length;
    }

    private MockHttpSession loadHomeQuestion() throws Exception {
        var result = mvc.perform(get("/").cookie(ENGLISH))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(hasElement("#tailor form[method=post][action='/questionnaire/steps/1'][hx-indicator='#matcher-pending']"))
                .andExpect(hasElement("#tailor form input[name=_csrf][type=hidden]"))
                .andExpect(hasElement("#tailor form input[name=definitionRevision][value="
                        + service.definition().revision() + "]"))
                .andExpect(hasElement("#matcher-pending.htmx-indicator[role=status]"))
                .andExpect(hasElement("#tailor.questionnaire-panel progress[value=1][max=6]"))
                .andExpect(hasElement("#tailor .questionnaire-choices input[name=choices]"))
                .andExpect(hasElement("#tailor .questionnaire-continue:containsOwn(Continue)"))
                .andExpect(hasElement(".landing-hero h1 em:containsOwn(43 miles)"))
                .andExpect(hasElement(".landing-hero a[href='#tailor']"))
                .andExpect(content().string(containsString("action=\"" + step(1) + "\"")))
                .andExpect(content().string(containsString("name=\"_csrf\"")))
                .andExpect(content().string(containsString("value=\"traveler-interests\"")))
                .andExpect(content().string(containsString("type=\"checkbox\"")))
                .andExpect(content().string(containsString("Find my tour")))
                .andReturn();
        return (MockHttpSession) result.getRequest().getSession(false);
    }

    @Test
    void shouldRenderTheProcessAndOmitUnverifiedContent() throws Exception {
        var result = mvc.perform(get("/").cookie(ENGLISH))
                .andExpect(status().isOk())
                .andExpect(model().attributeExists("publishedPageKeys"))
                .andExpect(model().attribute("stories", List.of()))
                .andReturn();
        var page = Jsoup.parse(result.getResponse().getContentAsString());
        assertThat(page.select("#process ol > li")).hasSize(3);
        assertThat(page.select("#reviews, a[href='#reviews'], a[href='/#reviews'], #hero-metrics")).isEmpty();
        assertThat(service.journeyCounts()).isEqualTo(new JourneyCounts(0, 0, 0));
    }

    private void updateQuestion(QuestionnaireQuestion question, int order, boolean active) {
        question.update(question.category(), question.answerType(), order, active, question.required(),
                question.prompt(TourLanguage.HY), question.prompt(TourLanguage.EN), question.prompt(TourLanguage.RU));
    }

    @Test
    void shouldServeHomeWithinTheFirstPartyTransferBudget() throws Exception {
        fixture.load();
        int heroBytes = responseBytes("/assets/home-landscape.webp");
        int assetBytes = heroBytes + responseBytes("/assets/tailwind.css") + responseBytes("/assets/htmx.min.js")
                + responseBytes("/assets/43.webp") + responseBytes("/assets/site-header.js")
                + responseBytes("/assets/plus-jakarta-sans-latin-wght-normal.woff2")
                + responseBytes("/assets/flag-hy.png") + responseBytes("/assets/flag-en.png")
                + responseBytes("/assets/flag-ru.png");
        assertThat(heroBytes).isBetween(1, 200_000);

        assertHomeTransferBudget(assetBytes, 0);
        var region = regions.save(new Region("budget-region",
                new DestinationNames("Շրջան", "Region", "Регион"), 1, null));
        var cover = new DestinationCover(new byte[]{1}, "image/jpeg", 480, 320);
        var covered = countries.save(new Country(region, "budget-country",
                new DestinationNames("Երկիր", "Country", "Страна"), 1, cover));
        for (int index = 0; index < 6; index++) {
            var tour = publish("Tour " + index, "cultural-heritage", TourLanguage.EN);
            feature(tour);
            publishLanguageEdition(tour, "Շրջագայություն " + index, TourLanguage.HY);
            publishLanguageEdition(tour, "Тур " + index, TourLanguage.RU);
            if (index % 2 == 0) {
                tour.assignCountries(Set.of(covered));
            }
        }
        assertHomeTransferBudget(assetBytes, 6);
    }

    private void assertHomeTransferBudget(int assetBytes, int tourCount) throws Exception {
        for (String lang : List.of("hy", "en", "ru")) {
            var home = mvc.perform(get("/").param("lang", lang))
                    .andExpect(status().isOk())
                    .andExpect(content().string(containsString("src=\"/assets/home-landscape.webp\"")))
                    .andExpect(content().string(containsString("height=\"540\"")))
                    .andExpect(content().string(containsString("width=\"960\"")))
                    .andExpect(content().string(containsString("43")))
                    .andReturn().getResponse();
            var page = Jsoup.parse(home.getContentAsString());
            assertThat(page.select("#tours article")).hasSize(tourCount);
            assertThat(page.select("#tours img[loading=lazy]")).isEmpty();
            int localeFontBytes = switch (lang) {
                case "hy" -> responseBytes("/assets/noto-sans-armenian.woff2")
                        + responseBytes("/assets/noto-serif-armenian-armenian-400-normal.woff2");
                case "ru" -> responseBytes("/assets/noto-sans-cyrillic-wght-normal.woff2")
                        + responseBytes("/assets/noto-serif-cyrillic-400-normal.woff2")
                        + responseBytes("/assets/noto-serif-cyrillic-400-italic.woff2");
                default -> 0;
            };
            int totalBytes = assetBytes + localeFontBytes + home.getContentAsByteArray().length
                    + responseBytes("/assets/instrument-serif-latin-400-normal.woff2")
                    + responseBytes("/assets/instrument-serif-latin-400-italic.woff2");
            assertThat(totalBytes).as("Uncompressed initial home response bodies (%s)", lang)
                    .isLessThanOrEqualTo(2_750_000);
        }
    }

    @Test
    void shouldRenderAFocusableHeadingForQuestionnaireSwapsInEveryLanguage() throws Exception {
        fixture.load();
        var session = completeQuestionnaire();
        for (String lang : List.of("hy", "en", "ru")) {
            for (String path : List.of(step(2), RESULTS)) {
                var response = mvc.perform(get(path).session(session).param("lang", lang)
                                .header("HX-Request", "true"))
                        .andExpect(status().isOk())
                        .andReturn().getResponse();
                assertThat(response.getContentAsString())
                        .contains("<html lang=\"" + lang + "\"")
                        .contains("this.querySelector('[data-questionnaire-focus]')")
                        .containsPattern("<h1\\b[^>]*\\btabindex=\"-1\"[^>]*>");
            }
        }
    }

    @Test
    void shouldRenderOnlyTheFirstThreeRankedMatchesInPrivateResults() throws Exception {
        fixture.load();
        publish("First heritage match", "cultural-heritage", TourLanguage.EN);
        publish("Second heritage match", "cultural-heritage", TourLanguage.EN);
        publish("Third heritage match", "cultural-heritage", TourLanguage.EN);
        publish("Fourth heritage match", "cultural-heritage", TourLanguage.EN);
        var session = completeQuestionnaire();

        mvc.perform(get(RESULTS).session(session).cookie(ENGLISH))
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(result -> assertThat(result.getResponse().getContentAsString())
                        .containsSubsequence("First heritage match", "Second heritage match", "Third heritage match")
                        .doesNotContain("Fourth heritage match", state(session).opaqueId.toString()))
                .andExpect(result -> {
                    var page = Jsoup.parse(result.getResponse().getContentAsString());
                    var cards = page.select("#questionnaire-content ol > li.design-card");
                    assertThat(cards).hasSize(3);
                    assertThat(cards.select(".overflow-hidden > span").eachText())
                            .containsExactly("43 Travel", "43 Travel", "43 Travel");
                    assertThat(cards.select("form[method=post] button[type=submit]")).hasSize(3);
                    assertThat(cards.select("[aria-live=polite] a.button-ember[href*='selectionRevision=']"))
                            .hasSize(3);
                });
    }

    private String estimatePanel(String html, long templateId) {
        String publicId = tourPublicId(templateId);
        var panel = Pattern.compile("(?s)<section[^>]*id=\"itinerary-preview-" + publicId
                + "\"[^>]*>.*?</section>").matcher(html);
        assertThat(panel.find()).isTrue();
        return panel.group();
    }

    private MockHttpServletRequestBuilder selectItinerary(MockHttpSession session, long templateId) {
        return selectItinerary(session, templateId, "4");
    }

    private MockHttpServletRequestBuilder selectItinerary(MockHttpSession session, long templateId, String count) {
        return selectItinerary(session, tourPublicId(templateId), count);
    }

    private MockHttpServletRequestBuilder selectItinerary(MockHttpSession session, String publicId, String count) {
        return post(RESULTS).session(session).cookie(ENGLISH).with(csrf())
                .param("revision", state(session).shortlist.revision().toString())
                .param("tourPublicId", publicId).param("partySize", count);
    }

    private String tourPublicId(long templateId) {
        return templates.findById(templateId).orElseThrow().publicId().toString();
    }

    @Test
    void shouldRenderAndSubmitEachStepWithoutJavaScriptAndDisplayPrivatePackagePricing() throws Exception {
        fixture.load();
        var tour = publish("Heritage day trip", "cultural-heritage", TourLanguage.EN);
        rates.save(new SeasonalRate(tour, LocalDate.of(2028, 5, 1), LocalDate.of(2028, 5, 31), 42000));
        publish("Second heritage trip", "cultural-heritage", TourLanguage.EN);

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
                    .andExpect(content().string(containsString("id=\"questionnaire-progress\"")))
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
                .andExpect(content().string(containsString("42,000 AMD for the whole package, based on the selected month.")))
                .andExpect(content().string(containsString("Estimated total for the whole party: 42,000 AMD")))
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

    @ParameterizedTest
    @ValueSource(strings = {"1", "999", "0001"})
    void shouldAcceptValidTravelerCountsForItineraryPreviews(String raw) throws Exception {
        fixture.load();
        var tour = publish("Heritage trip", "cultural-heritage", TourLanguage.EN);
        var session = completeQuestionnaire();

        mvc.perform(selectItinerary(session, tour.id(), raw))
                .andExpect(status().isOk());
        assertThat(state(session).selections.get(tour.id()).partySize()).isEqualTo(Integer.parseInt(raw));
    }

    @Test
    void shouldRejectNumericTourDatabaseReferencesOnResultSelection() throws Exception {
        fixture.load();
        var tour = publish("Heritage trip", "cultural-heritage", TourLanguage.EN);
        var session = completeQuestionnaire();

        String results = mvc.perform(get(RESULTS).session(session).cookie(ENGLISH))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        var page = Jsoup.parse(results);
        assertThat(page.select("h2 a[href='/tours/" + tour.publicId() + "']")).hasSize(1);
        assertThat(page.select("form input[name=tourPublicId][value='" + tour.publicId() + "']")).hasSize(1);
        assertThat(page.select("form input[name=templateId], form input[name=tourTemplateId]")).isEmpty();

        var revision = page.expectFirst("form input[name=revision]").val();
        var numericId = tour.id().toString();
        for (var references : List.of(new String[]{numericId}, new String[]{tour.publicId().toString(), numericId})) {
            mvc.perform(post(RESULTS).session(session).cookie(ENGLISH).with(csrf()).header("HX-Request", "true")
                            .param("revision", revision).param("tourPublicId", references).param("partySize", "4"))
                    .andExpect(status().isOk())
                    .andExpect(header().string("HX-Retarget", "#questionnaire-content"))
                    .andExpect(header().string("HX-Reselect", "#questionnaire-content"))
                    .andExpect(hasElement("#questionnaire-content [role=alert]"))
                    .andExpect(hasElement("input[name=tourPublicId][value='" + tour.publicId() + "']"))
                    .andExpect(hasElement("input[name=partySize][value=1]"));
        }

        mvc.perform(post(RESULTS).session(session).cookie(ENGLISH).with(csrf())
                        .param("revision", state(session).shortlist.revision().toString())
                        .param("templateId", Long.toString(tour.id())).param("partySize", "4"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("id=\"questionnaire-content\"")));
        assertThat(state(session).selections).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(strings = {"1000", "", "0", "-1", "1.5", "many", "1e2", "2147483648", "١", "+1", " 1", "0x1"})
    void shouldRejectInvalidTravelerCountsWithoutChangingThePreview(String raw) throws Exception {
        fixture.load();
        var tour = publish("Heritage trip", "cultural-heritage", TourLanguage.EN);
        var session = completeQuestionnaire();
        var selections = Map.copyOf(state(session).selections);

        for (String htmx : List.of("false", "true")) {
            mvc.perform(selectItinerary(session, tour.id(), raw).header("HX-Request", htmx))
                    .andExpect(status().isOk())
                    .andExpect(content().string(containsString("aria-describedby=\"party-size-error-"
                            + tourPublicId(tour.id()) + "\"")))
                    .andExpect(content().string(containsString("value=\"" + raw + "\"")))
                    .andExpect(content().string(containsString("type=\"text\"")));
        }
        assertThat(state(session).selections).isEqualTo(selections);
    }

    private static MockHttpServletRequestBuilder previewRequest(Element form, boolean enhanced) {
        var path = enhanced ? form.attr("hx-post") : form.attr("action").split("#", 2)[0];
        var request = post(path).cookie(ENGLISH)
                .param("revision", form.expectFirst("[name=revision]").val())
                .param("tourPublicId", form.expectFirst("[name=tourPublicId]").val())
                .param("partySize", "4");
        return enhanced ? request.header("HX-Request", "true") : request;
    }

    private static MockHttpServletRequestBuilder customize(MockHttpSession session, Element form, boolean enhanced) {
        return previewRequest(form, enhanced).session(session)
                .param("_csrf", form.expectFirst("[name=_csrf]").val())
                .param("optionKeys", form.expectFirst("select[name=optionKeys] option[value=village]").val(),
                        form.expectFirst("input[name=optionKeys][value=lake]").val());
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void shouldPreviewSubstitutionsAndExtrasAndRestoreTheEstimateWithoutJavaScript(boolean enhanced) throws Exception {
        fixture.load();
        var tour = publish("Heritage trip", "cultural-heritage", TourLanguage.EN);
        rates.save(new SeasonalRate(tour, LocalDate.of(2028, 5, 1), LocalDate.of(2028, 5, 31), 100_000));
        tourOptions.create(tour.id(), "village", new TourOption.Values(TourOption.Kind.SUBSTITUTION,
                "forest-trail", "Գյուղ", "Village walk", "Прогулка по деревне", -15_000));
        long lakeId = tourOptions.create(tour.id(), "lake", new TourOption.Values(TourOption.Kind.EXTRA,
                null, "Լիճ", "Lake excursion", "Поездка на озеро", 7_002));
        var session = completeQuestionnaire();

        var results = mvc.perform(get(RESULTS).session(session).cookie(ENGLISH))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("hx-post=\"/questionnaire/results\"")))
                .andExpect(hasElement("input[name=partySize][inputmode=numeric][min=1][max=999][step=1]"))
                .andExpect(content().string(containsString("hx-history=\"false\"")))
                .andExpect(content().string(containsString("aria-live=\"polite\"")))
                .andExpect(content().string(containsString("Update estimate")))
                .andExpect(content().string(containsString("action=\"/questionnaire/results#itinerary-preview-"
                        + tourPublicId(tour.id()) + "\"")))
                .andExpect(content().string(not(containsString("hx-trigger=\"change"))))
                .andExpect(content().string(containsString("data-preview-focus")))
                .andExpect(content().string(containsString("aria-atomic=\"true\"")))
                .andExpect(content().string(containsString("name=\"_csrf\"")))
                .andReturn().getResponse().getContentAsString();

        var form = Jsoup.parse(results).expectFirst("#itinerary-editor-" + tour.publicId() + " form");
        var preview = mvc.perform(customize(session, form, enhanced))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(content().string(containsString("Day 1: Village walk")))
                .andExpect(content().string(containsString("Add Lake excursion")))
                .andExpect(content().string(containsString("Estimated total for the whole party: 92,002 AMD")))
                .andExpect(content().string(containsString("Estimated price per person: 23,001 AMD")))
                .andExpect(content().string(not(containsString(state(session).opaqueId.toString()))))
                .andReturn().getResponse().getContentAsString();
        var editor = Jsoup.parse(preview).expectFirst(form.attr("hx-select"));
        assertThat(editor.select("option[selected], input[checked]").eachAttr("value")).containsExactly("village", "lake");
        assertThat(editor.expectFirst("[name=tourPublicId]").val()).isEqualTo(tour.publicId().toString());
        mvc.perform(selectItinerary(session, tour.id(), "9").header("HX-Request", "true")
                        .param("optionKeys", Long.toString(lakeId)))
                .andExpect(hasElement(form.attr("hx-select") + " [role=alert]"))
                .andExpect(hasElement(form.attr("hx-select") + " input[name=partySize][value=4]"))
                .andExpect(content().string(containsString("92,002 AMD")))
                .andExpect(content().string(containsString("23,001 AMD")));

        var repeated = mvc.perform(customize(session, editor.expectFirst("form"), !enhanced))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andReturn().getResponse().getContentAsString();
        assertThat(estimatePanel(preview, tour.id())).isEqualTo(estimatePanel(repeated, tour.id()));
        assertThat(estimatePanel(repeated, tour.id()))
                .contains("23,001 AMD based on 4 travelers", "The party estimate includes the package base");

        var restored = mvc.perform(selectItinerary(session, tour.id()).param("optionKeys", "", "lake"))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(content().string(not(containsString("Day 1: Village walk"))))
                .andExpect(content().string(containsString("107,002 AMD")))
                .andExpect(content().string(containsString("26,751 AMD"))).andReturn();
        mvc.perform(get(packageCallbackLink(restored.getResponse().getContentAsString())).session(session).cookie(ENGLISH))
                .andExpect(status().isOk())
                .andExpect(result -> assertThat(result.getResponse().getContentAsString())
                        .containsPattern("value=\"lake\"\\s+type=\"checkbox\" checked=\"checked\""));

        mvc.perform(selectItinerary(session, tour.id()).param("optionKeys", ""))
                .andExpect(status().isOk())
                .andExpect(content().string(not(containsString("Add Lake excursion"))))
                .andExpect(content().string(containsString("100,000 AMD")))
                .andExpect(content().string(containsString("25,000 AMD")));
    }

    @Test
    void shouldKeepOneMatchAndItsOptionsWithoutDisplayingPricesUntilDatesAreChosen() throws Exception {
        fixture.load();
        var tour = publish("Only heritage match", "cultural-heritage", TourLanguage.EN);
        rates.save(new SeasonalRate(tour, LocalDate.of(2028, 5, 1), LocalDate.of(2028, 5, 31), 42_000));
        tourOptions.create(tour.id(), "lake", new TourOption.Values(TourOption.Kind.EXTRA,
                null, "Լիճ", "Lake excursion", "Поездка на озеро", 7_002));
        var session = completeQuestionnaire();
        mvc.perform(answer(session, 6, "dates").param("skip", "true")).andExpect(redirectedUrl(RESULTS));

        mvc.perform(get(RESULTS).session(session).cookie(ENGLISH))
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(result -> assertThat(result.getResponse().getContentAsString())
                        .contains("Only heritage match", "href=\"/tours/" + tour.publicId() + "\"",
                                "Lake excursion", "Request a quote", "hx-history=\"false\"")
                        .doesNotContain(" AMD", state(session).opaqueId.toString()));

        mvc.perform(answer(session, 6, "dates").param("preferredMonth", "2028-05"))
                .andExpect(redirectedUrl(RESULTS));
        mvc.perform(get(RESULTS).session(session).cookie(ENGLISH))
                .andExpect(content().string(containsString("42,000 AMD for the whole package, based on the selected month.")));
    }

    @Test
    void shouldRejectOptionsFromAnotherTemplateWithoutChangingTheEstimate() throws Exception {
        fixture.load();
        var tour = publish("Heritage trip", "cultural-heritage", TourLanguage.EN);
        var otherTour = publish("Other heritage trip", "cultural-heritage", TourLanguage.EN);
        rates.save(new SeasonalRate(tour, LocalDate.of(2028, 5, 1), LocalDate.of(2028, 5, 31), 100_000));
        tourOptions.create(otherTour.id(), "lake", new TourOption.Values(TourOption.Kind.EXTRA,
                null, "Լիճ", "Lake excursion", "Поездка на озеро", 7_002));
        var session = completeQuestionnaire();

        mvc.perform(selectItinerary(session, tour.id()).param("optionKeys", "lake"))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(content().string(containsString("The estimate could not be updated")))
                .andExpect(content().string(containsString("100,000 AMD")))
                .andExpect(content().string(not(containsString("Add Lake excursion"))));
    }

    @Test
    void shouldRecoverOutsideTheItineraryFragmentWhenTheSessionHasExpired() throws Exception {
        fixture.load();
        var tour = publish("Heritage trip", "cultural-heritage", TourLanguage.EN);
        var page = Jsoup.parse(mvc.perform(get(RESULTS).session(completeQuestionnaire()).cookie(ENGLISH))
                .andReturn().getResponse().getContentAsString());
        var form = page.expectFirst("form[hx-post]");
        assertThat(form.attr("hx-select")).isEqualTo("#itinerary-editor-" + tour.publicId());

        String token = form.expectFirst("[name=_csrf]").val();
        mvc.perform(previewRequest(form, false)).andExpect(status().isForbidden());
        mvc.perform(previewRequest(form, false).param("_csrf", token))
                .andExpect(redirectedUrl(ENTRY));
        mvc.perform(previewRequest(form, true).param("_csrf", token))
                .andExpect(status().isForbidden())
                .andExpect(header().string("HX-Redirect", ENTRY));

        // A second tab can establish a new session with a different expected token.
        var replacement = new MockHttpSession();
        mvc.perform(get("/").session(replacement)).andExpect(hasElement("input[name=_csrf]"));
        mvc.perform(previewRequest(form, true).session(replacement).param("_csrf", token))
                .andExpect(status().isForbidden())
                .andExpect(header().string("HX-Redirect", ENTRY));
        mvc.perform(previewRequest(form, false).session(replacement).param("_csrf", token))
                .andExpect(redirectedUrl(ENTRY));

        // The browser may also have a current CSRF token but no longer have a questionnaire journey.
        mvc.perform(previewRequest(form, true).with(csrf()))
                .andExpect(status().isOk())
                .andExpect(header().string("HX-Redirect", ENTRY));
        assertThat(service.journeyCounts()).isEqualTo(new JourneyCounts(1, 1, 0));
    }

    @Test
    void shouldRefreshTheResultsContentWhenAnEstimateTargetsAnUnknownPublicUuid() throws Exception {
        fixture.load();
        var tour = publish("Only heritage match", "cultural-heritage", TourLanguage.EN);
        var session = completeQuestionnaire();
        String unknownPublicId = UUID.randomUUID().toString();

        mvc.perform(selectItinerary(session, unknownPublicId, "4").header("HX-Request", "true")
                        .param("optionKeys", "unknown"))
                .andExpect(status().isOk())
                .andExpect(header().string("HX-Retarget", "#questionnaire-content"))
                .andExpect(header().string("HX-Reselect", "#questionnaire-content"))
                .andExpect(content().string(containsString("The estimate could not be updated")))
                .andExpect(content().string(containsString("Only heritage match")));
        assertThat(state(session).selections).doesNotContainKey(tour.id());
    }

    @Test
    void shouldGoBackToThePreviousAnswerAcrossSkippedQuestions() throws Exception {
        fixture.load();
        var session = enter();
        for (int number = 1; number <= 3; number++) {
            submitDefault(session, number);
        }
        mvc.perform(get(step(4)).session(session).cookie(ENGLISH))
                .andExpect(content().string(containsString("href=\"/questionnaire/steps/1\"")))
                .andExpect(content().string(not(containsString("href=\"/questionnaire/steps/3\""))))
                .andExpect(content().string(not(containsString("name=\"skip\""))));
        mvc.perform(get(step(2)).session(session).cookie(ENGLISH))
                .andExpect(content().string(containsString("name=\"skip\"")))
                .andExpect(content().string(containsString("formnovalidate")));
    }

    @Test
    void shouldKeepTheMonthErrorLinkedToTheMonthField() throws Exception {
        fixture.load();
        var session = enter();
        for (int number = 1; number <= 5; number++) {
            submitDefault(session, number);
        }
        mvc.perform(answer(session, 6, "dates").header("HX-Request", "true")
                        .param("preferredMonth", "2028-13"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("href=\"#questionnaire-month\"")))
                .andExpect(content().string(containsString("data-questionnaire-focus")))
                .andExpect(content().string(containsString("aria-describedby=\"questionnaire-errors\"")));
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void shouldKeepQuoteAndRenderItineraryOptionsInEachLanguageWhenBaseIsUnknown(boolean enhanced) throws Exception {
        fixture.load();
        var tour = publish("Heritage trip", "cultural-heritage", TourLanguage.EN);
        publishLanguageEdition(tour, "Ուղևորություն", TourLanguage.HY);
        publishLanguageEdition(tour, "Поездка", TourLanguage.RU);
        tourOptions.create(tour.id(), "village", new TourOption.Values(TourOption.Kind.SUBSTITUTION, "forest-trail",
                "Գյուղ", "Village walk", "Деревня", -15000));
        tourOptions.create(tour.id(), "lake", new TourOption.Values(TourOption.Kind.EXTRA,
                null, "Լիճ", "Lake excursion", "Поездка на озеро", 7_002));
        var session = completeQuestionnaire();

        var page = Jsoup.parse(mvc.perform(get(RESULTS).session(session).cookie(ENGLISH))
                .andReturn().getResponse().getContentAsString());
        var form = page.expectFirst("#itinerary-editor-" + tour.publicId() + " form");
        mvc.perform(customize(session, form, enhanced))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(hasElement(form.attr("hx-select") + " option[value=village][selected]"))
                .andExpect(hasElement(form.attr("hx-select") + " input[value=lake][checked]"))
                .andExpect(content().string(containsString("Day 1: Village walk")))
                .andExpect(content().string(not(containsString("Estimated total for the whole party"))))
                .andExpect(content().string(containsString("Request a quote")))
                .andExpect(content().string(containsString("Add Lake excursion")))
                .andExpect(content().string(not(containsString("Estimated price per person"))));

        mvc.perform(get(RESULTS).session(session).param("lang", "hy"))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(content().string(containsString("Թարմացնել նախահաշիվը")))
                .andExpect(content().string(containsString("Գնառաջարկ խնդրել")))
                .andExpect(content().string(containsString("Ավելացնել Լիճ")));
        mvc.perform(get(RESULTS).session(session).param("lang", "ru"))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(content().string(containsString("Обновить расчёт")))
                .andExpect(content().string(containsString("Запросить расчёт стоимости")))
                .andExpect(content().string(containsString("Добавить Поездка на озеро")))
                .andExpect(content().string(containsString("Активность Лесная тропа")));
    }

    @Test
    void shouldRejectAnOlderSelectionLinkOnTheSameShortlist() throws Exception {
        fixture.load();
        var tour = publish("Heritage", "cultural-heritage", TourLanguage.EN);
        tourOptions.create(tour.id(), "village", new TourOption.Values(TourOption.Kind.SUBSTITUTION,
                "forest-trail", "Գյուղ", "Village walk", "Деревня", -15_000));
        var session = completeQuestionnaire();
        var first = mvc.perform(get(RESULTS).session(session).cookie(ENGLISH)).andReturn();
        var second = mvc.perform(selectItinerary(session, tour.id())).andExpect(status().isOk()).andReturn();
        mvc.perform(get(packageCallbackLink(first.getResponse().getContentAsString())).session(session).cookie(ENGLISH))
                .andExpect(redirectedUrl(ENTRY));
        String secondLink = packageCallbackLink(second.getResponse().getContentAsString());
        mvc.perform(get(secondLink).session(session).cookie(ENGLISH)).andExpect(status().isOk());
        var third = mvc.perform(selectItinerary(session, tour.id()).param("optionKeys", "village"))
                .andExpect(status().isOk()).andReturn();
        mvc.perform(get(secondLink).session(session).cookie(ENGLISH)).andExpect(redirectedUrl(ENTRY));
        mvc.perform(get(packageCallbackLink(third.getResponse().getContentAsString())).session(session).cookie(ENGLISH))
                .andExpect(status().isOk());
    }

    @Test
    void shouldOpenTheCallbackWithThePreviewedActivityAndBothPrices() throws Exception {
        fixture.load();
        var tour = publish("Heritage", "cultural-heritage", TourLanguage.EN);
        rates.save(new SeasonalRate(tour, LocalDate.of(2028, 5, 1), LocalDate.of(2028, 5, 31), 100_000));
        tourOptions.create(tour.id(), "village", new TourOption.Values(TourOption.Kind.SUBSTITUTION,
                "forest-trail", "Գյուղ", "Village walk", "Деревня", -15_000));
        var session = completeQuestionnaire();
        var selected = mvc.perform(selectItinerary(session, tour.id()).param("optionKeys", "village")).andReturn();
        mvc.perform(get(packageCallbackLink(selected.getResponse().getContentAsString())).session(session).cookie(ENGLISH))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Day 1: Village walk")))
                .andExpect(content().string(containsString("85,000 AMD")))
                .andExpect(content().string(containsString("21,250 AMD")))
                .andExpect(content().string(not(containsString("Day 1: Forest trail"))));
    }

    @Test
    void shouldIdentifyUnmappedSwapsAndLinkEditorsToEachAffectedTranslation() throws Exception {
        fixture.load();
        accounts.save(StaffAccountFixtures.editor());
        var tour = publish("Heritage", "cultural-heritage", TourLanguage.EN);
        for (var language : List.of(TourLanguage.RU, TourLanguage.HY)) {
            translations.save(new TourLanguageEdition(tour, language, LanguageEditionStatus.PUBLISHED, "Title", "Summary",
                    "Travelers", "Experience", language == TourLanguage.RU ? "Лесная тропа" : "Անտառային արահետ"));
        }
        tourOptions.create(tour.id(), "village", new TourOption.Values(TourOption.Kind.SUBSTITUTION,
                "forest-trail", "Գյուղ", "Village walk", "Деревня", -15_000));
        String path = "/staff/editor/tours/" + tour.publicId();
        mvc.perform(get(path + "/options").with(user("editor")).cookie(ENGLISH))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("forest-trail")))
                .andExpect(content().string(containsString("href=\"" + path + "/translations/RU\"")))
                .andExpect(content().string(containsString("href=\"" + path + "/translations/HY\"")))
                .andExpect(content().string(not(containsString("href=\"" + path + "/translations/EN\""))));
    }

    @Test
    void shouldRejectAnEarlierResultsLinkWhenTheSameTourAppearsInAnotherLanguage() throws Exception {
        fixture.load();
        var tour = publish("Heritage trip", "cultural-heritage", TourLanguage.EN);
        publishLanguageEdition(tour, "Поездка", TourLanguage.RU);
        var session = completeQuestionnaire();
        var englishPage = mvc.perform(get(RESULTS).session(session).cookie(ENGLISH)).andExpect(status().isOk()).andReturn();
        mvc.perform(get(RESULTS).session(session).param("lang", "ru")).andExpect(status().isOk());
        mvc.perform(get(packageCallbackLink(englishPage.getResponse().getContentAsString())).session(session))
                .andExpect(redirectedUrl(ENTRY));
    }

    @Test
    void shouldRefreshTheWholeResultsPageOnAStalePreview() throws Exception {
        fixture.load();
        var tour = publish("Heritage trip", "cultural-heritage", TourLanguage.EN);
        var session = completeQuestionnaire();
        mvc.perform(get(RESULTS).session(session).cookie(ENGLISH)).andExpect(status().isOk());
        mvc.perform(post(RESULTS).session(session).cookie(ENGLISH).with(csrf()).header("HX-Request", "true")
                        .param("revision", UUID.randomUUID().toString()).param("tourPublicId", tourPublicId(tour.id()))
                        .param("partySize", "7"))
                .andExpect(header().string("HX-Redirect", RESULTS));
        mvc.perform(post(RESULTS).session(session).cookie(ENGLISH).with(csrf())
                        .param("revision", UUID.randomUUID().toString()).param("tourPublicId", tourPublicId(tour.id()))
                        .param("partySize", "7"))
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(redirectedUrl(RESULTS));
        assertThat(state(session).selections).doesNotContainKey(tour.id());
    }

    private MockHttpSession completeQuestionnaire() throws Exception {
        var session = enter();
        for (int number = 1; number <= 6; number++) {
            submitDefault(session, number);
        }
        mvc.perform(get(RESULTS).session(session).cookie(ENGLISH)).andExpect(status().isOk());
        return session;
    }

    @Test
    void shouldRenderTheLanguageSwitchForTheCurrentHtmxStep() throws Exception {
        fixture.load();
        var session = enter();
        mvc.perform(answer(session, 1, "interests").param("choices", "natural-landscapes")
                        .header("HX-Request", "true"))
                .andExpect(redirectedUrl(step(2)));
        mvc.perform(get(step(2)).session(session).cookie(ENGLISH).header("HX-Request", "true"))
                .andExpect(status().isOk())
                .andExpect(hasElement("#questionnaire-content[hx-select-oob='#language-switch']"))
                .andExpect(hasElement("#language-switch a[aria-current=true][href='" + step(2) + "?lang=en']"))
                .andExpect(hasElement("#language-switch a[hreflang=hy][href='" + step(2) + "?lang=hy']"))
                .andExpect(hasElement("#language-switch a[hreflang=ru][href='" + step(2) + "?lang=ru']"));
    }

    @Test
    void shouldKeepTheFirstCompletionWhenAnAnswerIsRevisedOrTheLanguageChanges() throws Exception {
        fixture.load();
        var heritage = publish("Heritage day trip", "cultural-heritage", TourLanguage.EN);
        publishLanguageEdition(heritage, "Поездка к памятникам", TourLanguage.RU);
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
        fixture.load();
        var session = enter();
        mvc.perform(answer(session, 1, "interests").header("HX-Request", "true"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Please answer this question to continue.")))
                .andExpect(content().string(containsString("href=\"#questionnaire-choice-0\"")))
                .andExpect(content().string(containsString("aria-describedby=\"questionnaire-errors\"")));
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
                .andExpect(content().string(containsString("Enter a valid departure date or preferred month.")))
                .andExpect(content().string(containsString("href=\"#questionnaire-departure\"")));
        mvc.perform(answer(session, 6, "dates").param("departureDate", "2028-02-29")
                        .param("preferredMonth", "2028-02"))
                .andExpect(content().string(containsString("Enter a valid departure date or preferred month.")));
    }

    @Test
    void shouldRefreshAnIneligibleStoredShortlistAndOfferAReferral() throws Exception {
        fixture.load();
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
                .andExpect(content().string(containsString("Send my preferences to an agent")))
                .andExpect(content().string(containsString("href=\"/callback?questionnaire=true&amp;revision=")))
                .andExpect(content().string(not(containsString("Heritage day trip"))));
    }

    @Test
    void shouldRecordAnEmptyFirstResultAndAllowSkippingADate() throws Exception {
        fixture.load();
        var session = enter();
        for (int number = 1; number <= 5; number++) {
            submitDefault(session, number);
        }
        mvc.perform(answer(session, 6, "dates").param("skip", "true").param("departureDate", "2028-05-01"))
                .andExpect(redirectedUrl(RESULTS));
        mvc.perform(get(RESULTS).session(session).cookie(ENGLISH))
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(content().string(containsString("hx-history=\"false\"")))
                .andExpect(content().string(containsString("Revise answers")))
                .andExpect(content().string(containsString("Send my preferences to an agent")));
        assertThat(state(session).shortlist.date()).isNull();
        var id = state(session).opaqueId;
        var first = journeys.findByOpaqueId(id).orElseThrow();
        assertThat(first.zeroMatch()).isTrue();
        mvc.perform(get(RESULTS).session(session).cookie(ENGLISH))
                .andExpect(content().string(containsString("Send my preferences to an agent")));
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
    void shouldUseOnlyTheDesignatedRegionAnswerAfterEachRevision() throws Exception {
        fixture.load();
        var regionEntity = regions.saveAndFlush(new Region("caucasus",
                new DestinationNames("Կովկաս", "Caucasus", "Кавказ"), 10, null));
        var armenia = countries.saveAndFlush(new Country(regionEntity, "armenia",
                new DestinationNames("Հայաստան", "Armenia", "Армения"), 10, null));
        var lori = subregions.saveAndFlush(new Subregion(armenia, "lori",
                new DestinationNames("Լոռի", "Lori", "Лори"), 10));
        var tavush = subregions.saveAndFlush(new Subregion(armenia, "tavush",
                new DestinationNames("Տավուշ", "Tavush", "Тавуш"), 20));
        addRegionOption("lori-region", lori, 10);
        addRegionOption("tavush-region", tavush, 20);

        var extra = new QuestionnaireQuestion("traveler-extra", QuestionnaireQuestion.Category.INTEREST,
                QuestionnaireAnswerType.MULTIPLE_CHOICE, 70, true, false, "Extra", "Extra", "Extra");
        extra.addOption("excursion", 1, "Excursion", "Excursion", "Excursion")
                .addMapping(new QuestionnaireTagKey(TagCategory.INTEREST, "local-cuisine"), BigDecimal.ONE);
        questions.saveAndFlush(extra);

        var session = enter();
        for (int number = 1; number <= 4; number++) {
            submitDefault(session, number);
        }
        mvc.perform(answer(session, 5, "region").param("choices", "lori-region"))
                .andExpect(redirectedUrl(step(6)));
        mvc.perform(answer(session, 7, "extra").param("choices", "excursion"))
                .andExpect(redirectedUrl(RESULTS));

        var filters = new ArrayList<Optional<TravelerProfile.GeographicTarget>>();
        for (var choice : List.of("lori-region", "no-preference", "tavush-region")) {
            mvc.perform(answer(session, 5, "region").param("choices", choice))
                    .andExpect(redirectedUrl(step(6)));
            mvc.perform(get(RESULTS).session(session)).andExpect(status().isOk());
            filters.add(state(session).shortlist.profile().requestedTarget());
        }
        assertThat(filters).containsExactly(
                Optional.of(new TravelerProfile.SubregionTarget(lori.id())),
                Optional.empty(),
                Optional.of(new TravelerProfile.SubregionTarget(tavush.id())));
    }

    @Test
    void shouldInvalidateShortlistWhenTourDestinationsOrOptionTargetsChange() throws Exception {
        fixture.load();
        accounts.save(StaffAccountFixtures.editor());
        var regionEntity = regions.saveAndFlush(new Region("caucasus",
                new DestinationNames("Կովկաս", "Caucasus", "Кавказ"), 10, null));
        var armenia = countries.saveAndFlush(new Country(regionEntity, "armenia",
                new DestinationNames("Հայաստան", "Armenia", "Армения"), 10, null));
        var lori = subregions.saveAndFlush(new Subregion(armenia, "lori",
                new DestinationNames("Լոռի", "Lori", "Лори"), 10));
        var tavush = subregions.saveAndFlush(new Subregion(armenia, "tavush",
                new DestinationNames("Տավուշ", "Tavush", "Тавуш"), 20));
        addRegionOption("lori-region", lori, 10);
        addRegionOption("tavush-region", tavush, 20);

        var tour = publish("Lori walk", "cultural-heritage", TourLanguage.EN);
        tour.assignCountries(Set.of(armenia));
        tour.assignSubregions(Set.of(lori));
        templates.saveAndFlush(tour);

        var session = enter();
        for (int number = 1; number <= 4; number++) {
            submitDefault(session, number);
        }
        mvc.perform(answer(session, 5, "region").param("choices", "lori-region"))
                .andExpect(redirectedUrl(step(6)));
        mvc.perform(answer(session, 6, "dates").param("preferredMonth", "2028-05"))
                .andExpect(redirectedUrl(RESULTS));
        mvc.perform(get(RESULTS).session(session).cookie(ENGLISH))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Lori walk")));
        UUID firstShortlistRevision = state(session).shortlist.revision();

        // Removing Lori from the tour invalidates the cached shortlist and excludes the tour.
        tour.assignSubregions(Set.of(tavush));
        templates.saveAndFlush(tour);
        entities.flush();
        entities.clear();

        mvc.perform(get(RESULTS).session(session).cookie(ENGLISH))
                .andExpect(status().isOk())
                .andExpect(content().string(not(containsString("Lori walk"))));
        UUID secondShortlistRevision = state(session).shortlist.revision();
        assertThat(secondShortlistRevision).isNotEqualTo(firstShortlistRevision);

        // Retargeting lori-region from Subregion(lori) to Country(armenia) invalidates shortlist and matches the tour.
        var regionQuestion = questions.findByKey("traveler-region").orElseThrow();
        var loriOption = regionQuestion.options().stream()
                .filter(option -> "lori-region".equals(option.key())).findFirst().orElseThrow();
        String optionPath = editorQuestionPath(regionQuestion) + "/options/" + loriOption.publicId();
        mvc.perform(editorPost(optionPath)
                        .param("key", loriOption.key())
                        .param("order", Integer.toString(loriOption.displayOrder()))
                        .param("active", "true")
                        .param("hy", loriOption.label(TourLanguage.HY))
                        .param("en", loriOption.label(TourLanguage.EN))
                        .param("ru", loriOption.label(TourLanguage.RU))
                        .param("target", "country:" + armenia.publicId())
                        .param("revision", editorRevision(optionPath)))
                .andExpect(redirectedUrl("/staff/editor/questionnaire"));

        mvc.perform(get(RESULTS).session(session).cookie(ENGLISH))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Lori walk")));
        assertThat(state(session).shortlist.revision()).isNotEqualTo(secondShortlistRevision);
        assertThat(state(session).shortlist.profile().requestedTarget())
                .contains(new TravelerProfile.CountryTarget(armenia.id()));
    }

    @Test
    void shouldLocalizeTheCallbackLink() throws Exception {
        fixture.load();
        var session = enter();
        for (int number = 1; number <= 6; number++) {
            submitDefault(session, number);
        }
        for (var label : Map.of("hy", "Իմ նախընտրություններն ուղարկել գործակալին", "en", "Send my preferences to an agent",
                "ru", "Отправить мои предпочтения агенту").entrySet()) {
            mvc.perform(get(RESULTS).session(session).param("lang", label.getKey()))
                    .andExpect(content().string(containsString("href=\"/callback?questionnaire=true&amp;revision=")))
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
        mvc.perform(post(path + "/questions/new").with(csrf())).andExpect(status().is3xxRedirection());
        mvc.perform(get(path).with(user("agent"))).andExpect(status().isForbidden());
        mvc.perform(post(path + "/questions/new").with(user("editor"))).andExpect(status().isForbidden());
        mvc.perform(post(path + "/questions/new").with(user("agent")).with(csrf())).andExpect(status().isForbidden());
        for (String login : List.of("editor", "both")) {
            mvc.perform(get(path).with(user(login))).andExpect(status().isOk());
            mvc.perform(post(path + "/questions/new").with(user(login)).with(csrf())
                            .param("key", "draft-" + login).param("category", "INTEREST")
                            .param("answerType", "SINGLE_CHOICE").param("order", "99")
                            .param("hy", "HY").param("en", "EN").param("ru", "RU"))
                    .andExpect(redirectedUrl(path));
        }
    }

    @Test
    void shouldResolveQuestionnaireEditorQuestionsByPublicUuidAndRetireNumericPaths() throws Exception {
        fixture.load();
        accounts.save(StaffAccountFixtures.editor());
        var question = questions.findByKey("traveler-interests").orElseThrow();
        String base = "/staff/editor/questionnaire/questions/";

        mvc.perform(get(base + question.publicId()).with(user("editor")).cookie(ENGLISH))
                .andExpect(status().isOk());
        mvc.perform(get(base + question.id()).with(user("editor")).cookie(ENGLISH))
                .andExpect(status().isNotFound());
    }

    @Test
    void shouldRenderQuestionnaireEditorLinksAndTagSelectorsWithPublicUuids() throws Exception {
        fixture.load();
        accounts.save(StaffAccountFixtures.editor());
        var question = questions.findByKey("traveler-interests").orElseThrow();
        var option = question.options().getFirst();
        var mapping = option.mappings().iterator().next();
        var tag = tags.findByCodeIn(Set.of(mapping.tagKey().key())).getFirst();
        String questionPath = editorQuestionPath(question);
        String optionPath = questionPath + "/options/" + option.publicId();
        String mappingPath = optionPath + "/mappings/" + mapping.publicId();

        var editorHtml = mvc.perform(get("/staff/editor/questionnaire").with(user("editor")).cookie(ENGLISH))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        var links = Jsoup.parse(editorHtml).select("a[href]").eachAttr("href");
        assertThat(links).contains(questionPath, questionPath + "/options/new", optionPath, mappingPath,
                "/staff/editor/questionnaire/weights/" + tag.publicId());
        assertThat(links).doesNotContain("/staff/editor/questionnaire/questions/" + question.id(),
                questionPath + "/options/" + option.id(),
                optionPath + "/mappings/" + mapping.id(),
                "/staff/editor/questionnaire/weights/" + tag.id());

        var mappingHtml = mvc.perform(get(mappingPath).with(user("editor")).cookie(ENGLISH))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        var tagValues = Jsoup.parse(mappingHtml).select("select[name=tagId] option").eachAttr("value");
        assertThat(tagValues).contains(tag.publicId().toString()).doesNotContain(Long.toString(tag.id()));
    }

    @Test
    void shouldRejectNumericAndWrongParentEditorReferencesWithoutWriting() throws Exception {
        fixture.load();
        accounts.save(StaffAccountFixtures.editor());
        accounts.save(StaffAccountFixtures.agent());
        var question = questions.findByKey("traveler-interests").orElseThrow();
        var option = question.options().getFirst();
        var mapping = option.mappings().iterator().next();
        var otherQuestion = questions.findByKey("traveler-pace").orElseThrow();
        var otherOption = otherQuestion.options().getFirst();
        var otherMapping = otherOption.mappings().iterator().next();
        var tag = tags.findByCodeIn(Set.of(mapping.tagKey().key())).getFirst();
        String questionPath = editorQuestionPath(question);
        String optionPath = questionPath + "/options/" + option.publicId();
        String mappingPath = optionPath + "/mappings";
        long questionsBefore = questions.count();
        long optionsBefore = entities.createQuery("select count(o) from QuestionnaireOption o", Long.class)
                .getSingleResult();
        long mappingsBefore = entities.createQuery("select count(m) from QuestionnaireProfileMapping m", Long.class)
                .getSingleResult();
        long weightsBefore = entities.createQuery("select count(w) from QuestionnaireScoringWeight w", Long.class)
                .getSingleResult();
        long definitionRevisionBefore = service.definition().revision();

        mvc.perform(get(questionPath)).andExpect(status().is3xxRedirection());
        mvc.perform(get(questionPath).with(user("agent"))).andExpect(status().isForbidden());
        mvc.perform(post(questionPath).with(user("agent")).with(csrf()).param("key", question.key()))
                .andExpect(status().isForbidden());
        mvc.perform(get(questionPath).with(user("editor")).cookie(ENGLISH)).andExpect(status().isOk());

        mvc.perform(get("/staff/editor/questionnaire/questions/" + question.id())
                        .with(user("editor")).cookie(ENGLISH))
                .andExpect(status().isNotFound());
        mvc.perform(get("/staff/editor/questionnaire/questions/" + UUID.randomUUID())
                        .with(user("editor")).cookie(ENGLISH))
                .andExpect(status().isNotFound());
        mvc.perform(get(questionPath + "/options/" + option.id()).with(user("editor")).cookie(ENGLISH))
                .andExpect(status().isNotFound());
        mvc.perform(get(questionPath + "/options/" + otherOption.publicId())
                        .with(user("editor")).cookie(ENGLISH))
                .andExpect(status().isNotFound());
        mvc.perform(get(mappingPath + "/" + mapping.id()).with(user("editor")).cookie(ENGLISH))
                .andExpect(status().isNotFound());
        mvc.perform(get(mappingPath + "/" + otherMapping.publicId()).with(user("editor")).cookie(ENGLISH))
                .andExpect(status().isNotFound());
        mvc.perform(get("/staff/editor/questionnaire/weights/" + tag.id())
                        .with(user("editor")).cookie(ENGLISH))
                .andExpect(status().isNotFound());

        mvc.perform(editorPost("/staff/editor/questionnaire/questions/" + question.id())
                        .param("key", question.key()).param("category", question.category().name())
                        .param("answerType", question.answerType().name()).param("order", "0")
                        .param("active", "true").param("required", "false")
                        .param("hy", "Հարց").param("en", "Question").param("ru", "Вопрос"))
                .andExpect(status().isNotFound());
        mvc.perform(optionPost(questionPath + "/options/" + otherOption.publicId()))
                .andExpect(status().isNotFound());
        mvc.perform(editorPost(mappingPath + "/" + otherMapping.publicId())
                        .param("tagId", tag.publicId().toString()).param("weight", "1"))
                .andExpect(status().isNotFound());
        mvc.perform(editorPost(mappingPath + "/new")
                        .param("tagId", Long.toString(tag.id())).param("weight", "1"))
                .andExpect(status().isOk());

        assertThat(questions.count()).isEqualTo(questionsBefore);
        assertThat(entities.createQuery("select count(o) from QuestionnaireOption o", Long.class).getSingleResult())
                .isEqualTo(optionsBefore);
        assertThat(entities.createQuery("select count(m) from QuestionnaireProfileMapping m", Long.class).getSingleResult())
                .isEqualTo(mappingsBefore);
        assertThat(entities.createQuery("select count(w) from QuestionnaireScoringWeight w", Long.class).getSingleResult())
                .isEqualTo(weightsBefore);
        assertThat(service.definition().revision()).isEqualTo(definitionRevisionBefore);
        assertThat(service.definition().available()).isTrue();
    }

    @Test
    void shouldRejectNumericGeographicReferencesWithoutWriting() throws Exception {
        fixture.load();
        accounts.save(StaffAccountFixtures.editor());
        var region = regions.saveAndFlush(new Region(UUID.randomUUID().toString(),
                new DestinationNames("Կովկաս", "Caucasus", "Кавказ"), 10, null));
        var question = questions.findByKey("traveler-region").orElseThrow();
        String path = editorQuestionPath(question) + "/options/new";

        mvc.perform(optionPost(path).param("target", "region:" + region.id()))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Each choice needs a region")));

        entities.flush();
        entities.clear();
        assertThat(questions.findByKey("traveler-region").orElseThrow().options())
                .extracting(QuestionnaireOption::key).doesNotContain("test-option");
    }

    @Test
    void shouldValidateOptionsAndMappingsAndFlagMissingWeights() throws Exception {
        fixture.load();
        accounts.save(StaffAccountFixtures.editor());
        var regionEntity = regions.saveAndFlush(new Region("caucasus",
                new DestinationNames("Կովկաս", "Caucasus", "Кавказ"), 10, null));
        var armenia = countries.saveAndFlush(new Country(regionEntity, "armenia",
                new DestinationNames("Հայաստան", "Armenia", "Армения"), 10, null));
        var loriSub = subregions.saveAndFlush(new Subregion(armenia, "lori",
                new DestinationNames("Լոռի", "Lori", "Лори"), 10));
        var interests = questions.findByKey("traveler-interests").orElseThrow();
        var region = questions.findByKey("traveler-region").orElseThrow();
        var relaxed = tags.findByCodeIn(Set.of("relaxed")).getFirst();
        var unmapped = tags.save(new Tag("editor-fixture"));
        String options = editorQuestionPath(interests) + "/options";
        String mappings = options + "/" + interests.options().getFirst().publicId() + "/mappings";
        String regionOption = editorQuestionPath(region) + "/options/new";
        var noPreference = region.options().stream().filter(o -> "no-preference".equals(o.key())).findFirst().orElseThrow();
        String noPrefPath = editorQuestionPath(region) + "/options/" + noPreference.publicId();

        mvc.perform(get(regionOption).with(user("editor")).cookie(ENGLISH))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("value=\"region:" + regionEntity.publicId() + "\"")))
                .andExpect(content().string(containsString("value=\"country:" + armenia.publicId() + "\"")))
                .andExpect(content().string(containsString("value=\"subregion:" + loriSub.publicId() + "\"")))
                .andExpect(content().string(not(containsString("value=\"region:" + regionEntity.id() + "\""))))
                .andExpect(content().string(not(containsString("value=\"country:" + armenia.id() + "\""))))
                .andExpect(content().string(not(containsString("value=\"subregion:" + loriSub.id() + "\""))));

        mvc.perform(editorPost(options + "/new").param("key", "test-option").param("order", "42").param("active", "true")
                        .param("hy", " ").param("en", "Test").param("ru", "Test"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Complete this field with a valid value.")));
        mvc.perform(optionPost(options + "/new").param("target", "country:" + armenia.id()))
                .andExpect(content().string(containsString("Only the designated single-choice region question")));
        mvc.perform(optionPost(regionOption).param("target", "region:9999999"))
                .andExpect(content().string(containsString("Each choice needs a region")));
        mvc.perform(optionPost(regionOption))
                .andExpect(content().string(containsString("Each choice needs a region")));
        mvc.perform(editorPost(noPrefPath).param("key", "no-preference").param("order", "50").param("active", "true")
                        .param("hy", "ՀՀ").param("en", "No preference").param("ru", "Нет")
                        .param("target", "country:" + armenia.publicId())
                        .param("revision", editorRevision(noPrefPath)))
                .andExpect(content().string(containsString("Only the designated single-choice region question")));
        mvc.perform(optionPost(regionOption).param("target", "subregion:" + loriSub.publicId()))
                .andExpect(redirectedUrl("/staff/editor/questionnaire"));
        mvc.perform(editorPost(regionOption).param("key", "caucasus").param("order", "43").param("active", "true")
                        .param("hy", "Կովկաս").param("en", "Caucasus").param("ru", "Кавказ")
                        .param("target", "region:" + regionEntity.publicId()))
                .andExpect(redirectedUrl("/staff/editor/questionnaire"));

        mvc.perform(editorPost(noPrefPath + "/mappings/new").param("tagId", relaxed.publicId().toString()).param("weight", "1"))
                .andExpect(content().string(containsString("Only the designated single-choice region question")));
        mvc.perform(editorPost(mappings + "/new").param("tagId", UUID.randomUUID().toString()))
                .andExpect(content().string(containsString("Choose an existing tag.")));
        mvc.perform(editorPost(mappings + "/new").param("tagId", unmapped.publicId().toString()).param("weight", "-1"))
                .andExpect(content().string(containsString("Enter a weight of zero or more.")));
        mvc.perform(editorPost(mappings + "/new").param("tagId", unmapped.publicId().toString()).param("weight", "1e150000"))
                .andExpect(content().string(containsString("Use a weight within the supported decimal range.")));
        mvc.perform(editorPost(mappings + "/new").param("tagId", unmapped.publicId().toString()))
                .andExpect(redirectedUrl("/staff/editor/questionnaire"));
        entities.flush();
        entities.clear();
        mvc.perform(get("/staff/editor/questionnaire").with(user("editor")).cookie(ENGLISH))
                .andExpect(content().string(containsString("A mapping with no weight contributes zero")))
                .andExpect(content().string(containsString("No scoring weight is configured.")));

        var saved = questions.findByKey("traveler-interests").orElseThrow().options().getFirst().mappings().stream()
                .filter(mapping -> mapping.tagKey().key().equals(unmapped.code())).findFirst().orElseThrow();
        String mappingPath = mappings + "/" + saved.publicId();
        mvc.perform(editorPost(mappingPath).param("tagId", unmapped.publicId().toString())
                        .param("weight", "0.5").param("revision", editorRevision(mappingPath)))
                .andExpect(redirectedUrl("/staff/editor/questionnaire"));
        entities.flush();
        assertThat(saved.weight()).isEqualByComparingTo("0.5");
    }

    @Test
    void shouldKeepFirstWeightSaveAndRankSubsequentResultsWithTheNewWeight() throws Exception {
        fixture.load();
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

        String path = "/staff/editor/questionnaire/weights/" + tag.publicId();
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
        assertThat(service.weightForm(tag.publicId()).weight()).isEqualByComparingTo("2");
        assertThat(recommendations.recommend(profile, Locale.ENGLISH, null, null))
                .extracting(RecommendationService.Recommendation::templateId).containsExactly(nature.id(), heritage.id());
    }

    @Test
    void shouldEditExistingQuestionAndOptionCopyWithoutChangingTheirKeys() throws Exception {
        fixture.load();
        accounts.save(StaffAccountFixtures.editor());
        var question = questions.findByKey("traveler-interests").orElseThrow();
        String path = editorQuestionPath(question);
        var option = question.options().getFirst();
        String optionPath = path + "/options/" + option.publicId();

        mvc.perform(editorPost(path).param("key", question.key()).param("category", "INTEREST")
                        .param("answerType", "MULTIPLE_CHOICE").param("order", "10").param("active", "true")
                        .param("required", "true").param("hy", "Նոր հարց").param("en", "New question")
                        .param("ru", "Новый вопрос").param("revision", editorRevision(path)).header("HX-Request", "true"))
                .andExpect(redirectedUrl("/staff/editor/questionnaire"));
        mvc.perform(editorPost(optionPath).param("key", option.key()).param("order", "10").param("active", "true")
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

    private void addRegionOption(String optionKey, Subregion subregion, int order) {
        var regionQuestion = questions.findByKey("traveler-region").orElseThrow();
        service.saveOption(regionQuestion.publicId(), null, new QuestionnaireEditorForms.Option(
                optionKey, order, true, subregion.names().in(TourLanguage.HY), subregion.names().in(TourLanguage.EN),
                subregion.names().in(TourLanguage.RU), "subregion:" + subregion.publicId(), null));
    }

    @Test
    void shouldRequireOptionsBeforeActivatingARequiredChoiceQuestion() throws Exception {
        accounts.save(StaffAccountFixtures.editor());
        String newQuestion = "/staff/editor/questionnaire/questions/new";
        mvc.perform(requiredChoice(newQuestion).param("active", "true"))
                .andExpect(content().string(containsString("Add an answer option before activating")));
        assertThat(questions.findByKey("required-choice")).isEmpty();

        mvc.perform(requiredChoice(newQuestion)).andExpect(redirectedUrl("/staff/editor/questionnaire"));
        String path = editorQuestionPath(questions.findByKey("required-choice").orElseThrow());
        mvc.perform(requiredChoice(path).param("active", "true").param("revision", editorRevision(path)))
                .andExpect(content().string(containsString("Add an answer option before activating")));
        assertThat(questions.findByKey("required-choice").orElseThrow().active()).isFalse();

        mvc.perform(optionPost(path + "/options/new")).andExpect(redirectedUrl("/staff/editor/questionnaire"));
        mvc.perform(requiredChoice(path).param("active", "true").param("revision", editorRevision(path)))
                .andExpect(redirectedUrl("/staff/editor/questionnaire"));
        assertThat(questions.findByKey("required-choice").orElseThrow().active()).isTrue();
    }

    @Test
    void shouldEnforceRoleCsrfAndConfirmationForQuestionnaireDeleteAndReopen() throws Exception {
        fixture.load();
        accounts.save(StaffAccountFixtures.editor());
        accounts.save(StaffAccountFixtures.agent());
        var interests = questions.findByKey("traveler-interests").orElseThrow();
        var option = interests.options().getFirst();
        String questionDelete = editorQuestionPath(interests) + "/delete";
        String optionDelete = editorQuestionPath(interests) + "/options/" + option.publicId() + "/delete";
        String defDelete = "/staff/editor/questionnaire/delete";
        String reopenPath = "/staff/editor/questionnaire/reopen";

        for (String path : List.of(optionDelete, questionDelete, defDelete)) {
            mvc.perform(get(path)).andExpect(redirectedUrl("/staff/login"));
            mvc.perform(get(path).with(user("agent"))).andExpect(status().isForbidden());
            mvc.perform(post(path).with(user("agent")).with(csrf()).param("revision", "rev"))
                    .andExpect(status().isForbidden());
            mvc.perform(post(path).with(user("editor")).param("revision", "rev"))
                    .andExpect(status().isForbidden());
            mvc.perform(get(path).with(user("editor")).cookie(ENGLISH))
                    .andExpect(status().isOk())
                    .andExpect(content().string(containsString("Confirm deletion")))
                    .andExpect(content().string(containsString("name=\"_csrf\"")))
                    .andExpect(content().string(containsString("name=\"revision\"")));
        }
        mvc.perform(post(reopenPath).with(user("agent")).with(csrf()).param("revision", "rev"))
                .andExpect(status().isForbidden());
        mvc.perform(post(reopenPath).with(user("editor")).param("revision", "rev"))
                .andExpect(status().isForbidden());
        // GET confirmation pages are side-effect free
        assertThat(questions.count()).isEqualTo(6L);
    }

    @Test
    void shouldCascadeDeletesMarkUnavailableAndRejectReopeningAnInvalidFlow() throws Exception {
        fixture.load();
        accounts.save(StaffAccountFixtures.editor());
        var interests = questions.findByKey("traveler-interests").orElseThrow();
        var firstOption = interests.options().getFirst();
        long firstOptionId = firstOption.id();
        String optionDelete = editorQuestionPath(interests) + "/options/" + firstOption.publicId() + "/delete";
        String staleOptionRev = editorRevision(optionDelete);

        // Option delete removes its mappings
        mvc.perform(editorPost(optionDelete).param("revision", "stale-rev"))
                .andExpect(status().isConflict())
                .andExpect(content().string(containsString("Reload the confirmation page")));
        mvc.perform(editorPost(optionDelete).param("revision", staleOptionRev))
                .andExpect(redirectedUrl("/staff/editor/questionnaire"));
        entities.flush();
        entities.clear();
        assertThat(entities.createQuery(
                        "select count(m) from QuestionnaireProfileMapping m where m.option.id = :id", Long.class)
                .setParameter("id", firstOptionId).getSingleResult()).isZero();

        // Deleting 1 of 6 active questions removes its options/mappings and marks definition unavailable
        var pace = questions.findByKey("traveler-pace").orElseThrow();
        String questionDelete = editorQuestionPath(pace) + "/delete";
        mvc.perform(editorPost(questionDelete).param("revision", editorRevision(questionDelete)))
                .andExpect(redirectedUrl("/staff/editor/questionnaire"));
        entities.flush();
        entities.clear();
        assertThat(questions.findByKey("traveler-pace")).isEmpty();
        assertThat(service.definition().available()).isFalse();

        // Whole-definition delete clears everything in one transaction while preserving scoring weights
        long weightsBefore = service.editorWeights().size();
        String defDelete = "/staff/editor/questionnaire/delete";
        mvc.perform(editorPost(defDelete).param("revision", editorRevision(defDelete)))
                .andExpect(redirectedUrl("/staff/editor/questionnaire"));
        entities.flush();
        entities.clear();
        assertThat(questions.count()).isZero();
        assertThat(service.editorWeights()).hasSize((int) weightsBefore);
        assertThat(service.definition().available()).isFalse();

        // While unavailable: home offers Browse destinations and Request a callback; catalog & callback stay available
        mvc.perform(get("/").cookie(ENGLISH))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("The questionnaire is currently unavailable.")))
                .andExpect(content().string(containsString("href=\"/tours\"")))
                .andExpect(content().string(containsString("Browse destinations")))
                .andExpect(content().string(containsString("href=\"/callback\"")))
                .andExpect(content().string(containsString("Request a callback")));
        mvc.perform(get(ENTRY).cookie(ENGLISH))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("The questionnaire is currently unavailable.")));
        mvc.perform(get("/tours").cookie(ENGLISH)).andExpect(status().isOk());
        mvc.perform(get("/callback").cookie(ENGLISH)).andExpect(status().isOk());

        // Reopen is rejected while invalid (0 active questions)
        String invalidReopenRev = service.editorDefinitionStatus().revision();
        mvc.perform(editorPost("/staff/editor/questionnaire/reopen").param("revision", invalidReopenRev))
                .andExpect(status().isConflict())
                .andExpect(content().string(containsString("Cannot reopen the questionnaire")));
    }

    @Test
    void shouldRejectStaleSessionAndHomeDefinitionsBeforeAcceptingSteps() throws Exception {
        fixture.load();
        accounts.save(StaffAccountFixtures.editor());

        // Case 1: Home page captures definitionRevision before an editor edits a question
        String homeHtml = mvc.perform(get("/").cookie(ENGLISH)).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        var defRevMatcher = Pattern.compile("name=\"definitionRevision\"[^>]*value=\"(\\d+)\"").matcher(homeHtml);
        assertThat(defRevMatcher.find()).isTrue();
        String oldHomeDefRev = defRevMatcher.group(1);

        // Case 2: Mid-flow traveler answers step 1 on the old definition
        var session = enter();
        submitDefault(session, 1);
        long journeysBefore = service.journeyCounts().starts();

        // Editor edits a question (definition stays available, revision bumps)
        var pace = questions.findByKey("traveler-pace").orElseThrow();
        String pacePath = editorQuestionPath(pace);
        mvc.perform(editorPost(pacePath).param("key", pace.key()).param("category", pace.category().name())
                        .param("answerType", pace.answerType().name()).param("order", Integer.toString(pace.displayOrder()))
                        .param("active", "true").param("required", "false")
                        .param("hy", "Նոր տեմպ").param("en", "Updated pace").param("ru", "Новый темп")
                        .param("revision", editorRevision(pacePath)))
                .andExpect(redirectedUrl("/staff/editor/questionnaire"));

        // Home submission with stale definitionRevision is rejected before creating a journey or accepting step 1
        mvc.perform(post(step(1)).with(csrf()).cookie(ENGLISH)
                        .param("questionKey", "traveler-interests")
                        .param("choices", "cultural-heritage")
                        .param("definitionRevision", oldHomeDefRev))
                .andExpect(status().isOk())
                .andExpect(view().name("questionnaire/step"))
                .andExpect(content().string(containsString("The questionnaire was updated while you were answering.")));
        assertThat(service.journeyCounts().starts()).isEqualTo(journeysBefore);

        // Mid-flow submission on step 2 with stale session definition is rejected before accepting step 2
        mvc.perform(answer(session, 2, "pace").param("choices", "relaxed").cookie(ENGLISH))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("The questionnaire was updated while you were answering.")));
        assertThat(state(session).answers).isEmpty();
        assertThat(state(session).definitionRevision).isEqualTo(service.definition().revision());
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

    private void feature(TourTemplate tour) {
        var original = TourEditorService.TemplateValues.from(tour);
        tourEditor.updateTemplate(tour.id(), original,
                new TourEditorService.TemplateDetails(tour.pace(), tour.suitableMonths(), true));
    }

    private TourTemplate publish(String title, String tag, TourLanguage language) {
        var template = templates.save(new TourTemplate(TourPace.RELAXED, Set.copyOf(tags.findByCodeIn(Set.of(tag))),
                Set.of(5)));
        if (defaultDestination == null) {
            var region = regions.save(new Region("test-region",
                    new DestinationNames("Շրջան", "Region", "Регион"), 1, null));
            defaultDestination = countries.save(new Country(region, "test-country",
                    new DestinationNames("Երկիր", "Country", "Страна"), 1, null));
        }
        template.assignCountries(Set.of(defaultDestination));
        publishLanguageEdition(template, title, language);
        return template;
    }

    private void publishLanguageEdition(TourTemplate template, String title, TourLanguage language) {
        translations.save(new TourLanguageEdition(template, language, LanguageEditionStatus.PUBLISHED,
                title, "Summary", "Travelers", "Experience", switch (language) {
            case EN -> "Day 1: [[forest-trail|Forest trail]]";
            case RU -> "[[forest-trail|Лесная тропа]]";
            case HY -> "[[forest-trail|Անտառային արահետ]]";
        }));
    }
}
