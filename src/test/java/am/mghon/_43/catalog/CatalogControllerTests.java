package am.mghon._43.catalog;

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

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = {
        "inquiry.retention.cron=-",
        "inquiry.submission-secret=test-only-key-with-at-least-32-bytes",
        "inquiry.notifications.scheduled=false"
})
@AutoConfigureMockMvc
@Testcontainers
@Transactional
class CatalogControllerTests {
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
    void shouldListOnlyPublishedToursInTheActiveLanguage() throws Exception {
        mvc.perform(get("/tours"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Լեռնային արահետներ")))
                .andExpect(content().string(not(containsString("Spring hike"))))
                .andExpect(content().string(not(containsString("Озёрный маршрут"))));

        mvc.perform(get("/tours").param("lang", "en"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Spring hike")))
                .andExpect(content().string(containsString("Forest walk")))
                .andExpect(content().string(containsString("Valley walk")))
                .andExpect(content().string(not(containsString("Mountain trails"))))
                .andExpect(content().string(not(containsString("Լեռնային արահետներ"))))
                .andExpect(content().string(not(containsString("Озёрный маршрут"))));

        mvc.perform(get("/tours").cookie(new Cookie("language", "ru")))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Озёрный маршрут")))
                .andExpect(content().string(not(containsString("Горные тропы"))))
                .andExpect(content().string(not(containsString("Spring hike"))));
    }

    @Test
    void shouldReturnNotFoundForUnavailableTranslationsAndUnknownTours() throws Exception {
        assertUnavailable(fixtures.gap().id(), "en"); // Draft
        assertUnavailable(fixtures.gap().id(), "ru"); // Withdrawn
        assertUnavailable(fixtures.fullMonth().id(), "hy"); // Missing translation
        assertUnavailable(Long.MAX_VALUE, "en");
    }

    @Test
    void shouldRenderTourDetailsAndKeepInquiryAvailableBeforeSelection() throws Exception {
        long id = fixtures.fullMonth().id();
        mvc.perform(get("/tours/{id}", id).param("lang", "en"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Travelers who enjoy hiking")))
                .andExpect(content().string(containsString("Moderate")))
                .andExpect(content().string(containsString("A picnic at the summit")))
                .andExpect(content().string(containsString("Follow the trail to the summit.")))
                .andExpect(content().string(containsString("Hiking")))
                .andExpect(content().string(containsString("May")))
                .andExpect(content().string(containsString("June")))
                .andExpect(content().string(containsString("hx-get=\"/tours/" + id + "/price\"")))
                .andExpect(content().string(containsString(inquiryLink(id, ""))))
                .andExpect(content().string(not(containsString("150,000 AMD"))))
                .andExpect(content().string(not(containsString("Request a quote"))));
    }

    @Test
    void shouldRenderDatePriceAndInquiryLink() throws Exception {
        long id = fixtures.fullMonth().id();
        preview(id, "en", "date", "2027-05-01")
                .andExpect(content().string(containsString("150,000 AMD")))
                .andExpect(content().string(containsString(inquiryLink(id, "&amp;startDate=2027-05-01"))));
    }

    @Test
    void shouldRenderFullMonthPriceAndInquiryLink() throws Exception {
        long id = fixtures.fullMonth().id();
        preview(id, "en", "month", "2027-05")
                .andExpect(content().string(containsString("150,000 AMD")))
                .andExpect(content().string(containsString(inquiryLink(id, "&amp;preferredMonth=2027-05"))));
    }

    @Test
    void shouldRequestQuoteForSplitMonthAndKeepInquiryLink() throws Exception {
        long id = fixtures.splitMonth().id();
        preview(id, "ru", "month", "2027-05")
                .andExpect(content().string(containsString("Запросить расчёт стоимости")))
                .andExpect(content().string(containsString(inquiryLink(id, "&amp;preferredMonth=2027-05"))));
    }

    @Test
    void shouldRequestQuoteWithoutRatesAndKeepInquiryLink() throws Exception {
        long id = fixtures.noRates().id();
        preview(id, "en", "date", "2027-05-01")
                .andExpect(content().string(containsString("Request a quote")))
                .andExpect(content().string(containsString(inquiryLink(id, "&amp;startDate=2027-05-01"))));
    }

    @Test
    void shouldRenderSelectedPriceInDetailWhenSubmittedWithoutHtmx() throws Exception {
        long id = fixtures.fullMonth().id();
        mvc.perform(get("/tours/{id}", id).param("lang", "en").param("month", "2027-05"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("150,000 AMD")))
                .andExpect(content().string(containsString(inquiryLink(id, "&amp;preferredMonth=2027-05"))));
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

    private ResultActions preview(long id, String language, String parameter, String value) throws Exception {
        return mvc.perform(get("/tours/{id}/price", id).cookie(new Cookie("language", language))
                        .header("HX-Request", "true").param(parameter, value))
                .andExpect(status().isOk())
                .andExpect(content().string(not(containsString("<html"))));
    }

    private String inquiryLink(long id, String selection) {
        return "href=\"/callback?tourTemplateId=" + id + selection + "\"";
    }
}
