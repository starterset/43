package am.mghon._43.questionnaire;

import am.mghon._43.PostgresIntegrationTest;
import am.mghon._43.PublicIdentifierFixtures;
import am.mghon._43.catalog.*;
import am.mghon._43.media.InlineImageRenderer;
import am.mghon._43.media.MediaService;
import am.mghon._43.media.MediaVariantKind;
import jakarta.servlet.http.Cookie;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Attribute;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.annotation.Transactional;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.postgresql.PostgreSQLContainer;

import java.time.Instant;
import java.util.*;
import java.util.stream.Stream;

import static am.mghon._43.catalog.TourLanguage.*;
import static am.mghon._43.catalog.LanguageEditionStatus.PUBLISHED;
import static org.assertj.core.api.Assertions.assertThat;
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
    private final TourLanguageEditionRepository translations;
    private final JdbcClient jdbc;
    private final InlineImageRenderer inlineImageRenderer;

    @Autowired
    ExternalIdentifierContractTest(MockMvc mvc, QuestionnaireFixtureLoader fixture, QuestionnaireQuestionRepository questions,
                                   RegionRepository regions, CountryRepository countries, TagRepository tags,
                                   TourTemplateRepository templates, TourLanguageEditionRepository translations,
                                   JdbcClient jdbc, InlineImageRenderer inlineImageRenderer) {
        this.mvc = mvc;
        this.fixture = fixture;
        this.questions = questions;
        this.regions = regions;
        this.countries = countries;
        this.tags = tags;
        this.templates = templates;
        this.translations = translations;
        this.jdbc = jdbc;
        this.inlineImageRenderer = inlineImageRenderer;
    }

    @DynamicPropertySource
    static void databaseProperties(DynamicPropertyRegistry properties) {
        properties.add("spring.datasource.url", postgres::getJdbcUrl);
        properties.add("spring.datasource.username", postgres::getUsername);
        properties.add("spring.datasource.password", postgres::getPassword);
    }

    private static void assertOpaqueSubmissionKey(Document inquiry, UUID expectedTourPublicId) {
        String[] parts = inquiry.expectFirst("#inquiry-form [name=submissionKey]").val().split("~", -1);
        assertThat(parts.length).isIn(4, 6);
        UUID.fromString(parts[0]);
        Instant.parse(parts[1]);
        assertThat(parts[2]).isEqualTo("1");
        if (parts.length == 6) {
            UUID.fromString(parts[3]);
            if (expectedTourPublicId != null) {
                assertThat(UUID.fromString(parts[4])).isEqualTo(expectedTourPublicId);
            }
        }
        assertThat(parts[parts.length - 1]).matches("[A-Za-z0-9_-]{43}");
    }

    private static void assertNoNumericResourceReferences(Element page, PublicIdentifierFixtures.Fixture fixture) {
        var references = List.of(fixture.region(), fixture.country(), fixture.subregion(), fixture.tag(),
                fixture.tour(), fixture.seasonalRate(), fixture.tourOption(), fixture.question(),
                fixture.questionOption(), fixture.profileMapping(), fixture.service(), fixture.article(),
                fixture.mediaImage(), fixture.inquiry());
        for (Element element : page.getAllElements()) {
            for (Attribute attribute : element.attributes()) {
                String name = attribute.getKey().toLowerCase(Locale.ROOT);
                if (Set.of("href", "action", "src", "hx-get", "hx-post", "data-source-url").contains(name)) {
                    String path = attribute.getValue().split("[?#]", 2)[0];
                    if (path.startsWith("/tours/") || path.startsWith("/services/") || path.startsWith("/blog/")
                            || path.startsWith("/media/") || path.startsWith("/staff/editor/")
                            || path.startsWith("/staff/agent/")) {
                        for (var reference : references) {
                            assertThat(path).as("external resource path in %s", name)
                                    .doesNotMatch(".*(?:^|/)" + reference.id() + "(?:/|$).*");
                        }
                    }
                } else if (name.startsWith("data-") && name.contains("id")) {
                    assertNotNumericIdentifierValue(attribute.getValue(), references, name);
                } else if (name.equals("value") && element.normalName().equals("input")
                        && "hidden".equalsIgnoreCase(element.attr("type"))
                        && element.attr("name").toLowerCase(Locale.ROOT).contains("id")) {
                    assertNotNumericIdentifierValue(attribute.getValue(), references, element.attr("name"));
                }
            }
        }
    }

    private static void assertNotNumericIdentifierValue(String value, List<PublicIdentifierFixtures.Ref> references,
                                                        String field) {
        for (var reference : references) {
            assertThat(value).as("external identifier value for %s", field)
                    .isNotEqualTo(Long.toString(reference.id()));
        }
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
            translations.save(new TourLanguageEdition(tour, EN, i == 1 ? LanguageEditionStatus.WITHDRAWN : PUBLISHED,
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
            String callback = card.expectFirst("a[href^=/callback]").attr("href");
            assertThat(callback).contains("tourPublicId=" + id);
            var inquiry = open(callback);
            assertThat(inquiry.expectFirst("#inquiry-form [name=tourPublicId]").val()).isEqualTo(id);
            assertOpaqueSubmissionKey(inquiry, UUID.fromString(id));
        }

        var form = cards.getFirst().expectFirst("form");
        var excluded = candidates.getLast().publicId().toString();
        form.expectFirst("[name=tourPublicId]").val(excluded);
        var response = mvc.perform(submit(form).header("HX-Request", "true").param("partySize", "8"))
                .andExpect(header().string("HX-Reselect", "#questionnaire-content"))
                .andReturn().getResponse();
        var knownIdentifiers = PublicIdentifierFixtures.seed(jdbc);
        var content = Jsoup.parse(response.getContentAsString()).expectFirst("#questionnaire-content");
        assertThat(content.select("[role=alert]")).hasSize(1);
        assertNoNumericResourceReferences(content, knownIdentifiers);
        assertThat(content.outerHtml()).doesNotContain(excluded);
        assertThat(content.select("[name=partySize]").eachAttr("value")).containsExactly("1", "1", "1");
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
        assertThat(jdbc.sql("SELECT count(*) FROM questionnaire_journey").query(Long.class).single()).isZero();

        var page = completeQuestionnaire("no-preference");
        var referral = page.expectFirst("#questionnaire-content a[href^=/callback]").attr("href");
        assertThat(referral).startsWith("/callback?questionnaire=true&revision=").doesNotContain("tour", "selectionRevision");
        var callback = open(referral).expectFirst("#inquiry-form");
        assertThat(callback.expectFirst("[name=questionnaire]").val()).isEqualTo("true");
        assertThat(callback.select("[name=tourPublicId]").eachAttr("value")).allMatch(String::isEmpty);
        assertThat(callback.select("[name=templateId], [name=tourTemplateId], [name=optionKeys]")).isEmpty();
        var knownIdentifiers = PublicIdentifierFixtures.seed(jdbc);
        assertNoNumericResourceReferences(error, knownIdentifiers);
    }

    @Test
    void shouldFollowLocalizedPublicLinksAndFormsUsingOnlyPublicReferences() throws Exception {
        var identifiers = seedPublishedResources();
        ensureStaffAccounts();
        String tourPath = "/tours/" + identifiers.tour().publicId();
        String regionPath = "/tours/regions/" + identifiers.region().publicId();
        String countryPath = regionPath + "/countries/" + identifiers.country().publicId();
        String servicePath = "/services/" + identifiers.service().publicId();
        String articlePath = "/blog/" + identifiers.article().publicId();
        String regionEditorPath = "/staff/editor/destinations/" + identifiers.region().publicId();
        String tourEditorPath = "/staff/editor/tours/" + identifiers.tour().publicId();
        String serviceEditorPath = "/staff/editor/services/" + identifiers.service().publicId();
        String articleEditorPath = "/staff/editor/blog/" + identifiers.article().publicId();
        String tagEditorPath = "/staff/editor/tags/" + identifiers.tag().publicId();

        for (String language : List.of("hy", "en", "ru")) {
            var cookie = new Cookie("language", language);
            var tourIndex = openLocalized("/tours/all", cookie, null);
            var tourLink = tourIndex.selectFirst("a[href='" + tourPath + "']");
            assertThat(tourLink).isNotNull();
            assertThat(tourLink.attr("href")).isEqualTo(tourPath);
            var tourDetail = openLocalized(tourLink.attr("href"), cookie, null);
            assertThat(tourDetail.expectFirst("h1").text()).isEqualTo("Identifier tour " + language);
            var tourCallback = tourDetail.select("a[href^=/callback]").stream()
                    .map(link -> link.attr("href"))
                    .filter(href -> href.contains("tourPublicId=" + identifiers.tour().publicId()))
                    .findFirst().orElseThrow();
            var tourInquiry = openLocalized(tourCallback, cookie, null);
            assertThat(tourInquiry.expectFirst("#inquiry-form [name=tourPublicId]").val())
                    .isEqualTo(identifiers.tour().publicId().toString());
            assertOpaqueSubmissionKey(tourInquiry, null);

            var regionsPage = openLocalized("/tours", cookie, null);
            var regionLink = regionsPage.selectFirst("a[href='" + regionPath + "']");
            assertThat(regionLink).isNotNull();
            var regionPage = openLocalized(regionLink.attr("href"), cookie, null);
            var countryLink = regionPage.selectFirst("a[href='" + countryPath + "']");
            assertThat(countryLink).isNotNull();
            var countryPage = openLocalized(countryLink.attr("href"), cookie, null);
            assertThat(countryPage.select("a[href='" + tourPath + "']")).hasSize(1);

            var servicesPage = openLocalized("/services", cookie, null);
            var serviceLink = servicesPage.selectFirst("a[href^='" + servicePath + "']");
            assertThat(serviceLink).isNotNull();
            assertThat(java.net.URI.create(serviceLink.attr("href")).getPath()).isEqualTo(servicePath);
            var servicePage = openLocalized(serviceLink.attr("href"), cookie, null);
            assertThat(servicePage.expectFirst("h1").text()).isEqualTo("Identifier service " + language);
            var serviceCallback = servicePage.select("a[href^=/callback]").stream()
                    .map(link -> link.attr("href"))
                    .filter(href -> href.contains("serviceId=" + identifiers.service().publicId()))
                    .findFirst().orElseThrow();
            var serviceInquiry = openLocalized(serviceCallback, cookie, null);
            assertThat(serviceInquiry.expectFirst("#inquiry-form [name=serviceId]").val())
                    .isEqualTo(identifiers.service().publicId().toString());
            assertOpaqueSubmissionKey(serviceInquiry, null);

            var blogIndex = openLocalized("/blog", cookie, null);
            var articleLink = blogIndex.selectFirst("a[href^='" + articlePath + "']");
            assertThat(articleLink).isNotNull();
            assertThat(java.net.URI.create(articleLink.attr("href")).getPath()).isEqualTo(articlePath);
            var articlePage = openLocalized(articleLink.attr("href"), cookie, null);
            assertThat(articlePage.expectFirst("h1").text()).isEqualTo("Identifier article " + language);

            var destinationsEditor = openLocalized("/staff/editor/destinations", cookie, "editor");
            var regionEditorLink = destinationsEditor.selectFirst("a[href='" + regionEditorPath + "']");
            assertThat(regionEditorLink).isNotNull();
            var regionEditor = openLocalized(regionEditorLink.attr("href"), cookie, "editor");

            var toursEditor = openLocalized("/staff/editor/tours", cookie, "editor");
            assertThat(toursEditor.select("a[href='" + tourEditorPath + "']")).isNotEmpty();
            var tourEditor = openLocalized(tourEditorPath, cookie, "editor");

            var servicesEditor = openLocalized("/staff/editor/services", cookie, "editor");
            assertThat(servicesEditor.select("a[href='" + serviceEditorPath + "']")).isNotEmpty();
            var serviceEditor = openLocalized(serviceEditorPath, cookie, "editor");

            var blogEditor = openLocalized("/staff/editor/blog", cookie, "editor");
            assertThat(blogEditor.select("a[href='" + articleEditorPath + "']")).isNotEmpty();
            var articleEditor = openLocalized(articleEditorPath, cookie, "editor");

            var tagsEditor = openLocalized("/staff/editor/tags", cookie, "editor");
            assertThat(tagsEditor.select("a[href='" + tagEditorPath + "']")).isNotEmpty();
            var tagEditor = openLocalized(tagEditorPath, cookie, "editor");

            for (Document page : List.of(tourIndex, tourDetail, tourInquiry, regionsPage, regionPage, countryPage,
                    servicesPage, servicePage, serviceInquiry, blogIndex, articlePage, destinationsEditor, regionEditor,
                    toursEditor, tourEditor, servicesEditor, serviceEditor, blogEditor, articleEditor, tagsEditor,
                    tagEditor)) {
                assertNoNumericResourceReferences(page, identifiers);
            }
        }

        mvc.perform(get("/callback").param("serviceId", Long.toString(identifiers.service().id()))
                        .param("lang", "en"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void shouldRetireNumericResourceRoutesAndEnforceRolesForKnownPublicUuids() throws Exception {
        var identifiers = seedPublishedResources();
        ensureStaffAccounts();
        String tourPath = "/tours/" + identifiers.tour().publicId();
        String editorTourPath = "/staff/editor/tours/" + identifiers.tour().publicId();

        for (String path : List.of(
                "/tours/" + identifiers.tour().id(),
                "/tours/regions/" + identifiers.region().id(),
                "/tours/regions/" + identifiers.region().id() + "/countries/" + identifiers.country().id(),
                "/services/" + identifiers.service().id(),
                "/blog/" + identifiers.article().id())) {
            assertRetiredReference(path, null);
        }
        for (String path : List.of(
                "/staff/editor/destinations/" + identifiers.region().id(),
                "/staff/editor/destinations/" + identifiers.region().id() + "/countries/" + identifiers.country().id(),
                "/staff/editor/destinations/" + identifiers.region().id() + "/countries/"
                        + identifiers.country().id() + "/subregions/" + identifiers.subregion().id(),
                "/staff/editor/tours/" + identifiers.tour().id(),
                "/staff/editor/tours/" + identifiers.tour().id() + "/rates/" + identifiers.seasonalRate().id(),
                "/staff/editor/tours/" + identifiers.tour().id() + "/options/" + identifiers.tourOption().id(),
                "/staff/editor/tags/" + identifiers.tag().id(),
                "/staff/editor/services/" + identifiers.service().id(),
                "/staff/editor/blog/" + identifiers.article().id(),
                "/staff/editor/blog/" + identifiers.article().id() + "/translations/EN")) {
            assertRetiredReference(path, "editor");
        }
        assertRetiredReference("/staff/agent/inquiries/" + identifiers.inquiry().id(), "agent");
        assertRetiredReference("/media/" + identifiers.mediaImage().id() + "/detail/" + "a".repeat(64) + ".jpg", null);
        assertRetiredReference("/staff/editor/media/" + identifiers.mediaImage().id() + "/detail", "editor");

        for (String code : List.of("hy", "en", "ru")) {
            var language = new Cookie("language", code);
            mvc.perform(get(tourPath).cookie(language)).andExpect(status().isOk());
            mvc.perform(get(tourPath).cookie(language).with(user("agent"))).andExpect(status().isOk());
            mvc.perform(get(editorTourPath).cookie(language)).andExpect(redirectedUrl("/staff/login"));
            mvc.perform(get(editorTourPath).cookie(language).with(user("agent"))).andExpect(status().isForbidden());
            mvc.perform(get(editorTourPath).cookie(language).with(user("editor"))).andExpect(status().isOk());
            mvc.perform(get(editorTourPath).cookie(language).with(user("both"))).andExpect(status().isOk());

            String unknownInquiry = "/staff/agent/inquiries/" + UUID.randomUUID();
            mvc.perform(get("/staff/agent/inquiries/" + identifiers.inquiry().publicId()).cookie(language))
                    .andExpect(redirectedUrl("/staff/login"));
            mvc.perform(get("/staff/agent/inquiries/" + identifiers.inquiry().publicId()).cookie(language)
                            .with(user("editor")))
                    .andExpect(status().isForbidden());
            mvc.perform(get(unknownInquiry).cookie(language).with(user("agent"))).andExpect(status().isNotFound());
            mvc.perform(get(unknownInquiry).cookie(language).with(user("both"))).andExpect(status().isNotFound());
            mvc.perform(post("/staff/agent/inquiries/" + identifiers.inquiry().publicId() + "/claim")
                            .cookie(language).with(user("agent")))
                    .andExpect(status().isForbidden());
        }
    }

    @Test
    void shouldRenderInlineMediaMarkersWithThePublicMediaUuid() {
        var identifiers = PublicIdentifierFixtures.seed(jdbc);
        var variant = new MediaService.VariantMetadata(identifiers.mediaImage().id(),
                identifiers.mediaImage().publicId(), MediaVariantKind.INLINE, 1, "a".repeat(64),
                640, 360, 12_000, 80, Instant.EPOCH);
        var image = new MediaService.BodyImage(identifiers.mediaImage().id(), identifiers.mediaImage().publicId(),
                0, "b".repeat(64), Instant.EPOCH, "Accessible description", "Caption", List.of(variant));

        var page = Jsoup.parseBodyFragment(inlineImageRenderer.render(
                "<p>Story</p><p>[image:" + identifiers.mediaImage().publicId() + "]</p>", List.of(image)));
        assertThat(page.expectFirst("figure img").attr("src")).isEqualTo(variant.publicUrl());
        assertThat(page.expectFirst("figure a").attr("href")).isEqualTo(variant.publicUrl());
        assertThat(variant.publicUrl()).startsWith("/media/" + identifiers.mediaImage().publicId() + "/");
        assertNoNumericResourceReferences(page, identifiers);
    }

    private PublicIdentifierFixtures.Fixture seedPublishedResources() {
        var identifiers = PublicIdentifierFixtures.seed(jdbc);
        var tour = templates.findById(identifiers.tour().id()).orElseThrow();
        for (var language : List.of(HY, EN, RU)) {
            String code = language.name().toLowerCase(Locale.ROOT);
            translations.saveAndFlush(new TourLanguageEdition(tour, language, PUBLISHED,
                    "Identifier tour " + code, "Summary", "Audience", "Experience", "Itinerary"));
            jdbc.sql("""
                            INSERT INTO service_translation
                                (service_template_id, language, status, title, summary, description, call_to_action)
                            VALUES (:id, :language, 'PUBLISHED', :title, 'Summary', 'Description', 'Request a quote')
                            """).param("id", identifiers.service().id()).param("language", language.name())
                    .param("title", "Identifier service " + code).update();
            jdbc.sql("""
                            INSERT INTO blog_translation (blog_article_id, language, status, title, summary, body)
                            VALUES (:id, :language, 'PUBLISHED', :title, 'Summary', 'Article body')
                            """).param("id", identifiers.article().id()).param("language", language.name())
                    .param("title", "Identifier article " + code).update();
        }
        return identifiers;
    }

    private void ensureStaffAccounts() {
        ensureStaffAccount("editor", List.of("editor"));
        ensureStaffAccount("agent", List.of("agent"));
        ensureStaffAccount("both", List.of("editor", "agent"));
    }

    private void ensureStaffAccount(String login, List<String> roles) {
        long id = jdbc.sql("""
                INSERT INTO staff_account (login, password_hash, enabled)
                VALUES (:login, '{noop}unused', true) RETURNING id
                """).param("login", login).query(Long.class).single();
        for (String role : roles) {
            jdbc.sql("INSERT INTO staff_account_role (account_id, role) VALUES (:id, :role)")
                    .param("id", id).param("role", role).update();
        }
    }

    private void assertRetiredReference(String path, String login) throws Exception {
        var request = get(path);
        if (login != null) {
            request.with(user(login));
        }
        var response = mvc.perform(request).andExpect(status().isNotFound()).andReturn().getResponse();
        assertThat(response.getHeader("Location")).isNull();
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
        return openLocalized(href, ENGLISH, null);
    }

    private Document openLocalized(String href, Cookie language, String login) throws Exception {
        var request = get(href).session(session).cookie(language);
        if (login != null) {
            request.with(user(login));
        }
        return Jsoup.parse(mvc.perform(request).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString());
    }
}
