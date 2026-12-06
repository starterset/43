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
import am.mghon._43.questionnaire.QuestionnaireJourneyRepository;
import am.mghon._43.questionnaire.QuestionnaireQuestionRepository;
import am.mghon._43.questionnaire.QuestionnaireScoringWeightRepository;
import am.mghon._43.showcase.ServiceEditorService;
import am.mghon._43.showcase.ServiceShowcaseService;
import am.mghon._43.staff.StaffAccountRepository;
import jakarta.servlet.RequestDispatcher;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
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
    private TourTemplateRepository tourTemplates;
    @MockitoBean
    private TourOptionRepository tourOptions;
    @MockitoBean
    private TourTranslationRepository tourTranslations;
    @MockitoBean
    private QuestionnaireScoringWeightRepository scoringWeights;
    @MockitoBean
    private QuestionnaireJourneyRepository journeys;
    @MockitoBean
    private QuestionnaireQuestionRepository questions;

    @Test
    void shouldRenderArmenianByDefaultEvenWithEnglishAcceptLanguage() throws Exception {
        mvc.perform(get("/").header("Accept-Language", "en"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("lang=\"hy\"")))
                .andExpect(content().string(containsString("Անհատական ուղևորություններ")))
                .andExpect(content().string(containsString("/assets/tailwind.css")))
                .andExpect(content().string(containsString("/assets/htmx.min.js")));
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
    void shouldServeLocalAssetsToAnonymousVisitors() throws Exception {
        mvc.perform(get("/assets/tailwind.css")).andExpect(status().isOk())
                .andExpect(content().string(containsString(".max-w-3xl")));
        mvc.perform(get("/assets/htmx.min.js")).andExpect(status().isOk())
                .andExpect(content().string(containsString("2.0.11")));
    }

    @Test
    void shouldRenderLocalizedAccessDeniedPage() throws Exception {
        mvc.perform(get("/error").requestAttr(RequestDispatcher.ERROR_STATUS_CODE, 403)
                        .cookie(new Cookie("language", "ru")).accept("text/html"))
                .andExpect(status().isForbidden())
                .andExpect(content().string(containsString("Страница недоступна")));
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
