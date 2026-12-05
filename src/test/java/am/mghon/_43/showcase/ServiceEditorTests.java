package am.mghon._43.showcase;

import am.mghon._43.catalog.CatalogEditException;
import am.mghon._43.staff.StaffAccountFixtures;
import am.mghon._43.staff.StaffAccountRepository;
import jakarta.servlet.http.Cookie;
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
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import static am.mghon._43.catalog.CatalogEditException.Code.INVALID_TRANSITION;
import static am.mghon._43.catalog.TourLanguage.EN;
import static am.mghon._43.catalog.TranslationStatus.DRAFT;
import static am.mghon._43.catalog.TranslationStatus.PUBLISHED;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.hamcrest.Matchers.containsString;
import static org.mockito.Mockito.when;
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
    @MockitoBean
    StaffAccountRepository staffAccounts;

    @DynamicPropertySource
    static void databaseProperties(DynamicPropertyRegistry properties) {
        properties.add("spring.datasource.url", postgres::getJdbcUrl);
        properties.add("spring.datasource.username", postgres::getUsername);
        properties.add("spring.datasource.password", postgres::getPassword);
    }

    static Stream<Arguments> blankCopy() {
        return COPY_FIELDS.stream().flatMap(field ->
                Stream.of(null, "", " \t\r\n").map(value -> Arguments.of(field, value)));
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

    private static long id(String shared) {
        return Long.parseLong(shared.substring(shared.lastIndexOf('/') + 1));
    }

    @BeforeEach
    void setUpAccounts() {
        when(staffAccounts.findByLogin("editor")).thenReturn(Optional.of(StaffAccountFixtures.editor()));
        when(staffAccounts.findByLogin("both")).thenReturn(Optional.of(StaffAccountFixtures.editorAndAgent()));
        when(staffAccounts.findByLogin("agent")).thenReturn(Optional.of(StaffAccountFixtures.agent()));
    }

    @Test
    void shouldCreatePublishAndEditWithAnIncompleteSiblingThenWithdrawAndRepublishAtTheSameId() throws Exception {
        String shared = createService("both");
        String hy = shared + "/translations/HY";
        String en = shared + "/translations/EN";
        String ru = shared + "/translations/RU";
        String publicPath = "/services/" + shared.substring(shared.lastIndexOf('/') + 1);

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

        mvc.perform(get("/callback").param("serviceId", Long.toString(id(shared))).param("lang", "en"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Updated visa assistance")));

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
        String en = shared + "/translations/EN";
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
        String path = shared + "/translations/EN";
        mvc.perform(copy(path, revision(path), field, blank)).andExpect(redirectedUrl(path));
        mvc.perform(submit(path + "/publish", "editor").param("revision", revision(path)))
                .andExpect(model().attribute("domainError", "editor.error.REQUIRED_FOR_PUBLICATION"))
                .andExpect(model().attribute("errorFields", List.of(field)));

        saveCompleteCopy(path, "Complete copy", "editor");
        changeStatus(path, "publish", "editor");
        mvc.perform(copy(path, revision(path), field, blank))
                .andExpect(model().attribute("domainError", "editor.error.REQUIRED_FOR_PUBLICATION"))
                .andExpect(model().attribute("errorFields", List.of(field)));
        assertThat(editor.translation(id(shared), EN).orElseThrow().copy().title()).isEqualTo("Complete copy");
    }

    @Test
    void shouldRejectInvalidTransitionsIncludingPublishedToDraft() throws Exception {
        String shared = createService("editor");
        String path = shared + "/translations/EN";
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
        String path = shared + "/translations/EN";
        for (String url : List.of(ROOT, ROOT + "/new", shared, path)) {
            mvc.perform(get(url).with(user("agent"))).andExpect(status().isForbidden());
        }
        for (String url : List.of(ROOT, shared, path, path + "/publish", path + "/withdraw")) {
            mvc.perform(submit(url, "agent")).andExpect(status().isForbidden());
        }
    }

    @Test
    void shouldKeepFirstSaveAndPreserveSecondEditorsInputWithReloadPrompt() throws Exception {
        String shared = createService("editor");
        String path = shared + "/translations/EN";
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
        var current = editor.translation(id(shared), EN).orElseThrow();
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
        String path = shared + "/translations/EN";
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
            assertThat(editor.translation(id(shared), EN).orElseThrow().copy().title())
                    .isEqualTo(editorWon ? "Editor copy" : "Dual-role copy");
            MockHttpServletResponse conflict = editorWon ? second : first;
            assertThat(conflict.getContentAsString()).contains(RELOAD, editorWon ? "Dual-role copy" : "Editor copy");
        }
    }

    @Test
    void shouldRejectTheStaleActionWhenPublishingRacesWithACopyEdit() throws Exception {
        String shared = createService("editor");
        String path = shared + "/translations/EN";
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
            var current = editor.translation(id(shared), EN).orElseThrow();
            assertThat(current.status()).isEqualTo(published ? PUBLISHED : DRAFT);
            assertThat(current.copy().title()).isEqualTo(published ? "Original" : "Updated draft");
            assertThat((published ? editResponse : publishResponse).getContentAsString()).contains(RELOAD);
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
        mvc.perform(submit(path + "/" + action, login).param("revision", revision(path)))
                .andExpect(redirectedUrl(path));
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
}
