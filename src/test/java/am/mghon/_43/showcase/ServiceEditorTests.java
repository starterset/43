package am.mghon._43.showcase;

import am.mghon._43.PostgresIntegrationTest;
import am.mghon._43.catalog.CatalogEditException;
import am.mghon._43.media.MediaService;
import am.mghon._43.media.MediaUpload;
import am.mghon._43.media.MediaVariantKind;
import am.mghon._43.staff.StaffAccount;
import am.mghon._43.staff.StaffAccountFixtures;
import am.mghon._43.staff.StaffAccountRepository;
import am.mghon._43.staff.StaffAccountService;
import jakarta.servlet.http.Cookie;
import org.jsoup.Jsoup;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.postgresql.PostgreSQLContainer;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import static am.mghon._43.catalog.CatalogEditException.Code.INVALID_TRANSITION;
import static am.mghon._43.catalog.LanguageEditionStatus.DRAFT;
import static am.mghon._43.catalog.LanguageEditionStatus.PUBLISHED;
import static am.mghon._43.catalog.TourLanguage.EN;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.hamcrest.Matchers.containsString;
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
@PostgresIntegrationTest
class ServiceEditorTests {
    @Container
    static final PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:17-alpine");
    private static final String ROOT = "/staff/editor/services";
    private static final List<String> COPY_FIELDS = List.of("title", "summary", "description", "callToAction");
    private static final String RELOAD = "This record changed. Reload the page before trying again.";
    @Autowired
    MockMvc mvc;
    @Autowired
    ServiceEditorService editor;
    @Autowired
    ServiceTemplateRepository templates;
    @Autowired
    ServiceLanguageEditionRepository translations;
    @Autowired
    StaffAccountRepository staffAccounts;
    @Autowired
    StaffAccountService staffService;
    @Autowired
    MediaService media;
    @Autowired
    TransactionTemplate tx;
    @Autowired
    JdbcClient jdbc;

    @DynamicPropertySource
    static void databaseProperties(DynamicPropertyRegistry properties) {
        properties.add("spring.datasource.url", postgres::getJdbcUrl);
        properties.add("spring.datasource.username", postgres::getUsername);
        properties.add("spring.datasource.password", postgres::getPassword);
    }

    static Stream<Arguments> blankCopy() {
        return COPY_FIELDS.stream().flatMap(field -> {
            Stream<String> blank = Stream.of(null, "", " \t\r\n");
            if (!field.equals("title")) {
                blank = Stream.concat(blank, Stream.of("<p>&nbsp;<br></p><script>hidden()</script>"));
            }
            return blank.map(value -> Arguments.of(field, value));
        });
    }

    private static MockHttpServletRequestBuilder copy(String path, String revision, String field, String value) {
        var request = submit(path, "editor").param("revision", revision);
        for (String name : COPY_FIELDS) {
            String text = name.equals(field) ? value : "Complete " + name;
            if (text != null) {
                request.param(name, text);
            }
        }
        return request;
    }

    private static MockHttpServletRequestBuilder submit(String path, String login) {
        return post(path).with(user(login)).with(csrf()).cookie(new Cookie("language", "en"));
    }

    private static UUID publicId(String shared) {
        return UUID.fromString(shared.substring(shared.lastIndexOf('/') + 1));
    }

    private long id(String shared) {
        return editor.template(publicId(shared)).id();
    }

    @BeforeEach
    void setUpAccounts() {
        ensureAccount("editor", StaffAccountFixtures::editor);
        ensureAccount("both", StaffAccountFixtures::editorAndAgent);
        ensureAccount("agent", StaffAccountFixtures::agent);
    }

    private void ensureAccount(String login, Supplier<StaffAccount> factory) {
        if (staffAccounts.findByLogin(login).isEmpty()) {
            staffAccounts.save(factory.get());
        }
    }

    @Test
    void shouldRenderServiceWorkbenchWithLocalizedTitleAndLanguageStatusRail() throws Exception {
        String shared = createService("editor");
        String en = shared + "/editions/EN";
        saveCompleteCopy(en, "Visa assistance", "editor");

        String newHtml = mvc.perform(get(ROOT + "/new").param("lang", "en").with(user("editor")))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        var newPage = Jsoup.parse(newHtml);
        assertThat(newPage.select(".staff-workbench-layout")).hasSize(1);
        assertThat(newPage.select(".staff-workbench-layout.has-rail, .staff-workbench-rail")).isEmpty();
        assertThat(newPage.select(".staff-form-footer")).hasSize(1);

        String html = mvc.perform(get(shared).param("lang", "en").with(user("editor")))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        var page = Jsoup.parse(html);

        assertThat(page.select("h1").text()).isEqualTo("Visa assistance");
        assertThat(page.select(".staff-page-description").text()).isNotBlank();
        assertThat(page.select(".staff-workbench-layout.has-rail")).hasSize(1);
        assertThat(page.select(".staff-language-rail[aria-label='Language editions']")).hasSize(1);
        assertThat(page.select(".staff-workbench-rail .staff-language-row[data-language=HY] [data-status=NEW]")).hasSize(1);
        assertThat(page.select(".staff-workbench-rail .staff-language-row[data-language=EN] [data-status=DRAFT]")).hasSize(1);
        assertThat(page.select(".staff-workbench-rail .staff-language-row[data-language=RU] [data-status=NEW]")).hasSize(1);
        assertThat(page.select(".staff-workbench-rail .staff-record-danger-card")).hasSize(1);
        assertThat(page.select(".staff-workbench-main form").text()).contains(editor.template(id(shared)).serviceKey());
        assertThat(page.select(".staff-form-footer button[type=submit]")).hasSize(1);
        assertThat(page.select(".staff-form-footer a.btn-secondary[href='" + ROOT + "']")).hasSize(1);
        assertThat(page.text()).doesNotContain("Article cover", "Service sections");
        assertThat(page.select("button:not([type])")).isEmpty();
        assertThat(page.select("nav[aria-label]")).hasSize(page.select("nav").size());
        assertThat(page.select("nav[aria-label]").eachAttr("aria-label"))
                .contains("Breadcrumb", "Language editions")
                .doesNotHaveDuplicates();

        var editionPage = Jsoup.parse(mvc.perform(get(en).param("lang", "en").with(user("editor")))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        assertThat(editionPage.select("h1").text()).isEqualTo("Visa assistance — English");
        assertThat(editionPage.select("title").text()).isEqualTo("Visa assistance — English");
        assertThat(editionPage.select(".staff-breadcrumbs li[aria-current=page]").text()).isEqualTo("English");
        assertThat(editionPage.select(".staff-edition-tabs li").eachAttr("data-language"))
                .containsExactly("HY", "EN", "RU");
        assertThat(editionPage.select(".staff-edition-tab[aria-current=page]").attr("data-language"))
                .isEqualTo("EN");
        assertThat(editionPage.select(".staff-edition-tab[data-language=EN] [data-status=DRAFT]")).hasSize(1);
        assertThat(editionPage.select(".staff-edition-tab[data-language=HY] [data-status=NEW]")).hasSize(1);
        assertThat(editionPage.select(".staff-edition-tab[data-language=RU] [data-status=NEW]")).hasSize(1);
        assertThat(editionPage.select("a[data-language-switch]").eachAttr("target")).containsOnly("_blank");
        assertThat(editionPage.select(".staff-language-switch-dialog")).hasSize(1);
        assertThat(editionPage.select(".staff-language-switch-live-effect")).isEmpty();
    }

    @Test
    void shouldPrefillANewServiceEditionFromASavedSiblingWithoutPersistingUntilSave() throws Exception {
        String shared = createService("editor");
        String armenian = shared + "/editions/HY";
        String english = shared + "/editions/EN";
        saveCompleteCopy(armenian, "Armenian service", "editor");

        var page = Jsoup.parse(mvc.perform(get(english).with(user("editor")).param("lang", "en")
                        .param("copyFromLanguage", "HY"))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());

        assertThat(page.select("#title").val()).isEqualTo("Armenian service");
        assertThat(page.select("#summary").text()).contains("Complete summary");
        assertThat(page.select("#description").text()).contains("Complete description");
        assertThat(page.select("#callToAction").text()).contains("Complete callToAction");
        assertThat(editor.languageEdition(id(shared), EN)).isEmpty();

        mvc.perform(get(english + "/reference/HY").with(user("editor")).param("lang", "en"))
                .andExpect(status().isOk()).andExpect(header().string("Cache-Control", "private, no-store"))
                .andExpect(content().string(containsString("Armenian service")));
        mvc.perform(get(english + "/reference/RU").with(user("editor")).param("lang", "en"))
                .andExpect(status().isNotFound());
    }

    @Test
    void shouldSaveServiceAndSwitchToRequestedLanguage() throws Exception {
        String shared = createService("editor");
        String english = shared + "/editions/EN";

        mvc.perform(copy(english, revision(english), "title", "Visa assistance").param("switchToLanguage", "RU"))
                .andExpect(redirectedUrl(shared + "/editions/RU"));
    }

    @Test
    void shouldSaveTheSubmittedServiceCopyBeforePublishing() throws Exception {
        String shared = createService("editor");
        String path = shared + "/editions/EN";
        saveCompleteCopy(path, "Saved service", "editor");
        String original = revision(path);

        mvc.perform(submit(path + "/publish", "editor").param("revision", original)
                        .param("title", "Submitted service")
                        .param("summary", "Submitted summary")
                        .param("description", "Submitted description")
                        .param("callToAction", "Request a callback"))
                .andExpect(redirectedUrl(path));

        var published = editor.languageEdition(id(shared), EN).orElseThrow();
        assertThat(published.status()).isEqualTo(PUBLISHED);
        assertThat(published.copy().title()).isEqualTo("Submitted service");
        assertThat(published.copy().summary()).isEqualTo("Submitted summary");
        assertThat(published.copy().description()).isEqualTo("Submitted description");
        mvc.perform(get("/services/" + publicId(shared)).param("lang", "en"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Submitted service")));
    }

    @Test
    void shouldCreatePublishAndEditWithAnIncompleteSiblingThenWithdrawAndRepublishAtTheSameId() throws Exception {
        String shared = createService("both");
        UUID publicId = publicId(shared);
        long internalId = id(shared);
        String hy = shared + "/editions/HY";
        String en = shared + "/editions/EN";
        String ru = shared + "/editions/RU";
        String editorList = mvc.perform(get(ROOT).with(user("editor"))).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        assertThat(editorList).contains("href=\"" + shared + "\"")
                .doesNotContain("href=\"" + ROOT + "/" + internalId + "\"");
        mvc.perform(get(ROOT + "/" + internalId).with(user("editor"))).andExpect(status().isNotFound());
        mvc.perform(get(ROOT + "/" + internalId + "/editions/EN").with(user("editor")))
                .andExpect(status().isNotFound());
        String sharedHtml = mvc.perform(get(shared).with(user("both"))).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        var sharedPage = Jsoup.parse(sharedHtml);
        assertThat(sharedPage.select("form[data-cover-form]").attr("action")).isEqualTo(shared);
        assertThat(sharedPage.select("a[href='" + en + "']")).hasSize(1);
        assertThat(sharedPage.select("a[href='" + shared + "/delete']")).hasSize(1);

        String editionHtml = mvc.perform(get(en).with(user("editor"))).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        var editionPage = Jsoup.parse(editionHtml);
        assertThat(editionPage.select("a[href='" + shared + "']").text())
                .isEqualTo(editor.template(internalId).serviceKey());
        assertThat(editionPage.select("form").eachAttr("action")).contains(en);
        assertThat(editionHtml).doesNotContain(ROOT + "/" + internalId + "/");
        String publicPath = "/services/" + publicId;

        mvc.perform(get(shared).with(user("both"))).andExpect(status().isOk())
                .andExpect(content().string(containsString(en)));
        mvc.perform(submit(shared, "both").param("revision", revision(shared)).param("order", "-2")
                        .param("serviceKey", "forged-key"))
                .andExpect(redirectedUrl(shared));
        assertThat(editor.template(id(shared)).serviceKey()).startsWith("service-");
        mvc.perform(submit(ru, "editor").param("revision", revision(ru)).param("title", "Incomplete sibling"))
                .andExpect(redirectedUrl(ru));
        saveCompleteCopy(hy, "Հայերեն ծառայություն", "editor");
        saveCompleteCopy(en, "Visa assistance", "both");
        mvc.perform(get(publicPath)).andExpect(status().isNotFound());
        changeStatus(hy, "publish", "editor");
        changeStatus(en, "publish", "both");
        mvc.perform(get(publicPath)).andExpect(status().isOk());
        mvc.perform(get(publicPath).param("lang", "ru")).andExpect(status().isNotFound());

        saveCompleteCopy(en, "Updated visa assistance", "editor");
        mvc.perform(get(publicPath).param("lang", "en")).andExpect(status().isOk())
                .andExpect(content().string(containsString("Updated visa assistance")))
                .andExpect(content().string(containsString("/callback?serviceId=")));

        mvc.perform(get("/callback").param("serviceId", publicId.toString()).param("lang", "en"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Updated visa assistance")));
        mvc.perform(get("/callback").param("serviceId", Long.toString(internalId)).param("lang", "en"))
                .andExpect(status().isBadRequest());

        String withdrawalRevision = revision(hy);
        mvc.perform(submit(hy + "/withdraw", "editor").param("revision", withdrawalRevision))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Confirm withdrawal")));
        assertThat(editor.languageEdition(internalId, am.mghon._43.catalog.TourLanguage.HY).orElseThrow().status())
                .isEqualTo(PUBLISHED);
        changeStatus(hy, "withdraw", "editor");
        mvc.perform(get(publicPath)).andExpect(status().isNotFound());
        mvc.perform(get(publicPath).param("lang", "en")).andExpect(status().isOk());
        changeStatus(en, "withdraw", "both");
        for (String lang : List.of("hy", "en", "ru")) {
            mvc.perform(get(publicPath).param("lang", lang)).andExpect(status().isNotFound());
        }
        changeStatus(en, "publish", "editor");
        mvc.perform(get(publicPath).param("lang", "en")).andExpect(status().isOk())
                .andExpect(content().string(containsString("Updated visa assistance")));
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {" \t\n"})
    void shouldRequireStableKeyWhenCreating(String key) throws Exception {
        var request = submit(ROOT, "editor").param("order", "1");
        if (key != null) {
            request.param("serviceKey", key);
        }
        mvc.perform(request).andExpect(status().isOk())
                .andExpect(model().attributeHasFieldErrors("form", "serviceKey"));
    }

    @Test
    void shouldRedisplayTheCreateFormWithALocalizedErrorForAnOversizedKey() throws Exception {
        mvc.perform(submit(ROOT, "editor").param("serviceKey", "x".repeat(101)).param("order", "1"))
                .andExpect(status().isOk())
                .andExpect(model().attributeHasFieldErrors("form", "serviceKey"))
                .andExpect(content().string(containsString("Use at most 100 characters.")));
    }

    @Test
    void shouldReportDuplicateServiceKeysAndPreserveTheCreationForm() throws Exception {
        String shared = createService("editor");
        String key = editor.template(id(shared)).serviceKey();
        mvc.perform(submit(ROOT, "editor").param("serviceKey", key).param("order", "4"))
                .andExpect(model().attribute("domainError", "editor.error.DUPLICATE_SERVICE_KEY"))
                .andExpect(content().string(containsString("value=\"" + key + "\"")));
    }

    @Test
    void shouldRequireAnIntegerOrderOnCreationAndWhenEditingPublishedService() throws Exception {
        mvc.perform(submit(ROOT, "editor").param("serviceKey", "missing-order"))
                .andExpect(model().attributeHasFieldErrors("form", "order"));

        String shared = createService("editor");
        String en = shared + "/editions/EN";
        saveCompleteCopy(en, "Service", "editor");
        changeStatus(en, "publish", "editor");
        for (String order : List.of("", "1.5")) {
            mvc.perform(submit(shared, "editor").param("order", order).param("revision", revision(shared)))
                    .andExpect(model().attributeHasFieldErrors("form", "order"));
        }
        assertThat(editor.template(id(shared)).displayOrder()).isZero();
    }

    @ParameterizedTest
    @MethodSource("blankCopy")
    void shouldRejectMissingOrBlankCopyOnPublishAndPublishedSave(String field, String blank) throws Exception {
        String shared = createService("editor");
        String path = shared + "/editions/EN";
        mvc.perform(copy(path, revision(path), field, blank)).andExpect(redirectedUrl(path));
        mvc.perform(submit(path + "/publish", "editor").param("revision", revision(path)))
                .andExpect(model().attribute("domainError", "editor.error.REQUIRED_FOR_PUBLICATION"))
                .andExpect(model().attribute("errorFields", List.of(field)));

        saveCompleteCopy(path, "Complete copy", "editor");
        changeStatus(path, "publish", "editor");
        mvc.perform(copy(path, revision(path), field, blank))
                .andExpect(model().attribute("domainError", "editor.error.REQUIRED_FOR_PUBLICATION"))
                .andExpect(model().attribute("errorFields", List.of(field)));
        assertThat(editor.languageEdition(id(shared), EN).orElseThrow().copy().title()).isEqualTo("Complete copy");
    }

    @Test
    void shouldRejectMalformedImageMarkersInServiceDescription() throws Exception {
        String shared = createService("editor");
        String path = shared + "/editions/EN";

        mvc.perform(copy(path, revision(path), "description", "<p>Visa guidance</p><p>[image:abc]</p>"))
                .andExpect(status().isOk())
                .andExpect(model().attribute("domainError", "editor.error.INVALID_VALUE"))
                .andExpect(model().attribute("errorFields", List.of("description")));
    }

    @Test
    void shouldRequireOwnedServiceImageAndLocalizedAltTextBeforePublication() throws Exception {
        String ownerPath = createService("editor");
        String ownerTranslation = ownerPath + "/editions/EN";
        String otherPath = createService("editor");
        String otherTranslation = otherPath + "/editions/EN";
        long imageId = tx.execute(status -> media.addBodyImage(MediaService.CoverOwner.SERVICE, id(ownerPath), EN,
                inlineImage(), "", null));
        UUID publicId = media.bodyImages(MediaService.CoverOwner.SERVICE, id(ownerPath), EN).getFirst().publicId();
        String body = "<p>Visa guidance.</p><p>[image:" + publicId + "]</p>";

        mvc.perform(copy(otherTranslation, revision(otherTranslation), "description", body))
                .andExpect(model().attribute("domainError", "editor.error.INVALID_VALUE"))
                .andExpect(model().attribute("errorFields", List.of("description")));
        mvc.perform(copy(ownerTranslation, revision(ownerTranslation), "description", body))
                .andExpect(redirectedUrl(ownerTranslation));
        mvc.perform(submit(ownerTranslation + "/publish", "editor").param("revision", revision(ownerTranslation)))
                .andExpect(model().attribute("domainError", "editor.error.REQUIRED_FOR_PUBLICATION"))
                .andExpect(model().attribute("errorFields", List.of("description")));

        mvc.perform(copy(ownerTranslation, revision(ownerTranslation), "description", body)
                        .param("inlineAltTexts[" + publicId + "]", "Visa document checklist"))
                .andExpect(redirectedUrl(ownerTranslation));
        changeStatus(ownerTranslation, "publish", "editor");

        String publicHtml = mvc.perform(get("/services/{id}", publicId(ownerPath)).param("lang", "en"))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        assertThat(org.jsoup.Jsoup.parse(publicHtml).select("figure img").attr("alt"))
                .isEqualTo("Visa document checklist");
        assertThat(publicHtml).doesNotContain("[image:");
    }

    @Test
    void shouldRedisplaySanitizedFormattedCopyOnStaleSave() throws Exception {
        String shared = createService("editor");
        String path = shared + "/editions/EN";
        String original = revision(path);
        mvc.perform(copy(path, original, "callToAction", "<p><b>Plan a visit</b></p>"))
                .andExpect(redirectedUrl(path));
        assertThat(editor.languageEdition(id(shared), EN).orElseThrow().copy().callToAction())
                .isEqualTo("<p><strong>Plan a visit</strong></p>");
        mvc.perform(copy(path, original, "callToAction", "<em>Other copy</em><script>hidden()</script>"))
                .andExpect(status().isConflict())
                .andExpect(content().string(containsString("&lt;em&gt;Other copy&lt;/em&gt;")))
                .andExpect(content().string(org.hamcrest.Matchers.not(containsString("hidden()"))));
    }

    @Test
    void shouldRejectInvalidTransitionsIncludingPublishedToDraft() throws Exception {
        String shared = createService("editor");
        String path = shared + "/editions/EN";
        assertInvalidAction(path, "publish");
        assertInvalidAction(path, "withdraw");
        saveCompleteCopy(path, "Service", "editor");
        assertInvalidAction(path, "withdraw");
        changeStatus(path, "publish", "editor");
        assertInvalidAction(path, "publish");
        String publishedRevision = revision(path);
        assertThatThrownBy(() -> editor.transition(id(shared), EN, publishedRevision, DRAFT))
                .isInstanceOfSatisfying(CatalogEditException.class, error -> assertThat(error.code())
                        .isEqualTo(INVALID_TRANSITION));
        changeStatus(path, "withdraw", "editor");
        assertInvalidAction(path, "withdraw");
    }

    @Test
    void shouldDenyAgentOnlyOnEveryServiceEditorRoute() throws Exception {
        String shared = createService("editor");
        String path = shared + "/editions/EN";
        for (String url : List.of(ROOT, ROOT + "/new", shared, path)) {
            mvc.perform(get(url).with(user("agent"))).andExpect(status().isForbidden());
        }
        for (String url : List.of(ROOT, shared, path, path + "/publish", path + "/withdraw")) {
            mvc.perform(submit(url, "agent")).andExpect(status().isForbidden());
        }
    }

    @Test
    void shouldRetireLegacyServiceLanguageEditionRouteWithoutMutation() throws Exception {
        String legacy = createService("editor") + "/translations/EN";
        String imageId = UUID.randomUUID().toString();
        List<String> retiredPaths = List.of(legacy, legacy + "/publish", legacy + "/withdraw",
                legacy + "/media/" + imageId + "/replace", legacy + "/gallery/" + imageId + "/DELETE");
        long editionCount = translations.count();

        for (String path : retiredPaths) {
            mvc.perform(get(path).with(user("editor"))).andExpect(status().isNotFound());
            mvc.perform(post(path).with(user("editor")).with(csrf()))
                    .andExpect(status().isNotFound());
        }

        assertThat(translations.count()).isEqualTo(editionCount);
    }

    @Test
    void shouldKeepFirstSaveAndPreserveSecondEditorsInputWithReloadPrompt() throws Exception {
        String shared = createService("editor");
        String path = shared + "/editions/EN";
        saveCompleteCopy(path, "Original", "editor");
        String revision = revision(path);
        mvc.perform(copy(path, revision, "title", "First editor")).andExpect(redirectedUrl(path));
        mvc.perform(copy(path, revision, "title", "Second editor").with(user("both")))
                .andExpect(status().isConflict())
                .andExpect(content().string(containsString(RELOAD)))
                .andExpect(content().string(containsString("value=\"Second editor\"")));
        mvc.perform(submit(path + "/publish", "both").param("revision", revision))
                .andExpect(status().isConflict())
                .andExpect(content().string(containsString(RELOAD)));
        var current = editor.languageEdition(id(shared), EN).orElseThrow();
        assertThat(current.copy().title()).isEqualTo("First editor");
        assertThat(current.status()).isEqualTo(DRAFT);

        String sharedRevision = revision(shared);
        mvc.perform(submit(shared, "editor").param("order", "2").param("revision", sharedRevision))
                .andExpect(redirectedUrl(shared));
        mvc.perform(submit(shared, "both").param("order", "3").param("revision", sharedRevision))
                .andExpect(status().isConflict())
                .andExpect(content().string(containsString(RELOAD)))
                .andExpect(content().string(containsString("value=\"3\"")));
        assertThat(editor.template(id(shared)).displayOrder()).isEqualTo(2);
    }

    @Test
    void shouldSerializeConcurrentSavesFromTheSameForm() throws Exception {
        String shared = createService("editor");
        String path = shared + "/editions/EN";
        saveCompleteCopy(path, "Original", "editor");
        String revision = revision(path);
        var start = new CyclicBarrier(2);

        try (var executor = Executors.newFixedThreadPool(2)) {
            var editorSave = executor.submit(() -> raceRequest(copy(path, revision, "title", "Editor copy"), start));
            var dualRoleSave = executor.submit(() -> raceRequest(copy(path, revision, "title", "Dual-role copy").with(user("both")), start));
            MockHttpServletResponse first = editorSave.get(10, TimeUnit.SECONDS);
            MockHttpServletResponse second = dualRoleSave.get(10, TimeUnit.SECONDS);
            assertThat(List.of(first.getStatus(), second.getStatus())).containsExactlyInAnyOrder(302, 409);

            boolean editorWon = first.getStatus() == 302;
            assertThat(editor.languageEdition(id(shared), EN).orElseThrow().copy().title())
                    .isEqualTo(editorWon ? "Editor copy" : "Dual-role copy");
            MockHttpServletResponse conflict = editorWon ? second : first;
            assertThat(conflict.getContentAsString()).contains(RELOAD, editorWon ? "Dual-role copy" : "Editor copy");
        }
    }

    @Test
    void shouldRejectTheStaleActionWhenPublishingRacesWithACopyEdit() throws Exception {
        String shared = createService("editor");
        String path = shared + "/editions/EN";
        saveCompleteCopy(path, "Original", "editor");
        String revision = revision(path);
        var start = new CyclicBarrier(2);

        try (var executor = Executors.newFixedThreadPool(2)) {
            var publish = executor.submit(() -> raceRequest(
                    submit(path + "/publish", "both").param("revision", revision), start));
            var edit = executor.submit(() -> raceRequest(copy(path, revision, "title", "Updated draft"), start));
            var publishResponse = publish.get(10, TimeUnit.SECONDS);
            var editResponse = edit.get(10, TimeUnit.SECONDS);
            assertThat(List.of(publishResponse.getStatus(), editResponse.getStatus()))
                    .containsExactlyInAnyOrder(302, 409);

            boolean published = publishResponse.getStatus() == 302;
            var current = editor.languageEdition(id(shared), EN).orElseThrow();
            assertThat(current.status()).isEqualTo(published ? PUBLISHED : DRAFT);
            assertThat(current.copy().title()).isEqualTo(published ? "Original" : "Updated draft");
            assertThat((published ? editResponse : publishResponse).getContentAsString()).contains(RELOAD);
        }
    }

    @Test
    void shouldRecordCreatorPreserveAfterDisablementAndRenderUnknownForHistoricalServices() throws Exception {
        String creatorLogin = "svc-creator-" + UUID.randomUUID().toString().substring(0, 8);
        staffAccounts.save(StaffAccountFixtures.editor(creatorLogin));
        String shared = createService(creatorLogin);
        staffService.disable(creatorLogin);

        for (String path : List.of(shared, shared + "/delete")) {
            mvc.perform(get(path).param("lang", "en").with(user("editor")))
                    .andExpect(status().isOk())
                    .andExpect(content().string(containsString(creatorLogin)));
        }

        long historicalId = editor.create("historical-" + UUID.randomUUID(), 5);
        String historicalPath = ROOT + "/" + editor.template(historicalId).publicId();
        for (String path : List.of(historicalPath, historicalPath + "/delete")) {
            mvc.perform(get(path).param("lang", "en").with(user("editor")))
                    .andExpect(status().isOk())
                    .andExpect(content().string(containsString("Unknown creator (historical record)")));
        }
    }

    @Test
    void shouldHardDeleteUnreferencedServiceWithTranslationsAndEnforceRolesCsrfAndGetSafety() throws Exception {
        String shared = createService("editor");
        long serviceId = id(shared);
        saveCompleteCopy(shared + "/editions/EN", "Deletable service", "editor");
        String deletePath = shared + "/delete";

        mvc.perform(get(deletePath).with(user("agent"))).andExpect(status().isForbidden());
        mvc.perform(post(deletePath).with(user("agent")).with(csrf()).param("revision", "x"))
                .andExpect(status().isForbidden());
        mvc.perform(post(deletePath).with(user("editor")).param("revision", "x"))
                .andExpect(status().isForbidden());

        // GET is side-effect free.
        String deleteRev = revision(deletePath);
        assertThat(templates.findById(serviceId)).isPresent();

        // Intervening edit invalidates delete revision with 409.
        saveCompleteCopy(shared + "/editions/EN", "Edited before delete", "editor");
        mvc.perform(submit(deletePath, "both").param("revision", deleteRev))
                .andExpect(status().isConflict())
                .andExpect(content().string(containsString("Reload the confirmation page")));

        // Valid confirmation deletes template and cascades translations.
        mvc.perform(submit(deletePath, "both").param("revision", revision(deletePath)))
                .andExpect(redirectedUrl(ROOT));
        assertThat(templates.findById(serviceId)).isEmpty();
        assertThat(translations.findByTemplateIdOrderByLanguageAsc(serviceId)).isEmpty();
        mvc.perform(get(shared).with(user("editor"))).andExpect(status().isNotFound());
    }

    @Test
    void shouldBlockServiceDeleteWhenReferencedByInquiryAndOfferWithdrawal() throws Exception {
        String shared = createService("editor");
        long serviceId = id(shared);
        String enPath = shared + "/editions/EN";
        saveCompleteCopy(enPath, "Referenced service", "editor");
        changeStatus(enPath, "publish", "editor");

        jdbc.sql("""
                INSERT INTO inquiry (public_id, submission_uuid, traveler_name, service_id)
                VALUES (gen_random_uuid(), :uuid, 'Service traveler', :serviceId)
                """).param("uuid", UUID.randomUUID()).param("serviceId", serviceId).update();

        String deletePath = shared + "/delete";
        mvc.perform(get(deletePath).param("lang", "en").with(user("editor")))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Customer inquiries referencing this record")))
                .andExpect(content().string(containsString("Withdraw")))
                .andExpect(content().string(containsString(enPath)));
        mvc.perform(submit(deletePath, "editor").param("revision", editor.deletePreview(serviceId, EN).revision()))
                .andExpect(status().isConflict())
                .andExpect(content().string(containsString("Customer inquiries referencing this record")))
                .andExpect(content().string(containsString("Withdraw")))
                .andExpect(content().string(containsString(enPath)));

        // Withdrawal hides the public page while preserving the service and inquiry.
        changeStatus(enPath, "withdraw", "editor");
        mvc.perform(get("/services/" + publicId(shared)).param("lang", "en")).andExpect(status().isNotFound());
        assertThat(templates.findById(serviceId)).isPresent();
    }

    @Test
    void shouldSerializeConcurrentServicePublishDeleteAndInquiryCreationRacingDelete() throws Exception {
        // Race 1: Publish vs delete.
        String shared = createService("editor");
        long serviceId = id(shared);
        String enPath = shared + "/editions/EN";
        saveCompleteCopy(enPath, "Race service", "editor");
        String pubRev = revision(enPath);
        String delRev = revision(shared + "/delete");
        var start1 = new CyclicBarrier(2);
        try (var executor = Executors.newFixedThreadPool(2)) {
            var pubCall = executor.submit(() -> raceRequest(submit(enPath + "/publish", "both").param("revision", pubRev), start1));
            var delCall = executor.submit(() -> raceRequest(submit(shared + "/delete", "editor").param("revision", delRev), start1));
            int pubStatus = pubCall.get(15, TimeUnit.SECONDS).getStatus();
            int delStatus = delCall.get(15, TimeUnit.SECONDS).getStatus();
            if (pubStatus == 302) {
                assertThat(delStatus).isEqualTo(409);
                assertThat(editor.languageEdition(serviceId, EN).orElseThrow().status()).isEqualTo(PUBLISHED);
            } else {
                assertThat(delStatus).isEqualTo(302);
                assertThat(pubStatus).isEqualTo(404);
                assertThat(templates.findById(serviceId)).isEmpty();
            }
        }

        // Race 2: Inquiry creation referencing service_id racing service delete.
        String racingShared = createService("editor");
        long racingId = id(racingShared);
        String racingEn = racingShared + "/editions/EN";
        saveCompleteCopy(racingEn, "Callback race service", "editor");
        changeStatus(racingEn, "publish", "editor");
        String racingDeleteRev = revision(racingShared + "/delete");

        var start2 = new CyclicBarrier(2);
        try (var executor = Executors.newFixedThreadPool(2)) {
            var deleteCall = executor.submit(() -> raceRequest(
                    submit(racingShared + "/delete", "editor")
                            .cookie(new Cookie("language", "en"))
                            .param("revision", racingDeleteRev), start2));
            var inquiryCall = executor.submit(() -> {
                start2.await(5, TimeUnit.SECONDS);
                try {
                    jdbc.sql("""
                            INSERT INTO inquiry (public_id, submission_uuid, traveler_name, service_id)
                            VALUES (gen_random_uuid(), :uuid, 'Racing Callback', :serviceId)
                            """).param("uuid", UUID.randomUUID()).param("serviceId", racingId).update();
                    return "CREATED";
                } catch (org.springframework.dao.DataIntegrityViolationException error) {
                    return "FK_REJECTED";
                }
            });

            MockHttpServletResponse delResp = deleteCall.get(15, TimeUnit.SECONDS);
            String inquiryOutcome = inquiryCall.get(15, TimeUnit.SECONDS);
            if ("CREATED".equals(inquiryOutcome)) {
                assertThat(delResp.getStatus()).isEqualTo(409);
                assertThat(delResp.getContentAsString()).contains("Customer inquiries referencing this record");
                assertThat(templates.findById(racingId)).isPresent();
            } else {
                assertThat(delResp.getStatus()).isEqualTo(302);
                assertThat(inquiryOutcome).isEqualTo("FK_REJECTED");
                assertThat(templates.findById(racingId)).isEmpty();
            }
        }
    }

    private MockHttpServletResponse raceRequest(MockHttpServletRequestBuilder request, CyclicBarrier start)
            throws Exception {
        start.await(5, TimeUnit.SECONDS);
        return mvc.perform(request).andReturn().getResponse();
    }

    private String createService(String login) throws Exception {
        String key = "service-" + UUID.randomUUID();
        mvc.perform(get(ROOT + "/new").with(user(login))).andExpect(status().isOk());
        String path = mvc.perform(submit(ROOT, login).param("serviceKey", key).param("order", "0"))
                .andExpect(status().is3xxRedirection()).andReturn().getResponse().getRedirectedUrl();
        mvc.perform(get(ROOT).with(user(login))).andExpect(status().isOk())
                .andExpect(content().string(containsString(key)));
        return path;
    }

    private void saveCompleteCopy(String path, String title, String login) throws Exception {
        mvc.perform(copy(path, revision(path), "title", title).with(user(login))).andExpect(redirectedUrl(path));
    }

    private void changeStatus(String path, String action, String login) throws Exception {
        String revision = revision(path);
        if ("withdraw".equals(action)) {
            long templateId = id(path.substring(0, path.indexOf("/editions/")));
            var copy = editor.languageEdition(templateId,
                    am.mghon._43.catalog.TourLanguage.valueOf(path.substring(path.lastIndexOf('/') + 1)))
                    .orElseThrow().copy();
            mvc.perform(submit(path + "/withdraw", login).param("revision", revision)
                            .param("withdrawalChoice", "confirm").param("title", copy.title())
                            .param("summary", copy.summary()).param("description", copy.description())
                            .param("callToAction", copy.callToAction()))
                    .andExpect(redirectedUrl(path));
        } else {
            mvc.perform(submit(path + "/" + action, login).param("revision", revision))
                    .andExpect(redirectedUrl(path));
        }
    }

    private void assertInvalidAction(String path, String action) throws Exception {
        mvc.perform(submit(path + "/" + action, "editor").param("revision", revision(path)))
                .andExpect(model().attribute("domainError", "editor.error.INVALID_TRANSITION"));
    }

    private String revision(String path) throws Exception {
        String html = mvc.perform(get(path).with(user("editor"))).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        var matcher = Pattern.compile("name=\"revision\" value=\"([a-f0-9]+)\"").matcher(html);
        assertThat(matcher.find()).as("revision rendered on %s", path).isTrue();
        return matcher.group(1);
    }

    private static MediaUpload.PreparedImage inlineImage() {
        byte[] bytes = {1, 2, 3, 4};
        return new MediaUpload.PreparedImage(bytes.length, "a".repeat(64), false, List.of(
                new MediaUpload.Variant(MediaVariantKind.INLINE_SMALL, 640, 800, 80, bytes),
                new MediaUpload.Variant(MediaVariantKind.INLINE, 1280, 1600, 80, bytes)), null);
    }
}
