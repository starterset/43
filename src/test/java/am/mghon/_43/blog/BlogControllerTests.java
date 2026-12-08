package am.mghon._43.blog;

import am.mghon._43.catalog.TourLanguage;
import am.mghon._43.staff.StaffAccountFixtures;
import am.mghon._43.staff.StaffAccountRepository;
import jakarta.servlet.RequestDispatcher;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.annotation.Transactional;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.List;
import java.util.Locale;
import java.util.ResourceBundle;
import java.util.regex.Pattern;

import static am.mghon._43.catalog.TourLanguage.*;
import static am.mghon._43.catalog.TranslationStatus.PUBLISHED;
import static am.mghon._43.catalog.TranslationStatus.WITHDRAWN;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.*;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.*;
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
class BlogControllerTests {
    @Container
    static final PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:17-alpine");
    private static final LocalDate DATE = LocalDate.of(2030, 1, 1);
    private static final String EDITOR = "/staff/editor/blog";
    private static final Pattern REVISION = Pattern.compile("name=\"revision\" value=\"([a-f0-9]+)\"");
    @Autowired
    MockMvc mvc;
    @Autowired
    BlogArticleRepository articles;
    @Autowired
    BlogTranslationRepository translations;
    @Autowired
    StaffAccountRepository staffAccounts;

    @DynamicPropertySource
    static void databaseProperties(DynamicPropertyRegistry properties) {
        properties.add("spring.datasource.url", postgres::getJdbcUrl);
        properties.add("spring.datasource.username", postgres::getUsername);
        properties.add("spring.datasource.password", postgres::getPassword);
    }

    private static MockHttpServletRequestBuilder submit(String path) {
        return post(path).with(user("editor")).with(csrf()).cookie(new Cookie("language", "en"));
    }

    @Test
    void shouldRenderEmptyIndexesAndLinkToBlogFromHome() throws Exception {
        assertEmptyIndex("hy");
        assertEmptyIndex("en");
        assertEmptyIndex("ru");
        mvc.perform(get("/")).andExpect(status().isOk())
                .andExpect(content().string(containsString("href=\"/blog\"")));
    }

    @Test
    void shouldListOnlyPublishedCopyInTheActiveLanguageByDateThenDescendingId() throws Exception {
        var newest = articles.save(new BlogArticle(DATE.plusDays(1)));
        var earlier = articles.save(new BlogArticle(DATE));
        var laterId = articles.save(new BlogArticle(DATE));
        publish(newest, HY, "Նոր հոդված");
        publish(newest, EN, "Newest");
        publish(earlier, EN, "Earlier ID");
        publish(laterId, EN, "Later ID");
        publish(laterId, RU, "Статья");
        translations.save(new BlogTranslation(earlier, HY, "Draft", null, null));
        publish(laterId, HY, "Withdrawn").changeStatus(WITHDRAWN);

        mvc.perform(get("/blog")).andExpect(status().isOk())
                .andExpect(model().attribute("articles", List.of(card(newest, "Նոր հոդված"))))
                .andExpect(content().string(containsString("<html lang=\"hy\">")));
        mvc.perform(get("/blog").param("lang", "en")).andExpect(status().isOk())
                .andExpect(model().attribute("articles", List.of(card(newest, "Newest"),
                        card(laterId, "Later ID"), card(earlier, "Earlier ID"))))
                .andExpect(content().string(containsString("href=\"/blog/" + newest.id() + "?lang=en\"")))
                .andExpect(content().string(containsString("Newest summary")))
                .andExpect(content().string(containsString("<time class=\"text-small\" datetime=\"2030-01-02\">2030-01-02</time>")));
        mvc.perform(get("/blog").param("lang", "ru")).andExpect(status().isOk())
                .andExpect(model().attribute("articles", List.of(card(laterId, "Статья"))));
    }

    @Test
    void shouldReturnNotFoundForUnknownMissingDraftAndWithdrawnTranslations() throws Exception {
        var article = articles.save(new BlogArticle(DATE));
        publish(article, EN, "Published");
        translations.save(new BlogTranslation(article, HY, null, null, null));

        assertUnavailable(Long.MAX_VALUE, "en");
        assertUnavailable(article.id(), "ru");
        assertUnavailable(article.id(), "hy");
        publish(article, RU, "Withdrawn").changeStatus(WITHDRAWN);
        assertUnavailable(article.id(), "ru");
        assertEmptyIndex("hy");
        assertEmptyIndex("ru");
        mvc.perform(get("/blog/{id}", article.id()).param("lang", "en")).andExpect(status().isOk())
                .andExpect(content().string(containsString("Published body")));
    }

    @Test
    void shouldHideOnlyWithdrawnTranslationsAndRestoreTheOriginalIdAndDate() throws Exception {
        var article = articles.save(new BlogArticle(DATE));
        var hy = publish(article, HY, "Հայերեն");
        var en = publish(article, EN, "English");
        var ru = publish(article, RU, "Русский");
        long id = article.id();

        mvc.perform(get("/blog/{id}", id)).andExpect(status().isOk())
                .andExpect(content().string(containsString("<title>Հայերեն</title>")));
        hy.changeStatus(WITHDRAWN);
        assertUnavailable(id, "hy");
        assertEmptyIndex("hy");
        mvc.perform(get("/blog/{id}", id).param("lang", "en")).andExpect(status().isOk())
                .andExpect(content().string(containsString("<title>English</title>")));
        mvc.perform(get("/blog/{id}", id).param("lang", "ru")).andExpect(status().isOk())
                .andExpect(content().string(containsString("<title>Русский</title>")));

        en.changeStatus(WITHDRAWN);
        ru.changeStatus(WITHDRAWN);
        for (String lang : List.of("hy", "en", "ru")) {
            assertUnavailable(id, lang);
            assertEmptyIndex(lang);
        }
        en.changeStatus(PUBLISHED);
        mvc.perform(get("/blog/{id}", id).param("lang", "en")).andExpect(status().isOk())
                .andExpect(content().string(containsString("<time datetime=\"2030-01-01\">2030-01-01</time>")));
    }

    @Test
    void shouldEscapeArticleCopyAndKeepTheArticleIdInLanguageLinks() throws Exception {
        long id = articles.save(new BlogArticle(DATE)).id();
        String path = EDITOR + "/" + id + "/translations/EN";
        mvc.perform(submit(path).param("revision", revision(path)).param("title", "<b>Title</b>")
                        .param("summary", "<i>Summary</i>")
                        .param("body", "<b>First</b>\r\n \t\r\n\r\n<script>Second</script>\n\nThird"))
                .andExpect(redirectedUrl(path));
        transition(path, "publish");

        mvc.perform(get("/blog").param("lang", "en")).andExpect(status().isOk())
                .andExpect(content().string(containsString("&lt;b&gt;Title&lt;/b&gt;</a>")))
                .andExpect(content().string(containsString("<p>&lt;i&gt;Summary&lt;/i&gt;</p>")));
        mvc.perform(get("/blog/{id}", id).param("lang", "en")).andExpect(status().isOk())
                .andExpect(content().string(containsString("<title>&lt;b&gt;Title&lt;/b&gt;</title>")))
                .andExpect(content().string(containsString("href=\"/blog/" + id + "?lang=hy\"")))
                .andExpect(content().string(containsString("href=\"/blog/" + id + "?lang=en\"")))
                .andExpect(content().string(containsString("href=\"/blog/" + id + "?lang=ru\"")))
                .andExpect(content().string(containsString(">&lt;b&gt;First&lt;/b&gt;</p>")))
                .andExpect(content().string(containsString(">&lt;script&gt;Second&lt;/script&gt;</p>")))
                .andExpect(content().string(containsString(">Third</p>")))
                .andExpect(content().string(not(containsString("<script>Second</script>"))))
                .andExpect(content().string(not(matchesPattern("(?s).*<main\\b[^>]*>"
                        + "(?:(?!</main>).)*href=\"/callback.*"))));
    }

    @BeforeEach
    void createStaffAccounts() {
        List.of(StaffAccountFixtures.editor(), StaffAccountFixtures.agent(),
                StaffAccountFixtures.editorAndAgent()).forEach(staffAccounts::save);
    }

    @Test
    void shouldRequireEditorRoleForEveryReadAndWriteAndCsrfForWrites() throws Exception {
        String shared = EDITOR + "/" + articles.save(new BlogArticle(DATE)).id();
        String copy = shared + "/translations/EN";
        for (String path : List.of(EDITOR, EDITOR + "/new", shared, copy)) {
            assertEditorAccess(get(path), get(path), get(path), get(path));
        }
        for (String path : List.of(EDITOR, shared, copy, copy + "/publish", copy + "/withdraw")) {
            assertEditorAccess(post(path).with(csrf()), post(path).with(csrf()),
                    post(path).with(csrf()), post(path).with(csrf()));
            for (String login : List.of("editor", "both")) {
                mvc.perform(post(path).with(user(login))).andExpect(status().isForbidden());
            }
        }
    }

    private void assertEditorAccess(MockHttpServletRequestBuilder guest, MockHttpServletRequestBuilder agent,
                                    MockHttpServletRequestBuilder editor, MockHttpServletRequestBuilder both)
            throws Exception {
        mvc.perform(guest.with(anonymous())).andExpect(redirectedUrl("/staff/login"));
        mvc.perform(agent.with(user("agent"))).andExpect(status().isForbidden());
        mvc.perform(editor.with(user("editor"))).andExpect(status().isOk())
                .andExpect(handler().handlerType(BlogEditorController.class));
        mvc.perform(both.with(user("both"))).andExpect(status().isOk())
                .andExpect(handler().handlerType(BlogEditorController.class));
    }

    @Test
    void shouldCreatePublishWithdrawAndRepublishAtTheSameArticleId() throws Exception {
        mvc.perform(submit(EDITOR)).andExpect(status().isOk())
                .andExpect(content().string(containsString("This field is required.")));
        mvc.perform(submit(EDITOR).param("articleDate", "invalid")).andExpect(status().isOk())
                .andExpect(content().string(containsString("Enter a valid article date.")));
        String shared = mvc.perform(submit(EDITOR).param("articleDate", DATE.toString()))
                .andExpect(status().isFound()).andReturn().getResponse().getRedirectedUrl();
        long id = Long.parseLong(shared.substring(EDITOR.length() + 1));
        mvc.perform(get(EDITOR).with(user("editor"))).andExpect(status().isOk())
                .andExpect(content().string(containsString("href=\"" + shared + "\"")));
        assertVisibility(id);

        String hy = shared + "/translations/HY";
        String en = shared + "/translations/EN";
        String ru = shared + "/translations/RU";
        mvc.perform(submit(hy).param("revision", revision(hy)).param("title", "Draft"))
                .andExpect(redirectedUrl(hy));
        saveCompleteCopy(en, revision(en), "English article");
        saveCompleteCopy(ru, revision(ru), "Russian article");
        assertVisibility(id);

        transition(en, "publish");
        assertVisibility(id, "en");
        mvc.perform(submit(shared).param("revision", revision(shared)).param("articleDate", ""))
                .andExpect(status().isOk()).andExpect(content().string(containsString("This field is required.")));
        assertVisibility(id, "en");
        transition(ru, "publish");
        assertVisibility(id, "en", "ru");
        transition(ru, "withdraw");
        assertVisibility(id, "en");
        transition(en, "withdraw");
        assertVisibility(id);
        transition(en, "publish");
        assertVisibility(id, "en");
    }

    @ParameterizedTest
    @ValueSource(strings = {"title", "summary", "body"})
    void shouldRejectMissingAndWhitespaceOnlyPublicationFields(String missing) throws Exception {
        long id = articles.save(new BlogArticle(DATE)).id();
        String path = EDITOR + "/" + id + "/translations/EN";
        for (String blank : List.of("", " \t\r\n")) {
            var save = submit(path).param("revision", revision(path));
            for (String field : List.of("title", "summary", "body")) {
                if (!field.equals(missing)) {
                    save.param(field, "Valid " + field);
                } else if (!blank.isEmpty()) {
                    save.param(field, blank);
                }
            }
            mvc.perform(save).andExpect(redirectedUrl(path));
            mvc.perform(submit(path + "/publish").param("revision", revision(path)))
                    .andExpect(status().isOk())
                    .andExpect(content().string(containsString("Complete these fields")))
                    .andExpect(model().attribute("errorFields", List.of(missing)));
            assertVisibility(id);
        }
    }

    @Test
    void shouldKeepFirstSaveAndRedisplayTheStaleFormWithItsOriginalRevision() throws Exception {
        long id = articles.save(new BlogArticle(DATE)).id();
        String path = EDITOR + "/" + id + "/translations/EN";
        String original = revision(path);
        saveCompleteCopy(path, original, "Winning title");
        mvc.perform(submit(path).param("revision", original).param("title", "Losing title")
                        .param("summary", "Losing summary").param("body", "Losing body"))
                .andExpect(status().isConflict())
                .andExpect(content().string(containsString("Reload the page")))
                .andExpect(content().string(containsString("Reload editor")))
                .andExpect(content().string(containsString("value=\"Losing title\"")))
                .andExpect(content().string(containsString("Losing summary</textarea>")))
                .andExpect(content().string(containsString("Losing body</textarea>")))
                .andExpect(content().string(containsString("value=\"" + original + "\"")));
        mvc.perform(get(path).with(user("editor"))).andExpect(status().isOk())
                .andExpect(content().string(containsString("value=\"Winning title\"")));
    }

    @Test
    void shouldRejectPublishFromBeforeACopyEditAndKeepTheWinningDraft() throws Exception {
        long id = articles.save(new BlogArticle(DATE)).id();
        String path = EDITOR + "/" + id + "/translations/EN";
        saveCompleteCopy(path, revision(path), "Initial draft");
        String original = revision(path);
        saveCompleteCopy(path, original, "Edited draft");

        mvc.perform(submit(path + "/publish").param("revision", original))
                .andExpect(status().isConflict())
                .andExpect(content().string(containsString("Reload the page")))
                .andExpect(content().string(containsString("value=\"Edited draft\"")));
        assertVisibility(id);
    }

    @ParameterizedTest
    @ValueSource(strings = {"2030-01-03", "", "invalid"})
    void shouldPreserveTheSubmittedDateWhenASharedEditIsStale(String losingDate) throws Exception {
        long id = articles.save(new BlogArticle(DATE)).id();
        String path = EDITOR + "/" + id;
        String original = revision(path);
        String winningDate = DATE.plusDays(1).toString();
        mvc.perform(submit(path).param("revision", original).param("articleDate", winningDate))
                .andExpect(redirectedUrl(path));
        mvc.perform(submit(path).param("revision", original).param("articleDate", losingDate))
                .andExpect(status().isConflict())
                .andExpect(content().string(containsString("Reload the page")))
                .andExpect(content().string(matchesPattern(
                        "(?s).*<input(?=[^>]* id=\"articleDate\")[^>]* value=\"" + losingDate + "\"[^>]*>.*")));
        mvc.perform(get(path).with(user("editor"))).andExpect(status().isOk())
                .andExpect(content().string(containsString("value=\"" + winningDate + "\"")));
    }

    private String revision(String path) throws Exception {
        String html = mvc.perform(get(path).with(user("editor")).param("lang", "en"))
                .andExpect(status().isOk()).andExpect(content().string(containsString("name=\"_csrf\"")))
                .andReturn().getResponse().getContentAsString();
        var match = REVISION.matcher(html);
        assertTrue(match.find(), "Missing form revision");
        return match.group(1);
    }

    private void saveCompleteCopy(String path, String revision, String title) throws Exception {
        mvc.perform(submit(path).param("revision", revision).param("title", title)
                        .param("summary", title + " summary").param("body", title + " body"))
                .andExpect(redirectedUrl(path));
    }

    private void transition(String path, String action) throws Exception {
        mvc.perform(submit(path + "/" + action).param("revision", revision(path)))
                .andExpect(redirectedUrl(path));
    }

    private void assertVisibility(long id, String... visible) throws Exception {
        for (String lang : List.of("hy", "en", "ru")) {
            if (List.of(visible).contains(lang)) {
                String title = lang.equals("en") ? "English article" : "Russian article";
                mvc.perform(get("/blog").param("lang", lang)).andExpect(status().isOk())
                        .andExpect(model().attribute("articles",
                                List.of(new BlogService.ArticleCard(id, title, title + " summary", DATE))));
                mvc.perform(get("/blog/{id}", id).param("lang", lang)).andExpect(status().isOk())
                        .andExpect(content().string(containsString(title + " body")))
                        .andExpect(content().string(containsString("datetime=\"" + DATE + "\"")));
            } else {
                assertUnavailable(id, lang);
                assertEmptyIndex(lang);
            }
        }
    }

    private BlogTranslation publish(BlogArticle article, TourLanguage language, String title) {
        var translation = new BlogTranslation(article, language, title, title + " summary", title + " body");
        translation.changeStatus(PUBLISHED);
        return translations.save(translation);
    }

    private BlogService.ArticleCard card(BlogArticle article, String title) {
        return new BlogService.ArticleCard(article.id(), title, title + " summary", article.articleDate());
    }

    private void assertUnavailable(long id, String lang) throws Exception {
        var response = mvc.perform(get("/blog/{id}", id).param("lang", lang))
                .andExpect(status().isNotFound())
                .andExpect(cookie().value("language", lang))
                .andReturn().getResponse();
        var error = mvc.perform(get("/error").requestAttr(RequestDispatcher.ERROR_STATUS_CODE, 404)
                        .cookie(response.getCookie("language")).accept("text/html"))
                .andExpect(status().isNotFound()).andReturn().getResponse();
        String title = ResourceBundle.getBundle("messages", lang.equals("hy") ? Locale.ROOT : Locale.forLanguageTag(lang))
                .getString("error.404.title");
        assertThat(error.getContentAsString(StandardCharsets.UTF_8))
                .contains("<html lang=\"" + lang + "\">", "<title>" + title + "</title>");
    }

    private void assertEmptyIndex(String lang) throws Exception {
        mvc.perform(get("/blog").param("lang", lang)).andExpect(status().isOk())
                .andExpect(model().attribute("articles", List.of()))
                .andExpect(content().string(containsString(ResourceBundle
                        .getBundle("messages", lang.equals("hy") ? Locale.ROOT : Locale.forLanguageTag(lang))
                        .getString("blog.empty"))));
    }
}
