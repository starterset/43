package am.mghon._43.inquiry;

import am.mghon._43.PostgresIntegrationTest;
import am.mghon._43.catalog.*;
import am.mghon._43.questionnaire.QuestionnaireFixtureLoader;
import am.mghon._43.questionnaire.QuestionnaireScoringWeight;
import am.mghon._43.questionnaire.QuestionnaireSession;
import am.mghon._43.questionnaire.QuestionnaireTagKey;
import am.mghon._43.showcase.ServiceShowcaseService;
import am.mghon._43.staff.StaffAccountService;
import am.mghon._43.staff.StaffOperatorCommand;
import jakarta.persistence.*;
import jakarta.servlet.http.Cookie;
import org.hibernate.annotations.Immutable;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;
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
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.mail.MailSendException;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.util.HtmlUtils;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.postgresql.PostgreSQLContainer;
import tools.jackson.databind.json.JsonMapper;

import javax.sql.DataSource;
import javax.swing.text.BadLocationException;
import javax.swing.text.html.HTML;
import javax.swing.text.html.HTMLDocument;
import javax.swing.text.html.HTMLEditorKit;
import java.io.Console;
import java.io.IOException;
import java.io.StringReader;
import java.math.BigDecimal;
import java.math.BigInteger;
import java.net.URI;
import java.sql.DatabaseMetaData;
import java.time.*;
import java.time.temporal.ChronoUnit;
import java.util.*;
import java.util.concurrent.*;
import java.util.regex.Pattern;

import static am.mghon._43.HtmlMatchers.hasElement;
import static am.mghon._43.inquiry.InquiryHandlingService.Result.*;
import static am.mghon._43.inquiry.InquirySnapshot.*;
import static am.mghon._43.inquiry.InquiryStatus.*;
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
        "inquiry.retention.cron=-",
        "inquiry.notifications.scheduled=false",
        "inquiry.submission-secret=test-only-key-with-at-least-32-bytes",
        "inquiry.turnstile.site-key=test-site-key",
        "inquiry.notifications.from=sender@example.com",
        "inquiry.notifications.inbox=inbox@example.com",
        "inquiry.notifications.base-url=https://tours.example.com"
})
@AutoConfigureMockMvc
@PostgresIntegrationTest
@Import(QuestionnaireFixtureLoader.class)
class InquiryIntegrationTests {
    @Container
    static final PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:17-alpine");
    private static final Instant NOW = Instant.parse("2026-12-01T08:00:00Z");

    @Autowired
    QuestionnaireFixtureLoader fixture;
    @Autowired
    InquiryService service;
    @Autowired
    InquiryHandlingService handling;
    @Autowired
    InquiryConversionService conversions;
    @Autowired
    InquiryRetentionService retention;
    @Autowired
    InquiryRetentionWorker retentionWorker;
    @Autowired
    InquiryWorkflowRepository workflow;
    @Autowired
    StaffAccountService accounts;
    @Autowired
    SubmissionKeys keys;
    @Autowired
    LeadNotificationWorker worker;
    @Autowired
    LeadNotificationService notifications;
    @Autowired
    LeadNotificationRepository notificationRepository;
    @Autowired
    DataSource dataSource;
    @Autowired
    JdbcClient jdbc;
    @Autowired
    PlatformTransactionManager transactions;
    @Autowired
    MockMvc mvc;
    @Autowired
    StaffOperatorCommand staffOperator;
    @Autowired
    EntityManager entityManager;
    @Autowired
    TourEditorService tourEditor;
    @Autowired
    JsonMapper json;
    @Autowired
    TourOptionEditorService options;
    @Autowired
    RegionRepository regions;
    @Autowired
    CountryRepository countries;
    @MockitoSpyBean
    CatalogPricing pricing;
    @MockitoSpyBean
    CatalogService catalog;
    @MockitoSpyBean
    ServiceShowcaseService showcase;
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

    private static MockHttpServletRequestBuilder callbackWithPartySize(String key, String count) {
        return post("/callback").with(csrf()).param("lang", "en").param("submissionKey", key)
                .param("destination", "discuss").param("travelerName", "Traveler").param("partySize", count)
                .param("preferredMonth", "2027-05").param("contactMethod", "EMAIL")
                .param("email", "a@example.com").param("consent", "true");
    }

    private Country packageCountry;

    private static String formValue(String html, String name) {
        var field = Jsoup.parse(html).selectFirst("input[name=" + name + "][value]");
        assertThat(field).as("rendered field %s", name).isNotNull();
        return field.val();
    }

    private UUID publicInquiryId(long id) {
        return workflow.findById(id).orElseThrow().publicId();
    }

    private String agentDetailPath(long id) {
        return "/staff/agent/inquiries/" + publicInquiryId(id);
    }

    @BeforeEach
    void resetDatabaseAndClock() {
        new TransactionTemplate(transactions).executeWithoutResult(transaction ->
                entityManager.createQuery("delete from InquiryWorkflow").executeUpdate());
        jdbc.sql("DELETE FROM tour_template_subregion").update();
        jdbc.sql("DELETE FROM tour_template_country").update();
        jdbc.sql("DELETE FROM subregion").update();
        jdbc.sql("DELETE FROM country").update();
        jdbc.sql("DELETE FROM region").update();
        packageCountry = null;
        jdbc.sql("UPDATE tour_translation SET status = 'WITHDRAWN' WHERE title LIKE 'Heritage package %'").update();
        when(clock.instant()).thenReturn(NOW);
        when(turnstile.verify("challenge")).thenReturn(true);
    }

    @ParameterizedTest
    @CsvSource({
            "EMAIL, 'a@example.com,b@example.com'",
            "EMAIL, 'Traveler <a@example.com>'",
            "TELEGRAM, @abc!",
            "TELEGRAM, abcd",
            "TELEGRAM, @aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa",
            "TELEGRAM, @աբգդե",
            "TELEGRAM_PHONE, +0123",
            "TELEGRAM_PHONE, +1",
            "TELEGRAM_PHONE, +1234567890123456",
            "TELEGRAM_PHONE, 37499123456",
            "WHATSAPP, +0123",
            "WHATSAPP, +1",
            "WHATSAPP, +1234567890123456",
            "PHONE, 123456",
            "PHONE, +1",
            "PHONE, +1234567890123456"
    })
    void shouldRejectInvalidInputForTheSelectedMethod(ContactMethod method, String value) {
        assertThatThrownBy(() -> submit(form(keys.issue(), "discuss", method, value, true, false), "challenge"))
                .isInstanceOf(InquiryService.Rejected.class).hasMessage("inquiry.error.contact");
        assertThat(count("inquiry")).isZero();
        verifyNoInteractions(turnstile);
    }

    @Test
    void shouldSelectEachContactMethodAndTelegramSubtypeIgnoreForgedFieldsAndRenderAgentLabels() throws Exception {
        String initialPage = mvc.perform(get("/callback").param("lang", "en"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("/assets/inquiry-contact.js")))
                .andExpect(content().string(containsString("name=\"updateContact\"")))
                .andExpect(content().string(containsString("aria-live=\"polite\"")))
                .andExpect(content().string(containsString("min-h-11")))
                .andExpect(content().string(containsString("id=\"contactMethod-EMAIL\"")))
                .andExpect(content().string(containsString("id=\"contactMethod-TELEGRAM\"")))
                .andExpect(content().string(containsString("id=\"contactMethod-WHATSAPP\"")))
                .andExpect(content().string(containsString("id=\"contactMethod-PHONE\"")))
                .andExpect(content().string(not(containsString("id=\"contactMethod-TELEGRAM_PHONE\""))))
                .andReturn().getResponse().getContentAsString();
        assertThat(initialPage).contains("data-telegram-subtype", "hidden=\"hidden\"");

        // Forged top-level TELEGRAM_PHONE and missing/forged Telegram subtypes must be rejected before Turnstile.
        mvc.perform(post("/callback").with(csrf()).param("lang", "en")
                        .param("submissionKey", keys.issue()).param("destination", "discuss")
                        .param("travelerName", "Narek").param("partySize", "2").param("preferredMonth", "2027-05")
                        .param("contactMethod", "TELEGRAM_PHONE").param("telegramPhone", "+37499123456")
                        .param("consent", "true").param("cf-turnstile-response", "challenge"))
                .andExpect(status().isBadRequest())
                .andExpect(content().string(containsString("id=\"contactMethod-error\"")));

        mvc.perform(post("/callback").with(csrf()).param("lang", "en")
                        .param("submissionKey", keys.issue()).param("destination", "discuss")
                        .param("travelerName", "Narek").param("partySize", "2").param("preferredMonth", "2027-05")
                        .param("contactMethod", "TELEGRAM").param("telegram", "@Valid_User")
                        .param("consent", "true").param("cf-turnstile-response", "challenge"))
                .andExpect(status().isBadRequest())
                .andExpect(content().string(containsString("id=\"telegramSubtype-error\"")))
                .andExpect(content().string(containsString("href=\"#telegramSubtype\"")))
                .andExpect(content().string(containsString("aria-describedby=\"telegramSubtype-error\"")));

        mvc.perform(post("/callback").with(csrf()).param("lang", "en")
                        .param("submissionKey", keys.issue()).param("destination", "discuss")
                        .param("travelerName", "Narek").param("partySize", "2").param("preferredMonth", "2027-05")
                        .param("contactMethod", "TELEGRAM").param("telegramSubtype", "BOGUS")
                        .param("telegram", "@Valid_User").param("consent", "true")
                        .param("cf-turnstile-response", "challenge"))
                .andExpect(status().isBadRequest())
                .andExpect(content().string(containsString("id=\"telegramSubtype-error\"")));

        mvc.perform(post("/callback").with(csrf()).param("lang", "en")
                        .param("submissionKey", keys.issue()).param("destination", "discuss")
                        .param("travelerName", "Narek").param("partySize", "2").param("preferredMonth", "2027-05")
                        .param("contactMethod", "TELEGRAM").param("telegramSubtype", "PHONE")
                        .param("telegramPhone", "not-a-phone").param("consent", "true")
                        .param("cf-turnstile-response", "challenge"))
                .andExpect(status().isBadRequest())
                .andExpect(hasElement("#telegramPhone-error[role=alert] a[href='#telegramPhone']"))
                .andExpect(hasElement("#telegramPhone[aria-describedby=telegramPhone-error][aria-invalid=true]"));

        assertThat(count("inquiry")).isZero();
        verifyNoInteractions(turnstile);

        // Submit Telegram phone with forged hidden values in every other contact field.
        String telegramPhoneKey = keys.issue();
        String location = mvc.perform(post("/callback").with(csrf()).param("lang", "en")
                        .param("submissionKey", telegramPhoneKey).param("destination", "discuss")
                        .param("travelerName", "Narek").param("partySize", "2").param("preferredMonth", "2027-05")
                        .param("contactMethod", "TELEGRAM").param("telegramSubtype", "PHONE")
                        .param("telegramPhone", "+374 (99) 12-34-56")
                        .param("telegram", "@forged_username").param("email", "forged@example.com")
                        .param("whatsapp", "+123456789").param("phone", "+987654321")
                        .param("consent", "true").param("cf-turnstile-response", "challenge"))
                .andExpect(status().isSeeOther())
                .andReturn().getResponse().getRedirectedUrl();

        mvc.perform(get(location).param("lang", "en")).andExpect(status().isOk())
                .andExpect(content().string(containsString("An agent will contact you on Telegram.")))
                .andExpect(content().string(not(containsString("+37499123456"))));

        long telegramPhoneId = jdbc.sql("SELECT id FROM inquiry ORDER BY id DESC LIMIT 1").query(Long.class).single();
        var storedPhone = service.detail(telegramPhoneId).orElseThrow();
        assertThat(storedPhone.contactMethod()).isEqualTo(ContactMethod.TELEGRAM_PHONE);
        assertThat(storedPhone.contactValue()).isEqualTo("+37499123456");

        // Submit Telegram username with forged hidden telegramPhone and email.
        String telegramUserKey = keys.issue();
        mvc.perform(post("/callback").with(csrf()).param("lang", "en")
                        .param("submissionKey", telegramUserKey).param("destination", "discuss")
                        .param("travelerName", "Ani").param("partySize", "2").param("preferredMonth", "2027-05")
                        .param("contactMethod", "TELEGRAM").param("telegramSubtype", "USERNAME")
                        .param("telegram", "@Ani_Travel").param("telegramPhone", "+37499000000")
                        .param("email", "forged@example.com").param("consent", "true")
                        .param("cf-turnstile-response", "challenge"))
                .andExpect(status().isSeeOther());

        long telegramUserId = jdbc.sql("SELECT id FROM inquiry ORDER BY id DESC LIMIT 1").query(Long.class).single();
        var storedUser = service.detail(telegramUserId).orElseThrow();
        assertThat(storedUser.contactMethod()).isEqualTo(ContactMethod.TELEGRAM);
        assertThat(storedUser.contactValue()).isEqualTo("ani_travel");

        // Submit Email with forged invalid telegramSubtype and hidden fields -> unselected fields completely ignored.
        mvc.perform(post("/callback").with(csrf()).param("lang", "en")
                        .param("submissionKey", keys.issue()).param("destination", "discuss")
                        .param("travelerName", "Sona").param("partySize", "2").param("preferredMonth", "2027-05")
                        .param("contactMethod", "EMAIL").param("email", "Sona@Example.COM")
                        .param("telegramSubtype", "BOGUS").param("telegram", "bad!").param("telegramPhone", "bad")
                        .param("whatsapp", "bad").param("phone", "bad")
                        .param("consent", "true").param("cf-turnstile-response", "challenge"))
                .andExpect(status().isSeeOther());

        String agent = provision("contact-display-agent", "agent");
        mvc.perform(get(agentDetailPath(telegramPhoneId)).with(user(agent)).param("lang", "en"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Telegram phone number")))
                .andExpect(content().string(containsString("+37499123456")))
                .andExpect(content().string(not(containsString("forged_username"))));
        mvc.perform(get(agentDetailPath(telegramPhoneId)).with(user(agent)).param("lang", "hy"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Telegram-ի հեռախոսահամար")));
        mvc.perform(get(agentDetailPath(telegramPhoneId)).with(user(agent)).param("lang", "ru"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Номер телефона в Telegram")));
        mvc.perform(get(agentDetailPath(telegramUserId)).with(user(agent)).param("lang", "en"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Telegram username")))
                .andExpect(content().string(containsString("ani_travel")));
    }

    @ParameterizedTest
    @CsvSource({
            "EMAIL, Traveler@example.com, Traveler@example.com",
            "TELEGRAM, @Travel_123, travel_123",
            "TELEGRAM_PHONE, '+374 (99) 12-34-56', +37499123456",
            "WHATSAPP, '+374 (99) 12-34-56', +37499123456",
            "PHONE, '+1 (23) 456-7890', +1234567890"
    })
    void shouldStoreOnlyTheSelectedNormalizedContact(ContactMethod method, String contact, String normalized) {
        var form = form(keys.issue(), "discuss", method, contact, true, true);
        var inquiry = service.detail(submit(form, "challenge").inquiryId()).orElseThrow();
        assertThat(inquiry.contactMethod()).isEqualTo(method);
        assertThat(inquiry.contactValue()).isEqualTo(normalized);
        assertThat(inquiry.consentedAt()).isEqualTo(NOW);
        assertThat(inquiry.noticeVersion()).isEqualTo(1);
        assertThat(inquiry.snapshot())
                .isEqualTo(new InquirySnapshot("Destination to discuss", "discuss", null, 2, null, null, "2027-05",
                        null, null, null, null, null, null, null, null));
        assertThat(attributedCompletion()).isNull();

        jdbc.sql("DELETE FROM inquiry WHERE id = ?").param(inquiry.id()).update();
        for (String table : new String[]{"inquiry_contact", "inquiry_consent", "inquiry_snapshot", "lead_notification"}) {
            assertThat(count(table)).isZero();
        }
    }

    @Test
    void shouldUpdateContactFieldsWithoutJsPreservingSignedTokenAndFocusingChosenField() throws Exception {
        String form = mvc.perform(get("/callback").param("lang", "en"))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        String key = formValue(form, "submissionKey");

        // Missing CSRF must be rejected.
        mvc.perform(post("/callback").param("updateContact", "true").param("submissionKey", key)
                        .param("contactMethod", "EMAIL"))
                .andExpect(status().isForbidden());

        // Step 1 (no-JS): choose Telegram without subtype yet -> reveals subtype radios and focuses first subtype.
        String telegramStep = mvc.perform(post("/callback").with(csrf()).param("lang", "en")
                        .param("updateContact", "true").param("submissionKey", key)
                        .param("destination", "discuss").param("travelerName", "Narek").param("partySize", "3")
                        .param("preferredMonth", "2027-05").param("contactMethod", "TELEGRAM")
                        .param("consent", "true"))
                .andExpect(status().isOk()).andExpect(view().name("inquiry-form"))
                .andExpect(content().string(containsString("value=\"" + key + "\"")))
                .andExpect(content().string(containsString("<option value=\"discuss\" selected=\"selected\">Destination to discuss</option>")))
                .andExpect(hasElement("input[name=travelerName][value='Narek']"))
                .andExpect(content().string(containsString("name=\"partySize\" value=\"3\"")))
                .andExpect(content().string(containsString("Contact field updated: Telegram contact type.")))
                .andReturn().getResponse().getContentAsString();
        assertThat(telegramStep).contains("id=\"telegramSubtype-USERNAME\"");
        assertThat(telegramStep).contains("autofocus=\"autofocus\"");
        assertThat(telegramStep).doesNotContain("data-telegram-subtype id=\"telegramSubtype\" tabindex=\"-1\" hidden");

        // Step 2 (no-JS): choose Telegram phone subtype -> reveals #telegramPhone with autofocus and announces update.
        String phoneStep = mvc.perform(post("/callback").with(csrf()).param("lang", "en")
                        .param("updateContact", "true").param("submissionKey", key)
                        .param("destination", "discuss").param("travelerName", "Narek").param("partySize", "3")
                        .param("preferredMonth", "2027-05").param("contactMethod", "TELEGRAM")
                        .param("telegramSubtype", "PHONE").param("consent", "true"))
                .andExpect(status().isOk()).andExpect(view().name("inquiry-form"))
                .andExpect(content().string(containsString("value=\"" + key + "\"")))
                .andExpect(content().string(containsString("Contact field updated: Telegram phone number.")))
                .andReturn().getResponse().getContentAsString();
        assertThat(phoneStep).contains("<div data-contact-panel=\"TELEGRAM_PHONE\">");
        assertThat(phoneStep).containsPattern("id=\"telegramPhone\"[^>]*autofocus=\"autofocus\"");
        assertThat(phoneStep).contains("<div data-contact-panel=\"EMAIL\" hidden=\"hidden\">");
        assertThat(phoneStep).contains("<div data-contact-panel=\"TELEGRAM\" hidden=\"hidden\">");

        // Step 3 (no-JS): switch to Email -> reveals #email with autofocus and preserves token.
        String emailStep = mvc.perform(post("/callback").with(csrf()).param("lang", "en")
                        .param("updateContact", "true").param("submissionKey", key)
                        .param("destination", "discuss").param("travelerName", "Narek").param("partySize", "3")
                        .param("contactMethod", "EMAIL").param("telegramPhone", "+37499123456"))
                .andExpect(status().isOk()).andExpect(view().name("inquiry-form"))
                .andExpect(content().string(containsString("value=\"" + key + "\"")))
                .andExpect(content().string(containsString("Contact field updated: Email.")))
                .andReturn().getResponse().getContentAsString();
        assertThat(emailStep).contains("<div data-contact-panel=\"EMAIL\">");
        assertThat(emailStep).containsPattern("id=\"email\"[^>]*autofocus=\"autofocus\"");
        assertThat(emailStep).contains("<div data-contact-panel=\"TELEGRAM_PHONE\" hidden=\"hidden\">");

        assertThat(count("inquiry")).isZero();
        assertThat(count("lead_notification")).isZero();
        verifyNoInteractions(turnstile);
    }

    @Test
    void shouldRequireTelegramSubtypeAndConflictOnChangedSubtypeOrValue() throws Exception {
        // The subtype is required even when the submission key has already committed.
        String usernameKey = keys.issue();
        var committedUsername = submit(form(usernameKey, "discuss", ContactMethod.TELEGRAM, "@Travel_123", true, true),
                "challenge");
        mvc.perform(post("/callback").with(csrf()).param("lang", "en")
                        .param("submissionKey", usernameKey).param("destination", "discuss")
                        .param("travelerName", "Traveler").param("partySize", "2").param("preferredMonth", "2027-05")
                        .param("contactMethod", "TELEGRAM").param("telegram", "@TRAVEL_123")
                        .param("consent", "true"))
                .andExpect(status().isBadRequest());
        // Replay with the explicit username subtype succeeds.
        mvc.perform(post("/callback").with(csrf()).param("lang", "en")
                        .param("submissionKey", usernameKey).param("destination", "discuss")
                        .param("travelerName", "Traveler").param("partySize", "2").param("preferredMonth", "2027-05")
                        .param("contactMethod", "TELEGRAM").param("telegramSubtype", "USERNAME")
                        .param("telegram", "travel_123").param("consent", "true"))
                .andExpect(status().isSeeOther())
                .andExpect(redirectedUrl("/callback/confirmation/" + committedUsername.submissionUuid()));
        // Changing Telegram username value -> 409.
        mvc.perform(post("/callback").with(csrf()).param("lang", "en")
                        .param("submissionKey", usernameKey).param("destination", "discuss")
                        .param("travelerName", "Traveler").param("partySize", "2").param("preferredMonth", "2027-05")
                        .param("contactMethod", "TELEGRAM").param("telegramSubtype", "USERNAME")
                        .param("telegram", "@other_123").param("consent", "true"))
                .andExpect(status().isConflict()).andExpect(view().name("inquiry-refresh"))
                .andExpect(content().string(containsString("Start a new request")));
        // Changing Telegram subtype from username to phone -> 409.
        mvc.perform(post("/callback").with(csrf()).param("lang", "en")
                        .param("submissionKey", usernameKey).param("destination", "discuss")
                        .param("travelerName", "Traveler").param("partySize", "2").param("preferredMonth", "2027-05")
                        .param("contactMethod", "TELEGRAM").param("telegramSubtype", "PHONE")
                        .param("telegramPhone", "+37499123456").param("consent", "true"))
                .andExpect(status().isConflict()).andExpect(view().name("inquiry-refresh"));
        assertThat(count("inquiry")).isEqualTo(1);
        assertThat(count("lead_notification")).isEqualTo(1);

        // 2. Telegram phone submission: identical normalized replay succeeds; subtype or value change returns 409.
        String phoneKey = keys.issue();
        var committedPhone = submit(form(phoneKey, "discuss", ContactMethod.TELEGRAM_PHONE,
                "+374 (99) 12-34-56", true, true), "challenge");
        mvc.perform(post("/callback").with(csrf()).param("lang", "en")
                        .param("submissionKey", phoneKey).param("destination", "discuss")
                        .param("travelerName", "Traveler").param("partySize", "2").param("preferredMonth", "2027-05")
                        .param("contactMethod", "TELEGRAM").param("telegramSubtype", "PHONE")
                        .param("telegramPhone", "+37499123456").param("telegram", "ignored")
                        .param("consent", "true"))
                .andExpect(status().isSeeOther())
                .andExpect(redirectedUrl("/callback/confirmation/" + committedPhone.submissionUuid()));
        // Changing phone value -> 409.
        mvc.perform(post("/callback").with(csrf()).param("lang", "en")
                        .param("submissionKey", phoneKey).param("destination", "discuss")
                        .param("travelerName", "Traveler").param("partySize", "2").param("preferredMonth", "2027-05")
                        .param("contactMethod", "TELEGRAM").param("telegramSubtype", "PHONE")
                        .param("telegramPhone", "+37499000000").param("consent", "true"))
                .andExpect(status().isConflict());
        // Changing subtype from phone to username -> 409.
        mvc.perform(post("/callback").with(csrf()).param("lang", "en")
                        .param("submissionKey", phoneKey).param("destination", "discuss")
                        .param("travelerName", "Traveler").param("partySize", "2").param("preferredMonth", "2027-05")
                        .param("contactMethod", "TELEGRAM").param("telegramSubtype", "USERNAME")
                        .param("telegram", "@travel_123").param("consent", "true"))
                .andExpect(status().isConflict());
        // Missing subtype is invalid for a phone replay as well.
        mvc.perform(post("/callback").with(csrf()).param("lang", "en")
                        .param("submissionKey", phoneKey).param("destination", "discuss")
                        .param("travelerName", "Traveler").param("partySize", "2").param("preferredMonth", "2027-05")
                        .param("contactMethod", "TELEGRAM").param("telegram", "@travel_123")
                        .param("consent", "true"))
                .andExpect(status().isBadRequest());
        // Changing method from TELEGRAM_PHONE to PHONE with same number -> 409.
        mvc.perform(post("/callback").with(csrf()).param("lang", "en")
                        .param("submissionKey", phoneKey).param("destination", "discuss")
                        .param("travelerName", "Traveler").param("partySize", "2").param("preferredMonth", "2027-05")
                        .param("contactMethod", "PHONE").param("phone", "+37499123456")
                        .param("consent", "true"))
                .andExpect(status().isConflict());

        assertThat(count("inquiry")).isEqualTo(2);
        assertThat(count("lead_notification")).isEqualTo(2);
        verify(turnstile, times(2)).verify("challenge");
        verifyNoMoreInteractions(turnstile);
    }

    @Test
    void shouldRejectMissingConsentAndInvalidDateCombinations() {
        String key = keys.issue();
        assertThatThrownBy(() -> submit(form(key, "discuss", ContactMethod.EMAIL, "a@example.com", false, false),
                "challenge")).hasMessage("inquiry.error.consent");
        var dates = new InquiryForm(key, "discuss", "Traveler", 2,
                LocalDate.parse("2027-05-10"), LocalDate.parse("2027-05-01"), YearMonth.parse("2027-05"),
                ContactMethod.EMAIL, "a@example.com", null, null, null, true, null);
        assertThatThrownBy(() -> submit(dates, "challenge")).hasMessage("inquiry.error.dates");
        assertThat(count("inquiry")).isZero();
        verifyNoInteractions(turnstile);
    }

    @Test
    void shouldRejectNewSubmissionWithoutSuccessfulTurnstileVerification() {
        var form = form(keys.issue(), "discuss", ContactMethod.EMAIL, "a@example.com", true, false);
        assertThatThrownBy(() -> submit(form, "invalid")).hasMessage("inquiry.error.turnstile");
        assertThat(count("inquiry")).isZero();
        assertThat(count("lead_notification")).isZero();
        submit(form, "challenge");
        assertThat(count("inquiry")).isEqualTo(1);
    }

    @Test
    void shouldRefreshExpiredTokenViaPostCarryingForwardInputsAssistedContextAndRenewingConsentOnNoticeChange()
            throws Exception {
        fixture.loadIfEmpty();
        // 1. Direct form with same notice version: carries forward selected inputs and consent, keeps PII out of URLs.
        var country = packageCountry();
        String destination = country.publicId().toString();
        String callback = mvc.perform(get("/callback").param("lang", "en"))
                .andExpect(hasElement("#destination option[value='" + destination + "']"))
                .andReturn().getResponse().getContentAsString();
        String expiredSameNotice = formValue(callback, "submissionKey");
        fixClockAt(NOW.plus(Duration.ofHours(24)));

        String refreshPage = mvc.perform(post("/callback").with(csrf()).param("lang", "en")
                        .param("submissionKey", expiredSameNotice).param("destination", destination)
                        .param("travelerName", "Narek").param("partySize", "3").param("preferredMonth", "2027-05")
                        .param("contactMethod", "TELEGRAM").param("telegramSubtype", "PHONE")
                        .param("telegramPhone", "+374 (99) 12-34-56").param("email", "unused@example.com")
                        .param("consent", "true").param("cf-turnstile-response", "challenge"))
                .andExpect(status().isBadRequest()).andExpect(view().name("inquiry-refresh"))
                .andReturn().getResponse().getContentAsString();
        assertThat(refreshPage).doesNotContain("unused@example.com");
        assertThat(refreshPage).doesNotContainPattern("(href|action)=\"[^\"]*(Narek|374|discuss)[^\"]*\"");
        assertThat(formValue(refreshPage, "refreshToken")).isEqualTo("true");
        assertThat(formValue(refreshPage, "consent")).isEqualTo("true");
        assertThat(formValue(refreshPage, "destination")).isEqualTo(destination);
        assertThat(refreshPage).doesNotContain("country/" + country.id());

        mvc.perform(post("/callback").with(csrf()).param("submissionKey", expiredSameNotice)
                        .param("destination", "country/" + country.id()))
                .andExpect(status().isBadRequest()).andExpect(view().name("inquiry-refresh"))
                .andExpect(result -> assertThat(Jsoup.parse(result.getResponse().getContentAsString())
                        .select("input[name=destination]")).isEmpty());

        String refreshedSame = mvc.perform(post("/callback").with(csrf()).param("lang", "en")
                        .param("refreshToken", "true").param("submissionKey", expiredSameNotice)
                        .param("destination", formValue(refreshPage, "destination")).param("travelerName", "Narek").param("partySize", "3")
                        .param("preferredMonth", "2027-05").param("contactMethod", "TELEGRAM")
                        .param("telegramSubtype", "PHONE").param("telegramPhone", "+374 (99) 12-34-56")
                        .param("consent", "true"))
                .andExpect(status().isOk()).andExpect(view().name("inquiry-form"))
                .andExpect(hasElement("#destination option[value='" + destination + "'][selected]"))
                .andExpect(hasElement("input[name=travelerName][value='Narek']"))
                .andExpect(hasElement("input[name=telegramPhone][value='+374 (99) 12-34-56']"))
                .andExpect(content().string(containsString("checked=\"checked\"")))
                .andReturn().getResponse().getContentAsString();
        assertThat(formValue(refreshedSame, "submissionKey")).isNotEqualTo(expiredSameNotice);
        assertThat(count("inquiry")).isZero();
        verifyNoInteractions(turnstile);

        // 2. Expired token from a different consent notice version -> must require renewed consent even if consent=true is sent.
        fixClockAt(NOW);
        String expiredDifferentNotice = keys.issue(null, null, 2);
        fixClockAt(NOW.plus(Duration.ofHours(24)));

        String noticeRefreshPage = mvc.perform(post("/callback").with(csrf()).param("lang", "en")
                        .param("submissionKey", expiredDifferentNotice).param("destination", "discuss")
                        .param("travelerName", "Narek").param("partySize", "2").param("preferredMonth", "2027-05")
                        .param("contactMethod", "EMAIL").param("email", "narek@example.com")
                        .param("consent", "true"))
                .andExpect(status().isBadRequest()).andExpect(view().name("inquiry-refresh"))
                .andReturn().getResponse().getContentAsString();
        assertThat(noticeRefreshPage).doesNotContain("name=\"consent\"");

        String refreshedChangedNotice = mvc.perform(post("/callback").with(csrf()).param("lang", "en")
                        .param("refreshToken", "true").param("submissionKey", expiredDifferentNotice)
                        .param("destination", "discuss").param("travelerName", "Narek").param("partySize", "2")
                        .param("preferredMonth", "2027-05").param("contactMethod", "EMAIL")
                        .param("email", "narek@example.com").param("consent", "true"))
                .andExpect(status().isOk()).andExpect(view().name("inquiry-form"))
                .andExpect(hasElement("input[name=email][value='narek@example.com']"))
                .andReturn().getResponse().getContentAsString();
        assertThat(refreshedChangedNotice)
                .doesNotContainPattern("id=\"consent1\"[^>]*checked=\"checked\"");

        // 3. Assisted questionnaire flow preserves signed assisted context across token refresh.
        fixClockAt(NOW);
        long tour = mayTour("natural-landscapes");
        options.create(tour, "lake", new TourOption.Values(TourOption.Kind.EXTRA, null,
                "Լիճ", "Lake excursion", "Озеро", 7002));
        var session = displayResults("natural-landscapes", "2027-05");
        String assistedExpiredKey = assistedKey(session, tour);
        fixClockAt(NOW.plus(Duration.ofHours(24)));

        String assistedRefreshPage = mvc.perform(post("/callback").with(csrf()).session(session).param("lang", "en")
                        .param("submissionKey", assistedExpiredKey).param("questionnaire", "true")
                        .param("tourPublicId", tourPublicId(tour)).param("optionKeys", "lake")
                        .param("destination", packageDestination()).param("travelerName", "Ani").param("partySize", "4")
                        .param("preferredMonth", "2027-05").param("contactMethod", "TELEGRAM")
                        .param("telegramSubtype", "USERNAME").param("telegram", "@Ani_Travel")
                        .param("consent", "true"))
                .andExpect(status().isBadRequest()).andExpect(view().name("inquiry-refresh"))
                .andReturn().getResponse().getContentAsString();
        assertThat(formValue(assistedRefreshPage, "refreshToken")).isEqualTo("true");
        assertThat(formValue(assistedRefreshPage, "questionnaire")).isEqualTo("true");
        assertThat(formValue(assistedRefreshPage, "optionKeys")).isEqualTo("lake");
        assertThat(assistedRefreshPage).doesNotContainPattern("(href|action)=\"[^\"]*(Ani|Ani_Travel)[^\"]*\"");

        String refreshedAssisted = mvc.perform(post("/callback").with(csrf()).session(session).param("lang", "en")
                        .param("refreshToken", "true").param("submissionKey", assistedExpiredKey)
                        .param("questionnaire", "true").param("tourPublicId", tourPublicId(tour))
                        .param("optionKeys", "lake").param("destination", packageDestination()).param("travelerName", "Ani")
                        .param("partySize", "4").param("preferredMonth", "2027-05")
                        .param("contactMethod", "TELEGRAM").param("telegramSubtype", "USERNAME")
                        .param("telegram", "@Ani_Travel").param("consent", "true"))
                .andExpect(status().isOk()).andExpect(view().name("inquiry-form"))
                .andExpect(content().string(containsString("Add Lake excursion")))
                .andExpect(hasElement("input[name=telegram][value='@Ani_Travel']"))
                .andReturn().getResponse().getContentAsString();
        String freshAssistedKey = formValue(refreshedAssisted, "submissionKey");
        assertThat(freshAssistedKey).isNotEqualTo(assistedExpiredKey);
        assertThat(keys.read(freshAssistedKey).assisted()).isTrue();
        assertThat(keys.read(freshAssistedKey).tourPublicId()).isEqualTo(UUID.fromString(tourPublicId(tour)));

        // Tampered token cannot forge assisted context on refresh.
        mvc.perform(post("/callback").with(csrf()).session(session).param("lang", "en")
                        .param("refreshToken", "true").param("submissionKey", assistedExpiredKey + "tampered")
                        .param("questionnaire", "true"))
                .andExpect(status().isBadRequest()).andExpect(view().name("inquiry-refresh"));

        assertThat(count("inquiry")).isZero();
        verifyNoInteractions(turnstile);
    }

    @ParameterizedTest
    @CsvSource({
            "hy, 'Զանգի հայտ ուղարկել'",
            "ru, 'Заказать обратный звонок'"
    })
    void shouldPreserveAssistedChoicesAndEnteredValuesWhenSwitchingCallbackLanguage(String language, String title)
            throws Exception {
        fixture.loadIfEmpty();
        long tour = heritageTour();
        options.create(tour, "lake", new TourOption.Values(TourOption.Kind.EXTRA, null,
                "Լիճ", "Lake excursion", "Озеро", 7002));
        var session = displayResults("cultural-heritage", "2027-05");
        var initial = assistedForm(session, tour);

        String html = mvc.perform(post("/callback").queryParam("lang", language).with(csrf()).session(session)
                        .cookie(new Cookie("language", "en")).param("switchLanguage", language).param("lang", "en")
                        .param("submissionKey", initial.submissionKey()).param("questionnaire", "true")
                        .param("tourPublicId", tourPublicId(tour)).param("destination", initial.destination())
                        .param("travelerName", "Ani").param("partySize", "4").param("preferredMonth", "2027-05")
                        .param("contactMethod", "EMAIL").param("email", "ani@example.com").param("consent", "true")
                        .param("optionKeys", "lake"))
                .andExpect(status().isOk())
                .andExpect(view().name("inquiry-form"))
                .andReturn().getResponse().getContentAsString();

        var page = Jsoup.parse(html);
        var form = page.selectFirst("#inquiry-form");
        var trip = form.selectFirst("#trip");
        var itinerary = form.selectFirst("#itinerary-options");
        var contact = form.selectFirst("[data-contact-selector]");
        assertThat(page.selectFirst("html").attr("lang")).isEqualTo(language);
        assertThat(page.select("main h1").text()).isEqualTo(title);
        assertThat(form.select("input[name=submissionKey]").attr("value")).isEqualTo(initial.submissionKey());
        assertThat(keys.read(initial.submissionKey()).assisted()).isTrue();
        assertThat(keys.read(initial.submissionKey()).tourPublicId()).isEqualTo(UUID.fromString(tourPublicId(tour)));
        assertThat(form.select("input[name=questionnaire]").attr("value")).isEqualTo("true");
        assertThat(form.select("#destination option[selected]").attr("value")).isEqualTo(initial.destination());
        assertThat(form.select("#travelerName").attr("value")).isEqualTo("Ani");
        assertThat(form.select("#partySize").attr("value")).isEqualTo("4");
        assertThat(form.select("#preferredMonth").attr("value")).isEqualTo("2027-05");
        assertThat(form.select("#itinerary-options input[name=optionKeys][value=lake][checked]")).hasSize(1);
        assertThat(form.select("#contactMethod input[name=contactMethod][value=EMAIL][checked]")).hasSize(1);
        assertThat(form.select("#email").attr("value")).isEqualTo("ani@example.com");
        assertThat(form.select("input[name=consent][checked]")).hasSize(1);
        assertThat(form.select(".callback-itinerary").text()).contains("Lake excursion")
                .containsPattern("107\\D+002").containsPattern("26\\D+751");
        assertThat(trip.parent()).isEqualTo(form);
        assertThat(itinerary.parent()).isEqualTo(form);
        assertThat(contact.parent()).isEqualTo(form);
        assertThat(trip.elementSiblingIndex()).isLessThan(itinerary.elementSiblingIndex());
        assertThat(itinerary.elementSiblingIndex()).isLessThan(contact.elementSiblingIndex());
        assertThat(count("inquiry")).isZero();
        verifyNoInteractions(turnstile);
    }

    @Test
    void shouldReturnOriginalConfirmationForIdenticalReplayAndRejectChangesOrExpiredKeys() {
        String key = keys.issue();
        var first = submit(form(key, "  discuss ", ContactMethod.PHONE, "+1 (23)", true, false), "challenge");
        when(clock.instant()).thenReturn(NOW.plus(Duration.ofHours(23)));
        var replay = submit(form(key, "discuss", ContactMethod.PHONE, "+123", true, false), null);
        assertThat(replay).isEqualTo(first);
        assertThat(service.detail(first.inquiryId()).orElseThrow().snapshot())
                .isEqualTo(new InquirySnapshot("Destination to discuss", "discuss", null, 2, "2027-05-01", "2027-05-10", null,
                        null, null, null, null, null, null, null, null));
        assertThatThrownBy(() -> submit(form(key, "country/1", ContactMethod.PHONE, "+123", true, false), null))
                .hasMessage("inquiry.error.conflict");
        when(clock.instant()).thenReturn(NOW.plus(Duration.ofHours(24)));
        assertThatThrownBy(() -> submit(form(key, "discuss", ContactMethod.PHONE, "+123", true, false), null))
                .hasMessage("inquiry.error.refresh");
        verify(turnstile).verify("challenge");
        verifyNoMoreInteractions(turnstile);
        assertThat(count("lead_notification")).isEqualTo(1);
    }

    @ParameterizedTest
    @ValueSource(strings = {"1000", "", "0", "-1", "1.5", "many", "1e2", "2147483648", "١", "+1", " 1", "0x1"})
    void shouldRejectInvalidTravelerCountsAndRedisplayRawInput(String raw) throws Exception {
        mvc.perform(callbackWithPartySize(keys.issue(), raw).param("cf-turnstile-response", "challenge"))
                .andExpect(status().isBadRequest())
                .andExpect(hasElement("#inquiry-form label[for=partySize]"))
                .andExpect(hasElement("#inquiry-form input#partySize.field-design[aria-invalid=true]"))
                .andExpect(hasElement("#inquiry-form #partySize-error[role=alert]"))
                .andExpect(content().string(containsString("aria-describedby=\"partySize-error\"")))
                .andExpect(content().string(containsString("name=\"partySize\" value=\"" + raw + "\"")))
                .andExpect(content().string(containsString("type=\"text\"")));
        assertThat(count("inquiry")).isZero();
        verifyNoInteractions(turnstile);
    }

    @ParameterizedTest
    @ValueSource(strings = {"1", "999", "0001"})
    void shouldAcceptValidTravelerCountsForNewCallbacks(String raw) throws Exception {
        mvc.perform(get("/callback").param("lang", "en"))
                .andExpect(hasElement("input[name=partySize][inputmode=numeric][min=1][max=999][step=1]"));
        mvc.perform(callbackWithPartySize(keys.issue(), raw).param("cf-turnstile-response", "challenge"))
                .andExpect(status().isSeeOther());

        var id = storedSnapshots().getFirst().inquiryId();
        assertThat(service.detail(id).orElseThrow().snapshot().partySize()).isEqualTo(Integer.parseInt(raw));
    }

    @ParameterizedTest
    @ValueSource(ints = {1, 999})
    void shouldCommitAndReplayPartySizeAtEitherBoundary(int size) throws Exception {
        String key = keys.issue();
        String confirmation = mvc.perform(callbackWithPartySize(key, Integer.toString(size))
                        .param("cf-turnstile-response", "challenge"))
                .andExpect(status().isSeeOther()).andReturn().getResponse().getRedirectedUrl();

        mvc.perform(callbackWithPartySize(key, "0" + size)).andExpect(status().isSeeOther())
                .andExpect(redirectedUrl(confirmation));
        var stored = storedSnapshots().getFirst();
        assertThat(service.detail(stored.inquiryId()).orElseThrow().snapshot().partySize()).isEqualTo(size);
        assertThat(count("lead_notification")).isOne();
        verify(turnstile).verify("challenge");
        verifyNoMoreInteractions(turnstile);
    }

    @Test
    void shouldBindConsentNoticeToTheSignedKeyAndWriteOnlyVersionFiveGeneralSnapshotFields() {
        String key = keys.issue();
        String tampered = key.replace("~1~", "~2~");
        assertThatThrownBy(() -> submit(form(tampered, "discuss", ContactMethod.EMAIL,
                "a@example.com", true, true), "challenge")).hasMessage("inquiry.error.refresh");
        verifyNoInteractions(turnstile);

        submit(form(key, "discuss", ContactMethod.EMAIL, "a@example.com", true, true), "challenge");
        assertThat(jdbc.sql("""
                SELECT schema_version FROM inquiry_snapshot
                WHERE payload = '{"destination":"Destination to discuss","destinationKey":"discuss","partySize":2,"preferredMonth":"2027-05"}'::jsonb
                """).query(Integer.class).single()).isEqualTo(5);
    }

    @Test
    void shouldRestrictDeletionOfTemplatesLinkedFromInquiry() throws Exception {
        try (var connection = dataSource.getConnection();
             var keys = connection.getMetaData().getImportedKeys(null, "public", "inquiry")) {
            while (keys.next()) {
                if ("tour_template_id".equals(keys.getString("FKCOLUMN_NAME"))) {
                    assertThat(keys.getString("PKTABLE_NAME")).isEqualTo("tour_template");
                    assertThat(keys.getString("PKCOLUMN_NAME")).isEqualTo("id");
                    assertThat(keys.getInt("DELETE_RULE")).isEqualTo(DatabaseMetaData.importedKeyRestrict);
                    return;
                }
            }
            throw new AssertionError("Missing inquiry.tour_template_id foreign key");
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"1000", "0x2", "+2", " 2"})
    void shouldRejectAnInvalidPartySizeOnReplay(String invalid) throws Exception {
        String key = keys.issue();
        var committed = submit(form(key, "discuss", ContactMethod.EMAIL, "a@example.com", true, true), "challenge");

        mvc.perform(callbackWithPartySize(key, invalid)).andExpect(status().isBadRequest());
        mvc.perform(callbackWithPartySize(key, "0002")).andExpect(status().isSeeOther())
                .andExpect(redirectedUrl("/callback/confirmation/" + committed.submissionUuid()));
        assertThat(service.detail(committed.inquiryId()).orElseThrow().snapshot().partySize()).isEqualTo(2);
        assertThat(count("lead_notification")).isOne();
        verify(turnstile).verify("challenge");
        verifyNoMoreInteractions(turnstile);
    }

    private static MockHttpServletRequestBuilder editorPost(String path, MockHttpSession session) {
        return post(path).session(session).with(csrf()).cookie(new Cookie("language", "en"));
    }

    private static MockHttpServletRequestBuilder editorRate(String path, MockHttpSession session,
                                                            String start, String end, String amount) {
        return editorPost(path, session).param("startDate", start).param("endDate", end).param("amountAmd", amount);
    }

    @Test
    void shouldCompleteEditorTourLifecycleWithoutChangingSubmittedSnapshots() throws Exception {
        String editor = provision("lifecycle-editor", "editor");
        String agent = provision("lifecycle-agent", "agent");
        var session = (MockHttpSession) mvc.perform(post("/staff/login").with(csrf())
                        .param("username", editor).param("password", "test password"))
                .andExpect(redirectedUrl("/staff"))
                .andReturn().getRequest().getSession(false);

        long legacyInquiryId = submitInquiry();
        String interest = createEditorTag(session, "forest-walking", "INTEREST", "Forest walking");
        String regionPath = mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                        .multipart("/staff/editor/destinations/new")
                        .session(session).with(csrf()).cookie(new Cookie("language", "en"))
                        .param("hy", "Կովկաս").param("en", "Caucasus").param("ru", "Кавказ").param("displayOrder", "10"))
                .andExpect(status().isFound()).andReturn().getResponse().getRedirectedUrl();
        String countryPath = mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                        .multipart(regionPath + "/countries/new")
                        .session(session).with(csrf()).cookie(new Cookie("language", "en"))
                        .param("hy", "Հայաստան").param("en", "Armenia").param("ru", "Армения").param("displayOrder", "10"))
                .andExpect(status().isFound()).andReturn().getResponse().getRedirectedUrl();
        String countryId = countryPath.substring(countryPath.lastIndexOf('/') + 1);
        String newTour = "/staff/editor/tours/new";
        mvc.perform(post(newTour).with(user(agent)).with(csrf())
                        .param("pace", "RELAXED").param("suitableMonths", "5").param("tagIds", interest))
                .andExpect(status().isForbidden());
        String tour = mvc.perform(editorPost(newTour, session)
                        .param("pace", "RELAXED").param("suitableMonths", "5").param("tagIds", interest))
                .andExpect(status().isFound()).andReturn().getResponse().getRedirectedUrl();
        assertThat(tour).matches("/staff/editor/tours/[0-9a-f]{8}(-[0-9a-f]{4}){3}-[0-9a-f]{12}");
        UUID tourPublicId = UUID.fromString(tour.substring(tour.lastIndexOf('/') + 1));
        long tourId = entityManager.createQuery("""
                select t.id from TourTemplate t where t.publicId = :publicId
                """, Long.class).setParameter("publicId", tourPublicId).getSingleResult();
        mvc.perform(editorPost(tour + "/countries", session)
                        .param("revision", editorRevision(tour + "/countries", session))
                        .param("countryIds", countryId))
                .andExpect(status().isFound());
        assertThat(entityManager.createQuery("""
                select tag.code from TourTemplate t join t.tags tag where t.id = :tourId
                """, String.class).setParameter("tourId", tourId).getResultList())
                .containsExactly("forest-walking");
        String detail = "/tours/" + tourPublicId;
        String translation = tour + "/editions/EN";
        saveEditorCopy(session, translation, "Lori forest walk");
        assertTourUnavailable(detail, "en");

        mvc.perform(editorPost(translation + "/publish", session)
                        .param("revision", editorRevision(translation, session)))
                .andExpect(redirectedUrl(translation));
        mvc.perform(get("/tours/all").param("lang", "en"))
                .andExpect(content().string(containsString("Lori forest walk")));
        mvc.perform(get(detail).param("lang", "en"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Lori forest walk")));
        assertTourUnavailable(detail, "hy");
        assertTourUnavailable(detail, "ru");
        mvc.perform(get(detail + "/price").param("lang", "en").param("month", "2027-05"))
                .andExpect(status().isOk()).andExpect(content().string(containsString("Request a quote")));

        String rates = tour + "/rates";
        mvc.perform(editorRate(rates, session, "2027-05-01", "2027-05-31", "150000"))
                .andExpect(redirectedUrl(rates));
        mvc.perform(editorRate(rates, session, "2027-05-31", "2027-06-05", "200000"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("This date range overlaps another seasonal rate.")));
        UUID ratePublicId = entityManager.createQuery("""
                select r.publicId from SeasonalRate r where r.template.id = :tourId
                """, UUID.class).setParameter("tourId", tourId).getSingleResult();
        mvc.perform(packageRequest(keys.issue(), tourId, "en",
                        countryId)
                        .param("preferredMonth", "2027-05"))
                .andExpect(status().isSeeOther());
        var originalSnapshots = storedSnapshots();
        assertThat(originalSnapshots).extracting(StoredSnapshot::version).containsExactly(5, 5);
        assertThat(originalSnapshots.getFirst().inquiryId()).isEqualTo(legacyInquiryId);

        mvc.perform(editorPost(tour, session).param("revision", editorRevision(tour, session))
                        .param("pace", "ACTIVE").param("suitableMonths", "5", "6").param("tagIds", interest))
                .andExpect(redirectedUrl(tour));
        mvc.perform(get(detail).param("lang", "en"))
                .andExpect(content().string(containsString(">Active</dd>")));
        assertThat(storedSnapshots()).isEqualTo(originalSnapshots);

        saveEditorCopy(session, translation, "Revised forest walk");
        mvc.perform(get(detail).param("lang", "en"))
                .andExpect(content().string(containsString("Revised forest walk")));
        assertThat(storedSnapshots()).isEqualTo(originalSnapshots);

        String editRate = rates + "/" + ratePublicId;
        mvc.perform(editorRate(editRate, session, "2027-05-01", "2027-05-31", "175000")
                        .param("revision", editorRevision(editRate, session)))
                .andExpect(redirectedUrl(rates));
        mvc.perform(get(detail + "/price").param("lang", "en").param("month", "2027-05"))
                .andExpect(status().isOk()).andExpect(content().string(containsString("175,000 AMD")));
        assertThat(storedSnapshots()).isEqualTo(originalSnapshots);

        mvc.perform(editorPost(translation + "/withdraw", session)
                        .param("revision", editorRevision(translation, session)).param("withdrawalChoice", "confirm")
                        .param("title", "Revised forest walk").param("summary", "Walk through Lori")
                        .param("whomItSuits", "Hikers").param("signatureExperience", "Forest picnic")
                        .param("itinerary", "Follow the forest trail"))
                .andExpect(redirectedUrl(translation));
        for (String language : List.of("hy", "en", "ru")) {
            assertTourUnavailable(detail, language);
        }
        assertThat(storedSnapshots()).isEqualTo(originalSnapshots);
        mvc.perform(get(agentDetailPath(legacyInquiryId)).with(user(agent)).param("lang", "en"))
                .andExpect(status().isOk()).andExpect(content().string(containsString("Destination to discuss")))
                .andExpect(content().string(not(containsString("Estimated package price"))));
        mvc.perform(get(agentDetailPath(originalSnapshots.getLast().inquiryId()))
                        .with(user(agent)).param("lang", "en"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Lori forest walk")))
                .andExpect(content().string(containsString("150,000 AMD")));
    }

    private String createEditorTag(MockHttpSession session, String code, String category, String label) throws Exception {
        String path = mvc.perform(editorPost("/staff/editor/tags/new", session)
                        .param("code", code).param("category", category)
                        .param("hy", "Արահետ").param("en", label).param("ru", "Тропа"))
                .andExpect(status().isFound()).andReturn().getResponse().getRedirectedUrl();
        assertThat(path).matches("/staff/editor/tags/[0-9a-f]{8}(-[0-9a-f]{4}){3}-[0-9a-f]{12}");
        return path.substring(path.lastIndexOf('/') + 1);
    }

    private void saveEditorCopy(MockHttpSession session, String path, String title) throws Exception {
        mvc.perform(editorPost(path, session).param("revision", editorRevision(path, session))
                        .param("title", title).param("summary", "Walk through Lori")
                        .param("whomItSuits", "Hikers").param("signatureExperience", "Forest picnic")
                        .param("itinerary", "Follow the forest trail"))
                .andExpect(redirectedUrl(path));
    }

    private String editorRevision(String path, MockHttpSession session) throws Exception {
        String html = mvc.perform(get(path).session(session).param("lang", "en"))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        var match = Pattern.compile("name=\"revision\" value=\"([a-f0-9]+)\"").matcher(html);
        assertThat(match.find()).as("form revision at %s", path).isTrue();
        return match.group(1);
    }

    private void assertTourUnavailable(String detail, String language) throws Exception {
        mvc.perform(get("/tours/all").param("lang", language)).andExpect(status().isOk())
                .andExpect(content().string(not(containsString("href=\"" + detail + "\""))));
        mvc.perform(get(detail).param("lang", language)).andExpect(status().isNotFound());
        mvc.perform(get(detail + "/price").param("lang", language).param("month", "2027-05"))
                .andExpect(status().isNotFound());
    }

    private List<StoredSnapshot> storedSnapshots() {
        return entityManager.createQuery("select s from SnapshotRow s order by s.inquiryId", SnapshotRow.class)
                .getResultList().stream().map(row -> new StoredSnapshot(row.inquiryId, row.version, row.payload)).toList();
    }

    private record StoredSnapshot(long inquiryId, int version, String payload) {
    }

    @ParameterizedTest
    @CsvSource({"startDate,2027-05-01,DATE,PRICE", "preferredMonth,2027-05,MONTH,PRICE",
            "preferredMonth,2027-06,MONTH,REQUEST_QUOTE"})
    void shouldPrefillPackageAndFreezeSubmissionTimeEstimate(String field, String value,
                                                             String basis, String kind) throws Exception {
        var rate = publishedPackage(true);
        long tour = rate.template().id();
        String publicId = rate.template().publicId().toString();
        String priceParameter = field.equals("startDate") ? "date" : "month";
        boolean priced = kind.equals("PRICE");
        var home = mvc.perform(get("/").param("lang", "en")).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        var card = Jsoup.parse(home).selectFirst("#tours article a[href='/tours/" + publicId + "']");
        assertThat(card).as("Homepage card for Spring hike").isNotNull();
        var detail = mvc.perform(get(card.attr("href")).param("lang", "en").param(priceParameter, value))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString(priced ? "150,000 AMD" : "Request a quote")))
                .andReturn().getResponse().getContentAsString();
        var panel = Jsoup.parse(detail).selectFirst("#tour-price");
        assertThat(panel).isNotNull();
        mvc.perform(get("/tours/{publicId}/price", publicId).param("lang", "en").param(priceParameter, value))
                .andExpect(content().string(containsString(priced ? "150,000 AMD" : "Request a quote")));
        var page = mvc.perform(get(renderedLink(panel.html(), "/callback")).param("lang", "en"))
                .andExpect(content().string(containsString("name=\"tourPublicId\" value=\"" + publicId + "\"")))
                .andExpect(content().string(not(containsString("name=\"tourTemplateId\""))))
                .andExpect(content().string(containsString("name=\"" + field + "\" value=\"" + value + "\"")))
                .andExpect(content().string(containsString("form=\"inquiry-form\"")))
                .andExpect(content().string(containsString("formaction=\"/callback?lang=ru\"")))
                .andExpect(content().string(containsString("Spring hike")))
                .andExpect(content().string(containsString("Day 1: Forest trail")))
                .andExpect(content().string(containsString(priced ? "150,000 AMD" : "Request a quote")))
                .andReturn().getModelAndView();
        String key = ((InquiryForm) page.getModel().get("inquiryForm")).submissionKey();
        mvc.perform(packageRequest(key, tour, "en").param(field, value)
                        .with(request -> {
                            request.setParameter("partySize", "0");
                            return request;
                        }))
                .andExpect(status().isBadRequest())
                .andExpect(content().string(containsString("id=\"partySize-error\"")));
        assertThat(count("inquiry")).isZero();
        updatePrice(rate.id(), 180000L);
        var request = packageRequest(key, tour, "en").param(field, value)
                .param("amd", "1").param("title", "Untrusted title");
        if (field.equals("startDate")) {
            request.param("endDate", "2027-06-10");
        }
        String location = mvc.perform(request).andExpect(status().isSeeOther())
                .andReturn().getResponse().getRedirectedUrl();
        mvc.perform(request).andExpect(status().isSeeOther()).andExpect(redirectedUrl(location));
        assertThat(count("inquiry")).isOne();
        assertThat(count("lead_notification")).isOne();
        mvc.perform(get(location).param("lang", "en"))
                .andExpect(content().string(priced ? not(containsString("Quote requested"))
                        : containsString("Quote requested")));
        var row = entityManager.createQuery("select s from SnapshotRow s", SnapshotRow.class).getSingleResult();
        var payload = json.readTree(row.payload);
        assertThat(row.version).isEqualTo(5);
        assertThat(payload.path("destinationPublicId").asString()).isEqualTo(packageDestination());
        assertThat(service.detail(row.inquiryId).orElseThrow().tourTemplateId()).isEqualTo(tour);
        assertThat(payload.path("tour").path("templateId").asLong()).isEqualTo(tour);
        assertThat(payload.path("tour").path("language").asString()).isEqualTo("EN");
        assertThat(payload.path("tour").path("title").asString()).isEqualTo("Spring hike");
        var estimate = payload.path("estimate");
        assertThat(estimate.path("kind").asString()).isEqualTo(kind);
        assertThat(estimate.path("basis").asString()).isEqualTo(basis);
        if (priced) {
            assertThat(estimate.path("amd").asLong()).isEqualTo(180000);
            assertThat(estimate.path("rateId").asLong()).isEqualTo(rate.id());
        } else {
            assertThat(estimate.has("amd")).isFalse();
            assertThat(estimate.has("rateId")).isFalse();
        }
        mvc.perform(get(agentDetailPath(row.inquiryId))
                        .with(user(provision("agent-" + basis + kind, "agent"))).param("lang", "en"))
                .andExpect(content().string(containsString("Spring hike")))
                .andExpect(content().string(containsString(priced ? "180,000 AMD" : "Manual quote required")));
    }

    @Test
    void shouldRejectNumericTourDatabaseReferencesOnNewDirectPackageSubmissions() throws Exception {
        var rate = publishedPackage();
        long tour = rate.template().id();

        mvc.perform(packageRequest(keys.issue(), tour, "en").param("tourTemplateId", Long.toString(tour))
                        .param("preferredMonth", "2027-05"))
                .andExpect(status().isBadRequest())
                .andExpect(content().string(containsString("name=\"tourPublicId\" value=\"" + tourPublicId(tour) + "\"")))
                .andExpect(content().string(not(containsString("name=\"tourTemplateId\""))));

        assertThat(count("inquiry")).isZero();
        assertThat(count("lead_notification")).isZero();
        verifyNoInteractions(turnstile);
    }

    @Test
    void shouldDecodeAndRenderV5DirectSnapshotPayloads() throws Exception {
        String agent = provision("v5-direct-snapshot-agent", "AGENT");
        long general = replaceStoredSnapshot(5, """
                {"destination":"Destination to discuss","destinationKey":"discuss","partySize":2,"preferredMonth":"2027-05"}
                """);
        long packageInquiry = replaceStoredSnapshot(5, """
                {"destination":"Armenia","destinationKey":"country/999","partySize":3,"startDate":"2027-06-01","endDate":"2027-06-07",
                 "tour":{"templateId":999,"language":"EN","title":"Archived package"},
                 "estimate":{"kind":"PRICE","amd":120000,"rateId":88,"basis":"DATE"}}
                """);

        var direct = service.detail(general).orElseThrow();
        assertThat(direct.schemaVersion()).isEqualTo(5);
        assertThat(direct.snapshot().destinationKey()).isEqualTo("discuss");
        var directPackage = service.detail(packageInquiry).orElseThrow();
        assertThat(directPackage.schemaVersion()).isEqualTo(5);
        assertThat(directPackage.snapshot().tour().templateId()).isEqualTo(999);
        assertThat(directPackage.snapshot().estimate()).isEqualTo(new Estimate(Kind.PRICE, 120000L, 88L, Basis.DATE));
        assertThat(renderSnapshot(general, agent)).contains("Destination to discuss", "2027-05")
                .doesNotContain("Estimated package price", "Questionnaire profile");
        String renderedPackage = renderSnapshot(packageInquiry, agent);
        assertThat(renderedPackage).contains("Archived package", "120,000 AMD", "2027-06-01")
                .doesNotContain("Questionnaire profile", "Ranked tour matches", "Adjusted estimate");
        assertThat(Jsoup.parse(renderedPackage).select("p.font-semibold").eachText())
                .contains("Archived package (EN)").doesNotContain("Archived package (#999, EN)");
        assertThat(renderedPackage).doesNotContain("Rate #88");
    }

    private static URI renderedLink(String html, String path) {
        var href = Pattern.compile("href=\"(" + Pattern.quote(path) + "(?:\\?[^\"]*)?)\"").matcher(html);
        assertThat(href.find()).as("rendered link to %s", path).isTrue();
        return URI.create(HtmlUtils.htmlUnescape(href.group(1)));
    }

    @Test
    void shouldDecodeAndRenderBothV5AssistedSnapshotShapes() throws Exception {
        String agent = provision("v5-assisted-snapshot-agent", "AGENT");
        // Keep these payloads independent of the current snapshot writer.
        long selectedTour = replaceStoredSnapshot(5, """
                {
                  "destination":"Armenia","destinationKey":"country/999","partySize":2,"preferredMonth":"2027-05",
                  "tour":{"templateId":999,"language":"EN","title":"Archived heritage tour"},
                  "estimate":{"kind":"PRICE","amd":120000,"rateId":88,"basis":"MONTH"},
                  "profile":{
                    "answers":[{"questionKey":"interests","prompt":"What would you like to see?",
                                "selections":[{"key":"heritage","label":"Cultural heritage"}]}],
                    "preferredMonth":"2027-05","weights":[{"category":"INTEREST","key":"heritage","weight":3}]
                  },
                  "rankedResults":[{"templateId":999,"language":"EN","title":"Archived heritage tour",
                                    "reasons":[{"category":"INTEREST","key":"heritage","text":"Historic sites"}],
                                    "estimate":{"kind":"PRICE","amd":120000,"rateId":88,"basis":"MONTH"}}],
                  "itinerary":"Day 1: Museum visit <img src=x onerror=alert(1)>",
                  "choices":[
                    {"key":"museum","kind":"SUBSTITUTION","activityKey":"first-stop","label":"Museum visit","deltaAmd":-5000},
                    {"key":"picnic","kind":"EXTRA","label":"Picnic lunch","deltaAmd":3000}
                  ],
                  "adjustedEstimate":{"kind":"PRICE","partyTotalAmd":118000,"perPersonAmd":59000}
                }
                """);
        long referral = replaceStoredSnapshot(5, """
                {
                  "destination":"Armenia","destinationKey":"country/999","partySize":2,"startDate":"2027-06-01","endDate":"2027-06-07",
                  "profile":{
                    "answers":[{"questionKey":"pace","prompt":"What pace do you prefer?",
                                "selections":[{"key":"relaxed","label":"Relaxed"}]}],
                    "startDate":"2027-06-01","endDate":"2027-06-07","weights":[]
                  },
                  "rankedResults":[]
                }
                """);

        var selectedSnapshot = service.detail(selectedTour).orElseThrow().snapshot();
        assertThat(selectedSnapshot.service()).isNull();
        assertThat(selectedSnapshot.selectedOptionKeys()).containsExactlyInAnyOrder("museum", "picnic");
        String renderedSelectedTour = renderSnapshot(selectedTour, agent);
        assertThat(renderedSelectedTour)
                .contains("Archived heritage tour", "Cultural heritage", "Historic sites",
                        "Day 1: Museum visit &lt;img src=x onerror=alert(1)&gt;",
                        "Picnic lunch", "120,000 AMD", "118,000 AMD", "59,000 AMD")
                .doesNotContain("<img src=x");
        assertThat(Jsoup.parse(renderedSelectedTour).select("p.font-semibold, h3.font-semibold").eachText())
                .contains("Archived heritage tour (EN)").doesNotContain("Archived heritage tour (#999, EN)");
        assertThat(renderedSelectedTour).doesNotContain("Rate #88");

        var referralSnapshot = service.detail(referral).orElseThrow().snapshot();
        assertThat(referralSnapshot.service()).isNull();
        assertThat(referralSnapshot.selectedOptionKeys()).isEmpty();
        assertThat(renderSnapshot(referral, agent))
                .contains("Relaxed", "2027-06-07", "No tours matched the submitted preferences.")
                .doesNotContain("Estimated package price", "Adjusted estimate");
    }

    @Test
    void shouldRejectAnUnsupportedStoredSnapshotVersion() {
        long id = replaceStoredSnapshot(6, """
                {"destination":"Armenia","destinationKey":"country/999","partySize":2,"preferredMonth":"2027-05"}
                """);

        assertThatThrownBy(() -> service.detail(id))
                .isInstanceOf(IllegalStateException.class).hasMessage("Unsupported Inquiry Snapshot version 6");
    }

    @ParameterizedTest
    @ValueSource(ints = {1, 2, 3, 4})
    void shouldRejectRetiredSnapshotVersions(int version) {
        assertThatThrownBy(() -> InquirySnapshot.decode(version, "{}", json))
                .isInstanceOf(IllegalStateException.class).hasMessage("Unsupported Inquiry Snapshot version " + version);
    }

    @Test
    void shouldRejectAV5SnapshotWithoutCanonicalDestinationIdentity() {
        long id = replaceStoredSnapshot(5, """
                {"destination":"Armenia","partySize":2,"preferredMonth":"2027-05"}
                """);
        assertThatThrownBy(() -> service.detail(id))
                .hasStackTraceContaining("Snapshot requires a destination label and canonical destination key");
    }

    @Test
    void shouldFollowAnEditorPublishedServiceFromItsListCardToTheFrozenAgentDetail() throws Exception {
        String editor = provision("published-service-editor", "editor");
        String root = "/staff/editor/services";
        String shared = mvc.perform(post(root).with(user(editor)).with(csrf())
                        .param("serviceKey", "published-journey").param("order", "0"))
                .andExpect(status().is3xxRedirection()).andReturn().getResponse().getRedirectedUrl();
        String publicId = shared.substring(root.length() + 1);
        long internalId = jdbc.sql("SELECT id FROM service_template WHERE public_id = :publicId")
                .param("publicId", UUID.fromString(publicId)).query(Long.class).single();
        String translation = shared + "/editions/EN";
        String title = "Travel document assistance";
        saveServiceCopy(translation, editor, title);
        mvc.perform(post(translation + "/publish").with(user(editor)).with(csrf())
                        .param("revision", serviceCopyRevision(translation, editor)))
                .andExpect(redirectedUrl(translation));

        String publicPath = "/services/" + publicId;
        for (String language : List.of("hy", "ru")) {
            mvc.perform(get("/services").param("lang", language)).andExpect(status().isOk())
                    .andExpect(content().string(not(containsString("href=\"" + publicPath + "\""))))
                    .andExpect(content().string(not(containsString("href=\"" + publicPath + "?"))));
            mvc.perform(get(publicPath).param("lang", language)).andExpect(status().isNotFound());
        }

        String home = mvc.perform(get("/").param("lang", "en")).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        String list = mvc.perform(get(renderedLink(home, "/services")).cookie(new Cookie("language", "en")))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        URI detailLink = renderedLink(list, publicPath);
        String detail = mvc.perform(get(detailLink).cookie(new Cookie("language", "ru")))
                .andExpect(status().isOk()).andExpect(content().string(containsString(title)))
                .andReturn().getResponse().getContentAsString();
        URI callbackLink = renderedLink(Jsoup.parse(detail).select("main").html(), "/callback");
        String form = mvc.perform(get(callbackLink).cookie(new Cookie("language", "ru")))
                .andExpect(status().isOk()).andExpect(content().string(containsString(title)))
                .andReturn().getResponse().getContentAsString();
        assertThat(formValue(form, "serviceId")).isEqualTo(publicId);
        String confirmation = mvc.perform(serviceRequestByPublicId(formValue(form, "submissionKey"),
                        UUID.fromString(formValue(form, "serviceId")), formValue(form, "lang")))
                .andExpect(status().isSeeOther()).andReturn().getResponse().getRedirectedUrl();
        mvc.perform(get(confirmation).param("lang", "en")).andExpect(status().isOk())
                .andExpect(content().string(containsString("An agent will follow up by email.")))
                .andExpect(content().string(not(containsString("a@example.com"))));

        saveServiceCopy(translation, editor, "Renamed document assistance");
        mvc.perform(get(detailLink)).andExpect(content().string(containsString("Renamed document assistance")));
        var stored = storedSnapshots().getFirst();
        assertThat(stored.version()).isEqualTo(5);
        assertThat(renderSnapshot(stored.inquiryId(), provision("published-service-agent", "agent")))
                .contains(title + " (EN)")
                .doesNotContain(title + " (#")
                .doesNotContain("Renamed document assistance");
    }

    @Test
    void shouldRefreshAnExpiredKeyInTheSelectedServiceAndFormLanguage() throws Exception {
        long selected = publishService("expired-key", TourLanguage.EN, "Service to refresh");
        UUID publicId = servicePublicId(selected);
        String form = mvc.perform(get("/callback").param("serviceId", publicId.toString()).param("lang", "en"))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        String expiredKey = formValue(form, "submissionKey");
        fixClockAt(NOW.plus(Duration.ofHours(24)));

        String rejection = mvc.perform(serviceRequest(expiredKey, selected, formValue(form, "lang")))
                .andExpect(status().isBadRequest()).andExpect(view().name("inquiry-refresh"))
                .andReturn().getResponse().getContentAsString();
        verifyNoInteractions(turnstile);
        assertThat(formValue(rejection, "refreshToken")).isEqualTo("true");
        assertThat(rejection).doesNotContainPattern("(href|action)=\"[^\"]*(Traveler|service@example\\.com|discuss)[^\"]*\"");

        var refreshPost = post("/callback").with(csrf()).cookie(new Cookie("language", "ru"))
                .param("refreshToken", "true")
                .param("submissionKey", formValue(rejection, "submissionKey"))
                .param("serviceId", formValue(rejection, "serviceId"))
                .param("lang", formValue(rejection, "lang"))
                .param("destination", formValue(rejection, "destination"))
                .param("travelerName", formValue(rejection, "travelerName"))
                .param("partySize", formValue(rejection, "partySize"))
                .param("preferredMonth", formValue(rejection, "preferredMonth"))
                .param("contactMethod", formValue(rejection, "contactMethod"))
                .param("email", formValue(rejection, "email"))
                .param("consent", formValue(rejection, "consent"));
        String refreshed = mvc.perform(refreshPost)
                .andExpect(status().isOk()).andExpect(content().string(containsString("Service to refresh")))
                .andReturn().getResponse().getContentAsString();
        String freshKey = formValue(refreshed, "submissionKey");
        assertThat(freshKey).isNotEqualTo(expiredKey);
        assertThat(count("inquiry")).isZero();
        assertThat(formValue(refreshed, "serviceId")).isEqualTo(publicId.toString());
        mvc.perform(serviceRequestByPublicId(freshKey, UUID.fromString(formValue(refreshed, "serviceId")),
                formValue(refreshed, "lang"))).andExpect(status().isSeeOther());
        assertThat(service.detail(storedSnapshots().getFirst().inquiryId()).orElseThrow().snapshot().service())
                .isEqualTo(new ServiceSelection(selected, publicId, TourLanguage.EN, "Service to refresh"));

        withdrawService(selected);
        mvc.perform(refreshPost).andExpect(status().isNotFound());
    }

    private void saveServiceCopy(String path, String editor, String title) throws Exception {
        mvc.perform(post(path).with(user(editor)).with(csrf())
                        .param("revision", serviceCopyRevision(path, editor)).param("title", title)
                        .param("summary", "Service summary").param("description", "Service description")
                        .param("callToAction", "Request this service"))
                .andExpect(redirectedUrl(path));
    }

    private String serviceCopyRevision(String path, String editor) throws Exception {
        String html = mvc.perform(get(path).with(user(editor))).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        return formValue(html, "revision");
    }

    @ParameterizedTest
    @CsvSource({
            "visa,HY,Visa assistance,Քննարկվող ուղղություն",
            "guided,EN,Guided tours,Destination to discuss",
            "roadmap,RU,Personalized roadmaps,Направление для обсуждения"
    })
    void shouldFreezeServiceAndReplayAfterRenameAndWithdrawal(String kind, TourLanguage language, String title,
                                                              String discussLabel) throws Exception {
        long selected = publishService(kind, language, title);
        UUID publicId = servicePublicId(selected);
        long other = publishService("other", language, "Other service");
        String key = keys.issue();
        String lang = language == TourLanguage.HY ? null : language.name().toLowerCase(Locale.ROOT);
        String confirmation = mvc.perform(serviceRequest(key, selected, lang))
                .andExpect(status().isSeeOther()).andReturn().getResponse().getRedirectedUrl();
        var stored = entityManager.createQuery("select s from SnapshotRow s", SnapshotRow.class).getSingleResult();
        assertThat(stored.version).isEqualTo(5);
        assertThat(json.readTree(stored.payload)).isEqualTo(json.readTree("""
                {"destination":"%s","destinationKey":"discuss","partySize":4,"preferredMonth":"2027-05",
                 "service":{"serviceId":%d,"publicId":"%s","language":"%s","title":"%s"}}
                """.formatted(discussLabel, selected, publicId, language, title)));
        assertThat(service.detail(stored.inquiryId).orElseThrow().serviceId()).isEqualTo(selected);
        assertThat(jdbc.sql("SELECT questionnaire_completion_id IS NULL FROM inquiry").query(Boolean.class).single())
                .isTrue();

        jdbc.sql("UPDATE service_translation SET title = 'Renamed service' WHERE service_template_id = :id")
                .param("id", selected).update();
        clearInvocations(showcase, catalog, pricing, turnstile);
        mvc.perform(serviceRequest(key, selected, lang)).andExpect(redirectedUrl(confirmation));
        withdrawService(selected);
        String otherLanguage = language == TourLanguage.RU ? "en" : "ru";
        mvc.perform(serviceRequest(key, selected, otherLanguage))
                .andExpect(status().isSeeOther()).andExpect(redirectedUrl(confirmation));
        mvc.perform(serviceRequest(key, null, lang)).andExpect(status().isConflict());
        mvc.perform(serviceRequest(key, other, lang)).andExpect(status().isConflict());
        mvc.perform(serviceRequest(key, selected, lang).param("optionKeys", "changed"))
                .andExpect(status().isConflict());

        assertThat(renderSnapshot(stored.inquiryId, provision("service-agent-" + kind, "agent")))
                .contains(title + " (" + language + ")")
                .doesNotContain(title + " (#")
                .doesNotContain("Renamed service", "Estimated package price", "Questionnaire profile");
        assertThat(entityManager.find(SnapshotRow.class, stored.inquiryId).payload).isEqualTo(stored.payload);
        assertThat(count("inquiry")).isOne();
        assertThat(count("lead_notification")).isOne();
        verifyNoInteractions(showcase, catalog, pricing, turnstile);
    }

    @Test
    void shouldRejectUnavailableServiceBeforeTurnstileAndPreserveTheReservationKey() throws Exception {
        long selected = publishService("withdrawal", TourLanguage.EN, "Service to withdraw");
        String page = mvc.perform(get("/callback").param("serviceId", servicePublicId(selected).toString())
                        .param("lang", "en"))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        var keyField = Pattern.compile("name=\"submissionKey\" value=\"([^\"]+)\"").matcher(page);
        assertThat(keyField.find()).isTrue();
        String key = keyField.group(1);
        mvc.perform(serviceRequest(key, selected, "ru")).andExpect(status().isBadRequest())
                .andExpect(content().string(containsString("Эта услуга недоступна")))
                .andExpect(content().string(containsString("/services?lang=ru")));
        withdrawService(selected);
        mvc.perform(serviceRequest(key, selected, "en")).andExpect(status().isBadRequest())
                .andExpect(content().string(containsString("This service is unavailable")))
                .andExpect(content().string(containsString(key)));
        assertThat(count("inquiry")).isZero();
        assertThat(count("lead_notification")).isZero();
        verifyNoInteractions(turnstile);
    }

    @Test
    void shouldRejectNumericServiceFormReferencesWithoutCreatingAnInquiry() throws Exception {
        long selected = publishService("numeric-service-reference", TourLanguage.EN, "Service");
        var request = serviceRequest(keys.issue(), null, "en").param("serviceId", Long.toString(selected));

        mvc.perform(request).andExpect(status().isBadRequest());

        assertThat(count("inquiry")).isZero();
        verifyNoInteractions(turnstile, showcase);
    }

    @Test
    void shouldConflictWhenAddingServiceToAnExistingDestinationInquiry() throws Exception {
        long selected = publishService("added", TourLanguage.EN, "Added service");
        String key = keys.issue();
        mvc.perform(serviceRequest(key, null, "en")).andExpect(status().isSeeOther());
        clearInvocations(turnstile, showcase);
        mvc.perform(serviceRequest(key, selected, "en")).andExpect(status().isConflict());
        verifyNoInteractions(turnstile, showcase);
        assertThat(count("inquiry")).isOne();
        assertThat(count("lead_notification")).isOne();
    }

    @Test
    void shouldConflictWhenOtherSubmittedFieldsChangeOnServiceReplay() throws Exception {
        long selected = publishService("compared-fields", TourLanguage.EN, "Selected service");
        String key = keys.issue();
        mvc.perform(serviceRequest(key, selected, "en")).andExpect(status().isSeeOther());
        clearInvocations(turnstile, showcase);
        for (var change : Map.of("destination", "country/1", "travelerName", "Another traveler",
                "partySize", "5", "preferredMonth", "2027-06", "email", "another@example.com").entrySet()) {
            mvc.perform(serviceRequest(key, selected, "en").with(request -> {
                request.setParameter(change.getKey(), change.getValue());
                return request;
            })).andExpect(status().isConflict());
        }
        mvc.perform(serviceRequest(key, selected, "en").with(request -> {
            request.removeParameter("preferredMonth");
            request.setParameter("startDate", "2027-05-01");
            request.setParameter("endDate", "2027-05-02");
            return request;
        })).andExpect(status().isConflict());
        mvc.perform(serviceRequest(key, selected, "en").with(request -> {
            request.setParameter("contactMethod", "PHONE");
            request.setParameter("phone", "+37499123456");
            return request;
        })).andExpect(status().isConflict());
        assertThat(count("inquiry")).isOne();
        assertThat(count("lead_notification")).isOne();
        verifyNoInteractions(showcase, turnstile);
    }

    @Test
    void shouldRejectMixedAndAssistedServiceSelectionsBeforeLookup() throws Exception {
        long selected = publishService("mixed", TourLanguage.EN, "Service");
        mvc.perform(serviceRequest(keys.issue(), selected, "en").param("tourTemplateId", "1"))
                .andExpect(status().isBadRequest());
        mvc.perform(serviceRequest(keys.issue(UUID.randomUUID(), null), selected, "en"))
                .andExpect(status().isBadRequest());
        mvc.perform(serviceRequest(keys.issue(UUID.randomUUID(), UUID.randomUUID()), selected, "en")
                        .param("tourTemplateId", "1"))
                .andExpect(status().isBadRequest());
        verifyNoInteractions(turnstile, showcase);
        assertThat(count("inquiry")).isZero();
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void shouldResolveConcurrentServiceSubmissions(boolean identical) throws Exception {
        long first = publishService("first", TourLanguage.EN, "First service");
        long second = identical ? first : publishService("second", TourLanguage.EN, "Second service");
        String key = keys.issue();
        var start = new CyclicBarrier(2);
        try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
            var responses = new ArrayList<Future<MockHttpServletResponse>>();
            for (long selected : List.of(first, second)) {
                responses.add(executor.submit(() -> {
                    start.await(10, TimeUnit.SECONDS);
                    return mvc.perform(serviceRequest(key, selected, "en")).andReturn().getResponse();
                }));
            }
            var left = responses.getFirst().get(10, TimeUnit.SECONDS);
            var right = responses.getLast().get(10, TimeUnit.SECONDS);
            if (identical) {
                assertThat(List.of(left.getStatus(), right.getStatus())).containsExactly(303, 303);
                assertThat(right.getRedirectedUrl()).isEqualTo(left.getRedirectedUrl());
            } else {
                assertThat(List.of(left.getStatus(), right.getStatus())).containsExactlyInAnyOrder(303, 409);
            }
            var row = entityManager.createQuery("select s from SnapshotRow s", SnapshotRow.class).getSingleResult();
            assertThat(service.detail(row.inquiryId).orElseThrow().snapshot().service().serviceId())
                    .isEqualTo(left.getStatus() == 303 ? first : second);
        }
        assertThat(count("inquiry")).isOne();
        assertThat(count("lead_notification")).isOne();
        verify(showcase).detail(any(UUID.class), eq(Locale.ENGLISH));
        verify(turnstile).verify("challenge");
    }

    @Test
    void shouldRollBackFailedChallengeAndApplyRetentionToServiceInquiry() throws Exception {
        long selected = publishService("retention", TourLanguage.EN, "Retained service");
        String key = keys.issue();
        when(turnstile.verify("challenge")).thenReturn(false);
        String failedChallenge = mvc.perform(serviceRequest(key, selected, "en"))
                .andExpect(status().isForbidden()).andExpect(view().name("inquiry-form"))
                .andExpect(content().string(containsString("aria-describedby=\"challenge-error\"")))
                .andExpect(content().string(containsString("Complete the verification and try again.")))
                .andExpect(content().string(containsString("Retained service")))
                .andReturn().getResponse().getContentAsString();
        assertThat(formValue(failedChallenge, "submissionKey")).isEqualTo(key);
        assertThat(formValue(failedChallenge, "preferredMonth")).isEqualTo("2027-05");
        assertThat(count("inquiry")).isZero();
        assertThat(count("lead_notification")).isZero();

        when(turnstile.verify("challenge")).thenReturn(true);
        mvc.perform(serviceRequest(key, selected, "en")).andExpect(status().isSeeOther());
        long inquiryId = entityManager.createQuery("select s from SnapshotRow s", SnapshotRow.class)
                .getSingleResult().inquiryId;
        advanceTo(inquiryId, provision("service-retention-agent", "agent"), DECLINED);
        Instant expiresAt = NOW.plus(Duration.ofDays(90));
        fixClockAt(expiresAt.minus(1, ChronoUnit.MICROS));
        assertThat(retention.deleteExpired()).isZero();
        assertDependentsPresent(inquiryId, true);
        fixClockAt(expiresAt);
        assertThat(retention.deleteExpired()).isOne();
        assertDependentsPresent(inquiryId, false);
        assertThat(count("inquiry")).isZero();
        assertThat(jdbc.sql("SELECT id FROM service_template WHERE id = :id")
                .param("id", selected).query(Long.class).single()).isEqualTo(selected);
    }

    private long publishService(String kind, TourLanguage language, String title) {
        long id = jdbc.sql("INSERT INTO service_template (public_id, service_key, display_order) VALUES (gen_random_uuid(), :key, 0) RETURNING id")
                .param("key", kind + UUID.randomUUID()).query(Long.class).single();
        jdbc.sql("""
                INSERT INTO service_translation
                    (service_template_id, language, status, title, summary, description, call_to_action)
                VALUES (:id, :language, 'PUBLISHED', :title, 'Summary', 'Description', 'Request')
                """).param("id", id).param("language", language.name()).param("title", title).update();
        return id;
    }

    private void withdrawService(long id) {
        jdbc.sql("UPDATE service_translation SET status = 'WITHDRAWN' WHERE service_template_id = :id")
                .param("id", id).update();
    }

    private UUID servicePublicId(long id) {
        return jdbc.sql("SELECT public_id FROM service_template WHERE id = :id")
                .param("id", id).query(UUID.class).single();
    }

    private MockHttpServletRequestBuilder serviceRequest(String key, Long selected, String language) {
        return serviceRequest(key, selected, language, "discuss");
    }

    private MockHttpServletRequestBuilder serviceRequest(String key, Long selected, String language, String destination) {
        UUID publicId = selected == null ? null : servicePublicId(selected);
        return serviceRequestByPublicId(key, publicId, language, destination);
    }

    private MockHttpServletRequestBuilder serviceRequestByPublicId(String key, UUID publicId, String language) {
        return serviceRequestByPublicId(key, publicId, language, "discuss");
    }

    private MockHttpServletRequestBuilder serviceRequestByPublicId(String key, UUID publicId, String language,
                                                                   String destination) {
        var request = post("/callback").with(csrf()).param("submissionKey", key)
                .param("destination", destination).param("travelerName", "Traveler").param("partySize", "4")
                .param("preferredMonth", "2027-05").param("contactMethod", "EMAIL")
                .param("email", "a@example.com").param("consent", "true").param("cf-turnstile-response", "challenge");
        if (publicId != null) {
            request.param("serviceId", publicId.toString());
        }
        if (language != null) {
            request.cookie(new Cookie("language", "hy")).param("lang", language);
        }
        return request;
    }

    @Test
    void shouldRoundTripAndRenderTheFrozenAssistedInquiryAfterEditorialChanges() throws Exception {
        String agent = provision("assisted-snapshot-agent", "AGENT");
        var rate = publishedPackage();
        long tourId = rate.template().id();
        updatePrice(rate.id(), 100000);
        var originalOption = new TourOption.Values(TourOption.Kind.EXTRA, null,
                "Էքսկուրսիա", "Lake excursion", "Экскурсия", 7002);
        long optionId = options.create(tourId, "lake-excursion", originalOption);
        UUID optionPublicId = options.list(tourId).stream().filter(option -> option.id() == optionId)
                .findFirst().orElseThrow().publicId();
        var weightKey = new QuestionnaireTagKey(TagCategory.INTEREST, "snapshot-lakes");
        new TransactionTemplate(transactions).executeWithoutResult(tx -> {
            entityManager.persist(new Tag(weightKey.key()));
            entityManager.persist(new QuestionnaireScoringWeight(weightKey, BigDecimal.valueOf(3)));
        });
        var tour = new CatalogService.PublishedTour(tourId, TourLanguage.EN, "Spring hike");
        var base = new Estimate(Kind.PRICE, 100000L, rate.id(), Basis.MONTH);
        var profile = new Profile(List.of(
                new Answer("interests", "What would you like to see?",
                        List.of(new AnswerSelection("lakes", "Alpine lakes")))),
                null, null, "2027-05", List.of(new ProfileWeight(TagCategory.INTEREST, weightKey.key(), BigInteger.valueOf(3))));
        var snapshot = new InquirySnapshot("Armenia", "country/" + packageCountry().id(), packageCountry().publicId(),
                4, null, null, "2027-05", tour, base, profile,
                List.of(
                        new RankedResult(tourId + 1, TourLanguage.EN, "Hilltop ruins",
                                List.of(new Reason(TagCategory.INTEREST, "history", "Historic sites")),
                                new Estimate(Kind.REQUEST_QUOTE, null, null, Basis.MONTH)),
                        new RankedResult(tourId, TourLanguage.EN, tour.title(),
                                List.of(new Reason(TagCategory.INTEREST, weightKey.key(), "Lakeside trails")), base)),
                "Day 1: Lake excursion\nDay 2: Village walk",
                List.of(
                        new Choice("village-walk", TourOption.Kind.SUBSTITUTION, "forest-trail", "Village walk", -15000),
                        new Choice("lake-excursion", TourOption.Kind.EXTRA, null, "Lake excursion", 7002)),
                new AdjustedEstimate(Kind.PRICE, 92002L, 23001L), null);
        long id = storeSnapshot(snapshot);
        var stored = storedSnapshots().getFirst();
        assertThat(stored.version()).isEqualTo(5);
        assertThat(json.readTree(stored.payload()).has("schemaVersion")).isFalse();
        assertThat(service.detail(id).orElseThrow().snapshot()).isEqualTo(snapshot);
        String originalPage = renderSnapshot(id, agent);
        assertThat(originalPage).contains("What would you like to see?", "Alpine lakes", "Interest / snapshot-lakes — 3",
                "Historic sites", "Lakeside trails", "100,000 AMD", "Request a quote", "Day 1: Lake excursion",
                "Day 2: Village walk", "forest-trail", "-15,000 AMD", "+7,002 AMD",
                "Estimated total for the party", "92,002 AMD", "Estimated price per person", "23,001 AMD");
        assertThat(originalPage.indexOf("Hilltop ruins")).isBetween(0, originalPage.indexOf("Lakeside trails"));
        assertThat(originalPage.indexOf("-15,000 AMD")).isLessThan(originalPage.indexOf("+7,002 AMD"));

        new TransactionTemplate(transactions).executeWithoutResult(tx -> {
            entityManager.createQuery("update TourLanguageEdition set title = :title where template.id = :id")
                    .setParameter("title", "Revised spring hike").setParameter("id", tourId).executeUpdate();
            entityManager.createQuery("update QuestionnaireScoringWeight set weight = :weight where tagKey = :key")
                    .setParameter("weight", BigDecimal.valueOf(9)).setParameter("key", weightKey).executeUpdate();
        });
        updatePrice(rate.id(), 175000);
        options.update(tourId, optionPublicId, originalOption, new TourOption.Values(TourOption.Kind.EXTRA, null,
                "Էքսկուրսիա", "Revised excursion", "Экскурсия", 9000));

        assertThat(storedSnapshots()).containsExactly(stored);
        assertThat(service.detail(id).orElseThrow().snapshot()).isEqualTo(snapshot);
        assertThat(renderSnapshot(id, agent))
                .containsSubsequence("Hilltop ruins", "Historic sites", "Spring hike", "Lakeside trails",
                        "100,000 AMD", "Day 1: Lake excursion", "-15,000 AMD", "+7,002 AMD", "92,002 AMD", "23,001 AMD")
                .contains("Interest / snapshot-lakes — 3")
                .doesNotContain("Revised spring hike", "Revised excursion", "175,000 AMD", "+9,000 AMD");
    }

    @Test
    void shouldRenderAZeroMatchReferralAndAnUnpricedAssistedInquiry() throws Exception {
        String agent = provision("unpriced-snapshot-agent", "AGENT");
        var profile = new Profile(List.of(new Answer("pace", "What pace do you prefer?",
                List.of(new AnswerSelection("relaxed", "Relaxed")))), "2027-06-01", "2027-06-08", null, List.of());
        var referral = new InquirySnapshot("Armenia", "country/999", null, 2, "2027-06-01", "2027-06-08", null,
                null, null, profile, List.of(), null, null, null, null);
        long referralId = storeSnapshot(referral);
        assertThat(storedSnapshots().getFirst().version()).isEqualTo(5);
        var referralJson = json.readTree(storedSnapshots().getFirst().payload());
        for (String omitted : List.of("tour", "estimate", "itinerary", "choices", "adjustedEstimate")) {
            assertThat(referralJson.has(omitted)).as(omitted).isFalse();
        }
        assertThat(service.detail(referralId).orElseThrow().snapshot()).isEqualTo(referral);
        assertThat(renderSnapshot(referralId, agent)).contains("Relaxed", "2027-06-08", "No tours matched the submitted preferences.")
                .doesNotContain("Estimated package price", "Adjusted estimate");

        var rate = publishedPackage();
        long tourId = rate.template().id();
        var tour = new CatalogService.PublishedTour(tourId, TourLanguage.EN, "Spring hike");
        var quote = new Estimate(Kind.REQUEST_QUOTE, null, null, Basis.DATE);
        var unpriced = new InquirySnapshot("Armenia", "country/999", null, 2, "2027-06-01", "2027-06-08", null,
                tour, quote, profile, List.of(new RankedResult(tourId, TourLanguage.EN, tour.title(), List.of(), quote)),
                "Lake excursion", List.of(new Choice("lake", TourOption.Kind.EXTRA, null, "Lake excursion", 7002)),
                new AdjustedEstimate(Kind.REQUEST_QUOTE, null, null), null);
        long unpricedId = storeSnapshot(unpriced);
        var unpricedJson = json.readTree(storedSnapshots().getLast().payload());
        assertThat(unpricedJson.get("estimate")).isEqualTo(json.readTree("""
                {"kind":"REQUEST_QUOTE","basis":"DATE"}
                """));
        assertThat(unpricedJson.get("adjustedEstimate")).isEqualTo(json.readTree("""
                {"kind":"REQUEST_QUOTE"}
                """));
        assertThat(service.detail(unpricedId).orElseThrow().snapshot()).isEqualTo(unpriced);
        assertThat(renderSnapshot(unpricedId, agent)).contains("Spring hike", "Lake excursion", "+7,002 AMD",
                        "Adjusted estimate", "Manual quote required")
                .doesNotContain("Estimated total for the party", "Estimated price per person");
    }

    @Test
    void shouldFreezeTheDisplayedShortlistAndServerCalculatedItineraryAfterEditorialChanges() throws Exception {
        fixture.loadIfEmpty();
        long tour = heritageTour();
        var lake = new TourOption.Values(TourOption.Kind.EXTRA, null, "Լիճ", "Lake excursion", "Озеро", 7002);
        long lakeId = options.create(tour, "lake", lake);
        UUID lakePublicId = options.list(tour).stream().filter(option -> option.id() == lakeId)
                .findFirst().orElseThrow().publicId();
        options.create(tour, "picnic", new TourOption.Values(TourOption.Kind.EXTRA, null,
                "Պիկնիկ", "Picnic lunch", "Пикник", 5000));
        options.create(tour, "village", new TourOption.Values(TourOption.Kind.SUBSTITUTION, "forest-trail",
                "Գյուղ", "Village walk", "Деревня", -15000));
        options.create(tour, "overflow", new TourOption.Values(TourOption.Kind.EXTRA, null,
                "Լիճ", "Lake excursion", "Озеро", Long.MAX_VALUE));
        options.create(tour, "museum", new TourOption.Values(TourOption.Kind.SUBSTITUTION, "forest-trail",
                "Թանգարան", "Museum visit", "Музей", -2000));
        options.create(publishedPackage().template().id(), "foreign-option", lake);
        var session = displayResults("cultural-heritage", "2027-05");
        mvc.perform(assistedRequest(assistedKey(session, tour), tour, "2027-05").session(session)
                        .param("optionKeys", "overflow"))
                .andExpect(status().isBadRequest())
                .andExpect(content().string(containsString("Choose valid options for this itinerary.")));
        mvc.perform(selectResultOptions(session, tour, "village", "lake").header("HX-Request", "true"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Day 1: Village walk")))
                .andExpect(content().string(containsString("Add Lake excursion")))
                .andExpect(content().string(containsString("Estimated total for the whole party: 92,002 AMD")))
                .andExpect(content().string(containsString("Estimated price per person: 23,001 AMD")));
        mvc.perform(selectResultOptions(session, tour, "", "lake"))
                .andExpect(status().isOk())
                .andExpect(content().string(not(containsString("Day 1: Village walk"))))
                .andExpect(content().string(containsString("Add Lake excursion")))
                .andExpect(content().string(containsString("Estimated total for the whole party: 107,002 AMD")))
                .andExpect(content().string(containsString("Estimated price per person: 26,751 AMD")));
        mvc.perform(selectResultOptions(session, tour, "village", "lake"))
                .andExpect(content().string(containsString("Day 1: Village walk")));
        mvc.perform(selectResultOptions(session, tour, "museum", "lake", "picnic"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Add Picnic lunch")))
                .andExpect(content().string(containsString("Estimated total for the whole party: 110,002 AMD")))
                .andExpect(content().string(containsString("Estimated price per person: 27,501 AMD")));

        var displayed = QuestionnaireSession.displayedResult(session);
        var rankedIds = displayed.shortlist().tours().stream().map(result -> result.templateId()).toList();
        var selected = assistedForm(session, tour);
        assertThat(selected.partySize()).isEqualTo("4");
        assertThat(selected.optionKeys()).containsExactlyInAnyOrder("museum", "lake", "picnic");
        String key = selected.submissionKey();

        mvc.perform(assistedRequest(key, tour, "2027-05").session(session).param("optionKeys", "foreign-option"))
                .andExpect(status().isBadRequest());
        assertThat(entityManager.createQuery("select count(i) from Inquiry i", Long.class).getSingleResult()).isZero();
        verifyNoInteractions(turnstile);

        var changedReview = mvc.perform(assistedRequest(key, tour, "2027-05").session(session)
                        .param("optionKeys", "village", "lake"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Day 1: Village walk")))
                .andExpect(content().string(containsString("92,002 AMD")))
                .andExpect(content().string(containsString("23,001 AMD")))
                .andExpect(content().string(not(containsString("Quote requested"))))
                .andReturn().getModelAndView();
        String changedToken = (String) changedReview.getModel().get("itineraryReview");

        var finalReview = mvc.perform(assistedRequest(key, tour, "2027-05").session(session)
                        .param("itineraryReview", changedToken)
                        .param("optionKeys", selected.optionKeys().toArray(String[]::new)))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("110,002 AMD")))
                .andExpect(content().string(containsString("Review the itinerary and estimate before sending your request.")))
                .andExpect(content().string(containsString("27,501 AMD")))
                .andReturn().getModelAndView();
        String reviewToken = (String) finalReview.getModel().get("itineraryReview");
        assertThat(reviewToken).isNotBlank().isNotEqualTo(changedToken);
        verifyNoInteractions(turnstile);
        assertThat(entityManager.createQuery("select count(n) from LeadNotification n", Long.class).getSingleResult()).isZero();

        String location;
        try {
            new TransactionTemplate(transactions).executeWithoutResult(tx -> {
                entityManager.createQuery("""
                        update TourLanguageEdition set title = 'New title', itinerary = 'New itinerary' where template.id = :id
                        """).setParameter("id", tour).executeUpdate();
                entityManager.createQuery("update SeasonalRate set amountAmd = 175000 where template.id = :id")
                        .setParameter("id", tour).executeUpdate();
                entityManager.createQuery("update QuestionnaireScoringWeight set weight = 9 where tagKey = :key")
                        .setParameter("key", new QuestionnaireTagKey(TagCategory.INTEREST, "cultural-heritage")).executeUpdate();
            });
            options.update(tour, lakePublicId, lake, new TourOption.Values(TourOption.Kind.EXTRA, null,
                    "Լիճ", "New excursion", "Озеро", 9000));
            clearInvocations(catalog, pricing);

            location = mvc.perform(assistedRequest(key, tour, "2027-05").session(session)
                            .param("optionKeys", "museum", "lake", "picnic").param("itineraryReview", reviewToken)
                            .param("partyTotalAmd", "1").param("perPersonAmd", "1").param("deltaAmd", "1"))
                    .andExpect(status().isSeeOther()).andReturn().getResponse().getRedirectedUrl();
        } finally {
            new TransactionTemplate(transactions).executeWithoutResult(tx ->
                    entityManager.createQuery("update QuestionnaireScoringWeight set weight = 1 where tagKey = :key")
                            .setParameter("key", new QuestionnaireTagKey(TagCategory.INTEREST, "cultural-heritage"))
                            .executeUpdate());
        }
        mvc.perform(get(location)).andExpect(status().isOk());
        mvc.perform(assistedRequest(key, tour, "2027-05").param("optionKeys", "picnic", "lake", "museum"))
                .andExpect(status().isSeeOther()).andExpect(redirectedUrl(location));
        mvc.perform(assistedRequest(key, tour, "2027-05").param("optionKeys", "lake"))
                .andExpect(status().isConflict());
        mvc.perform(assistedRequest(key, tour, "2027-05").param("optionKeys", "village", "lake", "picnic"))
                .andExpect(status().isConflict());

        var row = storedSnapshots().getFirst();
        var snapshot = service.detail(row.inquiryId()).orElseThrow().snapshot();
        assertThat(snapshot.tour().title()).isEqualTo("Heritage route");
        assertThat(snapshot.tour().publicId()).isEqualTo(UUID.fromString(tourPublicId(tour)));
        assertThat(snapshot.rankedResults()).extracting(RankedResult::templateId).containsExactlyElementsOf(rankedIds);
        assertThat(snapshot.rankedResults().stream().filter(result -> result.templateId() == tour)
                .findFirst().orElseThrow().reasons())
                .contains(new Reason(TagCategory.INTEREST, "cultural-heritage", "Cultural heritage"));
        assertThat(snapshot.profile().weights())
                .contains(new ProfileWeight(TagCategory.INTEREST, "cultural-heritage", BigInteger.ONE));
        assertThat(snapshot.profile().answers().getFirst().selections())
                .containsExactly(new AnswerSelection("cultural-heritage", "Cultural heritage"));
        assertThat(snapshot.estimate().amd()).isEqualTo(100000L);
        assertThat(snapshot.itinerary()).isEqualTo("Day 1: Museum visit\nAdd Lake excursion\nAdd Picnic lunch");
        assertThat(snapshot.choices()).extracting(Choice::key).containsExactly("museum", "lake", "picnic");
        assertThat(snapshot.choices().get(1)).isEqualTo(new Choice("lake", TourOption.Kind.EXTRA, null,
                "Lake excursion", 7002));
        assertThat(snapshot.adjustedEstimate()).isEqualTo(new AdjustedEstimate(Kind.PRICE, 110002L, 27501L));
        assertThat(attributedCompletion()).isEqualTo(displayed.completionId()).isNotEqualTo(keys.read(key).submissionUuid());
        assertThat(entityManager.createQuery("select count(i) from Inquiry i", Long.class).getSingleResult()).isOne();
        assertThat(entityManager.createQuery("select count(n) from LeadNotification n", Long.class).getSingleResult()).isOne();
        verify(turnstile).verify("challenge");
        verify(catalog, times(1)).resolveDestination(packageDestination(), tour, Locale.ENGLISH);
        verifyNoMoreInteractions(catalog);
        verifyNoInteractions(pricing);
        assertThat(renderSnapshot(row.inquiryId(), provision("assisted-agent", "AGENT")))
                .contains("Heritage route", "Day 1: Museum visit", "Lake excursion", "110,002 AMD", "27,501 AMD")
                .doesNotContain("Village walk", "Forest trail", "New title", "New itinerary", "New excursion", "175,000 AMD");
    }

    @Test
    void shouldSubmitAnUnpricedItineraryAndResolveConcurrentIdenticalAndChangedRetries() throws Exception {
        fixture.loadIfEmpty();
        long tour = heritageTour();
        options.create(tour, "lake", new TourOption.Values(TourOption.Kind.EXTRA, null,
                "Լիճ", "Lake excursion", "Озеро", 7002));
        var session = displayResults("cultural-heritage", "");
        mvc.perform(selectResultOptions(session, tour, "lake"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Request a quote")))
                .andExpect(content().string(containsString("Add Lake excursion")))
                .andExpect(content().string(not(containsString("Estimated price per person"))));
        var selected = assistedForm(session, tour);
        assertThat(selected.optionKeys()).containsExactly("lake");
        String key = selected.submissionKey();
        var preview = mvc.perform(assistedRequest(key, tour, "2027-06").session(session).param("optionKeys", "lake"))
                .andExpect(status().isOk()).andExpect(content().string(containsString("Request a quote")))
                .andReturn().getModelAndView();
        String reviewToken = (String) preview.getModel().get("itineraryReview");

        var verifying = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        when(turnstile.verify("challenge")).thenAnswer(call -> {
            verifying.countDown();
            return release.await(15, TimeUnit.SECONDS);
        });
        try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
            Callable<String> confirm = () -> mvc.perform(assistedRequest(key, tour, "2027-06").session(session)
                            .param("optionKeys", "lake").param("itineraryReview", reviewToken))
                    .andExpect(status().isSeeOther()).andReturn().getResponse().getRedirectedUrl();
            var first = executor.submit(confirm);
            try {
                assertThat(verifying.await(5, TimeUnit.SECONDS)).isTrue();
                var identical = executor.submit(confirm);
                var changed = executor.submit(() -> mvc.perform(assistedRequest(key, tour, "2027-06"))
                        .andExpect(status().isConflict()).andReturn());
                assertThat(awaitDatabaseLockWaiters(2)).isEqualTo(2);
                release.countDown();
                assertThat(identical.get(10, TimeUnit.SECONDS)).isEqualTo(first.get(10, TimeUnit.SECONDS));
                changed.get(10, TimeUnit.SECONDS);
            } finally {
                release.countDown();
            }
        }
        var row = storedSnapshots().getFirst();
        var snapshot = service.detail(row.inquiryId()).orElseThrow().snapshot();
        assertThat(snapshot.estimate()).isEqualTo(new Estimate(Kind.REQUEST_QUOTE, null, null, Basis.MONTH));
        assertThat(snapshot.adjustedEstimate()).isEqualTo(new AdjustedEstimate(Kind.REQUEST_QUOTE, null, null));
        assertThat(snapshot.rankedResults()).isNotEmpty().allSatisfy(result ->
                assertThat(result.estimate()).isEqualTo(new Estimate(Kind.REQUEST_QUOTE, null, null, null)));
        assertThat(snapshot.choices()).extracting(Choice::key).containsExactly("lake");
        assertThat(entityManager.createQuery("select count(i) from Inquiry i", Long.class).getSingleResult()).isOne();
        assertThat(entityManager.createQuery("select count(n) from LeadNotification n", Long.class).getSingleResult()).isOne();
        assertThat(attributedCompletion()).isEqualTo(QuestionnaireSession.displayedResult(session).completionId());
        verify(turnstile).verify("challenge");
        assertThat(renderSnapshot(row.inquiryId(), provision("quote-agent", "AGENT")))
                .contains("Heritage route", "Forest trail", "Lake excursion", "Adjusted estimate", "Manual quote required")
                .doesNotContain("Estimated total for the party", "Estimated price per person");
    }

    @Test
    void shouldFreezeTheUncoveredQuestionnaireMonthThroughSubmission() throws Exception {
        fixture.loadIfEmpty();
        long tour = mayTour("natural-landscapes");
        var session = displayResults("natural-landscapes", "2027-06");
        var page = mvc.perform(selectResultOptions(session, tour)).andExpect(status().isOk())
                .andExpect(content().string(containsString("Request a quote"))).andReturn();
        var link = Pattern.compile("href=\"(/callback\\?[^\"]*tourPublicId="
                        + Pattern.quote(tourPublicId(tour)) + "(?:&amp;[^\"]*)?)\"")
                .matcher(page.getResponse().getContentAsString());
        assertThat(link.find()).isTrue();
        var callback = mvc.perform(get(link.group(1).replace("&amp;", "&")).session(session)
                        .cookie(new Cookie("language", "en")))
                .andExpect(status().isOk()).andExpect(content().string(containsString("Request a quote")))
                .andReturn().getModelAndView();
        String key = ((InquiryForm) callback.getModel().get("inquiryForm")).submissionKey();
        var review = mvc.perform(assistedRequest(key, tour, "2027-06").session(session))
                .andExpect(status().isOk()).andReturn().getModelAndView();
        mvc.perform(assistedRequest(key, tour, "2027-06").session(session)
                        .param("itineraryReview", (String) review.getModel().get("itineraryReview")))
                .andExpect(status().isSeeOther());
        var snapshot = service.detail(storedSnapshots().getFirst().inquiryId()).orElseThrow().snapshot();
        var quote = new Estimate(Kind.REQUEST_QUOTE, null, null, Basis.MONTH);
        assertThat(snapshot.profile().preferredMonth()).isEqualTo("2027-06");
        assertThat(snapshot.estimate()).isEqualTo(quote);
        assertThat(snapshot.rankedResults()).isNotEmpty().allSatisfy(result -> assertThat(result.estimate()).isEqualTo(quote));
    }

    @Test
    void shouldAttributeAZeroMatchReferralAndKeepItsEmptyShortlist() throws Exception {
        fixture.loadIfEmpty();
        var session = displayResults("local-cuisine", "2027-05");
        var displayed = QuestionnaireSession.displayedResult(session);
        assertThat(displayed.shortlist().tours()).isEmpty();
        mvc.perform(get("/callback").param("questionnaire", "true")).andExpect(redirectedUrl("/questionnaire"));
        String key = assistedKey(session, null);
        mvc.perform(assistedRequest(key, null, "2027-05").session(session).param("optionKeys", "lake"))
                .andExpect(status().isBadRequest());
        verifyNoInteractions(turnstile);
        String confirmation = mvc.perform(assistedRequest(key, null, "2027-05").session(session))
                .andExpect(status().isSeeOther()).andReturn().getResponse().getRedirectedUrl();
        mvc.perform(assistedRequest(key, null, "2027-05"))
                .andExpect(status().isSeeOther()).andExpect(redirectedUrl(confirmation));

        var row = storedSnapshots().getFirst();
        assertThat(row.version()).isEqualTo(5);
        var snapshot = service.detail(row.inquiryId()).orElseThrow().snapshot();
        assertThat(snapshot.profile().answers().getFirst().selections())
                .containsExactly(new AnswerSelection("local-cuisine", "Local cuisine"));
        assertThat(snapshot.rankedResults()).isEmpty();
        assertThat(snapshot.tour()).isNull();
        assertThat(snapshot.itinerary()).isNull();
        assertThat(snapshot.estimate()).isNull();
        assertThat(snapshot.adjustedEstimate()).isNull();
        assertThat(attributedCompletion()).isEqualTo(displayed.completionId());
        assertThat(entityManager.createQuery("select count(n) from LeadNotification n", Long.class).getSingleResult()).isOne();
    }

    @Test
    void shouldSignPublicTourUuidAndUseNoTourReferenceForZeroMatches() throws Exception {
        fixture.loadIfEmpty();
        long tour = heritageTour();
        var matchedSession = displayResults("cultural-heritage", "2027-05");
        var matchedResult = QuestionnaireSession.displayedResult(matchedSession);
        String publicId = tourPublicId(tour);
        String matchedPage = mvc.perform(get("/callback").session(matchedSession)
                        .cookie(new Cookie("language", "en")).param("questionnaire", "true")
                        .param("revision", matchedResult.shortlist().revision().toString())
                        .param("tourPublicId", publicId)
                        .param("selectionRevision", matchedResult.selection(tour).revision()))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        String matchedKey = formValue(matchedPage, "submissionKey");
        String[] matchedPayload = matchedKey.substring(0, matchedKey.lastIndexOf('~')).split("~", -1);

        assertThat(matchedPayload).hasSize(5);
        assertThat(matchedPayload[4]).isEqualTo(publicId);
        assertThat(matchedPage).contains("name=\"tourPublicId\" value=\"" + publicId + "\"")
                .doesNotContain("name=\"tourTemplateId\"");

        var zeroMatchSession = displayResults("local-cuisine", "2027-05");
        var zeroMatchResult = QuestionnaireSession.displayedResult(zeroMatchSession);
        String zeroMatchPage = mvc.perform(get("/callback").session(zeroMatchSession)
                        .cookie(new Cookie("language", "en")).param("questionnaire", "true")
                        .param("revision", zeroMatchResult.shortlist().revision().toString()))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        String zeroMatchKey = formValue(zeroMatchPage, "submissionKey");
        String[] zeroMatchPayload = zeroMatchKey.substring(0, zeroMatchKey.lastIndexOf('~')).split("~", -1);

        assertThat(zeroMatchPayload).hasSize(5);
        assertThat(zeroMatchPayload[4]).isEmpty();
        assertThat(zeroMatchPage).doesNotContain("name=\"tourTemplateId\"");
    }

    @Test
    void shouldCountAttributedInquiriesAndBookingsOnceInTheOriginalCompletionCohort() throws Exception {
        fixture.loadIfEmpty();
        Instant march = Instant.parse("2027-03-01T00:00:00Z");
        Instant april = Instant.parse("2027-04-01T00:00:00Z");
        Instant may = Instant.parse("2027-05-01T00:00:00Z");
        fixClockAt(march);
        long tour = heritageTour();
        var matched = displayResults("cultural-heritage", "2027-05");
        var zeroMatch = displayResults("local-cuisine", "2027-05");
        displayResults("cultural-heritage", "2027-05");
        assertThat(conversions.countCompletions(march, april))
                .isEqualTo(new InquiryConversionService.CohortCounts(3, 0, 0));

        fixClockAt(april);
        displayResults("cultural-heritage", "2027-05");
        for (int submission = 0; submission < 2; submission++) {
            String key = assistedKey(matched, tour);
            var preview = mvc.perform(assistedRequest(key, tour, "2027-05").session(matched))
                    .andExpect(status().isOk()).andReturn().getModelAndView();
            String reviewToken = (String) preview.getModel().get("itineraryReview");
            mvc.perform(assistedRequest(key, tour, "2027-05").session(matched).param("itineraryReview", reviewToken))
                    .andExpect(status().isSeeOther());
            assertThat(conversions.countCompletions(march, april))
                    .isEqualTo(new InquiryConversionService.CohortCounts(3, 1, 0));
        }
        var matchedInquiries = storedSnapshots();
        assertThat(matchedInquiries).hasSize(2);
        assertThat(entityManager.createQuery("select i.questionnaireCompletionId from Inquiry i", UUID.class)
                .getResultList()).containsExactly(
                QuestionnaireSession.displayedResult(matched).completionId(),
                QuestionnaireSession.displayedResult(matched).completionId());
        String referralKey = assistedKey(zeroMatch, null);
        mvc.perform(assistedRequest(referralKey, null, "2027-05").session(zeroMatch))
                .andExpect(status().isSeeOther());
        long directInquiry = submitInquiry();

        var marchCounts = conversions.countCompletions(march, april);
        assertThat(marchCounts).isEqualTo(new InquiryConversionService.CohortCounts(3, 2, 0));
        assertThat(marchCounts.conversionRate()).isEqualTo(2.0 / 3.0);
        assertThat(conversions.countCompletions(april, may))
                .isEqualTo(new InquiryConversionService.CohortCounts(1, 0, 0));

        fixClockAt(may);
        String agent = provision("conversion-agent", "AGENT");
        advanceTo(directInquiry, agent, BOOKED);
        assertThat(conversions.countCompletions(march, april)).isEqualTo(marchCounts);
        for (var inquiry : matchedInquiries) {
            advanceTo(inquiry.inquiryId(), agent, BOOKED);
            assertThat(conversions.countCompletions(march, april))
                    .isEqualTo(new InquiryConversionService.CohortCounts(3, 2, 1));
        }
        assertThat(conversions.countCompletions(april, may))
                .isEqualTo(new InquiryConversionService.CohortCounts(1, 0, 0));
        fixClockAt(may.plus(Duration.ofDays(90)));
        assertThat(retention.deleteExpired()).isEqualTo(3);
        assertThat(conversions.countCompletions(march, april))
                .isEqualTo(new InquiryConversionService.CohortCounts(3, 2, 1));
    }

    @Test
    void shouldRejectStaleAssistedInquiryAndPreserveAttributionAndReplayAfterDefinitionIsCleared() throws Exception {
        fixture.loadIfEmpty();
        jdbc.sql("CREATE TABLE _tmp_q AS TABLE questionnaire_question").update();
        jdbc.sql("CREATE TABLE _tmp_o AS TABLE questionnaire_option").update();
        jdbc.sql("CREATE TABLE _tmp_m AS TABLE questionnaire_profile_mapping").update();
        jdbc.sql("CREATE TABLE _tmp_d AS TABLE questionnaire_definition").update();
        Long tour = null;
        UUID committedCompletionId = null;
        UUID staleCompletionId = null;
        try {
            Instant start = NOW.minusSeconds(60);
            Instant end = NOW.plusSeconds(60);
            tour = mayTour("natural-landscapes");
            String editorLogin = provision("questionnaire-editor", "EDITOR");

            // Traveler 1 completes questionnaire and commits an assisted inquiry
            var committedSession = displayResults("natural-landscapes", "2027-05");
            committedCompletionId = QuestionnaireSession.displayedResult(committedSession).completionId();
            String committedKey = assistedKey(committedSession, tour);
            var preview = mvc.perform(assistedRequest(committedKey, tour, "2027-05").session(committedSession))
                    .andExpect(status().isOk()).andReturn().getModelAndView();
            String reviewToken = (String) preview.getModel().get("itineraryReview");
            String confirmationUrl = mvc.perform(assistedRequest(committedKey, tour, "2027-05")
                            .session(committedSession).param("itineraryReview", reviewToken))
                    .andExpect(status().isSeeOther()).andReturn().getResponse().getRedirectedUrl();

            // Traveler 2 completes questionnaire and opens callback before definition edits (uncommitted)
            var staleSession = displayResults("natural-landscapes", "2027-05");
            staleCompletionId = QuestionnaireSession.displayedResult(staleSession).completionId();
            UUID staleShortlistRev = QuestionnaireSession.displayedResult(staleSession).shortlist().revision();
            String staleSelectionRev = QuestionnaireSession.displayedResult(staleSession).selection(tour).revision();
            String staleKey = assistedKey(staleSession, tour);
            var stalePreview = mvc.perform(assistedRequest(staleKey, tour, "2027-05").session(staleSession))
                    .andExpect(status().isOk()).andReturn().getModelAndView();
            String staleReviewToken = (String) stalePreview.getModel().get("itineraryReview");
            reset(turnstile);
            when(turnstile.verify("challenge")).thenReturn(true);

            // Editor edits a question (definition stays available, bumps revision)
            UUID pacePublicId = jdbc.sql("SELECT public_id FROM questionnaire_question WHERE question_key = 'traveler-pace'")
                    .query(UUID.class).single();
            String pacePath = "/staff/editor/questionnaire/questions/" + pacePublicId;
            String paceRev = extractRevision(mvc.perform(get(pacePath).with(user(editorLogin))
                            .cookie(new Cookie("language", "en")))
                    .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
            mvc.perform(post(pacePath).with(user(editorLogin)).with(csrf()).cookie(new Cookie("language", "en"))
                            .param("key", "traveler-pace").param("category", "PACE")
                            .param("answerType", "SINGLE_CHOICE").param("order", "20")
                            .param("active", "true").param("required", "false")
                            .param("hy", "Թարմացված տեմպ").param("en", "Updated pace").param("ru", "Обновлённый темп")
                            .param("revision", paceRev))
                    .andExpect(redirectedUrl("/staff/editor/questionnaire"));

            // Stale session is rejected on GET and uncommitted POST before Turnstile
            mvc.perform(get("/callback").param("questionnaire", "true")
                            .param("tourPublicId", tourPublicId(tour))
                            .param("revision", staleShortlistRev.toString())
                            .param("selectionRevision", staleSelectionRev)
                            .session(staleSession).cookie(new Cookie("language", "en")))
                    .andExpect(status().isBadRequest())
                    .andExpect(content().string(containsString("The questionnaire was updated while you were answering.")));
            mvc.perform(assistedRequest(staleKey, tour, "2027-05").session(staleSession)
                            .param("itineraryReview", staleReviewToken))
                    .andExpect(status().isBadRequest())
                    .andExpect(content().string(containsString("The questionnaire was updated while you were answering.")));
            verifyNoInteractions(turnstile);

            // Editor deletes the whole questionnaire definition
            String deleteDefPath = "/staff/editor/questionnaire/delete";
            String defRev = extractRevision(mvc.perform(get(deleteDefPath).with(user(editorLogin))
                            .cookie(new Cookie("language", "en")))
                    .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
            mvc.perform(post(deleteDefPath).with(user(editorLogin)).with(csrf()).cookie(new Cookie("language", "en"))
                            .param("revision", defRev))
                    .andExpect(redirectedUrl("/staff/editor/questionnaire"));

            // Uncommitted assisted inquiry is rejected as unavailable (503) before Turnstile
            mvc.perform(get("/callback").param("questionnaire", "true")
                            .param("tourPublicId", tourPublicId(tour))
                            .param("revision", staleShortlistRev.toString())
                            .param("selectionRevision", staleSelectionRev)
                            .session(staleSession).cookie(new Cookie("language", "en")))
                    .andExpect(status().isServiceUnavailable())
                    .andExpect(content().string(containsString("The questionnaire is currently unavailable.")));
            mvc.perform(assistedRequest(staleKey, tour, "2027-05").session(staleSession)
                            .param("itineraryReview", staleReviewToken))
                    .andExpect(status().isServiceUnavailable())
                    .andExpect(content().string(containsString("The questionnaire is currently unavailable.")));
            verifyNoInteractions(turnstile);

            // Committed replay resolves FIRST even after the definition is cleared
            mvc.perform(assistedRequest(committedKey, tour, "2027-05")
                            .param("itineraryReview", reviewToken))
                    .andExpect(status().isSeeOther())
                    .andExpect(redirectedUrl(confirmationUrl));
            mvc.perform(assistedRequest(committedKey, null, "2027-05", packageDestination())
                            .param("tourPublicId", UUID.randomUUID().toString())
                            .param("itineraryReview", reviewToken))
                    .andExpect(status().isConflict());
            mvc.perform(assistedRequest(committedKey, tour, "2027-05").session(committedSession)
                            .param("itineraryReview", reviewToken).param("travelerName", "Different Name"))
                    .andExpect(status().isConflict());
            verifyNoInteractions(turnstile);

            // Preserved attribution, journeys, and cohort outcomes after definition deletion
            assertThat(attributedCompletion()).isEqualTo(committedCompletionId);
            assertThat(conversions.countCompletions(start, end))
                    .isEqualTo(new InquiryConversionService.CohortCounts(2, 1, 0));

            // Direct callback stays available while questionnaire is unavailable
            mvc.perform(get("/callback").cookie(new Cookie("language", "en")))
                    .andExpect(status().isOk());
            assertThat(submitInquiry()).isPositive();
        } finally {
            if (tour != null) {
                jdbc.sql("UPDATE tour_translation SET status = 'WITHDRAWN' WHERE tour_template_id = :id")
                        .param("id", tour).update();
            }
            if (committedCompletionId != null) {
                jdbc.sql("DELETE FROM inquiry WHERE questionnaire_completion_id = :id")
                        .param("id", committedCompletionId).update();
                jdbc.sql("DELETE FROM questionnaire_journey WHERE opaque_id = :id")
                        .param("id", committedCompletionId).update();
            }
            if (staleCompletionId != null) {
                jdbc.sql("DELETE FROM questionnaire_journey WHERE opaque_id = :id")
                        .param("id", staleCompletionId).update();
            }
            jdbc.sql("DELETE FROM questionnaire_question").update();
            jdbc.sql("INSERT INTO questionnaire_question OVERRIDING SYSTEM VALUE SELECT * FROM _tmp_q").update();
            jdbc.sql("INSERT INTO questionnaire_option OVERRIDING SYSTEM VALUE SELECT * FROM _tmp_o").update();
            jdbc.sql("INSERT INTO questionnaire_profile_mapping OVERRIDING SYSTEM VALUE SELECT * FROM _tmp_m").update();
            jdbc.sql("UPDATE questionnaire_definition d SET available = b.available, revision = b.revision FROM _tmp_d b WHERE d.id = b.id").update();
            jdbc.sql("DROP TABLE IF EXISTS _tmp_m, _tmp_o, _tmp_q, _tmp_d").update();
        }
    }

    private String extractRevision(String html) {
        var matcher = Pattern.compile("name=\"revision\"[^>]*value=\"([^\"]+)\"").matcher(html);
        assertThat(matcher.find()).isTrue();
        return matcher.group(1);
    }

    private UUID attributedCompletion() {
        return entityManager.createQuery("select i.questionnaireCompletionId from Inquiry i", UUID.class)
                .getSingleResult();
    }

    private long heritageTour() {
        return mayTour("cultural-heritage");
    }

    private long mayTour(String interest) {
        var country = packageCountry();
        return new TransactionTemplate(transactions).execute(tx -> {
            var tag = entityManager.createQuery("select t from Tag t where t.code = :interest", Tag.class)
                    .setParameter("interest", interest).getSingleResult();
            var tour = new TourTemplate(TourPace.RELAXED, Set.of(tag), Set.of());
            tour.assignCountries(Set.of(country));
            entityManager.persist(tour);
            entityManager.persist(new TourLanguageEdition(tour, TourLanguage.EN, LanguageEditionStatus.PUBLISHED,
                    "Heritage route", "Summary", "Travelers", "Picnic",
                    "<p>Day 1: <em>[[forest</em>-trail|Forest trail]]</p>"));
            entityManager.persist(new SeasonalRate(tour, LocalDate.of(2027, 5, 1), LocalDate.of(2027, 5, 31), 100000));
            return tour.id();
        });
    }

    private MockHttpSession displayResults(String interest, String month) throws Exception {
        var session = new MockHttpSession();
        var language = new Cookie("language", "en");
        mvc.perform(get("/questionnaire").session(session).cookie(language)).andExpect(status().is3xxRedirection());
        var questions = List.of("interests", "pace", "budget", "group", "region", "dates");
        for (int i = 0; i < questions.size(); i++) {
            var step = questions.get(i);
            var request = post("/questionnaire/steps/{number}", i + 1).session(session).cookie(language).with(csrf())
                    .param("questionKey", "traveler-" + step);
            switch (step) {
                case "interests" -> request.param("choices", interest);
                case "pace" -> request.param("skip", "true");
                case "group", "region" -> request.param("choices", "no-preference");
                case "dates" -> request.param("preferredMonth", month);
            }
            mvc.perform(request).andExpect(status().is3xxRedirection());
        }
        mvc.perform(get("/questionnaire/results").session(session).cookie(language))
                .andExpect(status().isOk()).andExpect(header().string("Cache-Control", "no-store"));
        return session;
    }

    private MockHttpServletRequestBuilder selectResultOptions(MockHttpSession session, long tour, String... optionKeys) {
        return post("/questionnaire/results").session(session).cookie(new Cookie("language", "en")).with(csrf())
                .param("revision", QuestionnaireSession.displayedResult(session).shortlist().revision().toString())
                .param("tourPublicId", tourPublicId(tour)).param("partySize", "4").param("optionKeys", optionKeys);
    }

    private String assistedKey(MockHttpSession session, Long tour) throws Exception {
        return assistedForm(session, tour).submissionKey();
    }

    private InquiryForm assistedForm(MockHttpSession session, Long tour) throws Exception {
        var request = get("/callback").session(session).cookie(new Cookie("language", "en")).param("questionnaire", "true");
        request.param("revision", QuestionnaireSession.displayedResult(session).shortlist().revision().toString());
        if (tour != null) {
            request.param("tourPublicId", tourPublicId(tour))
                    .param("selectionRevision", QuestionnaireSession.displayedResult(session).selection(tour).revision());
        }
        var page = mvc.perform(request).andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store")).andReturn().getModelAndView();
        return (InquiryForm) page.getModel().get("inquiryForm");
    }

    private MockHttpServletRequestBuilder assistedRequest(String key, Long tour, String month) {
        return assistedRequest(key, tour, month, tour == null ? "discuss" : packageDestination());
    }

    private MockHttpServletRequestBuilder assistedRequest(String key, Long tour, String month, String destination) {
        var request = post("/callback").with(csrf()).cookie(new Cookie("language", "en"))
                .param("submissionKey", key).param("destination", destination).param("travelerName", "Traveler")
                .param("partySize", "4").param("preferredMonth", month).param("contactMethod", "EMAIL")
                .param("email", "a@example.com").param("consent", "true").param("cf-turnstile-response", "challenge");
        return tour == null ? request : request.param("tourPublicId", tourPublicId(tour));
    }

    private long replaceStoredSnapshot(int version, String payload) {
        long id = submitInquiry();
        new TransactionTemplate(transactions).executeWithoutResult(tx -> entityManager.createQuery("""
                update Inquiry set schemaVersion = :version, snapshotJson = :payload where id = :id
                """).setParameter("version", version).setParameter("payload", payload).setParameter("id", id).executeUpdate());
        return id;
    }

    private long storeSnapshot(InquirySnapshot snapshot) {
        return new TransactionTemplate(transactions).execute(tx -> {
            var inquiry = new Inquiry(UUID.randomUUID(), "Traveler");
            entityManager.persist(inquiry);
            inquiry.completeSubmission(ContactMethod.EMAIL, "traveler@example.com", NOW, 1, snapshot, json);
            return inquiry.id();
        });
    }

    private String renderSnapshot(long id, String agent) throws Exception {
        return mvc.perform(get(agentDetailPath(id)).with(user(agent)).param("lang", "en"))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
    }

    @Test
    void shouldFreezeTitleAndRateFromTheSameCatalogRevision() throws Exception {
        var rate = publishedPackage();
        long tour = rate.template().id();
        doAnswer(call -> {
            // Commit an editorial revision between the submission's title and price reads.
            try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
                executor.submit(() -> new TransactionTemplate(transactions).executeWithoutResult(tx -> {
                    entityManager.createQuery("update TourLanguageEdition set title = :title where template.id = :id")
                            .setParameter("title", "New title").setParameter("id", tour).executeUpdate();
                    updatePrice(rate.id(), 90000);
                })).get(10, TimeUnit.SECONDS);
            }
            return call.callRealMethod();
        }).when(pricing).resolveForMonth(tour, YearMonth.of(2027, 5));
        mvc.perform(packageRequest(keys.issue(), tour, "en").param("preferredMonth", "2027-05"))
                .andExpect(status().isSeeOther());
        var row = entityManager.createQuery("select s from SnapshotRow s", SnapshotRow.class).getSingleResult();
        var snapshot = service.detail(row.inquiryId).orElseThrow().snapshot();
        assertThat(snapshot.tour().title()).isEqualTo("Spring hike");
        assertThat(snapshot.estimate().amd()).isEqualTo(150000L);
    }

    @Test
    void shouldReplayFrozenPackageAfterEditsWithdrawalAndLanguageChange() throws Exception {
        var rate = publishedPackage();
        long tour = rate.template().id();
        String key = keys.issue();
        String location = mvc.perform(packageRequest(key, tour, "en").param("preferredMonth", "2027-05"))
                .andExpect(status().isSeeOther()).andReturn().getResponse().getRedirectedUrl();
        var row = entityManager.createQuery("select s from SnapshotRow s", SnapshotRow.class).getSingleResult();
        String detail = agentDetailPath(row.inquiryId);
        String agent = provision("frozen-package-agent", "agent");
        var originalDetail = mvc.perform(get(detail).with(user(agent)).param("lang", "en"))
                .andExpect(content().string(containsString("Spring hike")))
                .andExpect(content().string(containsString("150,000 AMD")))
                .andReturn().getResponse().getContentAsString();
        updatePrice(rate.id(), 90000);
        new TransactionTemplate(transactions).executeWithoutResult(tx -> entityManager.createQuery("""
                        update TourLanguageEdition set status = :status, title = :title where template.id = :tour
                        """).setParameter("status", LanguageEditionStatus.WITHDRAWN)
                .setParameter("title", "New title").setParameter("tour", tour).executeUpdate());
        clearInvocations(catalog, pricing);
        mvc.perform(packageRequest(key, tour, "ru").param("preferredMonth", "2027-05"))
                .andExpect(status().isSeeOther()).andExpect(redirectedUrl(location));
        verify(catalog).tourId(rate.template().publicId());
        verifyNoMoreInteractions(catalog, pricing);
        mvc.perform(packageRequest(key, publishedPackage().template().id(), "en").param("preferredMonth", "2027-05"))
                .andExpect(status().isConflict());
        var currentDetail = mvc.perform(get(detail).with(user(agent)).param("lang", "en"))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        // CSRF tokens elsewhere on the page are intentionally different on each render.
        assertThat(currentDetail.split("<dl", 2)[1].split("</dl>", 2)[0])
                .isEqualTo(originalDetail.split("<dl", 2)[1].split("</dl>", 2)[0]);
        assertThat(entityManager.find(SnapshotRow.class, row.inquiryId).payload).isEqualTo(row.payload);
        mvc.perform(packageRequest(keys.issue(), tour, "en").param("preferredMonth", "2027-05"))
                .andExpect(status().isBadRequest()).andExpect(content().string(containsString("unavailable")));
        verify(turnstile).verify("challenge");
        assertThat(count("inquiry")).isOne();
        assertThat(count("lead_notification")).isOne();
    }

    @Test
    void shouldRejectPackageSubmissionWithoutAnAssignedCountry() throws Exception {
        long tour = destinationPackage(Set.of());
        mvc.perform(packageRequest(keys.issue(), tour, "en", "discuss").param("preferredMonth", "2027-05"))
                .andExpect(status().isBadRequest())
                .andExpect(content().string(containsString("unavailable")));
        assertThat(count("inquiry")).isZero();
        verifyNoInteractions(turnstile);
    }

    @Test
    void shouldRejectDraftTranslationEvenWhenAnotherLanguageIsPublished() throws Exception {
        var tour = publishedPackage().template();
        new TransactionTemplate(transactions).executeWithoutResult(tx -> entityManager.persist(
                new TourLanguageEdition(tour, TourLanguage.RU, LanguageEditionStatus.DRAFT, "Черновик",
                        "Summary", "Hikers", "Picnic", "Day 1: [[forest-trail|Forest trail]]")));
        mvc.perform(packageRequest(keys.issue(), tour.id(), "ru").param("preferredMonth", "2027-05"))
                .andExpect(status().isBadRequest())
                .andExpect(content().string(containsString("Этот тур недоступен")));
        assertThat(count("inquiry")).isZero();
        assertThat(count("lead_notification")).isZero();
        verifyNoInteractions(turnstile);
    }

    @Test
    void shouldConflictWhenConcurrentSubmissionsChooseDifferentTours() throws Exception {
        String key = keys.issue();
        long firstTour = publishedPackage().template().id();
        long secondTour = publishedPackage().template().id();
        var start = new CyclicBarrier(2);
        try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
            var responses = new ArrayList<Future<Integer>>();
            for (long tour : List.of(firstTour, secondTour)) {
                responses.add(executor.submit(() -> {
                    start.await(10, TimeUnit.SECONDS);
                    return mvc.perform(packageRequest(key, tour, "en").param("preferredMonth", "2027-05"))
                            .andReturn().getResponse().getStatus();
                }));
            }
            assertThat(List.of(responses.getFirst().get(10, TimeUnit.SECONDS),
                    responses.getLast().get(10, TimeUnit.SECONDS))).containsExactlyInAnyOrder(303, 409);
        }
        assertThat(count("inquiry")).isOne();
        assertThat(count("lead_notification")).isOne();
        verify(turnstile).verify("challenge");
    }

    private MockHttpServletRequestBuilder packageRequest(
            String key, long tour, String lang) {
        return packageRequest(key, tour, lang, packageDestination());
    }

    private MockHttpServletRequestBuilder packageRequest(
            String key, long tour, String lang, String destination) {
        return post("/callback").with(csrf()).param("submissionKey", key).cookie(new Cookie("language", lang))
                .param("tourPublicId", tourPublicId(tour)).param("destination", destination)
                .param("travelerName", "Traveler").param("partySize", "3").param("contactMethod", "EMAIL")
                .param("email", "a@example.com").param("consent", "true").param("cf-turnstile-response", "challenge");
    }

    private String tourPublicId(long tour) {
        return entityManager.find(TourTemplate.class, tour).publicId().toString();
    }

    private Country packageCountry() {
        if (packageCountry == null) {
            var region = saveRegion("test-region", "Տարածաշրջան", "Region", "Регион", 1);
            packageCountry = saveCountry(region, "test-country", "Հայաստան", "Armenia", "Армения", 1);
        }
        return packageCountry;
    }

    private String packageDestination() {
        return packageCountry().publicId().toString();
    }

    private SeasonalRate publishedPackage() {
        return publishedPackage(false);
    }

    private SeasonalRate publishedPackage(boolean featured) {
        var country = packageCountry();
        return new TransactionTemplate(transactions).execute(tx -> {
            var details = new TourEditorService.TemplateDetails(TourPace.RELAXED, Set.of(), featured);
            var tour = entityManager.find(TourTemplate.class, tourEditor.createTemplate(details));
            tour.assignCountries(Set.of(country));
            entityManager.persist(new TourLanguageEdition(tour, TourLanguage.EN, LanguageEditionStatus.PUBLISHED,
                    "Spring hike", "Summary", "Hikers", "Picnic", "Day 1: [[forest-trail|Forest trail]]"));
            var rate = new SeasonalRate(tour, LocalDate.of(2027, 5, 1), LocalDate.of(2027, 5, 31), 150000);
            entityManager.persist(rate);
            return rate;
        });
    }

    private void updatePrice(long rate, long amount) {
        new TransactionTemplate(transactions).executeWithoutResult(tx -> entityManager.createQuery("""
                update SeasonalRate set amountAmd = :amount where id = :id
                """).setParameter("id", rate).setParameter("amount", amount).executeUpdate());
    }

    @Test
    void shouldCommitOneInquiryAndPendingNotificationForConcurrentRetries() throws Exception {
        var form = form(keys.issue(), "discuss", ContactMethod.EMAIL, "a@example.com", true, false);
        var ready = new CountDownLatch(2);
        var start = new CountDownLatch(1);
        try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
            Callable<InquiryService.Confirmation> submit = () -> {
                ready.countDown();
                start.await();
                return submit(form, "challenge");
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
        submit(form(keys.issue(), "discuss", ContactMethod.EMAIL, "a@example.com", true, true), "challenge");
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
        long first = submit(form(keys.issue(), "discuss", ContactMethod.EMAIL,
                "a@example.com", true, true), "challenge").inquiryId();
        long second = submit(form(keys.issue(), "discuss", ContactMethod.EMAIL,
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
        var confirmation = submit(form(keys.issue(), "discuss", ContactMethod.EMAIL,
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
                .contains("https://tours.example.com" + agentDetailPath(confirmation.inquiryId()))
                .doesNotContain("Destination to discuss", "a@example.com");
        assertThat(state()).isEqualTo("sent");
    }

    @ParameterizedTest
    @CsvSource({
            "hy, Զանգի հայտ ուղարկել",
            "en, Request a callback",
            "ru, Заказать обратный звонок"
    })
    void shouldRenderLocalizedCallbackWithNativeControlsAndUncheckedConsent(String language, String title) throws Exception {
        mvc.perform(get("/callback").param("lang", language))
                .andExpect(status().isOk())
                .andExpect(hasElement("html[lang=" + language + "] main h1"))
                .andExpect(result -> assertThat(Jsoup.parse(result.getResponse().getContentAsString())
                        .select("main h1").text()).isEqualTo(title))
                .andExpect(hasElement("#trip select[name=destination] option[value=discuss]"))
                .andExpect(hasElement("#trip label[for=partySize]"))
                .andExpect(hasElement("#trip input#partySize[type=number][inputmode=numeric][min=1][max=999][step=1]"))
                .andExpect(hasElement("#travel-date-options[hidden] input[type=radio][value=exact]"))
                .andExpect(hasElement("#travel-date-options[hidden] input[type=radio][value=month]"))
                .andExpect(hasElement("#exact-travel-dates:not([hidden]) input[type=date]"))
                .andExpect(hasElement("#preferred-travel-month:not([hidden]) input[type=month]"))
                .andExpect(hasElement("#contactMethod input[type=radio][value=TELEGRAM]"))
                .andExpect(hasElement("[data-contact-selector] [data-contact-status][aria-live=polite]"))
                .andExpect(hasElement("[data-contact-selector] button[name=updateContact][formnovalidate]"))
                .andExpect(hasElement("[data-contact-selector] ~ label input[name=consent]:not([checked])"))
                .andExpect(hasElement("#challenge ~ div button.button-ember"));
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
                .param("submissionKey", key).param("destination", "discuss").param("travelerName", "Traveler")
                .param("partySize", "2").param("preferredMonth", "2027-05").param("contactMethod", "EMAIL")
                .param("email", "a@example.com").param("consent", "true").param("cf-turnstile-response", "challenge");
        String location = mvc.perform(submitted).andExpect(status().isSeeOther())
                .andReturn().getResponse().getRedirectedUrl();
        mvc.perform(get(location).param("lang", "en")).andExpect(status().isOk())
                .andExpect(content().string(containsString("Callback request received")))
                .andExpect(content().string(containsString("An agent will follow up by email.")))
                .andExpect(content().string(not(containsString("a@example.com"))));
        mvc.perform(submitted).andExpect(status().isSeeOther()).andExpect(redirectedUrl(location));
        mvc.perform(post("/callback").with(csrf()).cookie(new Cookie("language", "en"))
                        .param("submissionKey", key).param("destination", "country/1")
                        .param("travelerName", "Traveler").param("partySize", "2").param("preferredMonth", "2027-05")
                        .param("contactMethod", "EMAIL").param("email", "a@example.com").param("consent", "true"))
                .andExpect(status().isConflict()).andExpect(view().name("inquiry-refresh"))
                .andExpect(content().string(containsString("This request differs from the one we already received.")))
                .andExpect(content().string(containsString("Start a new request")));
        verify(turnstile, times(1)).verify("challenge");
        long id = jdbc.sql("SELECT id FROM inquiry").query(Long.class).single();
        String numericDetail = "/staff/agent/inquiries/" + id;
        String detail = agentDetailPath(id);
        String agent = provision("callback-agent", "agent");
        String editor = provision("callback-editor", "editor");
        mvc.perform(get("/staff/agent/inquiries").with(user(agent)))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("href=\"" + detail + "\"")))
                .andExpect(content().string(not(containsString(numericDetail))));
        mvc.perform(get(numericDetail).with(user(agent))).andExpect(status().isNotFound());
        mvc.perform(post(numericDetail + "/claim").with(user(agent)).with(csrf()))
                .andExpect(status().isNotFound());
        mvc.perform(post(numericDetail + "/transition").with(user(agent)).with(csrf())
                        .param("from", "CLAIMED").param("to", "CONTACTED"))
                .andExpect(status().isNotFound());
        assertThat(workflow.findById(id).orElseThrow().status()).isEqualTo(QUEUED);
        var login = (MockHttpSession) mvc.perform(get(detail)).andExpect(redirectedUrl("/staff/login"))
                .andReturn().getRequest().getSession(false);
        mvc.perform(post("/staff/login").with(csrf()).session(login)
                        .param("username", agent).param("password", "test password"))
                .andExpect(redirectedUrl("http://localhost" + detail + "?continue"));
        mvc.perform(get(detail).with(user(editor))).andExpect(status().isForbidden());
        mvc.perform(get(detail).with(user(agent)).param("lang", "en")).andExpect(status().isOk())
                .andExpect(content().string(containsString("a@example.com")))
                .andExpect(content().string(containsString("Destination to discuss")))
                .andExpect(content().string(containsString("2027-05")))
                .andExpect(content().string(not(containsString("Estimated package price"))));
    }

    @Test
    void shouldRetainSignedKeyAndLocalizeMvcBindingErrorsUntilTheFormExpires() throws Exception {
        String key = keys.issue();
        var language = mvc.perform(get("/callback").param("lang", "en"))
                .andExpect(hasElement("input[name=consent]:not([checked])"))
                .andExpect(content().string(containsString("id=\"preferredMonth-help\"")))
                .andExpect(content().string(containsString("/assets/inquiry-dates.js")))
                .andExpect(content().string(containsString("name=\"lang\" value=\"en\"")))
                .andExpect(hasElement("fieldset#exact-travel-dates:not([hidden]):not([disabled])"))
                .andExpect(hasElement("fieldset#preferred-travel-month:not([hidden]):not([disabled])"))
                .andReturn().getResponse().getCookie("language");
        mvc.perform(post("/callback").with(csrf()).cookie(language)
                        .param("submissionKey", key).param("destination", "discuss").param("partySize", "many"))
                .andExpect(status().isBadRequest())
                .andExpect(content().string(containsString("Enter a whole number from 1 to 999 using digits 0–9.")))
                .andExpect(content().string(containsString("aria-describedby=\"partySize-error\"")))
                .andExpect(content().string(containsString("id=\"partySize-error\"")))
                .andExpect(content().string(containsString("href=\"#partySize\"")))
                .andExpect(content().string(containsString("name=\"partySize\" value=\"many\"")))
                .andExpect(content().string(containsString("<option value=\"discuss\" selected=\"selected\">Destination to discuss</option>")))
                .andExpect(content().string(containsString(key)));
        when(clock.instant()).thenReturn(NOW.plus(Duration.ofHours(24)));
        mvc.perform(post("/callback").with(csrf()).cookie(language).param("submissionKey", key))
                .andExpect(status().isBadRequest())
                .andExpect(view().name("inquiry-refresh"))
                .andExpect(content().string(containsString("This form is no longer valid.")));
        assertThat(count("inquiry")).isZero();
        verifyNoInteractions(turnstile);
    }

    @Test
    void shouldRetainContactAndDatesAfterChallengeFailureWithoutDateScript() throws Exception {
        String key = keys.issue();
        when(turnstile.verify("invalid")).thenReturn(false);
        mvc.perform(post("/callback").with(csrf()).param("lang", "en")
                        .cookie(new Cookie("language", "ru"))
                        .param("submissionKey", key).param("destination", "discuss").param("travelerName", "Traveler")
                        .param("partySize", "2").param("startDate", "2027-05-01").param("endDate", "2027-05-04")
                        .param("contactMethod", "EMAIL").param("email", "a@example.com")
                        .param("telegram", "unused contact").param("consent", "true")
                        .param("cf-turnstile-response", "invalid"))
                .andExpect(status().isForbidden())
                .andExpect(content().string(containsString("href=\"#challenge\"")))
                .andExpect(content().string(containsString("aria-describedby=\"challenge-error\"")))
                .andExpect(content().string(containsString("name=\"lang\" value=\"en\"")))
                .andExpect(content().string(containsString("name=\"startDate\" value=\"2027-05-01\"")))
                .andExpect(content().string(containsString("name=\"endDate\" value=\"2027-05-04\"")))
                .andExpect(hasElement("input[name=telegram][value='unused contact']"))
                .andExpect(content().string(containsString(key)))
                .andExpect(content().string(not(containsString("Quote requested"))));
        assertThat(count("inquiry")).isZero();
    }

    @ParameterizedTest
    @CsvSource({"CLAIMED,CONTACTED", "CLAIMED,DECLINED", "CONTACTED,BOOKED", "CONTACTED,DECLINED"})
    void shouldApplyEachAllowedTransitionAndSetClosureAtMostOnce(InquiryStatus from, InquiryStatus to) {
        String agent = provision("allowed-" + from + "-" + to, "agent");
        long id = submitInquiry();
        advanceTo(id, agent, from);

        assertThat(handling.transition(publicInquiryId(id), agent, from, to)).isEqualTo(SUCCESS);
        var updated = workflow.findById(id).orElseThrow();
        assertThat(updated.status()).isEqualTo(to);
        assertThat(updated.closedAt()).isEqualTo(to.closed() ? NOW : null);

        when(clock.instant()).thenReturn(NOW.plusSeconds(1));
        assertThat(handling.transition(publicInquiryId(id), agent, from, to)).isEqualTo(CONFLICT);
        assertThat(workflow.findById(id).orElseThrow().closedAt()).isEqualTo(updated.closedAt());
    }

    @Test
    void shouldRejectEveryForbiddenTransitionWithoutChangingTheInquiry() {
        String agent = provision("forbidden-transitions", "agent");
        for (InquiryStatus from : InquiryStatus.values()) {
            long id = submitInquiry();
            advanceTo(id, agent, from);
            var allowed = switch (from) {
                case CLAIMED -> List.of(CONTACTED, DECLINED);
                case CONTACTED -> List.of(BOOKED, DECLINED);
                case QUEUED, BOOKED, DECLINED -> List.<InquiryStatus>of();
            };
            for (InquiryStatus to : InquiryStatus.values()) {
                if (allowed.contains(to)) {
                    continue;
                }
                assertThat(handling.transition(publicInquiryId(id), agent, from, to))
                        .as("%s to %s", from, to).isEqualTo(from == QUEUED ? FORBIDDEN : CONFLICT);
                var unchanged = workflow.findById(id).orElseThrow();
                assertThat(unchanged.status()).isEqualTo(from);
                assertThat(unchanged.closedAt()).isEqualTo(from.closed() ? NOW : null);
            }
        }
    }

    @Test
    void shouldAllowOnlyEnabledAgentsAndPreserveAssignmentWhenAssigneeIsDisabled() {
        String agent = provision("assigned-agent", "agent");
        String other = provision("other-agent", "agent");
        String editor = provision("editor-only", "editor");
        String dual = provision("dual-role", "agent", "editor");
        String disabled = provision("disabled-agent", "agent");
        accounts.disable(disabled);
        long id = submitInquiry();
        assertThat(handling.claim(publicInquiryId(id), null)).isEqualTo(FORBIDDEN);
        assertThat(handling.claim(publicInquiryId(id), editor)).isEqualTo(FORBIDDEN);
        assertThat(handling.claim(publicInquiryId(id), disabled)).isEqualTo(FORBIDDEN);
        assertThat(handling.claim(publicInquiryId(id), agent)).isEqualTo(SUCCESS);
        assertThat(handling.transition(publicInquiryId(id), other, CLAIMED, CONTACTED)).isEqualTo(FORBIDDEN);

        long agentId = accounts.findEnabledAgent(agent).orElseThrow().id();
        accounts.disable(agent);
        assertThat(handling.transition(publicInquiryId(id), agent, CLAIMED, CONTACTED)).isEqualTo(FORBIDDEN);
        new TransactionTemplate(transactions).executeWithoutResult(transaction ->
                assertThat(workflow.findById(id).orElseThrow().assignedTo(agentId)).isTrue());

        long dualId = submitInquiry();
        assertThat(handling.claim(publicInquiryId(dualId), dual)).isEqualTo(SUCCESS);
        assertThat(handling.transition(publicInquiryId(dualId), dual, CLAIMED, CONTACTED)).isEqualTo(SUCCESS);
        assertThat(handling.queue(dual)).extracting(InquiryHandlingService.QueueEntry::status)
                .containsExactly(CLAIMED, CONTACTED);
    }

    @Test
    void shouldHaveExactlyOneWinnerWhenAgentsClaimConcurrently() throws Exception {
        long id = submitInquiry();
        UUID publicId = publicInquiryId(id);
        int contenders = 6;
        var logins = new ArrayList<String>();
        for (int i = 0; i < contenders; i++) {
            logins.add(provision("claim-racer-" + i, "agent"));
        }
        var winnerUpdated = new CountDownLatch(1);
        var allowCommit = new CountDownLatch(1);
        String winner = logins.getFirst();
        try (var executor = Executors.newFixedThreadPool(contenders)) {
            var winningResult = executor.submit(() -> new TransactionTemplate(transactions).execute(transaction -> {
                var result = handling.claim(publicId, winner);
                assertThat(result).isEqualTo(SUCCESS);
                winnerUpdated.countDown();
                try {
                    assertThat(allowCommit.await(30, TimeUnit.SECONDS)).isTrue();
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                    throw new AssertionError("Interrupted while holding the winning claim", interrupted);
                }
                return result;
            }));
            var competingResults = new ArrayList<Future<InquiryHandlingService.Result>>();
            try {
                assertThat(winnerUpdated.await(10, TimeUnit.SECONDS)).isTrue();
                for (String login : logins.subList(1, contenders)) {
                    competingResults.add(executor.submit(() -> handling.claim(publicId, login)));
                }
                assertThat(awaitDatabaseLockWaiters(contenders - 1))
                        .as("competing transactions waiting for the uncommitted claim in PostgreSQL")
                        .isEqualTo(contenders - 1);
            } finally {
                allowCommit.countDown();
            }

            assertThat(winningResult.get(10, TimeUnit.SECONDS)).isEqualTo(SUCCESS);
            assertThat(competingResults).hasSize(contenders - 1);
            for (var result : competingResults) {
                assertThat(result.get(10, TimeUnit.SECONDS)).isEqualTo(CONFLICT);
            }
            long winnerId = accounts.findEnabledAgent(winner).orElseThrow().id();
            new TransactionTemplate(transactions).executeWithoutResult(transaction -> {
                var row = workflow.findById(id).orElseThrow();
                assertThat(row.status()).isEqualTo(CLAIMED);
                assertThat(row.assignedTo(winnerId)).isTrue();
            });
        }
    }

    private long awaitDatabaseLockWaiters(int expected) throws InterruptedException {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
        long blocked;
        do {
            blocked = entityManager.createQuery("""
                            select count(a) from PostgresSession a
                            where a.databaseName = :database and a.waitEventType = :lockWait
                            """, Long.class)
                    .setParameter("database", postgres.getDatabaseName())
                    .setParameter("lockWait", "Lock")
                    .getSingleResult();
            if (blocked == expected) {
                return blocked;
            }
            Thread.sleep(25);
        } while (System.nanoTime() < deadline);
        return blocked;
    }

    @Test
    void shouldRenderAgentInquiryViewsInTheRoleAwareStaffShell() throws Exception {
        String agent = provision("shell-agent", "agent");
        String dual = provision("shell-dual", "agent", "editor");
        long id = submitInquiry();
        String queue = "/staff/agent/inquiries";
        String detail = agentDetailPath(id);

        for (String language : List.of("hy", "en", "ru")) {
            for (String login : List.of(agent, dual)) {
                for (String path : List.of(queue, detail)) {
                    String html = mvc.perform(get(path).with(user(login)).param("lang", language))
                            .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
                    var document = Jsoup.parse(html);
                    boolean editor = login.equals(dual);

                    assertThat(document.select("body.staff-shell #staff-main")).hasSize(1);
                    assertThat(document.select(".site-header, .site-tailor-link, .site-footer")).isEmpty();
                    assertThat(document.select("#staff-sidebar .staff-nav-operations")).hasSize(1);
                    assertThat(document.select("#staff-sidebar .staff-nav-travel-catalog")).hasSize(editor ? 1 : 0);
                    assertThat(document.select("#staff-sidebar .staff-nav-site-content")).hasSize(editor ? 1 : 0);
                    assertThat(document.select("#staff-sidebar .staff-nav-matcher")).hasSize(editor ? 1 : 0);
                    assertThat(document.select("#staff-mobile-menu .staff-mobile-drawer .staff-nav-group"))
                            .hasSize(editor ? 4 : 1);
                    assertThat(document.select(".staff-nav-link[aria-current=page][href='" + queue + "']"))
                            .hasSize(2);
                    assertThat(document.select("#staff-ui-language a[hreflang=" + language
                            + "][aria-current=true]")).hasSize(1);
                    assertThat(document.select("#staff-mobile-menu .staff-mobile-drawer "
                            + "form[action='/staff/logout'][method=post] input[name='_csrf']")).hasSize(1);
                    assertThat(document.select("nav[aria-label]").eachAttr("aria-label")).doesNotHaveDuplicates();
                }
            }
        }
    }

    @Test
    void shouldEnforceMvcAccessAndRenderRefreshedDetailFragmentForLostClaim() throws Exception {
        String agent = provision("mvc-claim-winner", "agent");
        String other = provision("mvc-claim-loser", "agent", "editor");
        String editor = provision("mvc-claim-editor", "editor");
        String queue = "/staff/agent/inquiries";
        mvc.perform(get(queue).with(user(agent)).param("lang", "en"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("There are no open inquiries.")));
        long id = submitInquiry();
        String path = agentDetailPath(id);
        String transition = path + "/transition";

        mvc.perform(get(queue)).andExpect(redirectedUrl("/staff/login"));
        mvc.perform(get(queue).with(user(editor))).andExpect(status().isForbidden());
        mvc.perform(get(path).with(user(editor))).andExpect(status().isForbidden());
        mvc.perform(post(path + "/claim").with(user(editor)).with(csrf())).andExpect(status().isForbidden());
        mvc.perform(post(transition).with(user(editor)).with(csrf())
                        .param("from", "CLAIMED").param("to", "CONTACTED"))
                .andExpect(status().isForbidden());
        var language = mvc.perform(get(queue).with(user(other)).param("lang", "en"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("data-status=\"QUEUED\"")))
                .andExpect(content().string(containsString("Queued")))
                .andExpect(content().string(containsString("Destination to discuss")))
                .andExpect(content().string(containsString("Number of travelers")))
                .andExpect(content().string(containsString("Unassigned")))
                .andExpect(content().string(containsString(NOW.toString())))
                .andExpect(content().string(containsString(path)))
                .andReturn().getResponse().getCookie("language");
        var detailPage = mvc.perform(get(path).with(user(agent)).param("lang", "en"))
                .andExpect(content().string(containsString("name=\"_csrf\"")))
                .andExpect(content().string(containsString("hx-post=\"" + path + "/claim\"")))
                .andReturn().getResponse().getContentAsString();
        assertConflictResponsesAreSwapped(detailPage);
        mvc.perform(post(transition).with(user(agent)).with(csrf())
                        .cookie(language).header("HX-Request", "true").param("to", "invalid"))
                .andExpect(status().isBadRequest())
                .andExpect(view().name("inquiry-detail :: detail"))
                .andExpect(header().string("Vary", "HX-Request"))
                .andExpect(content().string(containsString("id=\"inquiry-workflow-error\"")))
                .andExpect(content().string(containsString("id=\"inquiry-detail\"")));
        mvc.perform(post(transition).with(user(agent)).with(csrf())
                        .cookie(language).param("to", "invalid"))
                .andExpect(status().isBadRequest())
                .andExpect(view().name("inquiry-detail"))
                .andExpect(content().string(containsString("id=\"inquiry-workflow-error\"")))
                .andExpect(content().string(containsString("id=\"staff-main\"")))
                .andExpect(content().string(not(containsString("<footer"))));
        mvc.perform(post(path + "/claim").with(user(agent))).andExpect(status().isForbidden());
        mvc.perform(post(queue + "/0/claim").with(user(agent)).with(csrf())).andExpect(status().isNotFound());
        mvc.perform(post(queue + "/0/transition").with(user(agent)).with(csrf())
                        .param("from", "CLAIMED").param("to", "CONTACTED"))
                .andExpect(status().isNotFound());
        mvc.perform(get(queue + "/0").with(user(agent))).andExpect(status().isNotFound());
        mvc.perform(post(path + "/claim").with(user(agent)).with(csrf()))
                .andExpect(status().isSeeOther()).andExpect(redirectedUrl(path));
        mvc.perform(post(path + "/claim").with(user(other)).with(csrf())
                        .cookie(language).header("HX-Request", "true"))
                .andExpect(status().isConflict())
                .andExpect(content().string(containsString("id=\"inquiry-detail\"")))
                .andExpect(content().string(containsString("role=\"alert\"")))
                .andExpect(content().string(containsString("Review the current details.")))
                .andExpect(content().string(containsString("Claimed")))
                .andExpect(content().string(containsString(agent)))
                .andExpect(content().string(not(containsString("Claim inquiry"))))
                .andExpect(content().string(not(containsString("<!doctype html>"))));
        mvc.perform(post(path + "/claim").with(user(other)).with(csrf()).cookie(language))
                .andExpect(status().isConflict())
                .andExpect(view().name("inquiry-detail"))
                .andExpect(content().string(containsString("Review the current details.")))
                .andExpect(content().string(containsString("id=\"staff-main\"")))
                .andExpect(content().string(not(containsString("<footer"))));
        mvc.perform(post(transition).with(user(other)).with(csrf())
                        .cookie(language).header("HX-Request", "true")
                        .param("from", "CLAIMED").param("to", "CONTACTED"))
                .andExpect(status().isForbidden())
                .andExpect(view().name("error"))
                .andExpect(content().string(containsString("Access restricted")));
        mvc.perform(post(transition).with(user(agent)).with(csrf())
                        .param("from", "CLAIMED").param("to", "CONTACTED"))
                .andExpect(status().isSeeOther());
        accounts.disable(agent);
        mvc.perform(get(queue).with(user(agent))).andExpect(status().isForbidden());
        mvc.perform(get(path).with(user(agent))).andExpect(status().isForbidden());
        mvc.perform(post(path + "/claim").with(user(agent)).with(csrf())).andExpect(status().isForbidden());
        mvc.perform(post(transition).with(user(agent)).with(csrf())
                        .param("from", "CONTACTED").param("to", "BOOKED"))
                .andExpect(status().isForbidden());
    }

    private void assertConflictResponsesAreSwapped(String page) throws IOException, BadLocationException {
        var parser = new HTMLEditorKit();
        var document = (HTMLDocument) parser.createDefaultDocument();
        parser.read(new StringReader(page), document, 0);
        var meta = document.getElement(document.getDefaultRootElement(), HTML.Attribute.NAME, "htmx-config");
        assertThat(meta).as("HTMX configuration in the page head").isNotNull();
        assertThat(meta.getName()).isEqualTo("meta");
        var content = (String) meta.getAttributes().getAttribute(HTML.Attribute.CONTENT);
        var rules = json.readTree(content).path("responseHandling");
        for (var rule : rules) {
            if (Pattern.matches(rule.path("code").asString(), "409")) {
                assertThat(rule.path("swap").asBoolean()).as("first HTMX rule matching 409").isTrue();
                return;
            }
        }
        throw new AssertionError("No HTMX response handling rule matches 409");
    }

    @ParameterizedTest
    @EnumSource(value = InquiryStatus.class, names = {"BOOKED", "DECLINED"})
    void shouldKeepClosedInquiryOneMicrosecondBeforeExpiryAndCascadeDeleteExactlyAtExpiry(InquiryStatus status) {
        String agent = provision("retention-boundary-" + status, "agent");
        Instant closedAt = NOW.plusNanos(123_456_789).truncatedTo(ChronoUnit.MICROS);
        fixClockAt(closedAt);
        var submission = submit(form(keys.issue(), "discuss", ContactMethod.EMAIL, "a@example.com", true, true),
                "challenge");
        advanceTo(submission.inquiryId(), agent, status);
        assertThat(workflow.findById(submission.inquiryId()).orElseThrow().closedAt()).isEqualTo(closedAt);

        Instant expiresAt = closedAt.plus(Duration.ofDays(90));
        fixClockAt(expiresAt.minus(1, ChronoUnit.MICROS));
        assertThat(retention.deleteExpired()).isZero();
        assertThat(service.confirmationFor(submission.submissionUuid())).isPresent();
        assertDependentsPresent(submission.inquiryId(), true);

        fixClockAt(expiresAt);
        assertThat(retention.deleteExpired()).isEqualTo(1);
        assertThat(workflow.findById(submission.inquiryId())).isEmpty();
        assertThat(service.confirmationFor(submission.submissionUuid())).isEmpty();
        assertDependentsPresent(submission.inquiryId(), false);
        assertThat(retention.deleteExpired()).isZero();
    }

    @Test
    void shouldDeleteLongExpiredInquiriesAndKeepEveryOpenStatus() {
        String agent = provision("retention-open-statuses", "agent");
        fixClockAt(NOW);
        var ids = new ArrayList<Long>();
        for (InquiryStatus status : List.of(QUEUED, CLAIMED, CONTACTED, BOOKED, DECLINED)) {
            long id = submitInquiry();
            advanceTo(id, agent, status);
            ids.add(id);
        }

        fixClockAt(NOW.plus(Duration.ofDays(365)));
        retentionWorker.cleanUp();
        assertThat(handling.queue(agent)).extracting(InquiryHandlingService.QueueEntry::publicId)
                .containsExactlyElementsOf(ids.subList(0, 3).stream().map(this::publicInquiryId).toList());
        assertThat(handling.queue(agent)).extracting(InquiryHandlingService.QueueEntry::status)
                .containsExactly(QUEUED, CLAIMED, CONTACTED);
        for (long id : ids.subList(0, 3)) {
            assertDependentsPresent(id, true);
        }
        for (long id : ids.subList(3, ids.size())) {
            assertThat(workflow.findById(id)).isEmpty();
            assertDependentsPresent(id, false);
        }
    }

    @ParameterizedTest
    @CsvSource({
            "hy,Ընտրեք ուղղությունը,Քննարկվող ուղղություն",
            "en,Choose a destination,Destination to discuss",
            "ru,Выберите направление,Направление для обсуждения"
    })
    void shouldOfferChooseAndDiscussInAllLanguagesWithEmptyCatalogAndFreezeV5Label(
            String lang, String chooseLabel, String discussLabel) throws Exception {
        String formHtml = mvc.perform(get("/callback").param("lang", lang))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("<select")))
                .andExpect(content().string(containsString("value=\"\">" + chooseLabel + "</option>")))
                .andExpect(content().string(containsString("value=\"discuss\">" + discussLabel + "</option>")))
                .andExpect(content().string(not(containsString("<optgroup"))))
                .andReturn().getResponse().getContentAsString();
        String key = formValue(formHtml, "submissionKey");

        mvc.perform(post("/callback").with(csrf()).cookie(new Cookie("language", lang))
                        .param("submissionKey", key).param("lang", lang)
                        .param("destination", "discuss").param("travelerName", "Traveler")
                        .param("partySize", "2").param("preferredMonth", "2027-05")
                        .param("contactMethod", "EMAIL").param("email", "a@example.com")
                        .param("consent", "true").param("cf-turnstile-response", "challenge"))
                .andExpect(status().isSeeOther());

        var stored = storedSnapshots().getFirst();
        assertThat(stored.version()).isEqualTo(5);
        assertThat(json.readTree(stored.payload()).path("destinationKey").asString()).isEqualTo("discuss");
        assertThat(json.readTree(stored.payload()).path("destination").asString()).isEqualTo(discussLabel);

        String agent = provision("empty-cat-agent-" + lang, "agent");
        assertThat(renderSnapshot(stored.inquiryId(), agent)).contains(discussLabel);
    }

    @Test
    void shouldIncludeCountriesWithoutPublishedToursAndDisambiguateDuplicateSlugsAcrossRegions() throws Exception {
        fixture.loadIfEmpty();
        var caucasus = saveRegion("caucasus", "Կովկաս", "Caucasus", "Кавказ", 1);
        var middleEast = saveRegion("middle-east", "Մերձավոր Արևելք", "Middle East", "Ближний Восток", 2);
        var georgia = saveCountry(caucasus, "georgia", "Վրաստան", "Georgia", "Грузия", 1);
        var coastOne = saveCountry(caucasus, "coast", "Սև ծով", "Black Sea Coast", "Черное море", 2);
        var coastTwo = saveCountry(middleEast, "coast", "Կարմիր ծով", "Red Sea Coast", "Красное море", 1);

        long serviceId = publishService("transfer", TourLanguage.EN, "Airport transfer");
        var zeroMatchSession = displayResults("local-cuisine", "2027-05");

        for (MockHttpServletRequestBuilder request : List.of(
                get("/callback").param("lang", "en"),
                get("/callback").param("lang", "en").param("serviceId", servicePublicId(serviceId).toString()),
                get("/callback").param("lang", "en").param("questionnaire", "true")
                        .session(zeroMatchSession)
                        .param("revision", QuestionnaireSession.displayedResult(zeroMatchSession).shortlist().revision().toString()))) {
            String html = mvc.perform(request)
                    .andExpect(status().isOk())
                    .andReturn().getResponse().getContentAsString();
            assertThat(html).contains("<option value=\"\">Choose a destination</option>");
            assertThat(html).contains("<option value=\"discuss\">Destination to discuss</option>");
            assertThat(html).contains("<optgroup label=\"Caucasus\">");
            assertThat(html).contains("<optgroup label=\"Middle East\">");
            assertThat(html).contains("<option value=\"" + georgia.publicId().toString() + "\">Georgia</option>");
            assertThat(html).contains("<option value=\"" + coastOne.publicId().toString() + "\">Black Sea Coast</option>");
            assertThat(html).contains("<option value=\"" + coastTwo.publicId().toString() + "\">Red Sea Coast</option>");
        }

        // Choosing the second duplicate-slug country on general, service, and zero-match assisted writes exact row key + label.
        String coastTwoKey = coastTwo.publicId().toString();
        mvc.perform(post("/callback").with(csrf()).cookie(new Cookie("language", "en"))
                        .param("submissionKey", keys.issue()).param("destination", coastTwoKey)
                        .param("travelerName", "Traveler").param("partySize", "2").param("preferredMonth", "2027-05")
                        .param("contactMethod", "EMAIL").param("email", "a@example.com")
                        .param("consent", "true").param("cf-turnstile-response", "challenge"))
                .andExpect(status().isSeeOther());
        mvc.perform(serviceRequest(keys.issue(), serviceId, "en", coastTwoKey))
                .andExpect(status().isSeeOther());
        mvc.perform(assistedRequest(assistedKey(zeroMatchSession, null), null, "2027-05", coastTwoKey)
                        .session(zeroMatchSession))
                .andExpect(status().isSeeOther());

        for (var row : storedSnapshots()) {
            assertThat(row.version()).isEqualTo(5);
            var tree = json.readTree(row.payload());
            assertThat(tree.path("destinationKey").asString()).isEqualTo("country/" + coastTwo.id());
            assertThat(tree.path("destinationPublicId").asString()).isEqualTo(coastTwoKey);
            assertThat(tree.path("destination").asString()).isEqualTo("Red Sea Coast");
        }
    }

    @Test
    void shouldPrefillSingleCountryAndRestrictMultiCountryOnDirectAndAssistedPackages() throws Exception {
        fixture.loadIfEmpty();
        var caucasus = saveRegion("caucasus", "Կովկաս", "Caucasus", "Кавказ", 1);
        var armenia = saveCountry(caucasus, "armenia", "Հայաստան", "Armenia", "Армения", 1);
        var georgia = saveCountry(caucasus, "georgia", "Վրաստան", "Georgia", "Грузия", 2);
        var unassigned = saveCountry(caucasus, "iran", "Իրան", "Iran", "Иран", 3);

        long singleTour = heritagePackage(armenia);
        long multiTour = heritagePackage(armenia, georgia);
        String armeniaKey = armenia.publicId().toString();
        String georgiaKey = georgia.publicId().toString();
        String unassignedKey = unassigned.publicId().toString();

        // Single-country direct package prefills and excludes placeholder, discuss, and other countries.
        String singleDirectHtml = mvc.perform(get("/callback").param("lang", "en")
                        .param("tourPublicId", tourPublicId(singleTour)))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        assertThat(singleDirectHtml)
                .contains("<option value=\"" + armeniaKey + "\" selected=\"selected\">Armenia</option>")
                .doesNotContain("value=\"\">Choose a destination</option>", "value=\"discuss\"", georgiaKey, unassignedKey);
        mvc.perform(packageRequest(keys.issue(), singleTour, "en", armeniaKey).param("preferredMonth", "2027-05"))
                .andExpect(status().isSeeOther());

        // Multi-country direct package has no prefill, omits discuss and unassigned, requires choice among assigned countries.
        String multiDirectHtml = mvc.perform(get("/callback").param("lang", "en")
                        .param("tourPublicId", tourPublicId(multiTour)))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        assertThat(multiDirectHtml)
                .contains("value=\"\">Choose a destination</option>")
                .contains("<option value=\"" + armeniaKey + "\">Armenia</option>")
                .contains("<option value=\"" + georgiaKey + "\">Georgia</option>")
                .doesNotContain("selected=\"selected\"", "value=\"discuss\"", unassignedKey);
        mvc.perform(packageRequest(keys.issue(), multiTour, "en", georgiaKey).param("preferredMonth", "2027-05"))
                .andExpect(status().isSeeOther());

        // Single-country assisted package prefills and commits canonical country key.
        var session = displaySoloHeritageResults("2027-05");
        mvc.perform(selectResultOptions(session, singleTour)).andExpect(status().isOk());
        String singleAssistedHtml = mvc.perform(get("/callback").session(session).param("lang", "en")
                        .param("questionnaire", "true")
                        .param("revision", QuestionnaireSession.displayedResult(session).shortlist().revision().toString())
                        .param("tourPublicId", tourPublicId(singleTour))
                        .param("selectionRevision", QuestionnaireSession.displayedResult(session).selection(singleTour).revision()))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        assertThat(singleAssistedHtml)
                .contains("<option value=\"" + armeniaKey + "\" selected=\"selected\">Armenia</option>")
                .doesNotContain("value=\"\">Choose a destination</option>", "value=\"discuss\"", georgiaKey, unassignedKey);
        String singleKey = assistedKey(session, singleTour);
        String singleReview = (String) mvc.perform(assistedRequest(singleKey, singleTour, "2027-05", armeniaKey)
                        .session(session))
                .andExpect(status().isOk())
                .andReturn().getModelAndView().getModel().get("itineraryReview");
        mvc.perform(assistedRequest(singleKey, singleTour, "2027-05", armeniaKey)
                        .session(session).param("itineraryReview", singleReview))
                .andExpect(status().isSeeOther());

        // Multi-country assisted package restricts to its assigned countries without discuss.
        mvc.perform(selectResultOptions(session, multiTour)).andExpect(status().isOk());
        String multiAssistedHtml = mvc.perform(get("/callback").session(session).param("lang", "en")
                        .param("questionnaire", "true")
                        .param("revision", QuestionnaireSession.displayedResult(session).shortlist().revision().toString())
                        .param("tourPublicId", tourPublicId(multiTour))
                        .param("selectionRevision", QuestionnaireSession.displayedResult(session).selection(multiTour).revision()))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        assertThat(multiAssistedHtml)
                .contains("value=\"\">Choose a destination</option>")
                .contains("<option value=\"" + armeniaKey + "\">Armenia</option>")
                .contains("<option value=\"" + georgiaKey + "\">Georgia</option>")
                .doesNotContain("selected=\"selected\"", "value=\"discuss\"", unassignedKey);
        String multiKey = assistedKey(session, multiTour);
        String multiReview = (String) mvc.perform(assistedRequest(multiKey, multiTour, "2027-05", georgiaKey)
                        .session(session))
                .andExpect(status().isOk())
                .andReturn().getModelAndView().getModel().get("itineraryReview");
        mvc.perform(assistedRequest(multiKey, multiTour, "2027-05", georgiaKey)
                        .session(session).param("itineraryReview", multiReview))
                .andExpect(status().isSeeOther());

        var rows = storedSnapshots();
        assertThat(rows).hasSize(4);
        assertThat(rows).extracting(row -> json.readTree(row.payload()).path("destinationPublicId").asString())
                .containsExactly(armeniaKey, georgiaKey, armeniaKey, georgiaKey);
    }

    @Test
    void shouldRejectForgedInvalidAndUnavailableDestinationsBeforeTurnstileAndRetainFields() throws Exception {
        var caucasus = saveRegion("caucasus", "Կովկաս", "Caucasus", "Кавказ", 1);
        var armenia = saveCountry(caucasus, "armenia", "Հայաստան", "Armenia", "Армения", 1);
        var georgia = saveCountry(caucasus, "georgia", "Վրաստան", "Georgia", "Грузия", 2);
        var unassigned = saveCountry(caucasus, "iran", "Իրան", "Iran", "Иран", 3);

        long singleTour = destinationPackage(Set.of(), armenia);
        long multiTour = destinationPackage(Set.of(), armenia, georgia);
        String unassignedKey = unassigned.publicId().toString();

        // Assigned multi-country package rejects discuss and unassigned countries.
        mvc.perform(packageRequest(keys.issue(), multiTour, "en", "discuss").param("preferredMonth", "2027-05"))
                .andExpect(status().isBadRequest())
                .andExpect(content().string(containsString("id=\"destination-error\"")))
                .andExpect(content().string(containsString("Choose one of the available destinations.")));
        mvc.perform(packageRequest(keys.issue(), multiTour, "en", unassignedKey).param("preferredMonth", "2027-05"))
                .andExpect(status().isBadRequest())
                .andExpect(content().string(containsString("id=\"destination-error\"")))
                .andExpect(content().string(containsString("Choose one of the available destinations.")));

        // Single-country package on validation error also exposes placeholder option.
        mvc.perform(packageRequest(keys.issue(), singleTour, "en", unassignedKey).param("preferredMonth", "2027-05"))
                .andExpect(status().isBadRequest())
                .andExpect(content().string(containsString("id=\"destination-error\"")))
                .andExpect(content().string(containsString("value=\"\">Choose a destination</option>")));

        // Unavailable country ID (deleted/non-existent row).
        mvc.perform(post("/callback").with(csrf()).cookie(new Cookie("language", "en"))
                        .param("submissionKey", keys.issue()).param("destination", UUID.randomUUID().toString())
                        .param("travelerName", "Narek").param("partySize", "2").param("preferredMonth", "2027-05")
                        .param("contactMethod", "EMAIL").param("email", "narek@example.com")
                        .param("consent", "true").param("cf-turnstile-response", "challenge"))
                .andExpect(status().isBadRequest())
                .andExpect(content().string(containsString("id=\"destination-error\"")))
                .andExpect(content().string(containsString("The selected destination is no longer available. Choose another option.")));

        // Invalid references keep the entered traveler fields.
        for (String invalid : List.of("country/" + armenia.id(), Long.toString(armenia.id()), "1-1-1-1-1",
                "Armenia", " ".repeat(200) + armenia.publicId())) {
            mvc.perform(post("/callback").with(csrf()).cookie(new Cookie("language", "en"))
                            .param("submissionKey", keys.issue()).param("destination", invalid)
                            .param("travelerName", "Sona").param("partySize", "4").param("preferredMonth", "2027-05")
                            .param("contactMethod", "EMAIL").param("email", "sona@example.com")
                            .param("consent", "true").param("cf-turnstile-response", "challenge"))
                    .andExpect(status().isBadRequest())
                    .andExpect(content().string(containsString("id=\"destination-error\"")))
                    .andExpect(content().string(containsString("Choose one of the available destinations.")))
                    .andExpect(content().string(containsString("value=\"Sona\"")))
                    .andExpect(content().string(containsString("value=\"4\"")))
                    .andExpect(content().string(containsString("value=\"2027-05\"")))
                    .andExpect(content().string(containsString("value=\"sona@example.com\"")));
        }

        assertThat(count("inquiry")).isZero();
        verifyNoInteractions(turnstile);
    }

    @Test
    void shouldPreserveDestinationAndEnteredInputsOnLanguageSwitchWithoutCommit() throws Exception {
        fixture.loadIfEmpty();
        var caucasus = saveRegion("caucasus", "Կովկաս", "Caucasus", "Кавказ", 1);
        var armenia = saveCountry(caucasus, "armenia", "Հայաստան", "Armenia", "Армения", 1);
        var georgia = saveCountry(caucasus, "georgia", "Վրաստան", "Georgia", "Грузия", 2);
        String armeniaKey = armenia.publicId().toString();

        long serviceId = publishService("guide", TourLanguage.EN, "Private guide");
        jdbc.sql("""
                INSERT INTO service_translation (service_template_id, language, status, title, summary, description, call_to_action)
                VALUES (?, 'RU', 'PUBLISHED', 'Личный гид', 'Кратко', 'Описание', 'Заказать')
                """).param(serviceId).update();

        long multiTour = heritagePackage(armenia, georgia);
        new TransactionTemplate(transactions).executeWithoutResult(tx -> entityManager.persist(
                new TourLanguageEdition(entityManager.getReference(TourTemplate.class, multiTour),
                        TourLanguage.RU, LanguageEditionStatus.PUBLISHED, "Маршрут наследия",
                        "Summary", "Travelers", "Picnic", "Day 1: [[forest-trail|Forest trail]]")));
        options.create(multiTour, "lake", new TourOption.Values(
                TourOption.Kind.EXTRA, null, "Լիճ", "Lake excursion", "Озеро", 5000));

        // 1. Direct general callback: switch from EN -> RU via formaction=/callback?lang=ru with hidden lang=en.
        String generalKey = keys.issue();
        String generalSwitched = mvc.perform(post("/callback?lang=ru").with(csrf()).param("lang", "en")
                        .cookie(new Cookie("language", "en"))
                        .param("switchLanguage", "ru")
                        .param("submissionKey", generalKey)
                        .param("destination", armeniaKey)
                        .param("travelerName", "Anahit").param("partySize", "3").param("preferredMonth", "2027-05")
                        .param("contactMethod", "TELEGRAM").param("telegramSubtype", "USERNAME")
                        .param("telegram", "@Anahit_Tour").param("consent", "true"))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(cookie().value("language", "ru"))
                .andExpect(content().string(containsString("name=\"lang\" value=\"ru\"")))
                .andExpect(content().string(containsString("<optgroup label=\"Кавказ\">")))
                .andExpect(content().string(containsString("<option value=\"" + armeniaKey + "\" selected=\"selected\">Армения</option>")))
                .andExpect(content().string(containsString("value=\"Anahit\"")))
                .andExpect(content().string(containsString("value=\"3\"")))
                .andExpect(content().string(containsString("value=\"2027-05\"")))
                .andExpect(content().string(containsString("value=\"@Anahit_Tour\"")))
                .andReturn().getResponse().getContentAsString();
        assertThat(generalSwitched).contains("name=\"consent\"", "checked=\"checked\"");

        // updateContact also preserves the chosen destination key.
        mvc.perform(post("/callback").with(csrf()).cookie(new Cookie("language", "ru"))
                        .param("updateContact", "true")
                        .param("submissionKey", generalKey)
                        .param("destination", armeniaKey)
                        .param("travelerName", "Anahit").param("partySize", "3").param("preferredMonth", "2027-05")
                        .param("contactMethod", "EMAIL").param("email", "anahit@example.com").param("consent", "true"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("<option value=\"" + armeniaKey + "\" selected=\"selected\">Армения</option>")));

        // 2. Service flow keeps the selected service and entered values through both non-committing actions.
        String serviceKey = keys.issue();
        var switchedService = mvc.perform(post("/callback").with(csrf())
                        .param("lang", "ru").cookie(new Cookie("language", "en"))
                        .param("switchLanguage", "ru").param("submissionKey", serviceKey)
                        .param("serviceId", servicePublicId(serviceId).toString()).param("destination", armeniaKey)
                        .param("travelerName", "Anahit").param("partySize", "2").param("preferredMonth", "2027-05")
                        .param("contactMethod", "TELEGRAM").param("telegramSubtype", "USERNAME")
                        .param("telegram", "@Anahit_Tour"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Личный гид")))
                .andExpect(hasElement("#inquiry-form select#destination option[value='" + armeniaKey + "'][selected]"))
                .andReturn().getResponse().getContentAsString();

        var renderedService = Jsoup.parse(switchedService);
        String updatedService = mvc.perform(post("/callback").with(csrf()).param("updateContact", "true")
                        .param("lang", formValue(switchedService, "lang"))
                        .param("submissionKey", formValue(switchedService, "submissionKey"))
                        .param("serviceId", formValue(switchedService, "serviceId"))
                        .param("destination", renderedService.select("#destination option[selected]").val())
                        .param("travelerName", formValue(switchedService, "travelerName"))
                        .param("partySize", formValue(switchedService, "partySize"))
                        .param("preferredMonth", formValue(switchedService, "preferredMonth"))
                        .param("contactMethod", renderedService.select("input[name=contactMethod][checked]").val())
                        .param("telegramSubtype", renderedService.select("input[name=telegramSubtype][checked]").val())
                        .param("telegram", formValue(switchedService, "telegram")))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Личный гид")))
                .andExpect(hasElement("input[name=serviceId][value='" + servicePublicId(serviceId) + "']"))
                .andExpect(hasElement("input[name=submissionKey][value='" + serviceKey + "']"))
                .andExpect(hasElement("input[name=lang][value=ru]"))
                .andExpect(hasElement("input#travelerName[value=Anahit]"))
                .andExpect(hasElement("input#partySize[value=2]"))
                .andExpect(hasElement("input#preferredMonth[value=2027-05]"))
                .andExpect(hasElement("#destination option[value='" + armeniaKey + "'][selected]"))
                .andExpect(hasElement("input#telegram[value='@Anahit_Tour'][autofocus]"))
                .andReturn().getResponse().getContentAsString();
        assertThat(updatedService).doesNotContainPattern("(href|action)=\"[^\"]*(Anahit|telegram=|travelerName=)[^\"]*\"");

        // 3. Direct multi-country package flow language switch keeps the public tour UUID and destination.
        mvc.perform(post("/callback").with(csrf()).param("lang", "ru").cookie(new Cookie("language", "en"))
                        .param("switchLanguage", "ru")
                        .param("submissionKey", keys.issue())
                        .param("tourPublicId", tourPublicId(multiTour))
                        .param("destination", armeniaKey)
                        .param("travelerName", "Anahit").param("partySize", "2").param("preferredMonth", "2027-05")
                        .param("contactMethod", "EMAIL").param("email", "anahit@example.com"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Маршрут наследия")))
                .andExpect(content().string(containsString("<option value=\"" + armeniaKey + "\" selected=\"selected\">Армения</option>")));

        // 4. Assisted package flow language switch preserves optionKeys, itineraryReview, and destination.
        var session = displaySoloHeritageResults("2027-05");
        mvc.perform(selectResultOptions(session, multiTour, "lake")).andExpect(status().isOk());
        String assistedKey = assistedKey(session, multiTour);
        mvc.perform(post("/callback").with(csrf()).session(session).param("lang", "ru")
                        .cookie(new Cookie("language", "en"))
                        .param("switchLanguage", "ru")
                        .param("questionnaire", "true")
                        .param("submissionKey", assistedKey)
                        .param("tourPublicId", tourPublicId(multiTour))
                        .param("destination", armeniaKey)
                        .param("travelerName", "Anahit").param("partySize", "4").param("preferredMonth", "2027-05")
                        .param("optionKeys", "lake").param("itineraryReview", "reviewed")
                        .param("contactMethod", "EMAIL").param("email", "anahit@example.com").param("consent", "true"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("<option value=\"" + armeniaKey + "\" selected=\"selected\">Армения</option>")))
                .andExpect(content().string(containsString("name=\"optionKeys\" value=\"lake\"")))
                .andExpect(content().string(containsString("name=\"itineraryReview\"")));

        assertThat(count("inquiry")).isZero();
        verifyNoInteractions(turnstile);

        // Final commit in RU freezes Russian label.
        mvc.perform(post("/callback").with(csrf()).cookie(new Cookie("language", "ru"))
                        .param("submissionKey", generalKey).param("lang", "ru")
                        .param("destination", armeniaKey)
                        .param("travelerName", "Anahit").param("partySize", "3").param("preferredMonth", "2027-05")
                        .param("contactMethod", "TELEGRAM").param("telegramSubtype", "USERNAME")
                        .param("telegram", "@Anahit_Tour").param("consent", "true")
                        .param("cf-turnstile-response", "challenge"))
                .andExpect(status().isSeeOther());
        var stored = storedSnapshots().getFirst();
        assertThat(stored.version()).isEqualTo(5);
        assertThat(json.readTree(stored.payload()).path("destinationPublicId").asString()).isEqualTo(armeniaKey);
        assertThat(json.readTree(stored.payload()).path("destination").asString()).isEqualTo("Армения");
    }

    @Test
    void shouldPreserveV5DetailAndReplayAfterCountryRenameDeleteAndLanguageChange() throws Exception {
        var caucasus = saveRegion("caucasus", "Կովկաս", "Caucasus", "Кавказ", 1);
        var armenia = saveCountry(caucasus, "armenia", "Հայաստան", "Armenia", "Армения", 1);
        var georgia = saveCountry(caucasus, "georgia", "Վրաստան", "Georgia", "Грузия", 2);
        String armeniaKey = armenia.publicId().toString();
        String georgiaKey = georgia.publicId().toString();
        String key = keys.issue();

        String confirmation = mvc.perform(post("/callback").with(csrf()).cookie(new Cookie("language", "en"))
                        .param("submissionKey", key).param("destination", armeniaKey)
                        .param("travelerName", "Traveler").param("partySize", "2").param("preferredMonth", "2027-05")
                        .param("contactMethod", "EMAIL").param("email", "a@example.com")
                        .param("consent", "true").param("cf-turnstile-response", "challenge"))
                .andExpect(status().isSeeOther()).andReturn().getResponse().getRedirectedUrl();

        var stored = storedSnapshots().getFirst();
        jdbc.sql("UPDATE country SET name_hy = 'Նոր անուն', name_en = 'Renamed country', name_ru = 'Новое имя' WHERE id = ?")
                .param(armenia.id()).update();

        clearInvocations(catalog, turnstile);
        var renamedReplay = submit(form(key, armeniaKey, ContactMethod.EMAIL, "a@example.com", true, true), null);
        assertThat(renamedReplay.inquiryId()).isEqualTo(stored.inquiryId());
        assertThat(confirmation).isEqualTo("/callback/confirmation/" + renamedReplay.submissionUuid());
        assertThat(service.detail(stored.inquiryId()).orElseThrow().snapshot().destination()).isEqualTo("Armenia");
        verifyNoInteractions(catalog, turnstile);

        jdbc.sql("DELETE FROM country WHERE id = ?").param(armenia.id()).update();

        String agent = provision("v5-frozen-label-agent", "agent");
        for (String lang : List.of("hy", "en", "ru")) {
            mvc.perform(get(agentDetailPath(stored.inquiryId())).with(user(agent)).param("lang", lang))
                    .andExpect(status().isOk())
                    .andExpect(content().string(containsString("Armenia")))
                    .andExpect(content().string(not(containsString("Renamed country"))));
        }

        // Identical replay with deleted country key in another language succeeds without hitting catalog or Turnstile.
        clearInvocations(catalog, turnstile);
        mvc.perform(post("/callback").with(csrf()).cookie(new Cookie("language", "ru"))
                        .param("submissionKey", key).param("destination", armeniaKey.toUpperCase(Locale.ROOT))
                        .param("travelerName", "Traveler").param("partySize", "2").param("preferredMonth", "2027-05")
                        .param("contactMethod", "EMAIL").param("email", "a@example.com")
                        .param("consent", "true").param("cf-turnstile-response", "other-challenge"))
                .andExpect(status().isSeeOther()).andExpect(redirectedUrl(confirmation));
        verifyNoInteractions(catalog, turnstile);

        // Changed destination returns 409 Conflict (another country, discuss, or free-text label).
        for (String changed : List.of(georgiaKey, "discuss", "Armenia")) {
            mvc.perform(post("/callback").with(csrf()).cookie(new Cookie("language", "en"))
                            .param("submissionKey", key).param("destination", changed)
                            .param("travelerName", "Traveler").param("partySize", "2").param("preferredMonth", "2027-05")
                            .param("contactMethod", "EMAIL").param("email", "a@example.com")
                            .param("consent", "true").param("cf-turnstile-response", "other-challenge"))
                    .andExpect(status().isConflict());
        }
        assertThat(storedSnapshots()).containsExactly(stored);
        assertThat(count("lead_notification")).isOne();
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void shouldResolveConcurrentIdenticalAndChangedDestinationSubmissions(boolean identical) throws Exception {
        var caucasus = saveRegion("caucasus", "Կովկաս", "Caucasus", "Кавказ", 1);
        var armenia = saveCountry(caucasus, "armenia", "Հայաստան", "Armenia", "Армения", 1);
        var georgia = saveCountry(caucasus, "georgia", "Վրաստան", "Georgia", "Грузия", 2);
        String armeniaKey = armenia.publicId().toString();
        String secondKey = identical ? armeniaKey : georgia.publicId().toString();

        String key = keys.issue();
        var enteredTurnstile = new CountDownLatch(1);
        var allowTurnstile = new CountDownLatch(1);
        when(turnstile.verify("challenge")).thenAnswer(call -> {
            enteredTurnstile.countDown();
            allowTurnstile.await(10, TimeUnit.SECONDS);
            return true;
        });

        try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
            Future<MockHttpServletResponse> first = executor.submit(() -> mvc.perform(post("/callback").with(csrf())
                            .cookie(new Cookie("language", "en"))
                            .param("submissionKey", key).param("destination", armeniaKey)
                            .param("travelerName", "Traveler").param("partySize", "2")
                            .param("preferredMonth", "2027-05").param("contactMethod", "EMAIL")
                            .param("email", "a@example.com").param("consent", "true")
                            .param("cf-turnstile-response", "challenge"))
                    .andReturn().getResponse());
            assertThat(enteredTurnstile.await(10, TimeUnit.SECONDS)).isTrue();

            Future<MockHttpServletResponse> second = executor.submit(() -> mvc.perform(post("/callback").with(csrf())
                            .cookie(new Cookie("language", "en"))
                            .param("submissionKey", key).param("destination", secondKey)
                            .param("travelerName", "Traveler").param("partySize", "2")
                            .param("preferredMonth", "2027-05").param("contactMethod", "EMAIL")
                            .param("email", "a@example.com").param("consent", "true")
                            .param("cf-turnstile-response", "challenge"))
                    .andReturn().getResponse());
            assertThat(awaitDatabaseLockWaiters(1)).isEqualTo(1);
            allowTurnstile.countDown();
            var firstResponse = first.get(10, TimeUnit.SECONDS);
            var secondResponse = second.get(10, TimeUnit.SECONDS);
            assertThat(firstResponse.getStatus()).isEqualTo(303);
            if (identical) {
                assertThat(secondResponse.getStatus()).isEqualTo(303);
                assertThat(secondResponse.getRedirectedUrl()).isEqualTo(firstResponse.getRedirectedUrl());
            } else {
                assertThat(secondResponse.getStatus()).isEqualTo(409);
            }
        }
        assertThat(count("inquiry")).isOne();
        assertThat(count("lead_notification")).isOne();
        verify(turnstile, times(1)).verify("challenge");
    }

    private Region saveRegion(String key, String hy, String en, String ru, int order) {
        return regions.save(new Region(key, new DestinationNames(hy, en, ru), order, null));
    }

    private Country saveCountry(Region region, String key, String hy, String en, String ru, int order) {
        return countries.save(new Country(region, key, new DestinationNames(hy, en, ru), order, null));
    }

    private long heritagePackage(Country... assigned) {
        return new TransactionTemplate(transactions).execute(tx -> {
            var interest = entityManager.createQuery("select t from Tag t where t.code = 'cultural-heritage'", Tag.class)
                    .getSingleResult();
            var group = entityManager.createQuery("select t from Tag t where t.code = 'solo-travel'", Tag.class)
                    .getSingleResult();
            return destinationPackage(Set.of(interest, group), assigned);
        });
    }

    private long destinationPackage(Set<Tag> tags, Country... assigned) {
        return new TransactionTemplate(transactions).execute(tx -> {
            var tour = new TourTemplate(TourPace.RELAXED, tags, Set.of());
            tour.assignCountries(Set.of(assigned));
            entityManager.persist(tour);
            entityManager.persist(new TourLanguageEdition(tour, TourLanguage.EN, LanguageEditionStatus.PUBLISHED,
                    "Heritage package " + String.join("-", Arrays.stream(assigned).map(Country::countryKey).toList()),
                    "Summary", "Travelers", "Picnic", "Day 1: [[forest-trail|Forest trail]]"));
            entityManager.persist(new SeasonalRate(tour, LocalDate.of(2027, 5, 1), LocalDate.of(2027, 5, 31), 100000));
            return tour.id();
        });
    }

    private MockHttpSession displaySoloHeritageResults(String month) throws Exception {
        var session = new MockHttpSession();
        var language = new Cookie("language", "en");
        mvc.perform(get("/questionnaire").session(session).cookie(language)).andExpect(status().is3xxRedirection());
        var questions = List.of("interests", "pace", "budget", "group", "region", "dates");
        for (int i = 0; i < questions.size(); i++) {
            var step = questions.get(i);
            var request = post("/questionnaire/steps/{number}", i + 1).session(session).cookie(language).with(csrf())
                    .param("questionKey", "traveler-" + step);
            switch (step) {
                case "interests" -> request.param("choices", "cultural-heritage");
                case "pace" -> request.param("skip", "true");
                case "group" -> request.param("choices", "solo-travel");
                case "region" -> request.param("choices", "no-preference");
                case "dates" -> request.param("preferredMonth", month);
            }
            mvc.perform(request).andExpect(status().is3xxRedirection());
        }
        mvc.perform(get("/questionnaire/results").session(session).cookie(language))
                .andExpect(status().isOk()).andExpect(header().string("Cache-Control", "no-store"));
        return session;
    }

    private void assertDependentsPresent(long inquiryId, boolean expected) {
        for (Class<?> type : List.of(ContactRow.class, ConsentRow.class, SnapshotRow.class, LeadNotification.class)) {
            assertThat(entityManager.find(type, inquiryId) != null)
                    .as("%s for inquiry %d exists", type.getSimpleName(), inquiryId)
                    .isEqualTo(expected);
        }
    }

    private void fixClockAt(Instant instant) {
        Clock fixed = Clock.fixed(instant.truncatedTo(ChronoUnit.MICROS), ZoneId.of("Asia/Yerevan"));
        when(clock.instant()).thenAnswer(invocation -> fixed.instant());
    }

    private InquiryService.Confirmation submit(InquiryForm form, String challenge) {
        return service.submit(form, challenge, Locale.ENGLISH);
    }

    private long submitInquiry() {
        return submit(form(keys.issue(), "discuss", ContactMethod.EMAIL, "a@example.com", true, true),
                "challenge").inquiryId();
    }

    private void advanceTo(long id, String agent, InquiryStatus status) {
        if (status == QUEUED) {
            return;
        }
        UUID publicId = publicInquiryId(id);
        assertThat(handling.claim(publicId, agent)).isEqualTo(SUCCESS);
        if (status == DECLINED) {
            assertThat(handling.transition(publicId, agent, CLAIMED, DECLINED)).isEqualTo(SUCCESS);
        }
        if (status == CONTACTED || status == BOOKED) {
            assertThat(handling.transition(publicId, agent, CLAIMED, CONTACTED)).isEqualTo(SUCCESS);
        }
        if (status == BOOKED) {
            assertThat(handling.transition(publicId, agent, CONTACTED, BOOKED)).isEqualTo(SUCCESS);
        }
    }

    private String provision(String login, String... roles) {
        var args = new ArrayList<>(List.of("provision", login));
        args.addAll(List.of(roles));
        var console = mock(Console.class);
        when(console.isTerminal()).thenReturn(true);
        when(console.readPassword("Password: ")).thenReturn("test password".toCharArray());
        staffOperator.execute(args.toArray(String[]::new), console);
        return login;
    }

    private InquiryForm form(String key, String destination, ContactMethod method, String contact,
                             boolean consent, boolean month) {
        ContactMethod formMethod = method == ContactMethod.TELEGRAM_PHONE ? ContactMethod.TELEGRAM : method;
        String subtype = switch (method) {
            case TELEGRAM -> InquiryForm.TELEGRAM_USERNAME;
            case TELEGRAM_PHONE -> InquiryForm.TELEGRAM_PHONE;
            default -> "invalid unused subtype";
        };
        return new InquiryForm(key, destination, "Traveler", 2,
                month ? null : LocalDate.parse("2027-05-01"), month ? null : LocalDate.parse("2027-05-10"),
                month ? YearMonth.parse("2027-05") : null, formMethod, subtype,
                method == ContactMethod.EMAIL ? contact : "invalid unused email",
                method == ContactMethod.TELEGRAM ? contact : "invalid unused Telegram",
                method == ContactMethod.TELEGRAM_PHONE ? contact : "invalid unused Telegram phone",
                method == ContactMethod.WHATSAPP ? contact : "invalid unused WhatsApp",
                method == ContactMethod.PHONE ? contact : "invalid unused phone", consent, null);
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

    @Entity(name = "PostgresSession")
    @Table(schema = "pg_catalog", name = "pg_stat_activity")
    @Immutable
    static class PostgresSession {
        @Id
        private int pid;
        @Column(name = "datname")
        private String databaseName;
        @Column(name = "wait_event_type")
        private String waitEventType;
    }

    @Entity
    @Table(name = "inquiry_contact")
    @Immutable
    static class ContactRow {
        @Id
        @Column(name = "inquiry_id")
        private long inquiryId;
    }

    @Entity
    @Table(name = "inquiry_consent")
    @Immutable
    static class ConsentRow {
        @Id
        @Column(name = "inquiry_id")
        private long inquiryId;
    }

    @Entity(name = "SnapshotRow")
    @Table(name = "inquiry_snapshot")
    @Immutable
    static class SnapshotRow {
        @Id
        @Column(name = "inquiry_id")
        private long inquiryId;
        @Column(name = "schema_version")
        private int version;
        @JdbcTypeCode(SqlTypes.JSON)
        private String payload;
    }
}
