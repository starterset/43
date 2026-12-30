package am.mghon._43.staff;

import am.mghon._43.PostgresIntegrationTest;
import jakarta.servlet.http.Cookie;
import org.jsoup.Jsoup;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.postgresql.PostgreSQLContainer;

import java.io.Console;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;

import static am.mghon._43.staff.StaffRole.AGENT;
import static am.mghon._43.staff.StaffRole.EDITOR;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.hamcrest.Matchers.containsString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.response.SecurityMockMvcResultMatchers.authenticated;
import static org.springframework.security.test.web.servlet.response.SecurityMockMvcResultMatchers.unauthenticated;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties = {
        "inquiry.notifications.scheduled=false",
        "inquiry.submission-secret=test-only-key-with-at-least-32-bytes",
        "inquiry.retention.cron=-"
})
@AutoConfigureMockMvc
@PostgresIntegrationTest
@Import(StaffIntegrationTests.RoleEndpoints.class)
class StaffIntegrationTests {
    @Container
    static final PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:17-alpine");
    @Autowired
    StaffAccountService service;
    @Autowired
    StaffAccountRepository repository;
    @Autowired
    StaffOperatorCommand command;
    @Autowired
    JdbcClient jdbc;
    @Autowired
    MockMvc mvc;

    @DynamicPropertySource
    static void databaseProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", postgres::getJdbcUrl);
        registry.add("spring.datasource.username", postgres::getUsername);
        registry.add("spring.datasource.password", postgres::getPassword);
    }

    @Test
    void shouldMigrateCleanDatabaseAndProvisionStaffWithValidUniqueGrants() {
        char[] password = "initial password".toCharArray();
        command.execute(new String[]{"provision", "provisioned", "editor", "agent"}, terminal(password));
        assertThat(password).containsOnly('\0');
        var account = repository.findByLogin("provisioned").orElseThrow();
        assertThat(account.enabled()).isTrue();
        assertThat(account.passwordHash()).startsWith("{bcrypt}").doesNotContain("initial password");
        assertThat(account.roles()).containsExactlyInAnyOrder(EDITOR, AGENT);

        long id = jdbc.sql("SELECT id FROM staff_account WHERE login = 'provisioned'").query(Long.class).single();
        assertThatThrownBy(() -> service.provision("provisioned", "another password".toCharArray(), Set.of(EDITOR)))
                .isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> insertRole(id, "operator")).isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> insertRole(id, "editor")).isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> insertRole(-1, "editor")).isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void shouldRollbackAccountCreationWhenGrantInsertFails() {
        jdbc.sql("""
                CREATE FUNCTION reject_rollback_grant() RETURNS trigger LANGUAGE plpgsql AS $$
                BEGIN
                    IF EXISTS (SELECT FROM staff_account WHERE id = NEW.account_id AND login = 'rollback-test') THEN
                        RAISE EXCEPTION 'test grant rejection';
                    END IF;
                    RETURN NEW;
                END
                $$
                """).update();
        jdbc.sql("""
                CREATE TRIGGER reject_rollback_grant BEFORE INSERT ON staff_account_role
                FOR EACH ROW EXECUTE FUNCTION reject_rollback_grant()
                """).update();
        try {
            assertThatThrownBy(() -> service.provision("rollback-test", "initial password".toCharArray(), Set.of(EDITOR)))
                    .hasStackTraceContaining("test grant rejection");
            assertThat(repository.findByLogin("rollback-test")).isEmpty();
        } finally {
            jdbc.sql("DROP TRIGGER reject_rollback_grant ON staff_account_role").update();
            jdbc.sql("DROP FUNCTION reject_rollback_grant()").update();
        }
    }

    @ParameterizedTest
    @CsvSource({"editor, true, false", "agent, false, true", "both, true, true"})
    void shouldAllowSharedLandingAndEnforceIndividualRoles(String login, boolean editor, boolean agent) throws Exception {
        Set<StaffRole> roles = EnumSet.noneOf(StaffRole.class);
        if (editor) {
            roles.add(EDITOR);
        }
        if (agent) {
            roles.add(AGENT);
        }
        service.provision(login, "initial password".toCharArray(), roles);
        MockHttpSession session = signedInSession(login);

        String landing = mvc.perform(get("/staff").session(session).param("lang", "en")).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        var landingDocument = Jsoup.parse(landing);
        assertThat(landingDocument.select("#staff-sidebar .staff-nav-operations")).hasSize(agent ? 1 : 0);
        assertThat(landingDocument.select("#staff-sidebar .staff-nav-travel-catalog")).hasSize(editor ? 1 : 0);
        assertThat(landingDocument.select("#staff-sidebar .staff-nav-site-content")).hasSize(editor ? 1 : 0);
        assertThat(landingDocument.select("#staff-sidebar .staff-nav-matcher")).hasSize(editor ? 1 : 0);
        for (String link : Set.of("/tours", "/destinations", "/services", "/blog", "/pages", "/tags", "/questionnaire")) {
            assertThat(landing.contains("href=\"/staff/editor" + link + "\"")).as(link).isEqualTo(editor);
        }
        assertThat(landing.contains("href=\"/staff/agent/inquiries\"")).isEqualTo(agent);
        assertThat(landingDocument.select(".staff-card")).hasSize(1);
        assertThat(landingDocument.select("form[action='/staff/logout'][method='post'] input[name='_csrf']"))
                .hasSize(2);
        if (editor) {
            String editorHtml = mvc.perform(get("/staff/editor/tours").session(session).param("lang", "en"))
                    .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
            var editorDocument = Jsoup.parse(editorHtml);
            assertThat(editorDocument.select(".staff-nav-operations")).hasSize(agent ? 2 : 0);
            assertThat(editorDocument.select(".staff-nav-travel-catalog")).hasSize(2);
            assertThat(editorDocument.select(".staff-nav-site-content")).hasSize(2);
            assertThat(editorDocument.select(".staff-nav-matcher")).hasSize(2);
            assertThat(editorDocument.select(".staff-nav-link[aria-current=page][href='/staff/editor/tours']"))
                    .hasSize(2);
            assertThat(editorDocument.select(".site-header, .site-tailor-link, .site-footer")).isEmpty();
        } else {
            for (String path : List.of("/staff/editor/destinations", "/staff/editor/tours",
                    "/staff/editor/services", "/staff/editor/blog",
                    "/staff/editor/tours/00000000-0000-0000-0000-000000000003/editions/EN/reference/HY",
                    "/staff/editor/services/00000000-0000-0000-0000-000000000003/editions/EN/reference/HY",
                    "/staff/editor/blog/00000000-0000-0000-0000-000000000003/article/EN/reference/HY",
                    "/staff/editor/pages/about/editions/EN/reference/HY")) {
                mvc.perform(get(path).session(session)).andExpect(status().isForbidden());
            }
        }
        mvc.perform(post("/staff/logout").session(session)).andExpect(status().isForbidden());
        mvc.perform(get("/staff/editor/test").session(session)).andExpect(status().is(editor ? 200 : 403));
        mvc.perform(get("/staff/agent/test").session(session)).andExpect(status().is(agent ? 200 : 403));
        mvc.perform(post("/staff/logout").session(session).with(csrf()))
                .andExpect(redirectedUrl("/staff/login?logout")).andExpect(unauthenticated());
    }

    @ParameterizedTest
    @CsvSource({
            "hy, Գործողություններ, Ճանապարհորդությունների կատալոգ, Կայքի բովանդակություն, Ընտրիչ",
            "en, Operations, Travel catalog, Site content, Matcher",
            "ru, Операции, Каталог путешествий, Материалы сайта, Подбор"
    })
    void shouldLocalizeRoleGroupsOnSharedWorkspace(String language, String operations, String catalog,
                                                   String siteContent, String matcher) throws Exception {
        String login = "localized-workspace-" + language;
        service.provision(login, "initial password".toCharArray(), Set.of(EDITOR, AGENT));
        String html = mvc.perform(get("/staff").session(signedInSession(login)).param("lang", language))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();

        assertThat(Jsoup.parse(html).select("#staff-sidebar .staff-nav-group h2").eachText())
                .containsExactly(operations, catalog, siteContent, matcher);
    }

    @Test
    void shouldPlaceCreateActionsBesideTitlesAndKeepIndexNavigationCurrent() throws Exception {
        String login = "index-actions";
        service.provision(login, "initial password".toCharArray(), Set.of(EDITOR));
        MockHttpSession session = signedInSession(login);
        String[][] indexes = {
                {"/staff/editor/destinations", "/staff/editor/destinations/new"},
                {"/staff/editor/tours", "/staff/editor/tours/new"},
                {"/staff/editor/services", "/staff/editor/services/new"},
                {"/staff/editor/blog", "/staff/editor/blog/new"}
        };

        for (String language : List.of("hy", "en", "ru")) {
            for (String[] index : indexes) {
                for (boolean htmx : List.of(false, true)) {
                    var request = get(index[0]).session(session).param("lang", language);
                    if (htmx) {
                        request.header("HX-Request", "true");
                    }
                    String html = mvc.perform(request).andExpect(status().isOk()).andReturn()
                            .getResponse().getContentAsString();
                    var document = Jsoup.parse(html);
                    var heading = document.selectFirst(".editor-page-heading");
                    assertThat(heading).as(index[0]).isNotNull();
                    assertThat(heading.select("h1")).as(index[0]).hasSize(1);
                    assertThat(heading.select("a.button-primary").attr("href")).as(index[0]).isEqualTo(index[1]);
                    assertThat(document.select(".staff-nav-link[aria-current=page]").eachAttr("href"))
                            .as("active editor link for %s in %s, htmx=%s", index[0], language, htmx)
                            .containsExactly(index[0], index[0]);
                    assertThat(document.select(".staff-brand").attr("href")).isEqualTo("/staff");
                    assertThat(document.select("#staff-ui-language a[hreflang=" + language + "][aria-current=true]")
                            .attr("href")).isEqualTo(index[0] + "?lang=" + language);
                }
            }
        }
    }

    @Test
    void shouldIncludeStaffOperateAndEditorNavigationInTheCompiledStylesheet() throws Exception {
        String stylesheet = mvc.perform(get("/assets/tailwind.css"))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();

        assertThat(stylesheet).doesNotContain("form.space-y-4", "form.space-y-2", ".editor-nav-group h2",
                ".editor-main .editor-stale", ".staff-workspace-nav", ".staff-workspace-group",
                ".staff-login{", ".editor-workspace", ".editor-nav{", ".staff-auth-sr-only",
                "@media (max-width:64rem)", "@media (max-width: 64rem)");
        assertThat(stylesheet).containsPattern("@media\\s*\\(min-width:\\s*64rem\\)");
        assertThat(stylesheet).containsPattern("\\.staff-shell \\[data-status\\]\\{[^}]*gap:\\s*\\.?375rem");
        assertThat(stylesheet).containsPattern("\\.staff-shell \\.staff-breadcrumbs a\\{[^}]*text-decoration:underline");
        assertThat(stylesheet).contains(
                "@layer staff{",
                ".staff-shell{", ".staff-shell .staff-brand[aria-current=page]{",
                ".staff-workspace{", ".staff-sidebar{", ".staff-nav-link[aria-current=page]{",
                ".staff-shell .btn-primary{", ".staff-shell .btn-primary:hover:not(:disabled){",
                "var(--color-ember-hover)", "var(--color-obsidian)", "var(--color-alabaster)",
                ".staff-shell .btn-danger-outline{",
                "input:not([type=checkbox],[type=radio])",
                ".ql-editor):focus-visible",
                ".staff-shell [data-status=NEW]", ".staff-shell [data-status=DRAFT]",
                ".staff-shell [data-status=PUBLISHED]", ".staff-shell [data-status=QUEUED]",
                ".staff-shell [data-status=CLAIMED]", ".staff-shell [data-status=CONTACTED]",
                ".staff-shell [data-status=BOOKED]", ".staff-shell [data-status=DECLINED]",
                ".staff-shell [data-status=WITHDRAWN]", "--staff-status-declined-surface:#fee2e2",
                ".staff-shell.staff-auth-shell{", ".staff-shell .staff-auth-password-toggle[hidden]{",
                "min-block-size:2.75rem", "min-inline-size:2.75rem", "outline:3px solid var(--staff-focus)");
    }

    @Test
    void shouldKeepSiteContentNavigationCurrentOnTranslationPages() throws Exception {
        String login = "translation-navigation";
        service.provision(login, "initial password".toCharArray(), Set.of(EDITOR, AGENT));
        MockHttpSession session = signedInSession(login);
        String articlePath = mvc.perform(post("/staff/editor/blog").session(session).with(csrf())
                        .param("articleDate", "2026-12-18"))
                .andExpect(status().is3xxRedirection()).andReturn().getResponse().getRedirectedUrl();
        assertThat(articlePath).startsWith("/staff/editor/blog/");

        for (String language : List.of("hy", "en", "ru")) {
            for (String path : List.of(articlePath + "/article/HY", articlePath + "/delete")) {
                for (boolean htmx : List.of(false, true)) {
                    var request = get(path).session(session).param("lang", language);
                    if (htmx) {
                        request.header("HX-Request", "true");
                    }
                    String html = mvc.perform(request).andExpect(status().isOk()).andReturn()
                            .getResponse().getContentAsString();
                    var document = Jsoup.parse(html);
                    assertThat(document.select(".staff-nav-link[aria-current=page]").eachAttr("href"))
                            .containsExactly("/staff/editor/blog", "/staff/editor/blog");
                    assertThat(document.select(".staff-nav-operations")).hasSize(2);
                    assertThat(document.select(".site-header, .site-tailor-link, .site-footer, details.staff-nav-group"))
                            .isEmpty();
                    assertThat(document.select("#staff-ui-language a[hreflang=" + language + "][aria-current=true]")
                            .attr("href")).isEqualTo(path + "?lang=" + language);
                    assertThat(document.select("nav[aria-label]").eachAttr("aria-label")).doesNotHaveDuplicates();
                }
            }
        }
    }

    @Test
    void shouldUseTheUnifiedShellForEditorialAndAgentPages() throws Exception {
        String login = "shell-review";
        service.provision(login, "initial password".toCharArray(), Set.of(EDITOR, AGENT));
        MockHttpSession session = signedInSession(login);

        String landing = mvc.perform(get("/staff").session(session).param("lang", "en"))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        var landingDocument = Jsoup.parse(landing);
        assertThat(landingDocument.select(".site-header, .site-tailor-link, .site-footer")).isEmpty();
        assertThat(landingDocument.select("main#staff-main[hx-target=#staff-main][hx-select=#staff-main]")).hasSize(1);
        assertThat(landingDocument.select("main#staff-main").attr("hx-select-oob"))
                .isEqualTo("#staff-topbar,#staff-sidebar,#staff-flash");
        assertThat(landingDocument.select("#staff-main .display-heading, #staff-main .text-section-title, #staff-main .text-subheading"))
                .isEmpty();

        String queue = mvc.perform(get("/staff/agent/inquiries").session(session).param("lang", "en"))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        var queueDocument = Jsoup.parse(queue);
        assertThat(queueDocument.select(".site-header, .site-tailor-link, .site-footer")).isEmpty();
        assertThat(queueDocument.select("#staff-topbar, #staff-sidebar, #staff-main, #staff-flash")).hasSize(4);
        assertThat(queueDocument.select("main#staff-main[hx-target=#staff-main][hx-select=#staff-main]")).hasSize(1);
        assertThat(queueDocument.select("main#staff-main").attr("hx-select-oob"))
                .isEqualTo("#staff-topbar,#staff-sidebar,#staff-flash");
        assertThat(queueDocument.select("#staff-main .display-heading, #staff-main .text-section-title, #staff-main .text-subheading"))
                .isEmpty();
        assertThat(queueDocument.select(".staff-nav-link[aria-current=page][href='/staff/agent/inquiries']"))
                .hasSize(2);
        assertThat(queueDocument.select("nav[aria-label]").eachAttr("aria-label")).doesNotHaveDuplicates();

        String editor = mvc.perform(get("/staff/editor/tours").session(session).param("lang", "en"))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        var editorDocument = Jsoup.parse(editor);
        assertThat(editorDocument.select(".site-header, .site-tailor-link, .site-footer")).isEmpty();
        assertThat(editorDocument.select("#staff-topbar, #staff-sidebar, #staff-main, #staff-flash")).hasSize(4);
        assertThat(editorDocument.select("main#staff-main[hx-target=#staff-main][hx-select=#staff-main]"))
                .hasSize(1);
        assertThat(editorDocument.select("main#staff-main").attr("hx-select-oob"))
                .isEqualTo("#staff-topbar,#staff-sidebar,#staff-flash");
        assertThat(editorDocument.select("#staff-main .display-heading, #staff-main .text-section-title, #staff-main .text-subheading"))
                .isEmpty();
        assertThat(editorDocument.select(".editor-nav, .editor-nav-group, details.staff-nav-group")).isEmpty();
        assertThat(editorDocument.select("nav[aria-label]").eachAttr("aria-label")).doesNotHaveDuplicates();
        assertThat(editorDocument.select("script[src=/assets/rich-text.js], script[src=/assets/cover-crop.js], "
                + "script[src=/assets/media-gallery.js]")).hasSize(3);
    }

    @Test
    void shouldLoadSharedWorkspaceGuardAcrossDualRolePagesAndLanguages() throws Exception {
        String login = "workspace-guard";
        service.provision(login, "initial password".toCharArray(), Set.of(EDITOR, AGENT));
        MockHttpSession session = signedInSession(login);

        String workspaceScript = mvc.perform(get("/assets/staff-workspace.js"))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        assertThat(workspaceScript).contains("htmx:confirm", "staff:form-dirty", "beforeunload");

        for (String language : List.of("hy", "en", "ru")) {
            for (String path : List.of("/staff", "/staff/agent/inquiries", "/staff/editor/tours")) {
                var request = get(path).session(session).param("lang", language);
                if (path.equals("/staff/editor/tours")) {
                    request.header("HX-Request", "true");
                }
                String html = mvc.perform(request).andExpect(status().isOk()).andReturn().getResponse()
                        .getContentAsString();
                var document = Jsoup.parse(html);

                for (String asset : List.of("rich-text", "cover-crop", "media-gallery", "staff-workspace")) {
                    assertThat(document.select("script[src=/assets/" + asset + ".js]")).as(asset).hasSize(1);
                }
                assertThat(document.body().attr("data-unsaved-changes-message")).isEqualTo(switch (language) {
                    case "hy" -> "Չպահպանված փոփոխություններ կան։ Հեռանա՞լ էջից։";
                    case "en" -> "You have unsaved changes. Leave this page?";
                    case "ru" -> "Есть несохранённые изменения. Покинуть страницу?";
                    default -> throw new IllegalArgumentException(language);
                });
                var navigations = document.select("nav.staff-sidebar-nav");
                assertThat(navigations).isNotEmpty();
                for (var navigation : navigations) {
                    assertThat(navigation.attr("hx-boost")).isEqualTo("true");
                    assertThat(navigation.attr("hx-target")).isEqualTo("#staff-main");
                    assertThat(navigation.attr("hx-select")).isEqualTo("#staff-main");
                    assertThat(navigation.attr("hx-swap")).isEqualTo("outerHTML show:top");
                    assertThat(navigation.attr("hx-select-oob"))
                            .isEqualTo("#staff-topbar,#staff-sidebar,#staff-flash");
                }
                var brand = document.selectFirst(".staff-brand");
                assertThat(brand).isNotNull();
                assertThat(brand.attr("hx-boost")).isEqualTo("true");
                assertThat(brand.attr("hx-target")).isEqualTo("#staff-main");
                assertThat(brand.attr("hx-select")).isEqualTo("#staff-main");
                assertThat(brand.attr("hx-swap")).isEqualTo("outerHTML show:top");
                assertThat(brand.attr("hx-select-oob")).isEqualTo("#staff-topbar,#staff-sidebar,#staff-flash");
            }
        }
    }

    @Test
    void shouldUseUniqueAccessibleNavigationLandmarksAcrossEditorPages() throws Exception {
        String login = "editor-landmarks";
        service.provision(login, "initial password".toCharArray(), Set.of(EDITOR));
        MockHttpSession session = signedInSession(login);

        String servicePath = mvc.perform(post("/staff/editor/services").session(session).with(csrf())
                        .param("serviceKey", "landmark-svc-" + UUID.randomUUID()).param("order", "1"))
                .andExpect(status().is3xxRedirection()).andReturn().getResponse().getRedirectedUrl();
        String tagCode = "landmark-tag-" + UUID.randomUUID();
        mvc.perform(post("/staff/editor/tags/new").session(session).with(csrf())
                        .param("code", tagCode).param("category", "INTEREST")
                        .param("hy", "Պիտակ").param("en", "Landmark Tag").param("ru", "Тег"))
                .andExpect(status().is3xxRedirection());
        UUID tagPublicId = jdbc.sql("SELECT public_id FROM tag WHERE code = :code")
                .param("code", tagCode).query(UUID.class).single();
        String tagPath = "/staff/editor/tags/" + tagPublicId;

        String serviceHtml = mvc.perform(get(servicePath).session(session).param("lang", "en"))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        var serviceDoc = Jsoup.parse(serviceHtml);
        assertThat(serviceDoc.select("nav:not([aria-label])")).isEmpty();
        assertThat(serviceDoc.select("nav[aria-label]").eachAttr("aria-label"))
                .contains("Language editions")
                .doesNotContain("Service sections", "Template sections")
                .doesNotHaveDuplicates();

        for (String path : List.of(tagPath, "/staff/editor/questionnaire/questions/new")) {
            String html = mvc.perform(get(path).session(session).param("lang", "en"))
                    .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
            var doc = Jsoup.parse(html);
            assertThat(doc.select("nav:not([aria-label])")).as(path).isEmpty();
            var labels = doc.select("nav[aria-label]").eachAttr("aria-label");
            assertThat(labels).as(path).allSatisfy(label -> assertThat(label).isNotBlank());
            assertThat(labels).as(path).doesNotHaveDuplicates();
        }
    }

    @Test
    void shouldRenderRoleAwareStaffShellInEveryLanguage() throws Exception {
        List<String> logins = List.of("shell-agent", "shell-editor", "shell-dual");
        List<Set<StaffRole>> rolesByAccount = List.of(
                Set.of(AGENT), Set.of(EDITOR), EnumSet.of(AGENT, EDITOR));

        for (int index = 0; index < logins.size(); index++) {
            String login = logins.get(index);
            Set<StaffRole> roles = rolesByAccount.get(index);
            service.provision(login, "initial password".toCharArray(), roles);
            MockHttpSession session = signedInSession(login);

            for (String language : List.of("hy", "en", "ru")) {
                String html = mvc.perform(get("/staff").session(session).param("lang", language))
                        .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
                var document = Jsoup.parse(html);

                assertThat(document.select("html").attr("lang")).isEqualTo(language);
                assertThat(document.select(".site-header, .site-tailor-link, .site-footer")).isEmpty();
                assertThat(document.select("#staff-topbar, #staff-sidebar, #staff-main, #staff-flash")).hasSize(4);
                assertThat(document.select(".htmx-indicator")).hasSize(1);
                assertThat(document.select(".staff-brand").attr("href")).isEqualTo("/staff");
                assertThat(document.select(".staff-brand").attr("aria-current")).isEqualTo("page");
                assertThat(document.select(".staff-account-name")).extracting(org.jsoup.nodes.Element::text)
                        .containsOnly(login);
                assertThat(document.select(".staff-view-site").attr("href")).startsWith("/");
                var languageSwitch = document.select("#staff-ui-language");
                assertThat(languageSwitch.attr("aria-label"))
                        .isEqualTo(languageSwitch.select(".staff-ui-language-label").text());
                assertThat(languageSwitch.select("a[hreflang]").eachAttr("hreflang"))
                        .containsExactly("hy", "en", "ru");
                assertThat(languageSwitch.select(".staff-ui-language-links a").eachText())
                        .containsExactly("ՀԱՅ", "EN", "РУ");
                assertThat(document.select("details#staff-mobile-menu > summary")).hasSize(1);
                assertThat(document.select("#staff-mobile-menu .staff-account-name")).hasSize(1);
                assertThat(document.select("#staff-mobile-menu .staff-view-site")).hasSize(1);
                assertThat(document.select("#staff-mobile-menu form[action=/staff/logout] input[name=_csrf]"))
                        .hasSize(1);
                assertThat(document.select("form[action=/staff/logout][method=post] input[name=_csrf]")).hasSize(2);

                var navLabels = document.select("nav[aria-label]").eachAttr("aria-label");
                assertThat(navLabels).allSatisfy(label -> assertThat(label).isNotBlank());
                assertThat(navLabels).doesNotHaveDuplicates();
                assertThat(document.select(".staff-nav-operations"))
                        .hasSize(roles.contains(AGENT) ? 2 : 0);
                assertThat(document.select(".staff-nav-travel-catalog"))
                        .hasSize(roles.contains(EDITOR) ? 2 : 0);
                assertThat(document.select(".staff-nav-site-content"))
                        .hasSize(roles.contains(EDITOR) ? 2 : 0);
                assertThat(document.select(".staff-nav-matcher"))
                        .hasSize(roles.contains(EDITOR) ? 2 : 0);
            }
        }
    }

    @Test
    void shouldRenderFailedLoginOnlyAfterAnAuthenticationFailure() throws Exception {
        String loginPage = mvc.perform(get("/staff/login").param("lang", "en"))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        var loginDocument = Jsoup.parse(loginPage);
        assertThat(loginDocument.select(".site-header, .site-tailor-link, .site-footer")).isEmpty();
        assertThat(loginDocument.select(".staff-auth-public-site").attr("href")).isEqualTo("/?lang=en");
        assertThat(loginDocument.select("#staff-auth-language a[hreflang]").eachAttr("hreflang"))
                .containsExactly("hy", "en", "ru");
        assertThat(loginPage).contains("name=\"_csrf\"").doesNotContain("Sign-in failed.");
        assertThat(loginDocument.select("#staff-auth-logout, #staff-auth-expired")).isEmpty();
        assertThat(loginDocument.select("#staff-password-toggle[hidden][aria-pressed=false]"))
                .hasSize(1);
        assertThat(loginDocument.select("label[for=staff-password]")).hasSize(1);
        assertThat(loginDocument.select("label button, label #staff-password-toggle")).isEmpty();
        assertThat(loginDocument.select("label[for=staff-username]")).hasSize(1);
        assertThat(loginDocument.select("label input")).isEmpty();
        mvc.perform(post("/staff/login").param("username", "unknown").param("password", "wrong"))
                .andExpect(status().isForbidden());
        signIn("unknown", "wrong").andExpect(redirectedUrl("/staff/login?error"));
        String failedPage = mvc.perform(get("/staff/login").param("error", "").param("lang", "en"))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        var failedDocument = Jsoup.parse(failedPage);
        assertThat(failedDocument.select("#staff-login-error[role=alert]").text())
                .isEqualTo("Sign-in failed. Check your username and password.");
        assertThat(failedDocument.select("input[name=username][aria-describedby=staff-login-error][aria-invalid=true]"))
                .hasSize(1);
        assertThat(failedDocument.select("input[name=password][aria-describedby=staff-login-error][aria-invalid=true]"))
                .hasSize(1);
        assertThat(failedPage).contains("autocomplete=\"username\"", "autocomplete=\"current-password\"");
    }

    @Test
    void shouldRenderLocalizedLogoutAndSessionExpiryNoticesOnlyForTheirRedirects() throws Exception {
        String[][] messages = {
                {"hy", "Դուք դուրս եք եկել համակարգից։", "Ձեր աշխատաշրջանի ժամկետը լրացել է։ Շարունակելու համար կրկին մուտք գործեք։",
                        "Ցուցադրել գաղտնաբառը", "Թաքցնել գաղտնաբառը"},
                {"en", "You have signed out.", "Your session has expired. Sign in again to continue.",
                        "Show password", "Hide password"},
                {"ru", "Вы вышли из системы.", "Срок действия сеанса истёк. Войдите снова, чтобы продолжить.",
                        "Показать пароль", "Скрыть пароль"}
        };

        for (String[] message : messages) {
            String language = message[0];
            String logoutPage = mvc.perform(get("/staff/login").param("logout", "").param("lang", language))
                    .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
            var logoutDocument = Jsoup.parse(logoutPage);
            assertThat(logoutDocument.select("#staff-auth-logout[role=status]").text()).isEqualTo(message[1]);
            assertThat(logoutDocument.select("#staff-auth-expired, #staff-login-error")).isEmpty();

            String expiredPage = mvc.perform(get("/staff/login").param("expired", "").param("lang", language))
                    .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
            var expiredDocument = Jsoup.parse(expiredPage);
            assertThat(expiredDocument.select("#staff-auth-expired[role=alert]").text()).isEqualTo(message[2]);
            assertThat(expiredDocument.select("#staff-auth-logout, #staff-login-error")).isEmpty();
            var passwordToggle = expiredDocument.selectFirst("#staff-password-toggle");
            assertThat(passwordToggle).isNotNull();
            assertThat(passwordToggle.attr("data-show-label")).isEqualTo(message[3]);
            assertThat(passwordToggle.attr("data-hide-label")).isEqualTo(message[4]);
            assertThat(passwordToggle.attr("aria-pressed")).isEqualTo("false");
            assertThat(passwordToggle.hasAttr("hidden")).isTrue();
            assertThat(expiredDocument.select("script[src=/assets/staff-auth.js]")).hasSize(1);
        }
    }

    @Test
    void shouldRedirectRequestsWithAnExpiredSessionToTheSignInNotice() throws Exception {
        for (String language : List.of("hy", "en", "ru")) {
            mvc.perform(get("/staff").param("lang", language))
                    .andExpect(redirectedUrl("/staff/login"));
            mvc.perform(get("/staff").header("HX-Request", "true").param("lang", language))
                    .andExpect(status().isUnauthorized())
                    .andExpect(header().string("HX-Redirect", "/staff/login"));
            mvc.perform(get("/staff").cookie(new Cookie("JSESSIONID", "expired-session"))
                            .with(request -> {
                                request.setRequestedSessionId("expired-session");
                                request.setRequestedSessionIdFromCookie(true);
                                request.setRequestedSessionIdValid(false);
                                return request;
                            }).param("lang", language))
                    .andExpect(redirectedUrl("/staff/login?expired"));
            mvc.perform(get("/staff").header("HX-Request", "true")
                            .cookie(new Cookie("JSESSIONID", "expired-session"))
                            .with(request -> {
                                request.setRequestedSessionId("expired-session");
                                request.setRequestedSessionIdFromCookie(true);
                                request.setRequestedSessionIdValid(false);
                                return request;
                            }).param("lang", language))
                    .andExpect(status().isUnauthorized())
                    .andExpect(header().string("HX-Redirect", "/staff/login?expired"));
        }
    }

    @Test
    void shouldRequireCsrfToSignOutAndReturnToSignInWithConfirmation() throws Exception {
        String login = "auth-logout";
        service.provision(login, "initial password".toCharArray(), Set.of(EDITOR));
        MockHttpSession session = signedInSession(login);

        mvc.perform(post("/staff/logout").session(session)).andExpect(status().isForbidden());
        var logoutResponse = mvc.perform(post("/staff/logout").session(session).with(csrf()))
                .andExpect(redirectedUrl("/staff/login?logout")).andExpect(unauthenticated())
                .andReturn().getResponse();
        Cookie clearedSessionCookie = logoutResponse.getCookie("JSESSIONID");
        assertThat(clearedSessionCookie).isNotNull();
        assertThat(clearedSessionCookie.getMaxAge()).isZero();
        mvc.perform(get("/staff")).andExpect(redirectedUrl("/staff/login"));

        String loginPage = mvc.perform(get("/staff/login").param("lang", "en"))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        assertThat(Jsoup.parse(loginPage).select("#staff-auth-logout, #staff-auth-expired")).isEmpty();
        String logoutPage = mvc.perform(get("/staff/login").param("logout", "").param("lang", "en"))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        assertThat(Jsoup.parse(logoutPage).select("#staff-auth-logout[role=status]").text())
                .isEqualTo("You have signed out.");
    }

    @Test
    void shouldApplyOperatorRoleChangesAndDisablementToExistingSession() throws Exception {
        String login = "role-change";
        service.provision(login, "initial password".toCharArray(), Set.of(EDITOR));
        MockHttpSession session = signedInSession(login);

        command.execute(new String[]{"assign-roles", login, "agent"}, null);
        mvc.perform(get("/staff/editor/test").session(session)).andExpect(status().isForbidden());
        mvc.perform(get("/staff/agent/test").session(session)).andExpect(status().isOk());

        command.execute(new String[]{"disable", login}, null);
        mvc.perform(get("/staff").session(session)).andExpect(status().isForbidden());
        signIn(login, "initial password").andExpect(unauthenticated())
                .andExpect(redirectedUrl("/staff/login?error"));
        assertThat(repository.findByLogin(login).orElseThrow().roles()).containsExactly(AGENT);
    }

    @Test
    void shouldAcceptOnlyTheReplacementPasswordAfterReset() throws Exception {
        service.provision("reset", "initial password".toCharArray(), Set.of(AGENT));
        char[] password = "replacement password".toCharArray();
        command.execute(new String[]{"reset-password", "reset"}, terminal(password));
        assertThat(password).containsOnly('\0');

        signIn("reset", "initial password").andExpect(unauthenticated());
        signIn("reset", "replacement password").andExpect(authenticated().withUsername("reset"));
    }

    @Test
    void shouldRequireInteractiveTerminalToProvisionAnAccount() {
        assertThatThrownBy(() -> command.execute(new String[]{"provision", "no-terminal", "agent"}, null))
                .isInstanceOf(IllegalStateException.class);
        assertThat(repository.findByLogin("no-terminal")).isEmpty();
    }

    @Test
    void shouldPreserveCreatorAttributionAcrossDemotionAndDisablementAndDenyFormerCreatorDelete() throws Exception {
        service.provision("author-ed", "initial password".toCharArray(), Set.of(EDITOR));
        service.provision("peer-both", "initial password".toCharArray(), Set.of(EDITOR, AGENT));
        MockHttpSession authorSession = signedInSession("author-ed");
        MockHttpSession peerSession = signedInSession("peer-both");

        String tourPath = mvc.perform(post("/staff/editor/tours/new").session(authorSession).with(csrf())
                        .param("pace", "RELAXED").param("suitableMonths", "5"))
                .andExpect(status().is3xxRedirection()).andReturn().getResponse().getRedirectedUrl();
        String regionPath = mvc.perform(multipart("/staff/editor/destinations/new").session(authorSession).with(csrf())
                        .param("hy", "Ռ").param("en", "Authored Region").param("ru", "Регион").param("displayOrder", "1"))
                .andExpect(status().is3xxRedirection()).andReturn().getResponse().getRedirectedUrl();
        String servicePath = mvc.perform(post("/staff/editor/services").session(authorSession).with(csrf())
                        .param("serviceKey", "authored-" + UUID.randomUUID()).param("order", "1"))
                .andExpect(status().is3xxRedirection()).andReturn().getResponse().getRedirectedUrl();
        String blogPath = mvc.perform(post("/staff/editor/blog").session(authorSession).with(csrf())
                        .param("articleDate", "2030-05-01"))
                .andExpect(status().is3xxRedirection()).andReturn().getResponse().getRedirectedUrl();

        // Demoting the creator to agent-only blocks deleting even content they created.
        command.execute(new String[]{"assign-roles", "author-ed", "agent"}, null);
        for (String path : List.of(tourPath, regionPath, servicePath, blogPath)) {
            mvc.perform(get(path + "/delete").session(authorSession)).andExpect(status().isForbidden());
            mvc.perform(post(path + "/delete").session(authorSession).with(csrf()).param("revision", "x"))
                    .andExpect(status().isForbidden());
        }

        // Disabling the creator preserves attribution on edit and delete confirmation pages.
        command.execute(new String[]{"disable", "author-ed"}, null);
        for (String path : List.of(tourPath, regionPath, servicePath, blogPath)) {
            mvc.perform(get(path).session(peerSession).param("lang", "en"))
                    .andExpect(status().isOk())
                    .andExpect(content().string(containsString("author-ed")));
            String deleteHtml = mvc.perform(get(path + "/delete").session(peerSession).param("lang", "en"))
                    .andExpect(status().isOk())
                    .andExpect(content().string(containsString("author-ed")))
                    .andReturn().getResponse().getContentAsString();
            var revMatcher = Pattern.compile("name=\"revision\" value=\"([a-f0-9]{64})\"").matcher(deleteHtml);
            assertThat(revMatcher.find()).as("revision on %s/delete", path).isTrue();
            mvc.perform(post(path + "/delete").session(peerSession).with(csrf())
                            .param("revision", revMatcher.group(1)))
                    .andExpect(status().is3xxRedirection());
        }
    }

    @Test
    void shouldSerializePublicTourCallbackRacingTourDeleteAndKeepHistoricalAgentInquiryReadable() throws Exception {
        service.provision("race-both", "initial password".toCharArray(), Set.of(EDITOR, AGENT));
        MockHttpSession session = signedInSession("race-both");

        long tagId = jdbc.sql("""
                INSERT INTO tag (public_id, code, category, label_hy, label_en, label_ru)
                VALUES (gen_random_uuid(), :code, 'INTEREST', 'Հ', 'Race Interest', 'Интерес') RETURNING id
                """).param("code", "race-int-" + UUID.randomUUID()).query(Long.class).single();
        long regionId = jdbc.sql("""
                INSERT INTO region (public_id, region_key, name_hy, name_en, name_ru, display_order)
                VALUES (gen_random_uuid(), :key, 'Ռ', 'Race Region', 'Регион', 1) RETURNING id
                """).param("key", "race-reg-" + UUID.randomUUID()).query(Long.class).single();
        long countryId = jdbc.sql("""
                INSERT INTO country (public_id, region_id, country_key, name_hy, name_en, name_ru, display_order)
                VALUES (gen_random_uuid(), :regionId, :key, 'Ե', 'Race Country', 'Страна', 1) RETURNING id
                """).param("regionId", regionId).param("key", "race-cty-" + UUID.randomUUID()).query(Long.class).single();
        long tourId = jdbc.sql("INSERT INTO tour_template (public_id, pace) VALUES (gen_random_uuid(), 'MODERATE') RETURNING id")
                .query(Long.class).single();
        jdbc.sql("INSERT INTO tour_template_season (tour_template_id, month_number) VALUES (:id, 6)")
                .param("id", tourId).update();
        jdbc.sql("INSERT INTO tour_template_tag (tour_template_id, tag_id) VALUES (:id, :tagId)")
                .param("id", tourId).param("tagId", tagId).update();
        jdbc.sql("INSERT INTO tour_template_country (tour_template_id, country_id) VALUES (:id, :countryId)")
                .param("id", tourId).param("countryId", countryId).update();
        jdbc.sql("""
                INSERT INTO tour_translation
                    (tour_template_id, language, status, title, summary, whom_it_suits, signature_experience, itinerary)
                VALUES (:id, 'EN', 'PUBLISHED', 'Race Tour', 'Summary', 'All', 'View', 'Day 1')
                """).param("id", tourId).update();

        UUID tourPublicId = jdbc.sql("SELECT public_id FROM tour_template WHERE id = :id")
                .param("id", tourId).query(UUID.class).single();
        String deletePath = "/staff/editor/tours/" + tourPublicId + "/delete";
        String deleteHtml = mvc.perform(get(deletePath).session(session).param("lang", "en"))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        var revMatcher = Pattern.compile("name=\"revision\" value=\"([a-f0-9]{64})\"").matcher(deleteHtml);
        assertThat(revMatcher.find()).isTrue();
        String deleteRev = revMatcher.group(1);

        var start = new CyclicBarrier(2);
        try (var pool = Executors.newFixedThreadPool(2)) {
            var deleteCall = pool.submit(() -> {
                start.await(5, TimeUnit.SECONDS);
                return mvc.perform(post(deletePath).session(session).with(csrf())
                                .cookie(new Cookie("language", "en")).param("revision", deleteRev))
                        .andReturn().getResponse();
            });
            var inquiryCall = pool.submit(() -> {
                start.await(5, TimeUnit.SECONDS);
                try {
                    long inquiryId = jdbc.sql("""
                            INSERT INTO inquiry (public_id, submission_uuid, traveler_name, tour_template_id)
                            VALUES (gen_random_uuid(), :uuid, 'Tour Race Traveler', :tourId) RETURNING id
                            """).param("uuid", UUID.randomUUID()).param("tourId", tourId).query(Long.class).single();
                    jdbc.sql("""
                                    INSERT INTO inquiry_snapshot (inquiry_id, schema_version, payload)
                                    VALUES (:id, 5, CAST(:payload AS jsonb))
                                    """).param("id", inquiryId)
                            .param("payload", """
                                    {"destination":"Discuss destination","destinationKey":"discuss","partySize":1}
                                    """)
                            .update();
                    jdbc.sql("INSERT INTO inquiry_contact (inquiry_id, method, contact_value) "
                                    + "VALUES (:id, 'EMAIL', 'race@example.test')")
                            .param("id", inquiryId).update();
                    jdbc.sql("INSERT INTO inquiry_consent (inquiry_id, consented_at, notice_version) "
                            + "VALUES (:id, now(), 1)").param("id", inquiryId).update();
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
            } else {
                assertThat(delResp.getStatus()).isEqualTo(302);
                assertThat(inquiryOutcome).isEqualTo("FK_REJECTED");
                assertThat(jdbc.sql("SELECT count(*) FROM tour_template WHERE id = :id")
                        .param("id", tourId).query(Long.class).single()).isZero();
            }
        }

        // Historical agent detail must still render cleanly after related unreferenced content (destination) is deleted.
        long goneRegionId = jdbc.sql("""
                INSERT INTO region (public_id, region_key, name_hy, name_en, name_ru, display_order)
                VALUES (gen_random_uuid(), :key, 'Հ', 'Vanished Region', 'Регион', 9) RETURNING id
                """).param("key", "gone-reg-" + UUID.randomUUID()).query(Long.class).single();
        long goneCountryId = jdbc.sql("""
                INSERT INTO country (public_id, region_id, country_key, name_hy, name_en, name_ru, display_order)
                VALUES (gen_random_uuid(), :regionId, :key, 'Ե', 'Vanished Country', 'Страна', 9) RETURNING id
                """).param("regionId", goneRegionId).param("key", "gone-cty-" + UUID.randomUUID()).query(Long.class).single();
        UUID goneRegionPublicId = jdbc.sql("SELECT public_id FROM region WHERE id = :id")
                .param("id", goneRegionId).query(UUID.class).single();
        UUID goneCountryPublicId = jdbc.sql("SELECT public_id FROM country WHERE id = :id")
                .param("id", goneCountryId).query(UUID.class).single();
        long historicalInquiryId = jdbc.sql("""
                INSERT INTO inquiry (public_id, submission_uuid, traveler_name)
                VALUES (gen_random_uuid(), :uuid, 'Historical Traveler') RETURNING id
                """).param("uuid", UUID.randomUUID()).query(Long.class).single();
        UUID historicalInquiryPublicId = jdbc.sql("SELECT public_id FROM inquiry WHERE id = :id")
                .param("id", historicalInquiryId).query(UUID.class).single();
        jdbc.sql("INSERT INTO inquiry_contact (inquiry_id, method, contact_value) VALUES (:id, 'EMAIL', 'hist@example.com')")
                .param("id", historicalInquiryId).update();
        jdbc.sql("INSERT INTO inquiry_consent (inquiry_id, consented_at, notice_version) VALUES (:id, now(), 1)")
                .param("id", historicalInquiryId).update();
        String snapshotPayload = "{\"destination\":\"Vanished Country\",\"destinationKey\":\"country/" + goneCountryId
                + "\",\"partySize\":3,\"preferredMonth\":\"2027-08\"}";
        jdbc.sql("INSERT INTO inquiry_snapshot (inquiry_id, schema_version, payload) VALUES (:id, 5, CAST(:payload AS jsonb))")
                .param("id", historicalInquiryId).param("payload", snapshotPayload).update();

        String goneCountryDelete = "/staff/editor/destinations/" + goneRegionPublicId
                + "/countries/" + goneCountryPublicId + "/delete";
        String goneCountryHtml = mvc.perform(get(goneCountryDelete).session(session).param("lang", "en"))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        var goneCountryRev = Pattern.compile("name=\"revision\" value=\"([a-f0-9]{64})\"").matcher(goneCountryHtml);
        assertThat(goneCountryRev.find()).isTrue();
        mvc.perform(post(goneCountryDelete).session(session).with(csrf()).param("revision", goneCountryRev.group(1)))
                .andExpect(status().is3xxRedirection());

        String goneRegionDelete = "/staff/editor/destinations/" + goneRegionPublicId + "/delete";
        String goneRegionHtml = mvc.perform(get(goneRegionDelete).session(session).param("lang", "en"))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        var goneRegionRev = Pattern.compile("name=\"revision\" value=\"([a-f0-9]{64})\"").matcher(goneRegionHtml);
        assertThat(goneRegionRev.find()).isTrue();
        mvc.perform(post(goneRegionDelete).session(session).with(csrf()).param("revision", goneRegionRev.group(1)))
                .andExpect(status().is3xxRedirection());

        mvc.perform(get("/staff/agent/inquiries/" + historicalInquiryPublicId).session(session).param("lang", "en"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Historical Traveler")))
                .andExpect(content().string(containsString("Vanished Country")));
    }

    private Console terminal(char[] password) {
        Console console = mock(Console.class);
        when(console.isTerminal()).thenReturn(true);
        when(console.readPassword("Password: ")).thenReturn(password);
        return console;
    }

    private void insertRole(long accountId, String role) {
        jdbc.sql("INSERT INTO staff_account_role (account_id, role) VALUES (?, ?)")
                .params(accountId, role).update();
    }

    private MockHttpSession signedInSession(String login) throws Exception {
        return (MockHttpSession) signIn(login, "initial password")
                .andExpect(authenticated().withUsername(login))
                .andExpect(redirectedUrl("/staff"))
                .andReturn().getRequest().getSession(false);
    }

    private ResultActions signIn(String login, String password) throws Exception {
        return mvc.perform(post("/staff/login").with(csrf())
                .param("username", login).param("password", password));
    }

    @RestController
    static class RoleEndpoints {
        @GetMapping({"/staff/editor/test", "/staff/agent/test"})
        String allowed() {
            return "allowed";
        }
    }
}
