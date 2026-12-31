package am.mghon._43.pages;

import am.mghon._43.PostgresIntegrationTest;
import am.mghon._43.catalog.LanguageEditionStatus;
import am.mghon._43.staff.StaffAccountFixtures;
import am.mghon._43.staff.StaffAccountRepository;
import jakarta.servlet.http.Cookie;
import org.jsoup.Jsoup;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.MessageSource;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.postgresql.PostgreSQLContainer;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;

import static am.mghon._43.catalog.LanguageEditionStatus.*;
import static am.mghon._43.catalog.TourLanguage.EN;
import static am.mghon._43.pages.SitePage.ABOUT;
import static am.mghon._43.pages.SitePage.CONTACTS;
import static am.mghon._43.pages.SitePageEditorService.contactsRevision;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties = {"inquiry.retention.cron=-", "inquiry.notifications.scheduled=false",
        "inquiry.submission-secret=test-only-key-with-at-least-32-bytes"})
@AutoConfigureMockMvc
@PostgresIntegrationTest
class SitePageStaffTests {
    @Container
    static final PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:17-alpine");

    private static final String ROOT = "/staff/editor/pages";
    private static final String ABOUT_COPY = ROOT + "/about/editions/EN";
    private static final String CONTACTS_COPY = ROOT + "/contacts/editions/EN";
    private static final String SHARED = ROOT + "/contacts";
    private static final String EMAIL = "agency@example.org";
    private static final Pattern REVISION = Pattern.compile("name=\"revision\" value=\"([a-f0-9]+)\"");

    @Autowired
    MockMvc mvc;
    @Autowired
    SitePageEditorService editor;
    @Autowired
    SitePageRepository pages;
    @Autowired
    SitePageLanguageEditionRepository translations;
    @Autowired
    MessageSource messages;

    @DynamicPropertySource
    static void databaseProperties(DynamicPropertyRegistry properties) {
        properties.add("spring.datasource.url", postgres::getJdbcUrl);
        properties.add("spring.datasource.username", postgres::getUsername);
        properties.add("spring.datasource.password", postgres::getPassword);
    }

    @BeforeAll
    static void createStaff(@Autowired StaffAccountRepository accounts) {
        List.of(StaffAccountFixtures.editor(), StaffAccountFixtures.agent(), StaffAccountFixtures.editorAndAgent())
                .forEach(accounts::save);
    }

    private static String html(MvcResult result) throws Exception {
        return result.getResponse().getContentAsString(StandardCharsets.UTF_8);
    }

    private static MockHttpServletRequestBuilder aboutCopy(String login, String revision, String title) {
        return submit(ABOUT_COPY, login, revision).param("title", title)
                .param("curators", title + " curators").param("selection", title + " selection");
    }

    private MockHttpServletRequestBuilder withdrawal(String path, String login, String revision, String choice)
            throws Exception {
        var page = Jsoup.parse(html(mvc.perform(get(path).with(user(login)).param("lang", "en"))
                .andExpect(status().isOk()).andReturn()));
        var form = page.selectFirst("form[data-language-edition-form]");
        assertThat(form).isNotNull();
        var request = submit(path + "/withdraw", login, revision).param("withdrawalChoice", choice);
        for (var field : form.select("input[name], textarea[name], select[name]")) {
            if (!"revision".equals(field.attr("name"))) {
                request.param(field.attr("name"), field.val());
            }
        }
        return request;
    }

    private static MockHttpServletRequestBuilder submit(String path, String login, String revision) {
        return post(path).with(user(login)).with(csrf()).cookie(new Cookie("language", "ru")).param("revision", revision);
    }

    @BeforeEach
    void resetPages() {
        translations.deleteAllInBatch();
        editor.updateContacts(contactsRevision(editor.contacts()), new SitePage.Contacts(null, null, null, null));
    }

    @ParameterizedTest
    @ValueSource(strings = {"editor", "both"})
    void shouldLetEditorAndDualRoleAccountsReadAndWriteEveryPageForm(String login) throws Exception {
        mvc.perform(get("/staff").with(user(login))).andExpect(status().isOk())
                .andExpect(content().string(containsString("href=\"" + ROOT + "\"")));
        String list = html(mvc.perform(get(ROOT).with(user(login))).andExpect(status().isOk()).andReturn());
        assertThat(list).contains("href=\"" + SHARED + "\"");
        for (String key : List.of(ABOUT, CONTACTS)) {
            for (String language : List.of("HY", "EN", "RU")) {
                String path = ROOT + "/" + key + "/editions/" + language;
                assertThat(list).contains("href=\"" + path + "\"");
                revision(path, login);
            }
        }

        String shared = revision(SHARED, login);
        mvc.perform(submit(SHARED, login, shared).param("email", EMAIL)
                        .param("phone", "+37410123456").param("telegram", "@agency_tours")
                        .param("whatsapp", "+37499123456"))
                .andExpect(redirectedUrl(SHARED));
        assertThat(editor.contacts()).isEqualTo(new SitePage.Contacts(EMAIL, "+37410123456", "@agency_tours",
                "+37499123456"));

        mvc.perform(aboutCopy(login, revision(ABOUT_COPY, login), "About the agency"))
                .andExpect(redirectedUrl(ABOUT_COPY));
        mvc.perform(submit(CONTACTS_COPY, login, revision(CONTACTS_COPY, login)).param("title", "Contact the agency")
                        .param("intro", "Get in touch").param("address", "Address copy").param("hours", "Hours copy"))
                .andExpect(redirectedUrl(CONTACTS_COPY));
        for (String path : List.of(ABOUT_COPY, CONTACTS_COPY)) {
            for (String action : List.of("publish", "withdraw", "publish")) {
                String original = revision(path, login);
                if ("withdraw".equals(action)) {
                    mvc.perform(submit(path + "/withdraw", login, original))
                            .andExpect(status().isOk())
                            .andExpect(content().string(containsString(messages.getMessage(
                                    "editor.withdraw.confirm.title", null, Locale.forLanguageTag("ru")))));
                    mvc.perform(withdrawal(path, login, original, "confirm")).andExpect(redirectedUrl(path));
                } else {
                    mvc.perform(submit(path + "/" + action, login, original)).andExpect(redirectedUrl(path));
                }
            }
        }
        mvc.perform(get("/contacts").param("lang", "en")).andExpect(status().isOk())
                .andExpect(content().string(containsString("Hours copy")));
    }

    @Test
    void shouldLabelMissingAndSavedPageLanguageEditionsByTheirAction() throws Exception {
        var initial = Jsoup.parse(html(mvc.perform(get(ROOT).with(user("editor")).param("lang", "en"))
                .andExpect(status().isOk()).andReturn()));
        assertThat(initial.select("a[href='" + ABOUT_COPY + "']").text()).isEqualTo("Create English edition");
        assertThat(initial.select("a[href='" + CONTACTS_COPY + "']").text()).isEqualTo("Create English edition");

        mvc.perform(aboutCopy("editor", revision(ABOUT_COPY, "editor"), "About the agency"))
                .andExpect(redirectedUrl(ABOUT_COPY));

        var updated = Jsoup.parse(html(mvc.perform(get(ROOT).with(user("editor")).param("lang", "en"))
                .andExpect(status().isOk()).andReturn()));
        assertThat(updated.select("a[href='" + ABOUT_COPY + "']").text()).isEqualTo("Edit English");
        assertThat(updated.select("a[href='" + CONTACTS_COPY + "']").text()).isEqualTo("Create English edition");
    }

    @Test
    void shouldRenderFixedPageEditionWorkbenchAndKeepFailedSaveOnCurrentLanguage() throws Exception {
        mvc.perform(aboutCopy("editor", revision(ABOUT_COPY, "editor"), "About the agency"))
                .andExpect(redirectedUrl(ABOUT_COPY));

        String originalRevision = revision(ABOUT_COPY, "editor");
        mvc.perform(aboutCopy("editor", originalRevision, "Concurrent saved edit"))
                .andExpect(redirectedUrl(ABOUT_COPY));
        var failed = mvc.perform(submit(ABOUT_COPY, "editor", originalRevision).param("title", "Unsaved title")
                        .param("curators", "Unsaved curators").param("selection", "Unsaved selection")
                        .param("switchToLanguage", "RU"))
                .andExpect(status().isConflict()).andReturn();
        var failedPage = Jsoup.parse(html(failed));
        assertThat(failedPage.select("h1").text()).isEqualTo("Concurrent saved edit — Английский");
        assertThat(failedPage.select(".staff-edition-tab[aria-current=page]").attr("data-language")).isEqualTo("EN");
        assertThat(failedPage.select("#title").attr("value")).isEqualTo("Unsaved title");
        assertThat(failedPage.select("form[data-language-edition-form]").attr("data-initially-dirty")).isEqualTo("true");

        var page = Jsoup.parse(html(mvc.perform(get(ABOUT_COPY).with(user("editor")).param("lang", "en"))
                .andExpect(status().isOk()).andReturn()));
        assertThat(page.select("h1").text()).isEqualTo("Concurrent saved edit — English");
        assertThat(page.select(".staff-breadcrumbs li").eachText())
                .containsExactly("Site pages", "Concurrent saved edit", "English");
        assertThat(page.select(".staff-edition-tabs li").eachAttr("data-language"))
                .containsExactly("HY", "EN", "RU");
        assertThat(page.select(".staff-edition-tab[data-language=EN] [data-status=DRAFT]")).hasSize(1);
        assertThat(page.select(".staff-edition-tab[data-language=HY] [data-status=NEW]")).hasSize(1);
        assertThat(page.select(".staff-edition-tab[data-language=RU] [data-status=NEW]")).hasSize(1);
        assertThat(page.select("a[data-language-switch]").eachAttr("target")).containsOnly("_blank");
        assertThat(page.select(".staff-language-switch-dialog")).hasSize(1);

        mvc.perform(aboutCopy("editor", revision(ABOUT_COPY, "editor"), "Updated about")
                        .param("switchToLanguage", "RU"))
                .andExpect(redirectedUrl(ROOT + "/about/editions/RU"));
    }

    @Test
    void shouldPrefillANewFixedPageEditionFromASavedSiblingAndKeepReferenceReadOnly() throws Exception {
        String armenian = ROOT + "/about/editions/HY";
        mvc.perform(submit(armenian, "editor", revision(armenian, "editor")).param("title", "Armenian about")
                        .param("curators", "Armenian about curators").param("selection", "Armenian about selection"))
                .andExpect(redirectedUrl(armenian));

        var page = Jsoup.parse(html(mvc.perform(get(ABOUT_COPY).with(user("editor")).param("lang", "en")
                        .param("copyFromLanguage", "HY"))
                .andExpect(status().isOk()).andReturn()));

        assertThat(page.select("#title").attr("value")).isEqualTo("Armenian about");
        assertThat(page.select("#curators").text()).contains("Armenian about curators");
        assertThat(page.select("#selection").text()).contains("Armenian about selection");
        assertThat(editor.languageEdition(ABOUT, EN)).isEmpty();

        mvc.perform(get(ABOUT_COPY + "/reference/HY").with(user("editor")).param("lang", "en"))
                .andExpect(status().isOk()).andExpect(header().string("Cache-Control", "private, no-store"))
                .andExpect(content().string(containsString("Armenian about")));
        mvc.perform(get(ABOUT_COPY + "/reference/RU").with(user("editor")).param("lang", "en"))
                .andExpect(status().isNotFound());
    }

    @Test
    void shouldPublishTheSubmittedFixedPageCopyFromTheStickyActionBar() throws Exception {
        mvc.perform(aboutCopy("editor", revision(ABOUT_COPY, "editor"), "Saved about"))
                .andExpect(redirectedUrl(ABOUT_COPY));

        var page = Jsoup.parse(html(mvc.perform(get(ABOUT_COPY).with(user("editor")).param("lang", "en"))
                .andExpect(status().isOk()).andReturn()));
        assertThat(page.select("[data-staff-sticky-action-bar]")).hasSize(1);
        assertThat(page.select("[data-staff-sticky-action-bar][data-status]")).isEmpty();
        assertThat(page.select("[data-staff-sticky-action-bar] .staff-publication-readiness")).isEmpty();
        assertThat(page.select(".staff-publication-readiness")).hasSize(1);
        assertThat(page.select("[data-edition-action=save].btn-primary")).hasSize(1);
        assertThat(page.select("[data-edition-action=publish]").attr("formaction")).isEqualTo(ABOUT_COPY + "/publish");

        mvc.perform(submit(ABOUT_COPY + "/publish", "editor", revision(ABOUT_COPY, "editor"))
                        .param("title", "Published in one submission")
                        .param("curators", "Submitted curators")
                        .param("selection", "Submitted selection"))
                .andExpect(redirectedUrl(ABOUT_COPY));

        var published = editor.languageEdition(ABOUT, EN).orElseThrow();
        assertThat(published.status()).isEqualTo(PUBLISHED);
        assertThat(published.copy().title()).isEqualTo("Published in one submission");
        mvc.perform(get("/about").param("lang", "en")).andExpect(status().isOk())
                .andExpect(content().string(containsString("Published in one submission")));
    }

    @ParameterizedTest
    @ValueSource(strings = {"hy", "en", "ru"})
    void shouldRenderSharedContactsInTheUnifiedWorkbenchWithoutJavaScript(String language) throws Exception {
        Locale locale = Locale.forLanguageTag(language);
        String title = messages.getMessage("editor.pages.sharedContacts", null, locale);
        var page = Jsoup.parse(html(mvc.perform(get(SHARED).with(user("editor")).param("lang", language))
                .andExpect(status().isOk()).andReturn()));

        assertThat(page.select("html").attr("lang")).isEqualTo(language);
        assertThat(page.select("main#staff-main.staff-entity-workbench")).hasSize(1);
        assertThat(page.select("h1").eachText()).containsExactly(title);
        assertThat(page.select(".staff-breadcrumbs [aria-current=page]").eachText()).containsExactly(title);
        assertThat(page.select(".staff-breadcrumbs a").attr("href")).isEqualTo(ROOT);
        assertThat(page.select(".staff-workbench-layout")).hasSize(1);
        assertThat(page.select(".staff-workbench-layout.has-rail, .staff-workbench-rail")).isEmpty();
        assertThat(page.select("form.staff-form-card[method=post][action='" + SHARED + "']")).hasSize(1);
        assertThat(page.select("form input[name=revision]")).hasSize(1);
        assertThat(page.select("form input[name=email], form input[name=phone], form input[name=telegram], "
                + "form input[name=whatsapp]")).hasSize(4);
        assertThat(page.select(".staff-form-footer button[type=submit]")).hasSize(1);
        assertThat(page.select(".staff-form-footer a.btn-secondary").attr("href")).isEqualTo(ROOT);
        assertThat(page.select("button:not([type=submit]):not([type=button])")).isEmpty();
        assertThat(page.select("nav:not([aria-label])")).isEmpty();
    }

    @Test
    void shouldRequireAuthenticationAndEditorRoleAndProtectEveryWriteWithCsrf() throws Exception {
        mvc.perform(get("/staff").with(user("agent"))).andExpect(status().isOk())
                .andExpect(content().string(not(containsString(ROOT))));
        for (String path : List.of(ROOT, SHARED, ABOUT_COPY, CONTACTS_COPY)) {
            mvc.perform(get(path).with(anonymous())).andExpect(redirectedUrl("/staff/login"));
            mvc.perform(get(path).with(user("agent"))).andExpect(status().isForbidden());
        }
        for (String path : List.of(SHARED, ABOUT_COPY, ABOUT_COPY + "/publish", ABOUT_COPY + "/withdraw",
                CONTACTS_COPY, CONTACTS_COPY + "/publish", CONTACTS_COPY + "/withdraw")) {
            mvc.perform(post(path).with(csrf()).with(anonymous())).andExpect(redirectedUrl("/staff/login"));
            mvc.perform(post(path).with(csrf()).with(user("agent"))).andExpect(status().isForbidden());
            for (String login : List.of("editor", "both")) {
                mvc.perform(post(path).with(user(login))).andExpect(status().isForbidden());
            }
        }
        mvc.perform(post(SHARED).with(user("editor")).with(csrf()).cookie(new Cookie("language", "en")))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("This field is required.")));
        assertThat(translations.count()).isZero();
        assertThat(editor.contacts().email()).isNull();
    }

    @Test
    void shouldRetireLegacyFixedPageLanguageEditionRouteWithoutMutation() throws Exception {
        String legacy = ROOT + "/about/translations/EN";
        List<String> retiredPaths = List.of(legacy, legacy + "/publish", legacy + "/withdraw");

        for (String path : retiredPaths) {
            mvc.perform(get(path).with(user("editor"))).andExpect(status().isNotFound());
            mvc.perform(post(path).with(user("editor")).with(csrf()).param("title", "Legacy title"))
                    .andExpect(status().isNotFound());
        }

        assertThat(translations.count()).isZero();
        assertThat(editor.languageEdition(ABOUT, EN)).isEmpty();
    }

    @Test
    void shouldExposeOnlyTheTwoFixedPagesWithoutCreationOrDeletionRoutes() throws Exception {
        mvc.perform(get(ROOT + "/new").with(user("editor"))).andExpect(status().isNotFound());
        mvc.perform(post(ROOT).with(user("editor")).with(csrf())).andExpect(status().isMethodNotAllowed());
        mvc.perform(get(ROOT + "/new-page/editions/EN").with(user("editor"))).andExpect(status().isNotFound());
        mvc.perform(submit(ROOT + "/new-page/editions/EN", "editor", revision(ABOUT_COPY, "editor")))
                .andExpect(status().isNotFound());
        mvc.perform(delete(SHARED).with(user("editor")).with(csrf())).andExpect(status().isMethodNotAllowed());
        mvc.perform(delete(ROOT + "/about").with(user("editor")).with(csrf())).andExpect(status().isNotFound());
        mvc.perform(delete(ABOUT_COPY).with(user("editor")).with(csrf())).andExpect(status().isMethodNotAllowed());
        assertThat(pages.findAll()).extracting(SitePage::key).containsExactlyInAnyOrder(ABOUT, CONTACTS);
        assertThat(translations.count()).isZero();
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void shouldKeepOnlyOneConcurrentSaveFromTheSameRevision(boolean existingDraft) throws Exception {
        if (existingDraft) {
            mvc.perform(aboutCopy("editor", revision(ABOUT_COPY, "editor"), "Initial draft"))
                    .andExpect(redirectedUrl(ABOUT_COPY));
        }
        String original = revision(ABOUT_COPY, "editor");
        var race = race(aboutCopy("editor", original, "First copy"), aboutCopy("both", original, "Second copy"));

        String winningTitle = race.firstWon() ? "First copy" : "Second copy";
        String losingTitle = race.firstWon() ? "Second copy" : "First copy";
        assertStale(race.loser(), original, ABOUT_COPY, losingTitle);
        assertThat(html(race.loser())).contains(losingTitle + " curators", losingTitle + " selection");
        assertAbout(DRAFT, winningTitle);
        assertThat(translations.count()).isEqualTo(1);
    }

    @Test
    void shouldSerializeWithdrawalAgainstACopyEditFromTheSameRevision() throws Exception {
        mvc.perform(aboutCopy("editor", revision(ABOUT_COPY, "editor"), "Published copy"))
                .andExpect(redirectedUrl(ABOUT_COPY));
        mvc.perform(submit(ABOUT_COPY + "/publish", "editor", revision(ABOUT_COPY, "editor")))
                .andExpect(redirectedUrl(ABOUT_COPY));
        String original = revision(ABOUT_COPY, "editor");

        var race = race(withdrawal(ABOUT_COPY, "both", original, "discard"),
                aboutCopy("editor", original, "Edited copy"));

        assertStale(race.loser(), original, ABOUT_COPY, race.firstWon() ? "Edited copy" : "Published copy");
        if (race.firstWon()) {
            assertAbout(WITHDRAWN, "Published copy");
            mvc.perform(get("/about").param("lang", "en")).andExpect(status().isNotFound());
        } else {
            assertAbout(PUBLISHED, "Edited copy");
            mvc.perform(get("/about").param("lang", "en")).andExpect(status().isOk())
                    .andExpect(content().string(containsString("Edited copy")));
        }
    }

    @Test
    void shouldSerializeFirstContactsPublicationAgainstClearingTheLastChannel() throws Exception {
        mvc.perform(submit(SHARED, "editor", revision(SHARED, "editor")).param("email", EMAIL))
                .andExpect(redirectedUrl(SHARED));
        mvc.perform(submit(CONTACTS_COPY, "editor", revision(CONTACTS_COPY, "editor"))
                        .param("title", "Contacts").param("intro", "Contact us"))
                .andExpect(redirectedUrl(CONTACTS_COPY));

        var race = race(submit(CONTACTS_COPY + "/publish", "editor", revision(CONTACTS_COPY, "editor")),
                submit(SHARED, "both", revision(SHARED, "both")).param("email", ""));

        assertThat(race.loser().getResponse().getStatus()).isEqualTo(200);
        assertThat(race.loser().getModelAndView().getModel())
                .containsEntry("domainError", "editor.error.REQUIRED_FOR_PUBLICATION")
                .containsEntry("errorFields", List.of("contactChannels"));
        var translation = editor.languageEdition(CONTACTS, EN).orElseThrow();
        if (race.firstWon()) {
            assertThat(translation.status()).isEqualTo(PUBLISHED);
            assertThat(editor.contacts().email()).isEqualTo(EMAIL);
            mvc.perform(get("/contacts").param("lang", "en")).andExpect(status().isOk())
                    .andExpect(content().string(containsString(EMAIL)));
        } else {
            assertThat(translation.status()).isEqualTo(DRAFT);
            assertThat(editor.contacts().email()).isEmpty();
            mvc.perform(get("/contacts").param("lang", "en")).andExpect(status().isNotFound());
        }
    }

    @Test
    void shouldRetainSubmittedSharedDetailsAndRevisionOnAStaleSave() throws Exception {
        String original = revision(SHARED, "editor");
        mvc.perform(submit(SHARED, "editor", original).param("email", EMAIL)).andExpect(redirectedUrl(SHARED));
        var stale = mvc.perform(submit(SHARED, "both", original).param("email", "stale@example.org")
                .param("phone", "+37410123456")).andReturn();

        assertStale(stale, original, SHARED, "stale@example.org");
        var stalePage = Jsoup.parse(html(stale));
        assertThat(stalePage.select("#editor-domain-error.staff-alert-error[role=alert]")).hasSize(1);
        assertThat(stalePage.select("#editor-domain-error a.btn-secondary[href='" + SHARED + "']")).hasSize(1);
        assertThat(html(stale)).contains("value=\"+37410123456\"");
        assertThat(editor.contacts().email()).isEqualTo(EMAIL);
        assertThat(editor.contacts().phone()).isNull();
    }

    private void assertAbout(LanguageEditionStatus status, String title) {
        var copy = new SitePageLanguageEdition.Copy(title, title + " curators", title + " selection", null, null, null);
        assertThat(editor.languageEdition(ABOUT, EN)).contains(new SitePageEditorService.LanguageEditionValues(status, copy));
    }

    private void assertStale(MvcResult result, String original, String path, String title) throws Exception {
        assertThat(result.getResponse().getStatus()).isEqualTo(409);
        Locale russian = Locale.forLanguageTag("ru");
        String content = html(result);
        assertThat(content).contains("lang=\"ru\"", "href=\"" + path + "\"", "value=\"" + title + "\"",
                "value=\"" + original + "\"", messages.getMessage("editor.error.STALE_EDIT", null, russian),
                messages.getMessage("editor.reload", null, russian));
        var page = Jsoup.parse(content);
        assertThat(page.select("[data-staff-sticky-action-bar] [data-edition-action=publish], "
                + "[data-staff-sticky-action-bar] [data-edition-action=withdraw]")).isEmpty();
        if (Boolean.TRUE.equals(result.getModelAndView().getModel().get("withdrawalConfirmation"))) {
            var choices = page.select("[data-withdrawal-confirmation] button[name=withdrawalChoice]");
            assertThat(choices).isNotEmpty();
            for (var choice : choices) {
                if (!"cancel".equals(choice.attr("value"))) {
                    assertThat(choice.hasAttr("disabled")).isTrue();
                }
            }
        } else {
            assertThat(page.select("[data-withdrawal-confirmation]")).isEmpty();
        }
    }

    private RaceResult race(MockHttpServletRequestBuilder first, MockHttpServletRequestBuilder second) throws Exception {
        var start = new CyclicBarrier(2);
        try (var executor = Executors.newFixedThreadPool(2)) {
            var firstRequest = executor.submit(() -> {
                start.await(10, TimeUnit.SECONDS);
                return mvc.perform(first).andReturn();
            });
            var secondRequest = executor.submit(() -> {
                start.await(10, TimeUnit.SECONDS);
                return mvc.perform(second).andReturn();
            });
            var firstResult = firstRequest.get(20, TimeUnit.SECONDS);
            var secondResult = secondRequest.get(20, TimeUnit.SECONDS);
            boolean firstWon = firstResult.getResponse().getStatus() == 302;
            assertThat(secondResult.getResponse().getStatus() == 302).isNotEqualTo(firstWon);
            return new RaceResult(firstWon, firstWon ? secondResult : firstResult);
        }
    }

    private String revision(String path, String login) throws Exception {
        String html = html(mvc.perform(get(path).param("lang", "en").with(user(login)))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("name=\"_csrf\""))).andReturn());
        var match = REVISION.matcher(html);
        assertThat(match.find()).as("revision on %s", path).isTrue();
        return match.group(1);
    }

    private record RaceResult(boolean firstWon, MvcResult loser) {
    }
}
