package am.mghon._43.questionnaire;

import am.mghon._43.PostgresIntegrationTest;
import am.mghon._43.catalog.*;
import jakarta.servlet.http.Cookie;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;
import org.junit.jupiter.api.Test;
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

import java.util.Comparator;
import java.util.List;
import java.util.Set;
import java.util.stream.Stream;

import static am.mghon._43.catalog.TourLanguage.EN;
import static am.mghon._43.catalog.TranslationStatus.PUBLISHED;
import static org.assertj.core.api.Assertions.assertThat;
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
class ExternalIdentifierContractTest {
    @Container
    static final PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:17-alpine");
    private static final Cookie ENGLISH = new Cookie("language", "en");
    private final MockHttpSession session = new MockHttpSession();
    private final MockMvc mvc;
    private final QuestionnaireFixtureLoader fixture;
    private final QuestionnaireQuestionRepository questions;
    private final RegionRepository regions;
    private final CountryRepository countries;
    private final TagRepository tags;
    private final TourTemplateRepository templates;
    private final TourTranslationRepository translations;

    @Autowired
    ExternalIdentifierContractTest(MockMvc mvc, QuestionnaireFixtureLoader fixture, QuestionnaireQuestionRepository questions,
                                   RegionRepository regions, CountryRepository countries, TagRepository tags,
                                   TourTemplateRepository templates, TourTranslationRepository translations) {
        this.mvc = mvc;
        this.fixture = fixture;
        this.questions = questions;
        this.regions = regions;
        this.countries = countries;
        this.tags = tags;
        this.templates = templates;
        this.translations = translations;
    }

    @DynamicPropertySource
    static void databaseProperties(DynamicPropertyRegistry properties) {
        properties.add("spring.datasource.url", postgres::getJdbcUrl);
        properties.add("spring.datasource.username", postgres::getUsername);
        properties.add("spring.datasource.password", postgres::getPassword);
    }

    @Test
    void shouldRankEligibleTiesByCreationOrderAndFollowOnlyDisplayedTourReferences() throws Exception {
        fixture.load();
        var region = regions.save(new Region("caucasus", new DestinationNames("Կովկաս", "Caucasus", "Кавказ"), 1, null));
        var armenia = countries.save(new Country(region, "armenia",
                new DestinationNames("Հայաստան", "Armenia", "Армения"), 1, null));
        var georgia = countries.save(new Country(region, "georgia",
                new DestinationNames("Վրաստան", "Georgia", "Грузия"), 2, null));
        var geography = questions.findByKey("traveler-region").orElseThrow();
        geography.addOption("visit-armenia", 2, "Հայաստան", "Armenia", "Армения").assignCountryTarget(armenia);
        questions.saveAndFlush(geography);

        var heritage = Set.copyOf(tags.findByCodeIn(Set.of("cultural-heritage")));
        var candidates = Stream.generate(() -> new TourTemplate(TourPace.RELAXED, heritage, Set.of(5)))
                .limit(6).sorted(Comparator.comparing(TourTemplate::publicId).reversed()).toList();
        for (int i = 0; i < candidates.size(); i++) {
            var tour = candidates.get(i);
            tour.assignCountries(Set.of(i == 0 ? georgia : armenia));
            templates.save(tour);
            translations.save(new TourTranslation(tour, EN, i == 1 ? TranslationStatus.WITHDRAWN : PUBLISHED,
                    "Heritage " + i, "Summary", "Audience", "Experience", "Forest trail"));
        }

        var page = completeQuestionnaire("visit-armenia");
        var cards = page.select("#questionnaire-content ol > li");
        assertThat(cards.select("h2").eachText()).containsExactly("Heritage 2", "Heritage 3", "Heritage 4");
        for (int i = 0; i < cards.size(); i++) {
            var card = cards.get(i);
            var id = candidates.get(i + 2).publicId().toString();
            assertThat(card.select("ul li").eachText()).containsExactly("Cultural heritage");
            String href = card.expectFirst("h2 a").attr("href");
            assertThat(href).isEqualTo("/tours/" + id);
            assertThat(open(href).expectFirst("h1").text()).isEqualTo("Heritage " + (i + 2));
            var form = card.expectFirst("form");
            assertThat(form.expectFirst("[name=tourPublicId]").val()).isEqualTo(id);
            assertThat(form.attr("action")).isEqualTo("/questionnaire/results#itinerary-preview-" + id);
            assertThat(form.attr("hx-target")).isEqualTo("#itinerary-editor-" + id);
            assertThat(form.attr("hx-select")).isEqualTo(form.attr("hx-target"));
            assertThat(card.select(form.attr("hx-target"))).hasSize(1);
            assertThat(card.expectFirst("a[href^=/callback]").attr("href")).contains("tourPublicId=" + id);
        }

        var form = cards.getFirst().expectFirst("form");
        var excluded = candidates.getLast().publicId().toString();
        form.expectFirst("[name=tourPublicId]").val(excluded);
        mvc.perform(submit(form).header("HX-Request", "true").param("partySize", "8"))
                .andExpect(header().string("HX-Reselect", "#questionnaire-content"))
                .andExpect(result -> {
                    var content = Jsoup.parse(result.getResponse().getContentAsString()).expectFirst("#questionnaire-content");
                    assertThat(content.select("[role=alert]")).hasSize(1);
                    assertThat(content.outerHtml()).doesNotContain(excluded);
                    assertThat(content.select("[name=partySize]").eachAttr("value")).containsExactly("1", "1", "1");
                });
    }

    @Test
    void shouldOfferAReferralWithoutATourAfterRejectingANumericAnswer() throws Exception {
        fixture.load();
        var question = questions.findByKey("traveler-interests").orElseThrow();
        var first = open("/").expectFirst("form[action=/questionnaire/steps/1]");
        var response = mvc.perform(submit(first).header("HX-Request", "true")
                        .param("choices", question.activeOptions().getFirst().id().toString()))
                .andExpect(status().isOk()).andReturn().getResponse();
        var error = Jsoup.parse(response.getContentAsString()).expectFirst("#questionnaire-content");
        assertThat(error.select("[role=alert]")).hasSize(1);
        assertThat(error.expectFirst("[name=questionKey]").val()).isEqualTo("traveler-interests");
        assertThat(error.select("[name=choices]").eachAttr("value"))
                .containsExactly("cultural-heritage", "natural-landscapes", "local-cuisine");

        var page = completeQuestionnaire("no-preference");
        var referral = page.expectFirst("#questionnaire-content a[href^=/callback]").attr("href");
        assertThat(referral).startsWith("/callback?questionnaire=true&revision=").doesNotContain("tour", "selectionRevision");
        var callback = open(referral).expectFirst("#inquiry-form");
        assertThat(callback.expectFirst("[name=questionnaire]").val()).isEqualTo("true");
        assertThat(callback.select("[name=tourPublicId]").eachAttr("value")).allMatch(String::isEmpty);
        assertThat(callback.select("[name=templateId], [name=tourTemplateId], [name=optionKeys]")).isEmpty();
    }

    private Document completeQuestionnaire(String destination) throws Exception {
        var next = mvc.perform(get("/questionnaire").session(session)).andExpect(redirectedUrl("/questionnaire/steps/1"))
                .andReturn().getResponse().getRedirectedUrl();
        record Answer(String question, String choice) {
        }
        var answers = List.of(new Answer("interests", "cultural-heritage"), new Answer("pace", null),
                new Answer("budget", null), new Answer("group", "no-preference"),
                new Answer("region", destination), new Answer("dates", null));
        for (int i = 0; i < answers.size(); i++) {
            var answer = answers.get(i);
            var form = open(next).expectFirst("#questionnaire-content form");
            assertThat(form.attr("action")).isEqualTo("/questionnaire/steps/" + (i + 1));
            assertThat(form.expectFirst("[name=questionKey]").val()).isEqualTo("traveler-" + answer.question());
            assertThat(form.select("[name=choices]").eachAttr("value")).noneMatch(value -> value.matches("[0-9]+"));
            var request = submit(form);
            if (answer.choice() != null) {
                request.param("choices", form.expectFirst("[name=choices][value=" + answer.choice() + "]").val());
            } else {
                request.param("skip", form.expectFirst("button[name=skip]").val());
            }
            next = mvc.perform(request).andExpect(status().is3xxRedirection()).andReturn().getResponse().getRedirectedUrl();
        }
        assertThat(next).isEqualTo("/questionnaire/results");
        return open(next);
    }

    private MockHttpServletRequestBuilder submit(Element form) {
        var request = post(form.hasAttr("hx-post") ? form.attr("hx-post") : form.attr("action")).session(session).cookie(ENGLISH);
        form.select("input[type=hidden]").forEach(input -> request.param(input.attr("name"), input.val()));
        return request;
    }

    private Document open(String href) throws Exception {
        return Jsoup.parse(mvc.perform(get(href).session(session).cookie(ENGLISH)).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString());
    }
}
