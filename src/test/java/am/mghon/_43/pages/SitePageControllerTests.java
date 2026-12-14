package am.mghon._43.pages;

import am.mghon._43.PostgresIntegrationTest;
import am.mghon._43.catalog.TourLanguage;
import am.mghon._43.catalog.TranslationStatus;
import jakarta.persistence.EntityManager;
import jakarta.servlet.RequestDispatcher;
import org.hibernate.SessionFactory;
import org.jsoup.Jsoup;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.postgresql.PostgreSQLContainer;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Locale;
import java.util.ResourceBundle;
import java.util.Set;
import java.util.regex.Pattern;

import static am.mghon._43.catalog.TourLanguage.*;
import static am.mghon._43.catalog.TranslationStatus.PUBLISHED;
import static am.mghon._43.catalog.TranslationStatus.WITHDRAWN;
import static am.mghon._43.pages.SitePage.ABOUT;
import static am.mghon._43.pages.SitePage.CONTACTS;
import static am.mghon._43.pages.SitePageEditorService.contactsRevision;
import static am.mghon._43.pages.SitePageEditorService.translationRevision;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties = {"inquiry.retention.cron=-", "inquiry.notifications.scheduled=false",
        "spring.jpa.properties.hibernate.generate_statistics=true",
        "inquiry.submission-secret=test-only-key-with-at-least-32-bytes"})
@AutoConfigureMockMvc
@PostgresIntegrationTest
@Transactional
class SitePageControllerTests {
    @Container
    static final PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:17-alpine");

    private static final Pattern CALLBACK_LINK = Pattern.compile("href=\"(/callback\\?[^\"]+)\"");
    private static final SitePage.Contacts CHANNELS =
            new SitePage.Contacts("agency@example.org", "+37410123456", "@agency_tours", "+37499123456");

    @Autowired
    MockMvc mvc;
    @Autowired
    SitePageEditorService editor;
    @Autowired
    SitePageService publicPages;
    @Autowired
    EntityManager entityManager;

    @DynamicPropertySource
    static void databaseProperties(DynamicPropertyRegistry properties) {
        properties.add("spring.datasource.url", postgres::getJdbcUrl);
        properties.add("spring.datasource.username", postgres::getUsername);
        properties.add("spring.datasource.password", postgres::getPassword);
    }

    private static void assertNavigation(String html, TourLanguage language, boolean about, boolean contacts) {
        assertThat(html).as("Public landmarks for %s", language)
                .containsSubsequence("href=\"#main-content\"", "<header", "</header>",
                        "<main", "id=\"main-content\"", "</main>", "<footer", "</footer>");
        for (String element : List.of("header", "footer")) {
            var region = Pattern.compile("<" + element + "\\b[^>]*>(.*?)</" + element + ">", Pattern.DOTALL)
                    .matcher(html);
            assertThat(region.find()).as("%s landmark for %s", element, language).isTrue();
            String content = region.group(1);
            assertThat(content).contains("<nav ");
            assertNavLink(content, element, "staff/login", language, true);
            for (String key : List.of("tours", "services", "blog")) {
                assertNavLink(content, element, key, language, true);
            }
            assertNavLink(content, element, "", language, true);
            if (element.equals("footer")) {
                assertNavLink(content, element, "questionnaire", language, true);
                assertNavLink(content, element, "callback", language, true);
                assertThat(content).doesNotContain("href=\"/privacy", "href=\"/cookies", "href=\"/faq", "href=\"/team");
            }
            assertNavLink(content, element, ABOUT, language, about);
            assertNavLink(content, element, CONTACTS, language, contacts);
        }
    }

    private static void assertNavLink(String region, String element, String key, TourLanguage language, boolean visible) {
        var link = Pattern.compile("href=\"/" + key + "(?:\\?[^\"]*)?\"").matcher(region);
        assertThat(link.find()).as("%s %s link for %s", element, key, language).isEqualTo(visible);
        if (visible) {
            assertThat(link.group()).isEqualTo("href=\"/" + key + "?lang=" + tag(language) + "\"");
        }
    }

    private static SitePageTranslation.Copy copy(String key, TourLanguage language) {
        return ABOUT.equals(key)
                ? new SitePageTranslation.Copy("About " + language, "Curators " + language, "Selection " + language,
                null, null, null)
                : new SitePageTranslation.Copy("Contacts " + language, null, null,
                "Intro " + language, "Address " + language, "Hours " + language);
    }

    private static String tag(TourLanguage language) {
        return language.name().toLowerCase(Locale.ROOT);
    }

    @BeforeEach
    void setContacts() {
        updateContacts(CHANNELS);
    }

    @Test
    void shouldRenderThePublicShellWhenNeitherEditorialPageIsPublished() throws Exception {
        String html = page("/", EN);
        assertNavigation(html, EN, false, false);
        var document = Jsoup.parse(html);
        assertThat(document.select("header a[href='/?lang=en'] img[src='/assets/logo.jpg']"
                + "[alt='Personalized tours in Armenia and abroad']")).isNotEmpty();
        assertThat(html).containsSubsequence(
                "href=\"#main-content\">Skip to main content</a>",
                "<header",
                "aria-label=\"Language\"",
                "</header>",
                "<main", "id=\"main-content\"",
                "</main>",
                "<footer",
                "href=\"/staff/login?lang=en\"", "Staff login",
                "<p class=\"font-semibold\">Coming soon</p>",
                "<li>Privacy</li>", "<li>Cookie Policy</li>", "<li>FAQ</li>", "<li>The Team</li>",
                "</footer>");
        assertThat(document.select(
                "summary.site-language-trigger > img[src='/assets/flag-en.png'][alt=English]")).isNotEmpty();
        assertThat(Pattern.compile("<body[^>]*>\\s*<a\\b[^>]*href=\"#main-content\"")
                .matcher(html).find()).isTrue();
        assertThat(Pattern.compile("<a(?=[^>]*aria-current=\"true\")(?=[^>]*href=\"/\\?lang=en\")[^>]*>"
                        + "\\s*<img[^>]*alt=\"English\"[^>]*>\\s*</a>")
                .matcher(html).find()).isTrue();
    }

    @ParameterizedTest
    @CsvSource({"false, false", "true, false", "false, true", "true, true"})
    void shouldShowEachPublishedPageIndependentlyInEveryLanguage(boolean about, boolean contacts) throws Exception {
        for (TourLanguage language : TourLanguage.values()) {
            if (about) {
                publish(ABOUT, language);
            }
            if (contacts) {
                publish(CONTACTS, language);
            }
            assertNavigation(page("/", language), language, about, contacts);
        }
        assertDefaultNavigation(about, contacts);
    }

    @Test
    void shouldMatchDirectRoutesAndBothNavigationRegionsToTheActiveLanguage() throws Exception {
        publish(ABOUT, HY);
        publish(ABOUT, RU);
        publish(CONTACTS, EN);
        saveTranslation(CONTACTS, HY, copy(CONTACTS, HY));
        publish(CONTACTS, RU);
        transition(CONTACTS, RU, WITHDRAWN);
        assertVisibility(Set.of(HY, RU), Set.of(EN));
        assertDefaultNavigation(true, false);

        transition(ABOUT, HY, WITHDRAWN);
        transition(ABOUT, RU, WITHDRAWN);
        publish(ABOUT, EN);
        transition(CONTACTS, EN, WITHDRAWN);
        transition(CONTACTS, HY, PUBLISHED);
        transition(CONTACTS, RU, PUBLISHED);
        assertVisibility(Set.of(EN), Set.of(HY, RU));
        assertDefaultNavigation(false, true);
    }

    @Test
    void shouldRemoveTheLastPublishedTranslationAndRestoreTheSameRouteOnRepublication() throws Exception {
        publish(ABOUT, HY);
        publish(CONTACTS, RU);
        for (String key : List.of(ABOUT, CONTACTS)) {
            TourLanguage language = ABOUT.equals(key) ? HY : RU;
            transition(key, language, WITHDRAWN);
            assertVisibility(ABOUT.equals(key) ? Set.of() : Set.of(HY),
                    CONTACTS.equals(key) ? Set.of() : Set.of(RU));

            transition(key, language, PUBLISHED);
            assertVisibility(Set.of(HY), Set.of(RU));
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {ABOUT, CONTACTS})
    void shouldOfferOnlyPublishedLanguagesInThePageSwitcher(String key) throws Exception {
        publish(key, HY);
        publish(key, RU);
        String path = "/" + key;
        String html = page(path, HY);
        assertThat(html).contains("href=\"" + path + "?lang=ru\"")
                .doesNotContain("href=\"" + path + "?lang=en\"");

        transition(key, RU, WITHDRAWN);
        saveTranslation(key, EN, copy(key, EN));
        assertThat(page(path, HY)).doesNotContain("href=\"" + path + "?lang=ru\"", "href=\"" + path + "?lang=en\"");
    }

    @Test
    void shouldReadPublishedContactsCopyAndSharedDetailsInOneStatement() {
        publish(CONTACTS, EN);
        entityManager.flush();
        entityManager.clear();

        var statistics = entityManager.getEntityManagerFactory().unwrap(SessionFactory.class).getStatistics();
        long before = statistics.getPrepareStatementCount();
        assertThat(publicPages.detail(CONTACTS, Locale.ENGLISH))
                .contains(new SitePageService.Detail(copy(CONTACTS, EN), CHANNELS));
        assertThat(statistics.getPrepareStatementCount() - before).isOne();
    }

    @Test
    void shouldShowArmenianPublicCopyByDefault() throws Exception {
        publish(ABOUT, HY);
        publish(CONTACTS, HY);

        for (String key : List.of(ABOUT, CONTACTS)) {
            var result = mvc.perform(get("/" + key).header("Accept-Language", "en"))
                    .andExpect(status().isOk())
                    .andReturn();
            assertThat(result.getResponse().getContentAsString(StandardCharsets.UTF_8))
                    .contains("lang=\"hy\"", copy(key, HY).title());
        }
    }

    @Test
    void shouldRenderEscapedParagraphsFromBothAboutBlocks() throws Exception {
        var copy = new SitePageTranslation.Copy("<b>About</b>",
                "<em>Curators</em>\n \t\nSecond curator paragraph",
                "<script>Selection</script>\r\n\r\nSecond selection paragraph\r\n \t\r\nThird selection paragraph",
                null, null, null);
        saveTranslation(ABOUT, EN, copy);
        transition(ABOUT, EN, PUBLISHED);

        String html = page("/about", EN);
        assertThat(html).contains("&lt;b&gt;About&lt;/b&gt;")
                .containsSubsequence(
                        "<p class=\"whitespace-pre-line\">&lt;em&gt;Curators&lt;/em&gt;</p>",
                        "<p class=\"whitespace-pre-line\">Second curator paragraph</p>",
                        "<p class=\"whitespace-pre-line\">&lt;script&gt;Selection&lt;/script&gt;</p>",
                        "<p class=\"whitespace-pre-line\">Second selection paragraph</p>",
                        "<p class=\"whitespace-pre-line\">Third selection paragraph</p>")
                .doesNotContain("<b>About</b>", "<em>Curators</em>", "<script>Selection</script>");
    }

    @ParameterizedTest
    @EnumSource(TourLanguage.class)
    void shouldShowLocalizedContactsAndOpenTheDirectCallbackInTheSameLanguage(TourLanguage language) throws Exception {
        publish(CONTACTS, language);
        String html = page("/contacts", language);
        var expected = copy(CONTACTS, language);
        assertThat(html).contains(expected.title(), expected.intro(), expected.address(), expected.hours())
                .containsSubsequence("<section", "aria-labelledby=\"contact-channels-heading\"",
                        "href=\"mailto:agency@example.org\">", CHANNELS.email(),
                        "href=\"tel:+37410123456\">", CHANNELS.phone(),
                        "href=\"https://t.me/agency_tours\">", CHANNELS.telegram(),
                        "href=\"https://wa.me/37499123456\">", CHANNELS.whatsapp(),
                        "href=\"/callback?lang=" + tag(language) + "\"", "</section>");
        var link = CALLBACK_LINK.matcher(html);
        assertThat(link.find()).isTrue();
        assertThat(link.group(1)).isEqualTo("/callback?lang=" + tag(language));

        String callbackTitle = switch (language) {
            case HY -> "Զանգի հայտ ուղարկել";
            case EN -> "Request a callback";
            case RU -> "Заказать обратный звонок";
        };
        var result = mvc.perform(get(URI.create(link.group(1))))
                .andExpect(status().isOk())
                .andExpect(view().name("inquiry-form"))
                .andExpect(model().attribute("languagePath", "/callback"))
                .andExpect(model().attributeDoesNotExist("selectedService", "serviceId", "selectedTour", "questionnaireInquiry"))
                .andReturn();
        assertThat(result.getResponse().getContentAsString(StandardCharsets.UTF_8))
                .contains("lang=\"" + tag(language) + "\"", callbackTitle);
        assertThat(result.getModelAndView().getModel().get("inquiryForm"))
                .extracting("tourTemplateId", "serviceId").containsExactly(null, null);
    }

    @Test
    void shouldEncodeEmailAndNormalizeFormattedContactLinks() throws Exception {
        updateContacts(new SitePage.Contacts(" agency+help?subject=hello@example.org ",
                " +374 (10) 123-456 ", " agency_tours ", " +374 (99) 123-456 "));
        publish(CONTACTS, EN);

        assertThat(page("/contacts", EN)).contains(
                "href=\"mailto:agency%2Bhelp%3Fsubject%3Dhello@example.org\"",
                "href=\"tel:+37410123456\"",
                "href=\"https://t.me/agency_tours\"",
                "href=\"https://wa.me/37499123456\"");
    }

    @Test
    void shouldOmitBlankOptionalContactDetailsAndEscapeVisibleCopy() throws Exception {
        updateContacts(new SitePage.Contacts(CHANNELS.email(), null, " \t\n", null));
        var copy = new SitePageTranslation.Copy("Contacts", null, null, "<b>Intro</b>", " \n\t", null);
        saveTranslation(CONTACTS, EN, copy);
        transition(CONTACTS, EN, PUBLISHED);

        assertThat(page("/contacts", EN)).contains("&lt;b&gt;Intro&lt;/b&gt;", CHANNELS.email())
                .doesNotContain("<b>Intro</b>", ">Address<", ">Opening hours<", ">Telegram username<",
                        ">WhatsApp number<", ">International phone number<",
                        "href=\"tel:", "href=\"https://t.me/", "href=\"https://wa.me/");
    }

    @Test
    void shouldShowTheSharedNavigationOnOtherPublicEntryPages() throws Exception {
        publish(ABOUT, EN);
        publish(CONTACTS, HY);
        for (String route : List.of("/", "/blog", "/tours", "/services", "/callback")) {
            assertNavigation(page(route, EN), EN, true, false);
        }
    }

    private void assertVisibility(Set<TourLanguage> about, Set<TourLanguage> contacts) throws Exception {
        for (TourLanguage language : TourLanguage.values()) {
            boolean showAbout = about.contains(language);
            boolean showContacts = contacts.contains(language);
            assertNavigation(page("/", language), language, showAbout, showContacts);
            assertDirectRoute(ABOUT, language, showAbout, showContacts);
            assertDirectRoute(CONTACTS, language, showAbout, showContacts);
        }
    }

    private void assertDirectRoute(String key, TourLanguage language, boolean about, boolean contacts) throws Exception {
        boolean visible = ABOUT.equals(key) ? about : contacts;
        if (visible) {
            String html = page("/" + key, language);
            assertThat(html).contains(copy(key, language).title());
            assertNavigation(html, language, about, contacts);
        } else {
            String lang = tag(language);
            var response = mvc.perform(get("/" + key).param("lang", lang))
                    .andExpect(status().isNotFound())
                    .andExpect(cookie().value("language", lang))
                    .andReturn().getResponse();
            // MockMvc does not perform the servlet container's error dispatch.
            var error = mvc.perform(get("/error").requestAttr(RequestDispatcher.ERROR_STATUS_CODE, 404)
                            .cookie(response.getCookie("language")).accept("text/html"))
                    .andExpect(status().isNotFound()).andReturn().getResponse();
            String title = ResourceBundle.getBundle("messages", lang.equals("hy") ? Locale.ROOT : Locale.forLanguageTag(lang))
                    .getString("error.404.title");
            assertThat(error.getContentAsString(StandardCharsets.UTF_8))
                    .contains("<html lang=\"" + lang + "\">", "<title>" + title + "</title>");
        }
    }

    private void assertDefaultNavigation(boolean about, boolean contacts) throws Exception {
        var response = mvc.perform(get("/").header("Accept-Language", "en"))
                .andExpect(status().isOk()).andReturn().getResponse();
        assertNavigation(response.getContentAsString(StandardCharsets.UTF_8), HY, about, contacts);
    }

    private String page(String route, TourLanguage language) throws Exception {
        return mvc.perform(get(route).param("lang", tag(language)))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
    }

    private void publish(String key, TourLanguage language) {
        saveTranslation(key, language, copy(key, language));
        transition(key, language, PUBLISHED);
    }

    private void saveTranslation(String key, TourLanguage language, SitePageTranslation.Copy copy) {
        editor.saveTranslation(key, language, translationRevision(editor.translation(key, language)), copy);
    }

    private void transition(String key, TourLanguage language, TranslationStatus status) {
        editor.transition(key, language, translationRevision(editor.translation(key, language)), status);
    }

    private void updateContacts(SitePage.Contacts contacts) {
        editor.updateContacts(contactsRevision(editor.contacts()), contacts);
    }
}
