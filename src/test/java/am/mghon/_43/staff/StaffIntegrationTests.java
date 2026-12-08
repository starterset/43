package am.mghon._43.staff;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import java.io.Console;
import java.util.EnumSet;
import java.util.Set;

import static am.mghon._43.staff.StaffRole.AGENT;
import static am.mghon._43.staff.StaffRole.EDITOR;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.response.SecurityMockMvcResultMatchers.authenticated;
import static org.springframework.security.test.web.servlet.response.SecurityMockMvcResultMatchers.unauthenticated;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = {
        "inquiry.notifications.scheduled=false",
        "inquiry.retention.cron=-"
})
@AutoConfigureMockMvc
@Testcontainers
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

        String landing = mvc.perform(get("/staff").session(session)).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        for (String link : Set.of("/tours", "/destinations", "/services", "/blog", "/pages", "/tags", "/questionnaire")) {
            assertThat(landing.contains("href=\"/staff/editor" + link + "\"")).as(link).isEqualTo(editor);
        }
        assertThat(landing.contains("href=\"/staff/agent/inquiries\"")).isEqualTo(agent);
        mvc.perform(post("/staff/logout").session(session)).andExpect(status().isForbidden());
        mvc.perform(get("/staff/editor/test").session(session)).andExpect(status().is(editor ? 200 : 403));
        mvc.perform(get("/staff/agent/test").session(session)).andExpect(status().is(agent ? 200 : 403));
    }

    @Test
    void shouldRenderOneSharedFooterOutsideStaffMainAndEditorSwapTarget() throws Exception {
        String login = "shell-review";
        service.provision(login, "initial password".toCharArray(), Set.of(EDITOR, AGENT));
        MockHttpSession session = signedInSession(login);

        for (String path : Set.of("/staff", "/staff/agent/inquiries", "/staff/editor/tours")) {
            String html = mvc.perform(get(path).session(session).param("lang", "en"))
                    .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
            assertThat(html).as(path).matches(
                    "(?s).*<body\\b[^>]*>(?:(?!<footer\\b).)*<main\\b[^>]*>"
                            + "(?:(?!<footer\\b).)*</main>\\s*<footer\\b[^>]*>"
                            + "(?:(?!<footer\\b).)*aria-label=\"Footer page navigation\""
                            + "(?:(?!<footer\\b).)*</footer>\\s*</body>.*");
            if (path.equals("/staff/editor/tours")) {
                assertThat(html).containsPattern("<main\\b[^>]*hx-target=\"#main-content\"")
                        .containsPattern("<main\\b[^>]*hx-select=\"#main-content\"");
            }
        }
    }

    @Test
    void shouldRenderFailedLoginOnlyAfterAnAuthenticationFailure() throws Exception {
        String loginPage = mvc.perform(get("/staff/login").param("lang", "en"))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        assertThat(loginPage).contains("name=\"_csrf\"").doesNotContain("Sign-in failed.");
        mvc.perform(post("/staff/login").param("username", "unknown").param("password", "wrong"))
                .andExpect(status().isForbidden());
        signIn("unknown", "wrong").andExpect(redirectedUrl("/staff/login?error"));
        String failedPage = mvc.perform(get("/staff/login").param("error", "").param("lang", "en"))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        assertThat(failedPage).contains("role=\"alert\"", "Sign-in failed. Check your username and password.");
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
