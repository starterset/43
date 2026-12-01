package am.mghon._43.inquiry;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.mail.MailSendException;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import java.time.*;
import java.util.concurrent.*;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties = {
        "inquiry.notifications.scheduled=false",
        "inquiry.submission-secret=test-only-key-with-at-least-32-bytes",
        "inquiry.turnstile.site-key=test-site-key",
        "inquiry.notifications.from=sender@example.com",
        "inquiry.notifications.inbox=inbox@example.com",
        "inquiry.notifications.base-url=https://tours.example.com"
})
@AutoConfigureMockMvc
@Testcontainers
class InquiryIntegrationTests {
    @Container
    static final PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:17-alpine");
    private static final Instant NOW = Instant.parse("2026-12-01T08:00:00Z");

    @Autowired
    InquiryService service;
    @Autowired
    SubmissionKeys keys;
    @Autowired
    LeadNotificationWorker worker;
    @Autowired
    LeadNotificationService notifications;
    @Autowired
    LeadNotificationRepository notificationRepository;
    @Autowired
    JdbcClient jdbc;
    @Autowired
    PlatformTransactionManager transactions;
    @Autowired
    MockMvc mvc;
    @Autowired
    PasswordEncoder passwords;
    @MockitoBean
    Clock clock;
    @MockitoBean
    Turnstile turnstile;
    @MockitoBean
    JavaMailSender mail;

    @DynamicPropertySource
    static void databaseProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", postgres::getJdbcUrl);
        registry.add("spring.datasource.username", postgres::getUsername);
        registry.add("spring.datasource.password", postgres::getPassword);
    }

    @BeforeEach
    void resetDatabaseAndClock() {
        jdbc.sql("DELETE FROM inquiry").update();
        when(clock.instant()).thenReturn(NOW);
        when(turnstile.verify("challenge")).thenReturn(true);
    }

    @ParameterizedTest
    @CsvSource({
            "EMAIL, Traveler@example.com, Traveler@example.com",
            "TELEGRAM, @Travel_123, travel_123",
            "WHATSAPP, '+374 (99) 12-34-56', +37499123456",
            "PHONE, '+1 (23) 456-7890', +1234567890"
    })
    void shouldStoreOnlyTheSelectedNormalizedContact(ContactMethod method, String contact, String normalized) {
        var form = form(keys.issue(), "Armenia", method, contact, true, true);
        var inquiry = service.detail(service.submit(form, "challenge").inquiryId()).orElseThrow();
        assertThat(inquiry.contactMethod()).isEqualTo(method);
        assertThat(inquiry.contactValue()).isEqualTo(normalized);
        assertThat(inquiry.consentedAt()).isEqualTo(NOW);
        assertThat(inquiry.noticeVersion()).isEqualTo(1);
        assertThat(inquiry.snapshot()).isEqualTo(new InquirySnapshot("Armenia", 2, null, null, "2027-05"));

        jdbc.sql("DELETE FROM inquiry WHERE id = ?").param(inquiry.id()).update();
        for (String table : new String[]{"inquiry_contact", "inquiry_consent", "inquiry_snapshot", "lead_notification"}) {
            assertThat(count(table)).isZero();
        }
    }

    @ParameterizedTest
    @CsvSource({"EMAIL, 'a@example.com,b@example.com'", "TELEGRAM, @abc!", "WHATSAPP, +0123", "PHONE, 123456"})
    void shouldRejectInvalidInputForTheSelectedMethod(ContactMethod method, String value) {
        assertThatThrownBy(() -> service.submit(form(keys.issue(), "Armenia", method, value, true, false), "challenge"))
                .isInstanceOf(InquiryService.Rejected.class).hasMessage("inquiry.error.contact");
        assertThat(count("inquiry")).isZero();
        verifyNoInteractions(turnstile);
    }

    @Test
    void shouldRejectMissingConsentAndInvalidDateCombinations() {
        String key = keys.issue();
        assertThatThrownBy(() -> service.submit(form(key, "Armenia", ContactMethod.EMAIL, "a@example.com", false, false),
                "challenge")).hasMessage("inquiry.error.consent");
        var dates = new InquiryForm(key, "Armenia", "Traveler", 2,
                LocalDate.parse("2027-05-10"), LocalDate.parse("2027-05-01"), YearMonth.parse("2027-05"),
                ContactMethod.EMAIL, "a@example.com", null, null, null, true);
        assertThatThrownBy(() -> service.submit(dates, "challenge")).hasMessage("inquiry.error.dates");
        assertThat(count("inquiry")).isZero();
        verifyNoInteractions(turnstile);
    }

    @Test
    void shouldRejectNewSubmissionWithoutSuccessfulTurnstileVerification() {
        var form = form(keys.issue(), "Armenia", ContactMethod.EMAIL, "a@example.com", true, false);
        assertThatThrownBy(() -> service.submit(form, "invalid")).hasMessage("inquiry.error.turnstile");
        assertThat(count("inquiry")).isZero();
        assertThat(count("lead_notification")).isZero();
        service.submit(form, "challenge");
        assertThat(count("inquiry")).isEqualTo(1);
    }

    @Test
    void shouldReturnOriginalConfirmationForIdenticalReplayAndRejectChangesOrExpiredKeys() {
        String key = keys.issue();
        var first = service.submit(form(key, "  Armenia ", ContactMethod.PHONE, "+1 (23)", true, false), "challenge");
        when(clock.instant()).thenReturn(NOW.plus(Duration.ofHours(23)));
        var replay = service.submit(form(key, "Armenia", ContactMethod.PHONE, "+123", true, false), null);
        assertThat(replay).isEqualTo(first);
        assertThat(service.detail(first.inquiryId()).orElseThrow().snapshot())
                .isEqualTo(new InquirySnapshot("Armenia", 2, "2027-05-01", "2027-05-10", null));
        assertThatThrownBy(() -> service.submit(form(key, "Georgia", ContactMethod.PHONE, "+123", true, false), null))
                .hasMessage("inquiry.error.conflict");
        when(clock.instant()).thenReturn(NOW.plus(Duration.ofHours(24)));
        assertThatThrownBy(() -> service.submit(form(key, "Armenia", ContactMethod.PHONE, "+123", true, false), null))
                .hasMessage("inquiry.error.refresh");
        verify(turnstile).verify("challenge");
        verifyNoMoreInteractions(turnstile);
        assertThat(count("lead_notification")).isEqualTo(1);
    }

    @Test
    void shouldBindConsentNoticeToTheSignedKeyAndWriteOnlyVersionOneSnapshotFields() {
        String key = keys.issue();
        String tampered = key.replace("~1~", "~2~");
        assertThatThrownBy(() -> service.submit(form(tampered, "Armenia", ContactMethod.EMAIL,
                "a@example.com", true, true), "challenge")).hasMessage("inquiry.error.refresh");
        verifyNoInteractions(turnstile);

        service.submit(form(key, "Armenia", ContactMethod.EMAIL, "a@example.com", true, true), "challenge");
        assertThat(jdbc.sql("""
                SELECT schema_version FROM inquiry_snapshot
                WHERE payload = '{"destination":"Armenia","partySize":2,"preferredMonth":"2027-05"}'::jsonb
                """).query(Integer.class).single()).isEqualTo(1);
    }

    @Test
    void shouldCommitOneInquiryAndPendingNotificationForConcurrentRetries() throws Exception {
        var form = form(keys.issue(), "Armenia", ContactMethod.EMAIL, "a@example.com", true, false);
        var ready = new CountDownLatch(2);
        var start = new CountDownLatch(1);
        try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
            Callable<InquiryService.Confirmation> submit = () -> {
                ready.countDown();
                start.await();
                return service.submit(form, "challenge");
            };
            var first = executor.submit(submit);
            var second = executor.submit(submit);
            boolean bothReady = ready.await(5, TimeUnit.SECONDS);
            start.countDown();
            assertThat(bothReady).isTrue();
            assertThat(first.get(10, TimeUnit.SECONDS)).isEqualTo(second.get(10, TimeUnit.SECONDS));
        }
        verify(turnstile).verify("challenge");
        assertThat(count("inquiry")).isEqualTo(1);
        assertThat(state()).isEqualTo("pending");
        assertThat(count("lead_notification")).isEqualTo(1);
    }

    @Test
    void shouldConfirmWhileMailIsUnavailableAndStopAfterTheFifthFailure() {
        doThrow(new MailSendException("offline")).when(mail).send(any(SimpleMailMessage.class));
        service.submit(form(keys.issue(), "Armenia", ContactMethod.EMAIL, "a@example.com", true, true), "challenge");
        verifyNoInteractions(mail);
        Instant time = NOW;
        for (Duration delay : new Duration[]{Duration.ofMinutes(1), Duration.ofMinutes(5),
                Duration.ofMinutes(30), Duration.ofHours(2)}) {
            when(clock.instant()).thenReturn(time);
            worker.deliver();
            assertThat(state()).isEqualTo("pending");
            time = time.plus(delay);
            assertThat(nextAttempt()).isEqualTo(time);
            when(clock.instant()).thenReturn(time.minusMillis(1));
            worker.deliver();
            assertThat(nextAttempt()).isEqualTo(time);
        }
        when(clock.instant()).thenReturn(time);
        worker.deliver();
        assertThat(state()).isEqualTo("terminal_failure");
        when(clock.instant()).thenReturn(time.plus(Duration.ofDays(1)));
        worker.deliver();
        verify(mail, times(5)).send(any(SimpleMailMessage.class));
        assertThat(count("inquiry")).isEqualTo(1);
    }

    @Test
    void shouldClaimNextDueNotificationWhenFirstIsLocked() {
        long first = service.submit(form(keys.issue(), "First", ContactMethod.EMAIL,
                "a@example.com", true, true), "challenge").inquiryId();
        long second = service.submit(form(keys.issue(), "Second", ContactMethod.EMAIL,
                "b@example.com", true, true), "challenge").inquiryId();

        try (var executor = Executors.newSingleThreadExecutor()) {
            var claim = new TransactionTemplate(transactions).execute(status -> {
                var locked = notificationRepository
                        .findFirstByStateAndNextAttemptAtLessThanEqualOrderByNextAttemptAtAscInquiryIdAsc(
                                LeadNotification.State.PENDING, NOW);
                assertThat(locked).get().extracting(LeadNotification::inquiryId).isEqualTo(first);
                try {
                    return executor.submit(() -> notifications.lease(NOW)).get(5, TimeUnit.SECONDS);
                } catch (InterruptedException ex) {
                    Thread.currentThread().interrupt();
                    throw new AssertionError(ex);
                } catch (ExecutionException | TimeoutException ex) {
                    throw new AssertionError(ex);
                }
            });
            assertThat(claim).get().extracting(LeadNotificationService.Lease::inquiryId).isEqualTo(second);
        }

        assertThat(notifications.lease(NOW)).get()
                .extracting(LeadNotificationService.Lease::inquiryId).isEqualTo(first);
        assertThat(notifications.lease(NOW)).isEmpty();
    }

    @Test
    void shouldRecoverExpiredLeaseAndSendOnlyTheAgentLinkOnRetry() {
        var confirmation = service.submit(form(keys.issue(), "Armenia", ContactMethod.EMAIL,
                "a@example.com", true, true), "challenge");
        var lease = notifications.lease(NOW).orElseThrow();
        assertThat(state()).isEqualTo("in_flight");
        Instant expiry = NOW.plus(LeadNotificationService.LEASE_DURATION);
        when(clock.instant()).thenReturn(expiry);
        worker.deliver();
        assertThat(state()).isEqualTo("pending");
        assertThat(nextAttempt()).isEqualTo(expiry.plusSeconds(60));
        assertThat(notifications.markSent(lease, expiry)).isFalse();
        when(clock.instant()).thenReturn(expiry.plusSeconds(60));
        worker.deliver();

        var message = org.mockito.ArgumentCaptor.forClass(SimpleMailMessage.class);
        verify(mail).send(message.capture());
        assertThat(message.getValue().getTo()).containsExactly("inbox@example.com");
        assertThat(message.getValue().getText())
                .contains("https://tours.example.com/staff/agent/inquiries/" + confirmation.inquiryId())
                .doesNotContain("Armenia", "a@example.com");
        assertThat(state()).isEqualTo("sent");
    }

    @Test
    void shouldRenderPublicSubmissionAndRestrictTheDetailToAgents() throws Exception {
        var page = mvc.perform(get("/callback").param("lang", "en"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Request a callback")))
                .andExpect(content().string(containsString("data-sitekey=\"test-site-key\"")))
                .andExpect(content().string(containsString("data-action=\"callback_request\"")))
                .andReturn().getModelAndView();
        String key = ((InquiryForm) page.getModel().get("inquiryForm")).submissionKey();
        var submitted = post("/callback").with(csrf()).param("lang", "en")
                .param("submissionKey", key).param("destination", "Armenia").param("travelerName", "Traveler")
                .param("partySize", "2").param("preferredMonth", "2027-05").param("contactMethod", "EMAIL")
                .param("email", "a@example.com").param("consent", "true").param("cf-turnstile-response", "challenge");
        String location = mvc.perform(submitted).andExpect(status().isSeeOther())
                .andReturn().getResponse().getRedirectedUrl();
        mvc.perform(get(location).param("lang", "en")).andExpect(status().isOk())
                .andExpect(content().string(containsString("Callback request received")));
        mvc.perform(post("/callback").with(csrf()).param("submissionKey", key).param("destination", "Georgia")
                        .param("travelerName", "Traveler").param("partySize", "2").param("preferredMonth", "2027-05")
                        .param("contactMethod", "EMAIL").param("email", "a@example.com").param("consent", "true"))
                .andExpect(status().isConflict());
        long id = jdbc.sql("SELECT id FROM inquiry").query(Long.class).single();
        String detail = "/staff/agent/inquiries/" + id;
        String agent = provision("callback-agent", "agent");
        String editor = provision("callback-editor", "editor");
        var login = (MockHttpSession) mvc.perform(get(detail)).andExpect(redirectedUrl("/staff/login"))
                .andReturn().getRequest().getSession(false);
        mvc.perform(post("/staff/login").with(csrf()).session(login)
                        .param("username", agent).param("password", "test password"))
                .andExpect(redirectedUrl("http://localhost" + detail + "?continue"));
        mvc.perform(get(detail).with(user(editor))).andExpect(status().isForbidden());
        mvc.perform(get(detail).with(user(agent))).andExpect(status().isOk())
                .andExpect(content().string(containsString("a@example.com")));
    }

    @Test
    void shouldRetainSignedKeyAndLocalizeMvcBindingErrorsUntilTheFormExpires() throws Exception {
        String key = keys.issue();
        var language = mvc.perform(get("/callback").param("lang", "en"))
                .andExpect(content().string(not(containsString("checked=\"checked\""))))
                .andReturn().getResponse().getCookie("language");
        mvc.perform(post("/callback").with(csrf()).cookie(language)
                        .param("submissionKey", key).param("destination", "Armenia").param("partySize", "many"))
                .andExpect(status().isBadRequest())
                .andExpect(content().string(containsString("Enter a positive whole number of travelers.")))
                .andExpect(content().string(containsString(key)));
        when(clock.instant()).thenReturn(NOW.plus(Duration.ofHours(24)));
        mvc.perform(post("/callback").with(csrf()).cookie(language).param("submissionKey", key))
                .andExpect(status().isBadRequest())
                .andExpect(content().string(containsString("This form is no longer valid.")));
        assertThat(count("inquiry")).isZero();
        verifyNoInteractions(turnstile);
    }

    private String provision(String login, String role) {
        long id = jdbc.sql("INSERT INTO staff_account (login, password_hash) VALUES (?, ?) RETURNING id")
                .params(login, passwords.encode("test password")).query(Long.class).single();
        jdbc.sql("INSERT INTO staff_account_role (account_id, role) VALUES (?, ?)").params(id, role).update();
        return login;
    }

    private InquiryForm form(String key, String destination, ContactMethod method, String contact,
                             boolean consent, boolean month) {
        return new InquiryForm(key, destination, "Traveler", 2,
                month ? null : LocalDate.parse("2027-05-01"), month ? null : LocalDate.parse("2027-05-10"),
                month ? YearMonth.parse("2027-05") : null, method,
                method == ContactMethod.EMAIL ? contact : "invalid unused email",
                method == ContactMethod.TELEGRAM ? contact : "invalid unused Telegram",
                method == ContactMethod.WHATSAPP ? contact : "invalid unused WhatsApp",
                method == ContactMethod.PHONE ? contact : "invalid unused phone", consent);
    }

    private long count(String table) {
        return jdbc.sql("SELECT count(*) FROM " + table).query(Long.class).single();
    }

    private String state() {
        return jdbc.sql("SELECT delivery_state FROM lead_notification").query(String.class).single();
    }

    private Instant nextAttempt() {
        return jdbc.sql("SELECT next_attempt_at FROM lead_notification")
                .query((row, index) -> row.getObject(1, java.time.OffsetDateTime.class).toInstant()).single();
    }
}
