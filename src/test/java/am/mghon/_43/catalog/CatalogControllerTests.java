package am.mghon._43.catalog;

import am.mghon._43.staff.StaffAccountFixtures;
import am.mghon._43.staff.StaffAccountRepository;
import jakarta.servlet.RequestDispatcher;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.annotation.Transactional;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import java.util.Set;
import java.util.regex.Pattern;

import static org.hamcrest.Matchers.*;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties = {
        "inquiry.retention.cron=-",
        "inquiry.submission-secret=test-only-key-with-at-least-32-bytes",
        "inquiry.notifications.scheduled=false"
})
@AutoConfigureMockMvc
@Testcontainers
@Transactional
class CatalogControllerTests {
    private static final Pattern REVISION = Pattern.compile("name=\"revision\" value=\"([a-f0-9]+)\"");

    @Container
    static final PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:17-alpine");
    @Autowired
    MockMvc mvc;
    @Autowired
    TourTemplateRepository templates;
    @Autowired
    TourTranslationRepository translations;
    @Autowired
    SeasonalRateRepository rates;
    @Autowired
    TagRepository tags;
    @Autowired
    RegionRepository regions;
    @Autowired
    CountryRepository countries;
    @Autowired
    StaffAccountRepository staff;
    private CatalogFixtures fixtures;

    @DynamicPropertySource
    static void databaseProperties(DynamicPropertyRegistry properties) {
        properties.add("spring.datasource.url", postgres::getJdbcUrl);
        properties.add("spring.datasource.username", postgres::getUsername);
        properties.add("spring.datasource.password", postgres::getPassword);
    }

    @BeforeEach
    void createTours() {
        fixtures = CatalogFixtures.persist(templates, translations, rates, tags);
    }

    @Test
    void shouldRenderSafeFormattedTourCopyOnListAndDetail() throws Exception {
        long id = fixtures.fullMonth().id();
        var translation = translations.findByTemplateIdAndLanguage(id, TourLanguage.EN).orElseThrow();
        translation.changeCopy(translation.title(), "<p><b>Curated route</b><script>hidden()</script></p>",
                "<p><em>Families</em></p>", "<blockquote>Mountain picnic</blockquote>",
                "<ul><li>Day 1: [[first-stop|<u>Lake walk</u>]]</li></ul>");
        mvc.perform(get("/tours/all").param("lang", "en"))
                .andExpect(content().string(containsString("<strong>Curated route</strong>")))
                .andExpect(content().string(not(containsString("hidden()"))));
        mvc.perform(get("/tours/{id}", id).param("lang", "en"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("<em>Families</em>")))
                .andExpect(content().string(containsString("<blockquote>Mountain picnic</blockquote>")))
                .andExpect(content().string(containsString("<li>Day 1: <u>Lake walk</u></li>")))
                .andExpect(content().string(not(containsString("[[first-stop"))));
    }

    @Test
    void shouldListOnlyPublishedToursInTheActiveLanguage() throws Exception {
        mvc.perform(get("/tours/all"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Լեռնային արահետներ")))
                .andExpect(content().string(not(containsString("Spring hike"))))
                .andExpect(content().string(not(containsString("Озёрный маршрут"))));

        mvc.perform(get("/tours/all").param("lang", "en"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Spring hike")))
                .andExpect(content().string(containsString("Forest walk")))
                .andExpect(content().string(containsString("Valley walk")))
                .andExpect(content().string(not(containsString("Mountain trails"))))
                .andExpect(content().string(not(containsString("Լեռնային արահետներ"))))
                .andExpect(content().string(not(containsString("Озёрный маршрут"))));

        mvc.perform(get("/tours/all").cookie(new Cookie("language", "ru")))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Озёрный маршрут")))
                .andExpect(content().string(not(containsString("Горные тропы"))))
                .andExpect(content().string(not(containsString("Spring hike"))));
    }

    @Test
    void shouldRenderTheLocalizedEmptyCatalog() throws Exception {
        translations.deleteAll();

        mvc.perform(get("/tours/all").param("lang", "en"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("No tours are available in this language.")))
                .andExpect(content().string(not(containsString(tourLink(fixtures.fullMonth().id())))));
    }

    @Test
    void shouldReturnNotFoundForUnavailableTranslationsAndUnknownTours() throws Exception {
        assertUnavailable(fixtures.gap().id(), "en"); // Draft
        assertUnavailable(fixtures.gap().id(), "ru"); // Withdrawn
        assertUnavailable(fixtures.fullMonth().id(), "hy"); // Missing translation
        assertUnavailable(Long.MAX_VALUE, "en");
    }

    @Test
    void shouldRenderNotFoundGuidanceForUnknownToursAndUnpublishedTranslations() throws Exception {
        assertNotFoundView(Long.MAX_VALUE, "en", "Page not found",
                "You can return to the home page, browse tours, or request a callback for help planning your trip.",
                "Browse tours", "Request a callback");
        assertNotFoundView(fixtures.gap().id(), "en", "Page not found",
                "You can return to the home page, browse tours, or request a callback for help planning your trip.",
                "Browse tours", "Request a callback");
        assertNotFoundView(fixtures.gap().id(), "ru", "Страница не найдена",
                "Вы можете вернуться на главную страницу, посмотреть туры или заказать обратный звонок, чтобы обсудить поездку.",
                "Каталог туров", "Заказать обратный звонок");
        assertNotFoundView(fixtures.fullMonth().id(), "hy", "Էջը չի գտնվել",
                "Կարող եք վերադառնալ գլխավոր էջ, դիտել շրջագայությունները կամ հետադարձ զանգ խնդրել՝ ձեր ուղևորությունը քննարկելու համար։",
                "Դիտել շրջագայությունները", "Զանգի հայտ ուղարկել");
    }

    private void assertNotFoundView(long id, String language, String title, String guidance,
                                    String toursLabel, String callbackLabel) throws Exception {
        var request = mvc.perform(get("/tours/{id}", id).cookie(new Cookie("language", language)))
                .andExpect(status().isNotFound()).andReturn();

        // MockMvc leaves the servlet container's error dispatch to the test.
        mvc.perform(get("/error").cookie(new Cookie("language", language)).accept("text/html")
                        .requestAttr(RequestDispatcher.ERROR_STATUS_CODE, request.getResponse().getStatus())
                        .requestAttr(RequestDispatcher.ERROR_REQUEST_URI, request.getRequest().getRequestURI()))
                .andExpect(status().isNotFound())
                .andExpect(content().string(containsString("<title>" + title + "</title>")))
                .andExpect(content().string(matchesPattern(
                        "(?s)(?:(?!<h1\\b).)*<h1\\b[^>]*>" + title + "</h1>(?:(?!<h1\\b).)*")))
                .andExpect(content().string(containsString("<p>" + guidance + "</p>")))
                .andExpect(content().string(containsString("href=\"#main-content\"")))
                .andExpect(content().string(containsString("href=\"/?lang=" + language + "\">")))
                .andExpect(content().string(containsString("href=\"/tours?lang=" + language + "\">" + toursLabel + "</a>")))
                .andExpect(content().string(containsString("href=\"/callback?lang=" + language + "\">"
                        + callbackLabel + "</a>")));
    }

    private static String tourLink(long id) {
        return "href=\"/tours/" + id + "\"";
    }

    @Test
    void shouldRenderTourDetailsAndKeepInquiryAvailableBeforeSelection() throws Exception {
        long id = fixtures.fullMonth().id();
        mvc.perform(get("/tours/{id}", id).param("lang", "en"))
                .andExpect(status().isOk())
                .andExpect(content().string(stringContainsInOrder(
                        "A picnic at the summit", "Travelers who enjoy hiking", "Moderate",
                        "Follow the trail to the summit.", "Estimated package price")))
                .andExpect(content().string(containsString("Hiking")))
                .andExpect(content().string(containsString("May")))
                .andExpect(content().string(containsString("June")))
                .andExpect(content().string(containsString("hx-get=\"/tours/" + id + "/price\"")))
                .andExpect(content().string(containsString("action=\"/tours/" + id + "\"")))
                .andExpect(content().string(containsString("aria-live=\"polite\"")))
                .andExpect(content().string(containsString(inquiryLink(id, ""))))
                .andExpect(content().string(not(containsString("150,000 AMD"))))
                .andExpect(content().string(not(containsString("Request a quote"))));
    }

    @Test
    void shouldRenderDatePriceAndInquiryLink() throws Exception {
        long id = fixtures.fullMonth().id();
        matchingPreview(id, "en", "date", "2027-05-01")
                .andExpect(content().string(containsString("150,000 AMD for the whole package, based on the selected departure date.")))
                .andExpect(content().string(containsString(inquiryLink(id, "&amp;startDate=2027-05-01"))));
    }

    @Test
    void shouldRenderFullMonthPriceAndInquiryLink() throws Exception {
        long id = fixtures.fullMonth().id();
        matchingPreview(id, "en", "month", "2027-05")
                .andExpect(content().string(containsString("150,000 AMD for the whole package, based on the selected month.")))
                .andExpect(content().string(containsString(inquiryLink(id, "&amp;preferredMonth=2027-05"))));
    }

    @Test
    void shouldRequestQuoteForSplitMonthAndKeepInquiryLink() throws Exception {
        long id = fixtures.splitMonth().id();
        matchingPreview(id, "ru", "month", "2027-05")
                .andExpect(content().string(containsString("Запросить расчёт стоимости")))
                .andExpect(content().string(not(containsString("AMD"))))
                .andExpect(content().string(containsString(inquiryLink(id, "&amp;preferredMonth=2027-05"))));
    }

    @Test
    void shouldRequestQuoteWithoutRatesAndKeepInquiryLink() throws Exception {
        long id = fixtures.noRates().id();
        matchingPreview(id, "en", "date", "2027-05-01")
                .andExpect(content().string(containsString("Request a quote")))
                .andExpect(content().string(not(containsString("AMD"))))
                .andExpect(content().string(containsString(inquiryLink(id, "&amp;startDate=2027-05-01"))));
    }

    @Test
    void shouldRequestQuoteForPartialMonthAndKeepInquiryLink() throws Exception {
        long id = fixtures.partialMonth().id();
        matchingPreview(id, "en", "month", "2027-05")
                .andExpect(content().string(containsString("Request a quote")))
                .andExpect(content().string(not(containsString("AMD"))))
                .andExpect(content().string(containsString(inquiryLink(id, "&amp;preferredMonth=2027-05"))));
    }

    @Test
    void shouldShowGuidanceForInvalidDateAndMonthWithoutPricing() throws Exception {
        assertInvalidSelection("date", "2027-02-29");
        assertInvalidSelection("month", "2027-13");
    }

    private void assertInvalidSelection(String parameter, String value) throws Exception {
        long id = fixtures.fullMonth().id();
        matchingPreview(id, "en", parameter, value)
                .andExpect(content().string(containsString("Enter one valid departure date or preferred month.")))
                .andExpect(content().string(not(containsString("AMD"))))
                .andExpect(content().string(not(containsString("Request a quote"))))
                .andExpect(content().string(containsString(inquiryLink(id, ""))));
    }

    @Test
    void shouldHideTagsWithoutALocalizedLabel() throws Exception {
        var tag = tags.save(new Tag("untranslated-tag"));
        var tour = templates.save(new TourTemplate(TourPace.ACTIVE, Set.of(tag), Set.of()));
        translations.save(CatalogFixtures.translation(tour, TourLanguage.EN, TranslationStatus.PUBLISHED, "Tour"));
        mvc.perform(get("/tours/{id}", tour.id()).param("lang", "en"))
                .andExpect(status().isOk())
                .andExpect(content().string(not(containsString("untranslated-tag"))));
    }

    @Test
    void shouldKeepGrandfatheredPublishedUnassignedTourInAllToursWithWorkingDetailAndCallbackLinks() throws Exception {
        var tour = templates.save(new TourTemplate(TourPace.RELAXED, Set.of(), Set.of(5)));
        translations.save(CatalogFixtures.translation(tour, TourLanguage.EN, TranslationStatus.PUBLISHED,
                "Grandfathered Tour"));

        mvc.perform(get("/tours/all").param("lang", "en"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Grandfathered Tour")))
                .andExpect(content().string(containsString(tourLink(tour.id()))));
        mvc.perform(get("/tours/{id}", tour.id()).param("lang", "en"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Grandfathered Tour")))
                .andExpect(content().string(containsString(inquiryLink(tour.id(), ""))));
        mvc.perform(get("/callback").param("tourTemplateId", Long.toString(tour.id()))
                        .cookie(new Cookie("language", "en")))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Grandfathered Tour")));
    }

    @Test
    void shouldUpdatePublicVisibilityOnlyInTheLanguagePublishedOrWithdrawnByAnEditor() throws Exception {
        staff.save(StaffAccountFixtures.editor());
        var interest = tags.save(new Tag("wildlife", TagCategory.INTEREST, "Կենդանիներ", "Wildlife", "Животные"));
        var region = regions.saveAndFlush(new Region("caucasus",
                new DestinationNames("Կովկաս", "Caucasus", "Кавказ"), 10, null));
        var country = countries.saveAndFlush(new Country(region, "armenia",
                new DestinationNames("Հայաստան", "Armenia", "Армения"), 10, null));
        var tour = templates.save(new TourTemplate(TourPace.MODERATE, Set.of(interest), Set.of(5)));
        tour.assignCountries(Set.of(country));
        templates.saveAndFlush(tour);
        String armenianTitle = "Անտառի արահետը";
        String englishTitle = "Woodland trail";
        translations.save(CatalogFixtures.translation(tour, TourLanguage.HY, TranslationStatus.DRAFT, armenianTitle));
        translations.save(CatalogFixtures.translation(tour, TourLanguage.EN, TranslationStatus.DRAFT, englishTitle));
        long id = tour.id();

        changePublication(id, TourLanguage.HY, "publish");
        assertPublished(id, "hy", armenianTitle);
        assertUnavailable(id, "en");
        assertUnavailable(id, "ru");
        assertOmittedFromList(id, "en");
        assertOmittedFromList(id, "ru");

        changePublication(id, TourLanguage.EN, "publish");
        assertPublished(id, "en", englishTitle);

        changePublication(id, TourLanguage.EN, "withdraw");
        assertUnavailable(id, "en");
        assertOmittedFromList(id, "en");
        assertPublished(id, "hy", armenianTitle);
    }

    private void changePublication(long id, TourLanguage language, String action) throws Exception {
        String path = "/staff/editor/tours/" + id + "/translations/" + language;
        var response = mvc.perform(get(path).with(user("editor")))
                .andExpect(status().isOk()).andReturn().getResponse();
        var revision = REVISION.matcher(response.getContentAsString());
        assertTrue(revision.find(), "Missing form revision for " + path);
        mvc.perform(post(path + "/" + action).with(user("editor")).with(csrf()).param("revision", revision.group(1)))
                .andExpect(redirectedUrl(path));
    }

    private void assertPublished(long id, String language, String title) throws Exception {
        mvc.perform(get("/tours/all").param("lang", language))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString(tourLink(id))))
                .andExpect(content().string(containsString(title)));
        mvc.perform(get("/tours/{id}", id).param("lang", language))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString(title)));
    }

    private void assertOmittedFromList(long id, String language) throws Exception {
        mvc.perform(get("/tours/all").param("lang", language))
                .andExpect(status().isOk())
                .andExpect(content().string(not(containsString(tourLink(id)))));
    }

    private void assertUnavailable(long id, String language) throws Exception {
        mvc.perform(get("/callback").param("tourTemplateId", Long.toString(id))
                        .cookie(new Cookie("language", language)))
                .andExpect(status().isNotFound());
        mvc.perform(get("/tours/{id}", id).cookie(new Cookie("language", language)))
                .andExpect(status().isNotFound());
        mvc.perform(get("/tours/{id}/price", id).cookie(new Cookie("language", language))
                        .param("date", "2027-05-01"))
                .andExpect(status().isNotFound());
    }

    private ResultActions matchingPreview(long id, String language, String parameter, String value) throws Exception {
        var preview = mvc.perform(get("/tours/{id}/price", id).cookie(new Cookie("language", language))
                        .header("HX-Request", "true").param(parameter, value))
                .andExpect(status().isOk())
                .andExpect(content().string(not(containsString("<html"))));
        String fragment = preview.andReturn().getResponse().getContentAsString().strip();
        mvc.perform(get("/tours/{id}", id).cookie(new Cookie("language", language)).param(parameter, value))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString(fragment)));
        return preview;
    }

    private String inquiryLink(long id, String selection) {
        return "href=\"/callback?tourTemplateId=" + id + selection + "\"";
    }
}
