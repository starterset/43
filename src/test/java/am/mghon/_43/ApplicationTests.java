package am.mghon._43;

import am.mghon._43.blog.BlogEditorService;
import am.mghon._43.blog.BlogService;
import am.mghon._43.catalog.*;
import am.mghon._43.inquiry.InquiryDetailsRepository;
import am.mghon._43.inquiry.InquiryRepository;
import am.mghon._43.inquiry.InquiryWorkflowRepository;
import am.mghon._43.inquiry.LeadNotificationRepository;
import am.mghon._43.media.CoverResolver;
import am.mghon._43.media.MockMedia;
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
import org.junit.jupiter.api.BeforeEach;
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
import java.util.Map;
import java.util.Optional;

import static am.mghon._43.HtmlMatchers.hasElement;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.*;
import static org.mockito.ArgumentMatchers.anyList;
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
@MockMedia
class ApplicationTests {
    private static final String UNKNOWN_INQUIRY_PUBLIC_ID = "00000000-0000-4000-8000-000000000001";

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
    private TourLanguageEditionRepository tourLanguageEditions;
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
    @MockitoBean
    private CoverResolver covers;

    @BeforeEach
    void setUpCovers() {
        when(covers.resolve(anyList())).thenReturn(Map.of());
    }

    @Test
    void shouldRenderArmenianByDefaultEvenWithEnglishAcceptLanguage() throws Exception {
        mvc.perform(get("/").header("Accept-Language", "en"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("lang=\"hy\"")))
                .andExpect(content().string(containsString("Անհատական ուղևորություններ")))
                .andExpect(hasElement("footer a[href='/staff/login?lang=hy']:contains(Աշխատակիցների մուտք)"))
                .andExpect(hasElement("header .site-logo:contains(43 Մղոն.am)"))
                .andExpect(content().string(matchesPattern(
                        "(?s).*<section[^>]*>.*?home-landscape\\.webp.*?"
                                + "Լուսանկարը՝ Վահե Ավետիքյանի / 43Մղոն</p>\\s*</section>.*")))
                .andExpect(hasElement("summary.site-language-trigger > img[src='/assets/flag-hy.png'][alt=Հայերեն]"))
                .andExpect(hasElement("#language-switch a[hreflang=hy][aria-current=true][href='/?lang=hy']"
                        + " > img[src='/assets/flag-hy.png'][alt=Հայերեն]"))
                .andExpect(hasElement("#language-switch a[hreflang=en][href='/?lang=en']"
                        + " > img[src='/assets/flag-en.png'][alt=English]"))
                .andExpect(hasElement("#language-switch a[hreflang=ru][href='/?lang=ru']"
                        + " > img[src='/assets/flag-ru.png'][alt=Русский]"))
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

    @ParameterizedTest
    @ValueSource(strings = {
            "instrument-serif-latin-400-normal",
            "instrument-serif-latin-400-italic",
            "plus-jakarta-sans-latin-wght-normal",
            "noto-serif-armenian-armenian-400-normal",
            "noto-sans-armenian",
            "noto-serif-cyrillic-400-normal",
            "noto-serif-cyrillic-400-italic",
            "noto-sans-cyrillic-wght-normal"
    })
    void shouldServeDesignFontsWithoutAuthentication(String font) throws Exception {
        byte[] bytes = mvc.perform(get("/assets/{font}.woff2", font))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsByteArray();

        assertThat(bytes).startsWith((byte) 'w', (byte) 'O', (byte) 'F', (byte) '2');
    }

    @ParameterizedTest
    @ValueSource(strings = {"hy", "en", "ru"})
    void shouldKeepLocalizedSectionLinksAndMarkTheCurrentSection(String language) throws Exception {
        var sections = List.of("tailor", "tours", "process", "services", "blog");
        var destinations = sections.stream().map(id -> "/?lang=" + language + "#" + id).toList();
        for (String path : List.of("/", "/tours", "/services", "/blog")) {
            var activeDestination = switch (path) {
                case "/tours" -> destinations.get(1);
                case "/services" -> destinations.get(3);
                case "/blog" -> destinations.get(4);
                default -> null;
            };
            mvc.perform(get(path).param("lang", language))
                    .andExpect(status().isOk())
                    .andExpect(hasElement("header details.site-menu > summary"))
                    .andExpect(hasElement("header .site-tailor-link[href='/questionnaire?lang=" + language + "']"))
                    .andExpect(hasElement("header .site-callback-link[href='/callback?lang=" + language
                            + "'][aria-label]"))
                    .andExpect(hasElement("#language-switch a[hreflang=" + language + "][aria-current=true]"
                            + "[href='" + path + "?lang=" + language + "']"))
                    .andExpect(result -> {
                        var document = Jsoup.parse(result.getResponse().getContentAsString());
                        assertThat(document.select(".site-primary-links a").eachAttr("href"))
                                .containsExactlyElementsOf(destinations);
                        assertThat(document.select(".site-menu-links a").eachAttr("href"))
                                .containsExactlyElementsOf(destinations);
                        for (String navigation : List.of(".site-primary-links", ".site-menu-links")) {
                            var currentLinks = document.select(navigation + " a[aria-current=location]")
                                    .eachAttr("href");
                            if (activeDestination == null) {
                                assertThat(currentLinks).isEmpty();
                            } else {
                                assertThat(currentLinks).containsExactly(activeDestination);
                            }
                        }
                        if (path.equals("/")) {
                            for (String id : sections) {
                                assertThat(document.select("body > main #" + id)).hasSize(1);
                            }
                        }
                    });
        }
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
                        assertThat(document.select("header " + link)).isEmpty();
                        assertThat(document.select("footer " + link)).hasSize(1);
                    } else {
                        assertThat(document.select("a[href='/contacts?lang=hy']")).isEmpty();
                    }
                });
    }

    @Test
    void shouldRenderFiveFooterColumnsWithStaffAccessSeparateFromDirectDesk() throws Exception {
        mvc.perform(get("/").param("lang", "en"))
                .andExpect(status().isOk())
                .andExpect(hasElement("body > footer .site-footer-brand a[href='/?lang=en']"))
                .andExpect(result -> {
                    var document = Jsoup.parse(result.getResponse().getContentAsString());
                    var footer = document.select("body > footer");
                    assertThat(document.select("head link[rel=stylesheet][href='/assets/site-footer.css']"))
                            .hasSize(1);
                    assertThat(footer.select(".site-footer-inner > .site-footer-column")).hasSize(5);
                    assertThat(footer.select("a").eachAttr("href")).contains(
                            "/?lang=en", "/tours?lang=en", "/services?lang=en", "/blog?lang=en",
                            "/questionnaire?lang=en", "/callback?lang=en", "/staff/login?lang=en");
                    assertThat(footer.select(".site-footer-staff a[href='/staff/login?lang=en'] svg[aria-hidden=true]"))
                            .hasSize(1);
                    assertThat(footer.select(".site-footer-direct-desk a[href='/staff/login?lang=en']"))
                            .isEmpty();
                    assertThat(footer.select(".site-footer-direct-desk a[href='/callback?lang=en']"))
                            .hasSize(1);
                    assertThat(footer.select(".site-footer-coming-soon > p").eachText()).containsExactly("Coming soon");
                    assertThat(footer.select(".site-footer-coming-soon li").eachText())
                            .containsExactly("Privacy", "Cookie Policy", "FAQ", "The Team");
                    assertThat(footer.select(".site-footer-coming-soon a")).isEmpty();
                });
    }

    @ParameterizedTest
    @ValueSource(strings = {"/", "/tours", "/error"})
    void shouldRenderOneSharedFooterAfterMainOnPublicRoutes(String path) throws Exception {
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
        mvc.perform(get("/assets/site-footer.css")).andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith("text/css"))
                .andExpect(content().string(containsString(".site-footer-staff-link")))
                .andExpect(content().string(containsString("repeat(5, minmax(0, 1fr))")));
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
        mvc.perform(post("/staff/agent/inquiries/" + UNKNOWN_INQUIRY_PUBLIC_ID + "/claim")
                        .with(user("agent").roles("AGENT"))
                        .with(csrf()).cookie(new Cookie("language", "en")))
                .andExpect(status().isNotFound())
                .andExpect(model().attribute("status", 404))
                .andExpect(content().string(containsString("<title>Page not found</title>")));
    }

    @Test
    void shouldRenderGenericCopyWhenTheAgentControllerRejectsAnInvalidForm() throws Exception {
        when(staffAccounts.findByLogin("agent")).thenReturn(Optional.of(StaffAccountFixtures.agent()));
        mvc.perform(post("/staff/agent/inquiries/" + UNKNOWN_INQUIRY_PUBLIC_ID + "/transition")
                        .with(user("agent").roles("AGENT"))
                        .with(csrf()).cookie(new Cookie("language", "en")))
                .andExpect(status().isBadRequest())
                .andExpect(model().attribute("status", 400))
                .andExpect(content().string(containsString("<title>This page is unavailable</title>")));
    }

    @Test
    void shouldShowStaffLoginInTheFooterForAnonymousVisitors() throws Exception {
        mvc.perform(get("/").param("lang", "en"))
                .andExpect(status().isOk())
                .andExpect(hasElement("footer a[href='/staff/login?lang=en']:contains(Staff login)"))
                .andExpect(result -> assertThat(Jsoup.parse(result.getResponse().getContentAsString())
                        .select("header a[href^='/staff'], footer a[href='/staff?lang=en']")).isEmpty());
    }

    @Test
    void shouldShowStaffWorkspaceAndAccountNameInTheFooter() throws Exception {
        mvc.perform(get("/").param("lang", "en").with(user("agency-agent").roles("AGENT")))
                .andExpect(status().isOk())
                .andExpect(hasElement("footer a[href='/staff?lang=en']:contains(Staff workspace)"))
                .andExpect(hasElement("footer p:containsOwn(agency-agent)"))
                .andExpect(result -> assertThat(Jsoup.parse(result.getResponse().getContentAsString())
                        .select("header a[href^='/staff'], footer a[href^='/staff/login']")).isEmpty());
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
