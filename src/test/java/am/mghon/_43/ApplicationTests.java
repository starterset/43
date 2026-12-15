package am.mghon._43;

import am.mghon._43.blog.BlogEditorService;
import am.mghon._43.blog.BlogService;
import am.mghon._43.catalog.*;
import am.mghon._43.inquiry.InquiryDetailsRepository;
import am.mghon._43.inquiry.InquiryRepository;
import am.mghon._43.inquiry.InquiryWorkflowRepository;
import am.mghon._43.inquiry.LeadNotificationRepository;
import am.mghon._43.pages.SitePageEditorService;
import am.mghon._43.pages.SitePageService;
import am.mghon._43.questionnaire.QuestionnaireDefinitionRepository;
import am.mghon._43.questionnaire.QuestionnaireJourneyRepository;
import am.mghon._43.questionnaire.QuestionnaireQuestionRepository;
import am.mghon._43.questionnaire.QuestionnaireScoringWeightRepository;
import am.mghon._43.showcase.ServiceEditorService;
import am.mghon._43.showcase.ServiceShowcaseService;
import am.mghon._43.staff.StaffAccountFixtures;
import am.mghon._43.staff.StaffAccountRepository;
import jakarta.servlet.RequestDispatcher;
import jakarta.servlet.http.Cookie;
import org.jsoup.Jsoup;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.util.List;
import java.util.Locale;
import java.util.Optional;

import static am.mghon._43.HtmlMatchers.hasElement;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.*;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties = {
        "spring.autoconfigure.exclude=org.springframework.boot.jdbc.autoconfigure.DataSourceAutoConfiguration",
        "inquiry.retention.cron=-",
        "inquiry.notifications.scheduled=false"
})
@AutoConfigureMockMvc
class ApplicationTests {
    @Autowired
    private MockMvc mvc;

    @MockitoBean
    private BlogService blog;
    @MockitoBean
    private BlogEditorService blogEditor;
    @MockitoBean
    private SitePageService sitePages;
    @MockitoBean
    private SitePageEditorService sitePageEditor;
    @MockitoBean
    private ServiceShowcaseService showcase;
    @MockitoBean
    private ServiceEditorService serviceEditor;

    @MockitoBean
    private InquiryRepository reservations;
    @MockitoBean
    private InquiryDetailsRepository inquiries;
    @MockitoBean
    private InquiryWorkflowRepository inquiryWorkflows;
    @MockitoBean
    private LeadNotificationRepository notifications;
    @MockitoBean
    private StaffAccountRepository staffAccounts;
    @MockitoBean
    private SeasonalRateRepository seasonalRates;
    @MockitoBean
    private TagRepository tags;
    @MockitoBean
    private TagTypeRepository tagTypes;
    @MockitoBean
    private TourTemplateRepository tourTemplates;
    @MockitoBean
    private TourOptionRepository tourOptions;
    @MockitoBean
    private TourTranslationRepository tourTranslations;
    @MockitoBean
    private RegionRepository regions;
    @MockitoBean
    private CountryRepository countries;
    @MockitoBean
    private SubregionRepository subregions;
    @MockitoBean
    private QuestionnaireScoringWeightRepository scoringWeights;
    @MockitoBean
    private QuestionnaireJourneyRepository journeys;
    @MockitoBean
    private QuestionnaireQuestionRepository questions;
    @MockitoBean
    private QuestionnaireDefinitionRepository questionnaireDefinitions;

    @Test
    void shouldRenderArmenianByDefaultEvenWithEnglishAcceptLanguage() throws Exception {
        mvc.perform(get("/").header("Accept-Language", "en"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("lang=\"hy\"")))
                .andExpect(content().string(containsString("Անհատական ուղևորություններ")))
                .andExpect(content().string(containsString("<span>Աշխատակիցների մուտք</span>")))
                .andExpect(content().string(matchesPattern(
                        "(?s).*<a(?=[^>]*href=\"/staff/login\\?lang=hy\")[^>]*title=\"Աշխատակիցների մուտք\"[^>]*>.*")))
                .andExpect(content().string(matchesPattern(
                        "(?s).*<section[^>]*>.*?home-landscape\\.webp.*?"
                                + "Լուսանկարը՝ Վահե Ավետիքյանի / 43Մղոն</p>\\s*</section>.*")))
                .andExpect(hasElement("summary.site-language-trigger[title=Հայերեն] > img[src='/assets/flag-hy.png'][alt=Հայերեն]"))
                .andExpect(content().string(matchesPattern(
                        "(?s).*<a(?=[^>]*hreflang=\"en\")[^>]*title=\"English\"[^>]*>.*")))
                .andExpect(content().string(containsString("<link rel=\"stylesheet\" href=\"/assets/tailwind.css\">")))
                .andExpect(content().string(containsString("<script defer src=\"/assets/htmx.min.js\"></script>")))
                .andExpect(content().string(matchesPattern(
                        "(?s).*<body[^>]*>\\s*<a\\b[^>]*href=\"#main-content\"[^>]*>[^<]+</a>"
                                + "\\s*<header\\b[^>]*>.*?</header>\\s*<main\\b[^>]*id=\"main-content\"[^>]*>"
                                + ".*?</main>\\s*<footer\\b[^>]*>.*?</footer>.*")));
    }

    @Test
    void shouldSwitchAndRememberEnglishAndRussian() throws Exception {
        for (String language : new String[]{"en", "ru"}) {
            String heading = language.equals("en")
                    ? "Personalized tours in Armenia and abroad"
                    : "Индивидуальные туры по Армении и за рубежом";
            Cookie languageCookie = mvc.perform(get("/").param("lang", language))
                    .andExpect(status().isOk())
                    .andExpect(content().string(containsString(heading)))
                    .andExpect(cookie().value("language", language))
                    .andReturn().getResponse().getCookie("language");
            mvc.perform(get("/").cookie(languageCookie))
                    .andExpect(content().string(containsString("lang=\"" + language + "\"")))
                    .andExpect(content().string(containsString(heading)));
        }
    }

    @Test
    void shouldKeepArmenianForUnsupportedLanguage() throws Exception {
        mvc.perform(get("/").param("lang", "fr"))
                .andExpect(cookie().doesNotExist("language"))
                .andExpect(content().string(containsString("lang=\"hy\"")));
    }

    @Test
    void shouldKeepLandingNavigationAndAnchorsOnTheHomepageOnly() throws Exception {
        mvc.perform(get("/").param("lang", "en"))
                .andExpect(status().isOk())
                .andExpect(hasElement("body.landing-page > header details.site-menu > summary:contains(Menu)"))
                .andExpect(hasElement("header details.site-menu a[href='/tours?lang=en']"))
                .andExpect(hasElement("header a.site-tailor-link[href='#tailor']:contains(Find my tour)"))
                .andExpect(hasElement("#language-switch a[hreflang=en][aria-current=true][href='/?lang=en']"))
                .andExpect(result -> {
                    var document = Jsoup.parse(result.getResponse().getContentAsString());
                    assertThat(document.select(".site-section-links a").eachAttr("href"))
                            .containsExactly("#tailor", "#tours", "#process");
                    for (String id : List.of("tailor", "tours", "process")) {
                        assertThat(document.select("body > main #" + id)).hasSize(1);
                    }
                });
        mvc.perform(get("/tours").param("lang", "en"))
                .andExpect(status().isOk())
                .andExpect(hasElement("header details.site-menu > summary"))
                .andExpect(hasElement("#language-switch a[hreflang=ru][href='/tours?lang=ru']"))
                .andExpect(result -> assertThat(Jsoup.parse(result.getResponse().getContentAsString())
                        .select("body.landing-page, header .site-tailor-link, header .site-section-links")).isEmpty());
    }

    @ParameterizedTest
    @CsvSource({"en, about, contacts", "ru, contacts, about", "hy, '', about"})
    void shouldShowEditorialLinksOnlyWhenPublishedInTheActiveLanguage(
            String language, String published, String unpublished) throws Exception {
        when(sitePages.publishedKeys(Locale.forLanguageTag("en"))).thenReturn(List.of("about"));
        when(sitePages.publishedKeys(Locale.forLanguageTag("ru"))).thenReturn(List.of("contacts"));

        mvc.perform(get("/").param("lang", language))
                .andExpect(status().isOk())
                .andExpect(result -> {
                    var document = Jsoup.parse(result.getResponse().getContentAsString());
                    assertThat(document.select("a[href='/" + unpublished + "?lang=" + language + "']")).isEmpty();
                    if (!published.isEmpty()) {
                        String link = "a[href='/" + published + "?lang=" + language + "']";
                        assertThat(document.select("header .site-menu " + link)).hasSize(1);
                        assertThat(document.select("header .site-utility-links " + link)).hasSize(1);
                        assertThat(document.select("footer " + link)).hasSize(1);
                    } else {
                        assertThat(document.select("a[href='/contacts?lang=hy']")).isEmpty();
                    }
                });
    }

    @Test
    void shouldRenderFourFooterGroupsWithLiveLinksAndPlainTextComingSoonItems() throws Exception {
        mvc.perform(get("/").param("lang", "en"))
                .andExpect(status().isOk())
                .andExpect(hasElement("body > footer .site-footer-brand a[href='/?lang=en']"))
                .andExpect(result -> {
                    var footer = Jsoup.parse(result.getResponse().getContentAsString()).selectFirst("body > footer");
                    assertThat(footer.select("nav > div")).hasSize(2);
                    assertThat(footer.select("a").eachAttr("href")).contains(
                            "/?lang=en", "/tours?lang=en", "/services?lang=en", "/blog?lang=en",
                            "/questionnaire?lang=en", "/callback?lang=en", "/staff/login?lang=en");
                    assertThat(footer.select(".site-footer-coming-soon > p").eachText()).containsExactly("Coming soon");
                    assertThat(footer.select(".site-footer-coming-soon li").eachText())
                            .containsExactly("Privacy", "Cookie Policy", "FAQ", "The Team");
                    assertThat(footer.select(".site-footer-coming-soon a")).isEmpty();
                });
    }

    @ParameterizedTest
    @ValueSource(strings = {"/", "/tours", "/staff/login", "/error"})
    void shouldRenderOneSharedFooterAfterMain(String path) throws Exception {
        var request = get(path).param("lang", "en").accept(MediaType.TEXT_HTML);
        if (path.equals("/error")) {
            request.requestAttr(RequestDispatcher.ERROR_STATUS_CODE, 404);
        }

        mvc.perform(request)
                .andExpect(status().is(path.equals("/error") ? 404 : 200))
                .andExpect(content().string(matchesPattern(
                        "(?s).*<body\\b[^>]*>(?:(?!<footer\\b).)*<main\\b[^>]*>"
                                + "(?:(?!<footer\\b).)*</main>\\s*<footer\\b[^>]*>"
                                + "(?:(?!<footer\\b).)*aria-label=\"Footer page navigation\""
                                + "(?:(?!<footer\\b).)*</footer>\\s*</body>.*")));
    }

    @Test
    void shouldServeLocalAssetsToAnonymousVisitors() throws Exception {
        mvc.perform(get("/assets/tailwind.css")).andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith("text/css"))
                .andExpect(content().string(containsString(".shell-main")))
                .andExpect(content().string(matchesPattern(
                        "(?s).*body\\{[^}]*min-height:100vh[;}].*"
                                + "@supports\\s*\\(min-height:100dvh\\)\\s*\\{\\s*body\\{min-height:100dvh[;}].*")))
                .andExpect(content().string(containsString("body>main{flex-grow:1}")));
        mvc.perform(get("/assets/htmx.min.js")).andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.valueOf("text/javascript")))
                .andExpect(content().string(containsString("2.0.11")));
    }

    @Test
    void shouldShowLocalizedForbiddenCopyToAnonymousVisitors() throws Exception {
        mvc.perform(get("/error").requestAttr(RequestDispatcher.ERROR_STATUS_CODE, 403)
                        .cookie(new Cookie("language", "ru")).accept("text/html"))
                .andExpect(status().isForbidden())
                .andExpect(content().string(containsString("<title>Доступ ограничен</title>")))
                .andExpect(content().string(containsString("У вас нет доступа к этой странице.")))
                .andExpect(content().string(not(containsString("/staff/logout"))));
    }

    @Test
    void shouldOfferLocalizedStaffRecoveryAfterAccessIsDenied() throws Exception {
        var deniedRequest = mvc.perform(get("/staff/editor/tours").with(user("agent").roles("AGENT")))
                .andExpect(status().isForbidden())
                .andReturn().getRequest();

        // The servlet container retains request attributes when it dispatches the error.
        mvc.perform(get("/error").with(user("agent").roles("AGENT"))
                        .requestAttr(RequestDispatcher.ERROR_STATUS_CODE, 403)
                        .requestAttr(RequestDispatcher.ERROR_REQUEST_URI, deniedRequest.getRequestURI())
                        .requestAttr(CsrfToken.class.getName(), deniedRequest.getAttribute(CsrfToken.class.getName()))
                        .cookie(new Cookie("language", "ru")).accept("text/html"))
                .andExpect(status().isForbidden())
                .andExpect(content().string(containsString("<title>Доступ ограничен</title>")))
                .andExpect(content().string(containsString("У вас нет доступа к этой странице.")))
                .andExpect(content().string(containsString("href=\"/staff?lang=ru\"")))
                .andExpect(content().string(containsString("action=\"/staff/logout\"")))
                .andExpect(content().string(containsString("name=\"_csrf\"")));
    }

    @ParameterizedTest
    @CsvSource({
            "hy, Էջը չի գտնվել, Կարող եք վերադառնալ գլխավոր էջ",
            "en, Page not found, You can return to the home page",
            "ru, Страница не найдена, Вы можете вернуться на главную страницу"
    })
    void shouldShowLocalizedNotFoundRecovery(String language, String title, String guidance) throws Exception {
        mvc.perform(get("/error").requestAttr(RequestDispatcher.ERROR_STATUS_CODE, 404)
                        .cookie(new Cookie("language", language)).accept("text/html"))
                .andExpect(status().isNotFound())
                .andExpect(content().string(containsString("<title>" + title + "</title>")))
                .andExpect(content().string(containsString(guidance)))
                .andExpect(content().string(containsString("href=\"/tours?lang=" + language + "\"")))
                .andExpect(content().string(containsString("href=\"/callback?lang=" + language + "\"")));
    }

    @Test
    void shouldKeepServerErrorsGeneric() throws Exception {
        mvc.perform(get("/error").requestAttr(RequestDispatcher.ERROR_STATUS_CODE, 500)
                        .requestAttr(RequestDispatcher.ERROR_EXCEPTION, new IllegalStateException("internal detail"))
                        .accept("text/html"))
                .andExpect(status().isInternalServerError())
                .andExpect(content().string(containsString("<title>Էջն անհասանելի է</title>")))
                .andExpect(content().string(containsString("href=\"/?lang=hy\">Վերադառնալ գլխավոր էջ</a>")))
                .andExpect(content().string(not(containsString("Կարող եք վերադառնալ գլխավոր էջ"))))
                .andExpect(content().string(not(containsString("Այս էջը դիտելու թույլտվություն չունեք"))))
                .andExpect(content().string(not(containsString("internal detail"))));
    }

    @Test
    void shouldRenderNotFoundCopyWhenTheAgentControllerCannotFindTheInquiry() throws Exception {
        when(staffAccounts.findByLogin("agent")).thenReturn(Optional.of(StaffAccountFixtures.agent()));
        mvc.perform(post("/staff/agent/inquiries/1/claim").with(user("agent").roles("AGENT"))
                        .with(csrf()).cookie(new Cookie("language", "en")))
                .andExpect(status().isNotFound())
                .andExpect(model().attribute("status", 404))
                .andExpect(content().string(containsString("<title>Page not found</title>")));
    }

    @Test
    void shouldRenderGenericCopyWhenTheAgentControllerRejectsAnInvalidForm() throws Exception {
        when(staffAccounts.findByLogin("agent")).thenReturn(Optional.of(StaffAccountFixtures.agent()));
        mvc.perform(post("/staff/agent/inquiries/1/transition").with(user("agent").roles("AGENT"))
                        .with(csrf()).cookie(new Cookie("language", "en")))
                .andExpect(status().isBadRequest())
                .andExpect(model().attribute("status", 400))
                .andExpect(content().string(containsString("<title>This page is unavailable</title>")));
    }

    @Test
    void shouldShowStaffLoginInBothNavigationLandmarksForAnonymousVisitors() throws Exception {
        mvc.perform(get("/").param("lang", "en"))
                .andExpect(status().isOk())
                .andExpect(content().string(matchesPattern(
                        "(?s).*<header\\b[^>]*>.*href=\"/staff/login\\?lang=en\".*Staff login.*</header>"
                                + ".*<footer\\b[^>]*>.*href=\"/staff/login\\?lang=en\".*Staff login.*</footer>.*")))
                .andExpect(content().string(containsString("src=\"/assets/logo.jpg\"")));
    }

    @Test
    void shouldShowStaffWorkspaceAndAccountNameInBothNavigationLandmarks() throws Exception {
        mvc.perform(get("/").param("lang", "en").with(user("agency-agent").roles("AGENT")))
                .andExpect(status().isOk())
                .andExpect(content().string(matchesPattern(
                        "(?s).*<header\\b[^>]*>.*href=\"/staff\\?lang=en\".*Staff workspace.*agency-agent.*</header>"
                                + ".*<footer\\b[^>]*>.*href=\"/staff\\?lang=en\".*Staff workspace.*agency-agent.*</footer>.*")))
                .andExpect(content().string(not(containsString("href=\"/staff/login"))));
    }

    @Test
    void shouldRenderForbiddenCopyWhenTheAgentControllerRejectsTheAccount() throws Exception {
        when(staffAccounts.findByLogin("agent"))
                .thenReturn(Optional.of(StaffAccountFixtures.agent()))
                .thenReturn(Optional.empty());
        mvc.perform(get("/staff/agent/inquiries").with(user("agent").roles("AGENT"))
                        .cookie(new Cookie("language", "en")))
                .andExpect(status().isForbidden())
                .andExpect(model().attribute("status", 403))
                .andExpect(content().string(containsString("<title>Access restricted</title>")))
                .andExpect(content().string(containsString("You do not have access to this page.")))
                .andExpect(content().string(containsString("action=\"/staff/logout\"")));
    }

    @Test
    void shouldRedirectAnonymousStaffVisitorsToLocalizedSignIn() throws Exception {
        mvc.perform(get("/staff")).andExpect(redirectedUrl("/staff/login"));
        mvc.perform(get("/staff/login").param("lang", "en"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Sign in")))
                .andExpect(content().string(containsString("name=\"_csrf\"")));
    }
}
