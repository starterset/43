package am.mghon._43.inquiry;

import am.mghon._43.catalog.*;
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
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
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
import org.testcontainers.junit.jupiter.Testcontainers;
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
@Testcontainers
class InquiryIntegrationTests {
    @Container
    static final PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:17-alpine");
    private static final Instant NOW = Instant.parse("2026-12-01T08:00:00Z");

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
    JsonMapper json;
    @Autowired
    TourOptionEditorService options;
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

    @BeforeEach
    void resetDatabaseAndClock() {
        new TransactionTemplate(transactions).executeWithoutResult(transaction ->
                entityManager.createQuery("delete from InquiryWorkflow").executeUpdate());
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
        var inquiry = service.detail(submit(form, "challenge").inquiryId()).orElseThrow();
        assertThat(inquiry.contactMethod()).isEqualTo(method);
        assertThat(inquiry.contactValue()).isEqualTo(normalized);
        assertThat(inquiry.consentedAt()).isEqualTo(NOW);
        assertThat(inquiry.noticeVersion()).isEqualTo(1);
        assertThat(inquiry.snapshot()).isEqualTo(new InquirySnapshot("Armenia", 2, null, null, "2027-05"));
        assertThat(attributedCompletion()).isNull();

        jdbc.sql("DELETE FROM inquiry WHERE id = ?").param(inquiry.id()).update();
        for (String table : new String[]{"inquiry_contact", "inquiry_consent", "inquiry_snapshot", "lead_notification"}) {
            assertThat(count(table)).isZero();
        }
    }

    @ParameterizedTest
    @CsvSource({"EMAIL, 'a@example.com,b@example.com'", "TELEGRAM, @abc!", "WHATSAPP, +0123", "PHONE, 123456"})
    void shouldRejectInvalidInputForTheSelectedMethod(ContactMethod method, String value) {
        assertThatThrownBy(() -> submit(form(keys.issue(), "Armenia", method, value, true, false), "challenge"))
                .isInstanceOf(InquiryService.Rejected.class).hasMessage("inquiry.error.contact");
        assertThat(count("inquiry")).isZero();
        verifyNoInteractions(turnstile);
    }

    @Test
    void shouldRejectMissingConsentAndInvalidDateCombinations() {
        String key = keys.issue();
        assertThatThrownBy(() -> submit(form(key, "Armenia", ContactMethod.EMAIL, "a@example.com", false, false),
                "challenge")).hasMessage("inquiry.error.consent");
        var dates = new InquiryForm(key, "Armenia", "Traveler", 2,
                LocalDate.parse("2027-05-10"), LocalDate.parse("2027-05-01"), YearMonth.parse("2027-05"),
                ContactMethod.EMAIL, "a@example.com", null, null, null, true, null);
        assertThatThrownBy(() -> submit(dates, "challenge")).hasMessage("inquiry.error.dates");
        assertThat(count("inquiry")).isZero();
        verifyNoInteractions(turnstile);
    }

    @Test
    void shouldRejectNewSubmissionWithoutSuccessfulTurnstileVerification() {
        var form = form(keys.issue(), "Armenia", ContactMethod.EMAIL, "a@example.com", true, false);
        assertThatThrownBy(() -> submit(form, "invalid")).hasMessage("inquiry.error.turnstile");
        assertThat(count("inquiry")).isZero();
        assertThat(count("lead_notification")).isZero();
        submit(form, "challenge");
        assertThat(count("inquiry")).isEqualTo(1);
    }

    @Test
    void shouldReturnOriginalConfirmationForIdenticalReplayAndRejectChangesOrExpiredKeys() {
        String key = keys.issue();
        var first = submit(form(key, "  Armenia ", ContactMethod.PHONE, "+1 (23)", true, false), "challenge");
        when(clock.instant()).thenReturn(NOW.plus(Duration.ofHours(23)));
        var replay = submit(form(key, "Armenia", ContactMethod.PHONE, "+123", true, false), null);
        assertThat(replay).isEqualTo(first);
        assertThat(service.detail(first.inquiryId()).orElseThrow().snapshot())
                .isEqualTo(new InquirySnapshot("Armenia", 2, "2027-05-01", "2027-05-10", null));
        assertThatThrownBy(() -> submit(form(key, "Georgia", ContactMethod.PHONE, "+123", true, false), null))
                .hasMessage("inquiry.error.conflict");
        when(clock.instant()).thenReturn(NOW.plus(Duration.ofHours(24)));
        assertThatThrownBy(() -> submit(form(key, "Armenia", ContactMethod.PHONE, "+123", true, false), null))
                .hasMessage("inquiry.error.refresh");
        verify(turnstile).verify("challenge");
        verifyNoMoreInteractions(turnstile);
        assertThat(count("lead_notification")).isEqualTo(1);
    }

    private static MockHttpServletRequestBuilder callbackWithPartySize(String key, String count) {
        return post("/callback").with(csrf()).param("lang", "en").param("submissionKey", key)
                .param("destination", "Armenia").param("travelerName", "Traveler").param("partySize", count)
                .param("preferredMonth", "2027-05").param("contactMethod", "EMAIL")
                .param("email", "a@example.com").param("consent", "true");
    }

    @ParameterizedTest
    @ValueSource(strings = {"1", "999", "0001"})
    void shouldAcceptValidTravelerCountsForNewCallbacks(String raw) throws Exception {
        mvc.perform(get("/callback").param("lang", "en"))
                .andExpect(content().string(containsString("inputmode=\"numeric\" min=\"1\" max=\"999\" step=\"1\"")));
        mvc.perform(callbackWithPartySize(keys.issue(), raw).param("cf-turnstile-response", "challenge"))
                .andExpect(status().isSeeOther());

        var id = storedSnapshots().getFirst().inquiryId();
        assertThat(service.detail(id).orElseThrow().snapshot().partySize()).isEqualTo(Integer.parseInt(raw));
    }

    @ParameterizedTest
    @ValueSource(strings = {"1000", "", "0", "-1", "1.5", "many", "1e2", "2147483648", "١", "+1", " 1", "0x1"})
    void shouldRejectInvalidTravelerCountsAndRedisplayRawInput(String raw) throws Exception {
        mvc.perform(callbackWithPartySize(keys.issue(), raw).param("cf-turnstile-response", "challenge"))
                .andExpect(status().isBadRequest())
                .andExpect(content().string(containsString("aria-describedby=\"partySize-error\"")))
                .andExpect(content().string(containsString("name=\"partySize\" value=\"" + raw + "\"")))
                .andExpect(content().string(containsString("type=\"text\"")));
        assertThat(count("inquiry")).isZero();
        verifyNoInteractions(turnstile);
    }

    @Test
    void shouldReplayAndRenderACommittedHistoricalCountAboveTheNewLimit() throws Exception {
        String key = keys.issue();
        var committed = submit(form(key, "Armenia", ContactMethod.EMAIL, "a@example.com", true, true), "challenge");
        jdbc.sql("UPDATE inquiry_snapshot SET payload = jsonb_set(payload, '{partySize}', '1000') WHERE inquiry_id = ?")
                .param(committed.inquiryId()).update();

        mvc.perform(callbackWithPartySize(key, "1000")).andExpect(status().isSeeOther())
                .andExpect(redirectedUrl("/callback/confirmation/" + committed.submissionUuid()));
        mvc.perform(callbackWithPartySize(key, "1001")).andExpect(status().isConflict());
        assertThat(service.detail(committed.inquiryId()).orElseThrow().snapshot().partySize()).isEqualTo(1000);
        assertThat(renderSnapshot(committed.inquiryId(), provision("historical-agent", "agent"))).contains(">1000<");
        assertThat(count("lead_notification")).isEqualTo(1);
        verify(turnstile).verify("challenge");
        verifyNoMoreInteractions(turnstile);
    }

    @Test
    void shouldBindConsentNoticeToTheSignedKeyAndWriteOnlyVersionOneSnapshotFields() {
        String key = keys.issue();
        String tampered = key.replace("~1~", "~2~");
        assertThatThrownBy(() -> submit(form(tampered, "Armenia", ContactMethod.EMAIL,
                "a@example.com", true, true), "challenge")).hasMessage("inquiry.error.refresh");
        verifyNoInteractions(turnstile);

        submit(form(key, "Armenia", ContactMethod.EMAIL, "a@example.com", true, true), "challenge");
        assertThat(jdbc.sql("""
                SELECT schema_version FROM inquiry_snapshot
                WHERE payload = '{"destination":"Armenia","partySize":2,"preferredMonth":"2027-05"}'::jsonb
                """).query(Integer.class).single()).isEqualTo(1);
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
    @CsvSource({"startDate,2027-05-01,DATE,PRICE", "preferredMonth,2027-05,MONTH,PRICE",
            "preferredMonth,2027-06,MONTH,REQUEST_QUOTE"})
    void shouldPrefillPackageAndFreezeSubmissionTimeEstimate(String field, String value,
                                                             String basis, String kind) throws Exception {
        var rate = publishedPackage();
        long tour = rate.template().id();
        String priceParameter = field.equals("startDate") ? "date" : "month";
        boolean priced = kind.equals("PRICE");
        mvc.perform(get("/tours/{id}/price", tour).param("lang", "en").param(priceParameter, value))
                .andExpect(content().string(containsString(priced ? "150,000 AMD" : "Request a quote")));
        var page = mvc.perform(get("/callback").param("lang", "en")
                        .param("tourTemplateId", Long.toString(tour)).param(field, value))
                .andExpect(content().string(containsString("name=\"tourTemplateId\" value=\"" + tour + "\"")))
                .andExpect(content().string(containsString("name=\"" + field + "\" value=\"" + value + "\"")))
                .andExpect(content().string(containsString("href=\"/callback?tourTemplateId=" + tour
                        + "&amp;" + field + "=" + value + "&amp;lang=ru\"")))
                .andExpect(content().string(containsString("Spring hike")))
                .andExpect(content().string(containsString("Day 1: Forest trail")))
                .andExpect(content().string(containsString(priced ? "150,000 AMD" : "Request a quote")))
                .andReturn().getModelAndView();
        String key = ((InquiryForm) page.getModel().get("inquiryForm")).submissionKey();
        updatePrice(rate.id(), 180000L);
        var request = packageRequest(key, tour, "en").param(field, value)
                .param("amd", "1").param("title", "Untrusted title");
        if (field.equals("startDate")) {
            request.param("endDate", "2027-06-10");
        }
        String location = mvc.perform(request).andExpect(status().isSeeOther())
                .andReturn().getResponse().getRedirectedUrl();
        mvc.perform(get(location).param("lang", "en"))
                .andExpect(content().string(priced ? not(containsString("Quote requested"))
                        : containsString("Quote requested")));
        var row = entityManager.createQuery("select s from SnapshotRow s", SnapshotRow.class).getSingleResult();
        var payload = json.readTree(row.payload);
        assertThat(row.version).isEqualTo(2);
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
        mvc.perform(get("/staff/agent/inquiries/{id}", row.inquiryId)
                        .with(user(provision("agent-" + basis + kind, "agent"))).param("lang", "en"))
                .andExpect(content().string(containsString("Spring hike")))
                .andExpect(content().string(containsString(priced ? "180,000 AMD" : "Manual quote required")));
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
        String region = createEditorTag(session, "lori", "REGION", "Lori");
        String newTour = "/staff/editor/tours/new";
        mvc.perform(post(newTour).with(user(agent)).with(csrf())
                        .param("pace", "RELAXED").param("suitableMonths", "5").param("tagIds", interest, region))
                .andExpect(status().isForbidden());
        String tour = mvc.perform(editorPost(newTour, session)
                        .param("pace", "RELAXED").param("suitableMonths", "5").param("tagIds", interest, region))
                .andExpect(status().isFound()).andReturn().getResponse().getRedirectedUrl();
        assertThat(tour).matches("/staff/editor/tours/[0-9]+");
        long tourId = Long.parseLong(tour.substring(tour.lastIndexOf('/') + 1));
        assertThat(entityManager.createQuery("""
                select tag.code from TourTemplate t join t.tags tag where t.id = :tourId
                """, String.class).setParameter("tourId", tourId).getResultList())
                .containsExactlyInAnyOrder("forest-walking", "lori");
        String detail = "/tours/" + tourId;
        String translation = tour + "/translations/EN";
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
        long rateId = entityManager.createQuery("""
                select r.id from SeasonalRate r where r.template.id = :tourId
                """, Long.class).setParameter("tourId", tourId).getSingleResult();
        mvc.perform(packageRequest(keys.issue(), tourId, "en").param("preferredMonth", "2027-05"))
                .andExpect(status().isSeeOther());
        var originalSnapshots = storedSnapshots();
        assertThat(originalSnapshots).extracting(StoredSnapshot::version).containsExactly(1, 2);
        assertThat(originalSnapshots.getFirst().inquiryId()).isEqualTo(legacyInquiryId);

        mvc.perform(editorPost(tour, session).param("revision", editorRevision(tour, session))
                        .param("pace", "ACTIVE").param("suitableMonths", "5", "6").param("tagIds", interest, region))
                .andExpect(redirectedUrl(tour));
        mvc.perform(get(detail).param("lang", "en"))
                .andExpect(content().string(containsString(">Active</dd>")));
        assertThat(storedSnapshots()).isEqualTo(originalSnapshots);

        saveEditorCopy(session, translation, "Revised forest walk");
        mvc.perform(get(detail).param("lang", "en"))
                .andExpect(content().string(containsString("Revised forest walk")));
        assertThat(storedSnapshots()).isEqualTo(originalSnapshots);

        String editRate = rates + "/" + rateId;
        mvc.perform(editorRate(editRate, session, "2027-05-01", "2027-05-31", "175000")
                        .param("revision", editorRevision(editRate, session)))
                .andExpect(redirectedUrl(rates));
        mvc.perform(get(detail + "/price").param("lang", "en").param("month", "2027-05"))
                .andExpect(status().isOk()).andExpect(content().string(containsString("175,000 AMD")));
        assertThat(storedSnapshots()).isEqualTo(originalSnapshots);

        mvc.perform(editorPost(translation + "/withdraw", session)
                        .param("revision", editorRevision(translation, session)))
                .andExpect(redirectedUrl(translation));
        for (String language : List.of("hy", "en", "ru")) {
            assertTourUnavailable(detail, language);
        }
        assertThat(storedSnapshots()).isEqualTo(originalSnapshots);
        mvc.perform(get("/staff/agent/inquiries/{id}", legacyInquiryId).with(user(agent)).param("lang", "en"))
                .andExpect(status().isOk()).andExpect(content().string(containsString("Armenia")))
                .andExpect(content().string(not(containsString("Estimated package price"))));
        mvc.perform(get("/staff/agent/inquiries/{id}", originalSnapshots.getLast().inquiryId())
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
        assertThat(path).matches("/staff/editor/tags/[0-9]+");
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

    @Test
    void shouldDecodeAndRenderHistoricalSnapshotPayloads() throws Exception {
        String agent = provision("historical-snapshot-agent", "AGENT");
        long v1 = storeHistoricalSnapshot(1, """
                {"destination":"Historic destination","partySize":2,"preferredMonth":"2027-05"}
                """);
        long v2 = storeHistoricalSnapshot(2, """
                {"destination":"Armenia","partySize":3,"startDate":"2027-06-01","endDate":"2027-06-07",
                 "tour":{"templateId":999,"language":"EN","title":"Archived package"},
                 "estimate":{"kind":"PRICE","amd":120000,"rateId":88,"basis":"DATE"}}
                """);

        var legacy = service.detail(v1).orElseThrow();
        assertThat(legacy.schemaVersion()).isEqualTo(1);
        assertThat(legacy.snapshot()).isEqualTo(new InquirySnapshot("Historic destination", 2, null, null, "2027-05"));
        var directPackage = service.detail(v2).orElseThrow();
        assertThat(directPackage.schemaVersion()).isEqualTo(2);
        assertThat(directPackage.snapshot().tour().templateId()).isEqualTo(999);
        assertThat(directPackage.snapshot().estimate()).isEqualTo(new Estimate(Kind.PRICE, 120000L, 88L, Basis.DATE));
        assertThat(renderSnapshot(v1, agent)).contains("Historic destination", "2027-05")
                .doesNotContain("Estimated package price", "Questionnaire profile");
        assertThat(renderSnapshot(v2, agent)).contains("Archived package", "120,000 AMD", "2027-06-01")
                .doesNotContain("Questionnaire profile", "Ranked tour matches", "Adjusted estimate");
    }

    private static String formValue(String html, String name) {
        var field = Pattern.compile("name=\"" + Pattern.quote(name) + "\" value=\"([^\"]+)\"").matcher(html);
        assertThat(field.find()).as("rendered field %s", name).isTrue();
        return HtmlUtils.htmlUnescape(field.group(1));
    }

    private static URI renderedLink(String html, String path) {
        var href = Pattern.compile("href=\"(" + Pattern.quote(path) + "(?:\\?[^\"]*)?)\"").matcher(html);
        assertThat(href.find()).as("rendered link to %s", path).isTrue();
        return URI.create(HtmlUtils.htmlUnescape(href.group(1)));
    }

    @Test
    void shouldDecodeAndRenderBothPreSliceSevenVersionThreeSnapshotShapes() throws Exception {
        String agent = provision("historical-assisted-snapshot-agent", "AGENT");
        // Keep these payloads independent of the current snapshot writer.
        long selectedTour = storeHistoricalSnapshot(3, """
                {
                  "destination":"Armenia","partySize":2,"preferredMonth":"2027-05",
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
                  "itinerary":"Day 1: Museum visit",
                  "choices":[
                    {"key":"museum","kind":"SUBSTITUTION","activityKey":"first-stop","label":"Museum visit","deltaAmd":-5000},
                    {"key":"picnic","kind":"EXTRA","label":"Picnic lunch","deltaAmd":3000}
                  ],
                  "adjustedEstimate":{"kind":"PRICE","partyTotalAmd":118000,"perPersonAmd":59000}
                }
                """);
        long referral = storeHistoricalSnapshot(3, """
                {
                  "destination":"Armenia","partySize":2,"startDate":"2027-06-01","endDate":"2027-06-07",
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
        assertThat(renderSnapshot(selectedTour, agent))
                .contains("Archived heritage tour", "Cultural heritage", "Historic sites",
                        "Day 1: Museum visit", "Picnic lunch", "120,000 AMD", "118,000 AMD", "59,000 AMD");

        var referralSnapshot = service.detail(referral).orElseThrow().snapshot();
        assertThat(referralSnapshot.service()).isNull();
        assertThat(referralSnapshot.selectedOptionKeys()).isEmpty();
        assertThat(renderSnapshot(referral, agent))
                .contains("Relaxed", "2027-06-07", "No tours matched the submitted preferences.")
                .doesNotContain("Estimated package price", "Adjusted estimate");
    }

    @Test
    void shouldRejectAnUnsupportedStoredSnapshotVersion() {
        long id = storeHistoricalSnapshot(5, """
                {"destination":"Armenia","partySize":2,"preferredMonth":"2027-05"}
                """);

        assertThatThrownBy(() -> service.detail(id))
                .isInstanceOf(IllegalStateException.class).hasMessage("Unsupported Inquiry Snapshot version 5");
    }

    @Test
    void shouldRejectMissingSnapshotVersionAndMissingServiceInVersionFour() {
        assertThatThrownBy(() -> InquirySnapshot.decode(null, "{}", json))
                .isInstanceOf(IllegalStateException.class).hasMessage("Unsupported Inquiry Snapshot version null");
        long id = storeHistoricalSnapshot(4, """
                {"destination":"Armenia","partySize":2,"preferredMonth":"2027-05"}
                """);
        assertThatThrownBy(() -> service.detail(id))
                .isInstanceOf(IllegalStateException.class).hasMessage("Inquiry Snapshot version 4 requires a service");
    }

    @Test
    void shouldFollowAnEditorPublishedServiceFromItsListCardToTheFrozenAgentDetail() throws Exception {
        String editor = provision("published-service-editor", "editor");
        String root = "/staff/editor/services";
        String shared = mvc.perform(post(root).with(user(editor)).with(csrf())
                        .param("serviceKey", "published-journey").param("order", "0"))
                .andExpect(status().is3xxRedirection()).andReturn().getResponse().getRedirectedUrl();
        String id = shared.substring(root.length() + 1);
        String translation = shared + "/translations/EN";
        String title = "Travel document assistance";
        saveServiceCopy(translation, editor, title);
        mvc.perform(post(translation + "/publish").with(user(editor)).with(csrf())
                        .param("revision", serviceCopyRevision(translation, editor)))
                .andExpect(redirectedUrl(translation));

        String publicPath = "/services/" + id;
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
        String form = mvc.perform(get(renderedLink(detail, "/callback")).cookie(new Cookie("language", "ru")))
                .andExpect(status().isOk()).andExpect(content().string(containsString(title)))
                .andReturn().getResponse().getContentAsString();
        String confirmation = mvc.perform(serviceRequest(formValue(form, "submissionKey"),
                        Long.valueOf(formValue(form, "serviceId")), formValue(form, "lang")))
                .andExpect(status().isSeeOther()).andReturn().getResponse().getRedirectedUrl();
        mvc.perform(get(confirmation)).andExpect(status().isOk());

        saveServiceCopy(translation, editor, "Renamed document assistance");
        mvc.perform(get(detailLink)).andExpect(content().string(containsString("Renamed document assistance")));
        var stored = storedSnapshots().getFirst();
        assertThat(stored.version()).isEqualTo(4);
        assertThat(renderSnapshot(stored.inquiryId(), provision("published-service-agent", "agent")))
                .contains(title + " (#" + id + ", EN)")
                .doesNotContain("Renamed document assistance");
    }

    @Test
    void shouldRefreshAnExpiredKeyInTheSelectedServiceAndFormLanguage() throws Exception {
        long selected = publishService("expired-key", TourLanguage.EN, "Service to refresh");
        String form = mvc.perform(get("/callback").param("serviceId", Long.toString(selected)).param("lang", "en"))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        String expiredKey = formValue(form, "submissionKey");
        fixClockAt(NOW.plus(Duration.ofHours(24)));

        String rejection = mvc.perform(serviceRequest(expiredKey, selected, formValue(form, "lang")))
                .andExpect(status().isBadRequest()).andExpect(view().name("inquiry-refresh"))
                .andReturn().getResponse().getContentAsString();
        verifyNoInteractions(turnstile);
        URI refreshLink = renderedLink(rejection, "/callback");
        String refreshed = mvc.perform(get(refreshLink).cookie(new Cookie("language", "ru")))
                .andExpect(status().isOk()).andExpect(content().string(containsString("Service to refresh")))
                .andReturn().getResponse().getContentAsString();
        String freshKey = formValue(refreshed, "submissionKey");
        assertThat(freshKey).isNotEqualTo(expiredKey);
        mvc.perform(serviceRequest(freshKey, Long.valueOf(formValue(refreshed, "serviceId")),
                formValue(refreshed, "lang"))).andExpect(status().isSeeOther());
        assertThat(service.detail(storedSnapshots().getFirst().inquiryId()).orElseThrow().snapshot().service())
                .isEqualTo(new ServiceSelection(selected, TourLanguage.EN, "Service to refresh"));

        withdrawService(selected);
        mvc.perform(get(refreshLink)).andExpect(status().isNotFound());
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
    @CsvSource({"visa,HY,Visa assistance", "guided,EN,Guided tours", "roadmap,RU,Personalized roadmaps"})
    void shouldFreezeServiceAndReplayAfterRenameAndWithdrawal(String kind, TourLanguage language, String title)
            throws Exception {
        long selected = publishService(kind, language, title);
        long other = publishService("other", language, "Other service");
        String key = keys.issue();
        String lang = language == TourLanguage.HY ? null : language.name().toLowerCase(Locale.ROOT);
        String confirmation = mvc.perform(serviceRequest(key, selected, lang))
                .andExpect(status().isSeeOther()).andReturn().getResponse().getRedirectedUrl();
        var stored = entityManager.createQuery("select s from SnapshotRow s", SnapshotRow.class).getSingleResult();
        assertThat(stored.version).isEqualTo(4);
        assertThat(json.readTree(stored.payload)).isEqualTo(json.readTree("""
                {"destination":"Armenia","partySize":4,"preferredMonth":"2027-05",
                 "service":{"serviceId":%d,"language":"%s","title":"%s"}}
                """.formatted(selected, language, title)));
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
                .contains(title + " (#" + selected + ", " + language + ")")
                .doesNotContain("Renamed service", "Estimated package price", "Questionnaire profile");
        assertThat(entityManager.find(SnapshotRow.class, stored.inquiryId).payload).isEqualTo(stored.payload);
        assertThat(count("inquiry")).isOne();
        assertThat(count("lead_notification")).isOne();
        verifyNoInteractions(showcase, catalog, pricing, turnstile);
    }

    @Test
    void shouldRejectUnavailableServiceBeforeTurnstileAndPreserveTheReservationKey() throws Exception {
        long selected = publishService("withdrawal", TourLanguage.EN, "Service to withdraw");
        String page = mvc.perform(get("/callback").param("serviceId", Long.toString(selected)).param("lang", "en"))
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
        for (var change : Map.of("destination", "Gyumri", "travelerName", "Another traveler",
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
        verifyNoInteractions(turnstile, showcase);
    }

    @Test
    void shouldRejectMixedAndAssistedServiceSelectionsBeforeLookup() throws Exception {
        long selected = publishService("mixed", TourLanguage.EN, "Service");
        mvc.perform(serviceRequest(keys.issue(), selected, "en").param("tourTemplateId", "1"))
                .andExpect(status().isBadRequest());
        mvc.perform(serviceRequest(keys.issue(UUID.randomUUID(), null), selected, "en"))
                .andExpect(status().isBadRequest());
        mvc.perform(serviceRequest(keys.issue(UUID.randomUUID(), 1L), selected, "en").param("tourTemplateId", "1"))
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
        verify(showcase).detail(anyLong(), eq(Locale.ENGLISH));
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
        long id = jdbc.sql("INSERT INTO service_template (service_key, display_order) VALUES (:key, 0) RETURNING id")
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

    private MockHttpServletRequestBuilder serviceRequest(String key, Long selected, String language) {
        var request = post("/callback").with(csrf()).param("submissionKey", key)
                .param("destination", "Armenia").param("travelerName", "Traveler").param("partySize", "4")
                .param("preferredMonth", "2027-05").param("contactMethod", "EMAIL")
                .param("email", "a@example.com").param("consent", "true").param("cf-turnstile-response", "challenge");
        if (selected != null) {
            request.param("serviceId", selected.toString());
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
        var snapshot = new InquirySnapshot("Armenia", 4, null, null, "2027-05", tour, base, profile,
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
                new AdjustedEstimate(Kind.PRICE, 92002L, 23001L));
        long id = storeSnapshot(snapshot);
        var stored = storedSnapshots().getFirst();
        assertThat(stored.version()).isEqualTo(3);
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
            entityManager.createQuery("update TourTranslation set title = :title where template.id = :id")
                    .setParameter("title", "Revised spring hike").setParameter("id", tourId).executeUpdate();
            entityManager.createQuery("update QuestionnaireScoringWeight set weight = :weight where tagKey = :key")
                    .setParameter("weight", BigDecimal.valueOf(9)).setParameter("key", weightKey).executeUpdate();
        });
        updatePrice(rate.id(), 175000);
        options.update(tourId, optionId, originalOption, new TourOption.Values(TourOption.Kind.EXTRA, null,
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
        var referral = new InquirySnapshot("Armenia", 2, "2027-06-01", "2027-06-08", null,
                null, null, profile, List.of(), null, null, null);
        long referralId = storeSnapshot(referral);
        assertThat(storedSnapshots().getFirst().version()).isEqualTo(3);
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
        var unpriced = new InquirySnapshot("Armenia", 2, "2027-06-01", "2027-06-08", null,
                tour, quote, profile, List.of(new RankedResult(tourId, TourLanguage.EN, tour.title(), List.of(), quote)),
                "Lake excursion", List.of(new Choice("lake", TourOption.Kind.EXTRA, null, "Lake excursion", 7002)),
                new AdjustedEstimate(Kind.REQUEST_QUOTE, null, null));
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
        long tour = heritageTour();
        var lake = new TourOption.Values(TourOption.Kind.EXTRA, null, "Լիճ", "Lake excursion", "Озеро", 7002);
        long lakeId = options.create(tour, "lake", lake);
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

        new TransactionTemplate(transactions).executeWithoutResult(tx -> {
            entityManager.createQuery("""
                    update TourTranslation set title = 'New title', itinerary = 'New itinerary' where template.id = :id
                    """).setParameter("id", tour).executeUpdate();
            entityManager.createQuery("update SeasonalRate set amountAmd = 175000 where template.id = :id")
                    .setParameter("id", tour).executeUpdate();
            entityManager.createQuery("update QuestionnaireScoringWeight set weight = 9 where tagKey = :key")
                    .setParameter("key", new QuestionnaireTagKey(TagCategory.INTEREST, "cultural-heritage")).executeUpdate();
        });
        options.update(tour, lakeId, lake, new TourOption.Values(TourOption.Kind.EXTRA, null,
                "Լիճ", "New excursion", "Озеро", 9000));
        clearInvocations(catalog, pricing);

        String location = mvc.perform(assistedRequest(key, tour, "2027-05").session(session)
                        .param("optionKeys", "museum", "lake", "picnic").param("itineraryReview", reviewToken)
                        .param("partyTotalAmd", "1").param("perPersonAmd", "1").param("deltaAmd", "1"))
                .andExpect(status().isSeeOther()).andReturn().getResponse().getRedirectedUrl();
        mvc.perform(get(location)).andExpect(status().isOk());
        mvc.perform(assistedRequest(key, tour, "2027-05").param("optionKeys", "picnic", "lake", "museum"))
                .andExpect(status().isSeeOther()).andExpect(redirectedUrl(location));
        mvc.perform(assistedRequest(key, tour, "2027-05").param("optionKeys", "lake"))
                .andExpect(status().isConflict());
        mvc.perform(assistedRequest(key, tour, "2027-05").param("optionKeys", "village", "lake", "picnic"))
                .andExpect(status().isConflict());

        var row = storedSnapshots().getFirst();
        var snapshot = service.detail(row.inquiryId()).orElseThrow().snapshot();
        assertThat(row.version()).isEqualTo(3);
        assertThat(snapshot.tour().title()).isEqualTo("Heritage route");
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
        verifyNoInteractions(catalog, pricing);
        assertThat(renderSnapshot(row.inquiryId(), provision("assisted-agent", "AGENT")))
                .contains("Heritage route", "Day 1: Museum visit", "Lake excursion", "110,002 AMD", "27,501 AMD")
                .doesNotContain("Village walk", "Forest trail", "New title", "New itinerary", "New excursion", "175,000 AMD");
    }

    @Test
    void shouldSubmitAnUnpricedItineraryAndResolveConcurrentIdenticalAndChangedRetries() throws Exception {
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
        long tour = mayTour("natural-landscapes");
        var session = displayResults("natural-landscapes", "2027-06");
        var page = mvc.perform(selectResultOptions(session, tour)).andExpect(status().isOk())
                .andExpect(content().string(containsString("Request a quote"))).andReturn();
        var link = Pattern.compile("href=\"(/callback\\?[^\"]*tourTemplateId=" + tour + "(?:&amp;[^\"]*)?)\"")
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
        var session = displayResults("local-cuisine", "2027-05");
        var displayed = QuestionnaireSession.displayedResult(session);
        assertThat(displayed.shortlist().tours()).isEmpty();
        mvc.perform(get("/callback").param("questionnaire", "true")).andExpect(redirectedUrl("/questionnaire"));
        String key = assistedKey(session, null);
        mvc.perform(assistedRequest(key, null, "2027-05").session(session).param("optionKeys", "lake"))
                .andExpect(status().isBadRequest());
        verifyNoInteractions(turnstile);
        mvc.perform(assistedRequest(key, null, "2027-05").session(session)).andExpect(status().isSeeOther());

        var row = storedSnapshots().getFirst();
        assertThat(row.version()).isEqualTo(3);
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
    void shouldCountAttributedInquiriesAndBookingsOnceInTheOriginalCompletionCohort() throws Exception {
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

    private UUID attributedCompletion() {
        return entityManager.createQuery("select i.questionnaireCompletionId from Inquiry i", UUID.class)
                .getSingleResult();
    }

    private long heritageTour() {
        return mayTour("cultural-heritage");
    }

    private long mayTour(String interest) {
        return new TransactionTemplate(transactions).execute(tx -> {
            var tag = entityManager.createQuery("select t from Tag t where t.code = :interest", Tag.class)
                    .setParameter("interest", interest).getSingleResult();
            var tour = new TourTemplate(TourPace.RELAXED, Set.of(tag), Set.of());
            entityManager.persist(tour);
            entityManager.persist(new TourTranslation(tour, TourLanguage.EN, TranslationStatus.PUBLISHED,
                    "Heritage route", "Summary", "Travelers", "Picnic", "Day 1: [[forest-trail|Forest trail]]"));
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
                .param("templateId", Long.toString(tour)).param("partySize", "4").param("optionKeys", optionKeys);
    }

    private String assistedKey(MockHttpSession session, Long tour) throws Exception {
        return assistedForm(session, tour).submissionKey();
    }

    private InquiryForm assistedForm(MockHttpSession session, Long tour) throws Exception {
        var request = get("/callback").session(session).cookie(new Cookie("language", "en")).param("questionnaire", "true");
        request.param("revision", QuestionnaireSession.displayedResult(session).shortlist().revision().toString());
        if (tour != null) {
            request.param("tourTemplateId", tour.toString())
                    .param("selectionRevision", QuestionnaireSession.displayedResult(session).selection(tour).revision());
        }
        var page = mvc.perform(request).andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store")).andReturn().getModelAndView();
        return (InquiryForm) page.getModel().get("inquiryForm");
    }

    private MockHttpServletRequestBuilder assistedRequest(String key, Long tour, String month) {
        var request = post("/callback").with(csrf()).cookie(new Cookie("language", "en"))
                .param("submissionKey", key).param("destination", "Armenia").param("travelerName", "Traveler")
                .param("partySize", "4").param("preferredMonth", month).param("contactMethod", "EMAIL")
                .param("email", "a@example.com").param("consent", "true").param("cf-turnstile-response", "challenge");
        return tour == null ? request : request.param("tourTemplateId", tour.toString());
    }

    private long storeHistoricalSnapshot(int version, String payload) {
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
        return mvc.perform(get("/staff/agent/inquiries/{id}", id).with(user(agent)).param("lang", "en"))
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
                    entityManager.createQuery("update TourTranslation set title = :title where template.id = :id")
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
        String detail = "/staff/agent/inquiries/" + row.inquiryId;
        String agent = provision("frozen-package-agent", "agent");
        var originalDetail = mvc.perform(get(detail).with(user(agent)).param("lang", "en"))
                .andExpect(content().string(containsString("Spring hike")))
                .andExpect(content().string(containsString("150,000 AMD")))
                .andReturn().getResponse().getContentAsString();
        updatePrice(rate.id(), 90000);
        new TransactionTemplate(transactions).executeWithoutResult(tx -> entityManager.createQuery("""
                        update TourTranslation set status = :status, title = :title where template.id = :tour
                        """).setParameter("status", TranslationStatus.WITHDRAWN)
                .setParameter("title", "New title").setParameter("tour", tour).executeUpdate());
        clearInvocations(catalog, pricing);
        mvc.perform(packageRequest(key, tour, "ru").param("preferredMonth", "2027-05"))
                .andExpect(status().isSeeOther()).andExpect(redirectedUrl(location));
        verifyNoInteractions(catalog, pricing);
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
    void shouldRejectDraftTranslationEvenWhenAnotherLanguageIsPublished() throws Exception {
        var tour = publishedPackage().template();
        new TransactionTemplate(transactions).executeWithoutResult(tx -> entityManager.persist(
                new TourTranslation(tour, TourLanguage.RU, TranslationStatus.DRAFT, "Черновик",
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
        return post("/callback").with(csrf()).param("submissionKey", key).cookie(new Cookie("language", lang))
                .param("tourTemplateId", Long.toString(tour)).param("destination", "Armenia")
                .param("travelerName", "Traveler").param("partySize", "3").param("contactMethod", "EMAIL")
                .param("email", "a@example.com").param("consent", "true").param("cf-turnstile-response", "challenge");
    }

    private SeasonalRate publishedPackage() {
        return new TransactionTemplate(transactions).execute(tx -> {
            var tour = new TourTemplate(TourPace.RELAXED, Set.of(), Set.of());
            entityManager.persist(tour);
            entityManager.persist(new TourTranslation(tour, TourLanguage.EN, TranslationStatus.PUBLISHED,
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
        var form = form(keys.issue(), "Armenia", ContactMethod.EMAIL, "a@example.com", true, false);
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
        submit(form(keys.issue(), "Armenia", ContactMethod.EMAIL, "a@example.com", true, true), "challenge");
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
        long first = submit(form(keys.issue(), "First", ContactMethod.EMAIL,
                "a@example.com", true, true), "challenge").inquiryId();
        long second = submit(form(keys.issue(), "Second", ContactMethod.EMAIL,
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
        var confirmation = submit(form(keys.issue(), "Armenia", ContactMethod.EMAIL,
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
                .andExpect(content().string(containsString("Callback request received")))
                .andExpect(content().string(containsString("An agent will follow up by email.")))
                .andExpect(content().string(not(containsString("a@example.com"))));
        mvc.perform(submitted).andExpect(status().isSeeOther()).andExpect(redirectedUrl(location));
        mvc.perform(post("/callback").with(csrf()).cookie(new Cookie("language", "en"))
                        .param("submissionKey", key).param("destination", "Georgia")
                        .param("travelerName", "Traveler").param("partySize", "2").param("preferredMonth", "2027-05")
                        .param("contactMethod", "EMAIL").param("email", "a@example.com").param("consent", "true"))
                .andExpect(status().isConflict()).andExpect(view().name("inquiry-refresh"))
                .andExpect(content().string(containsString("This request differs from the one we already received.")))
                .andExpect(content().string(containsString("Start a new request")));
        verify(turnstile, times(1)).verify("challenge");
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
        mvc.perform(get(detail).with(user(agent)).param("lang", "en")).andExpect(status().isOk())
                .andExpect(content().string(containsString("a@example.com")))
                .andExpect(content().string(containsString("Armenia")))
                .andExpect(content().string(containsString("2027-05")))
                .andExpect(content().string(not(containsString("Estimated package price"))));
    }

    @Test
    void shouldRetainSignedKeyAndLocalizeMvcBindingErrorsUntilTheFormExpires() throws Exception {
        String key = keys.issue();
        var language = mvc.perform(get("/callback").param("lang", "en"))
                .andExpect(content().string(not(containsString("checked=\"checked\""))))
                .andExpect(content().string(containsString("id=\"preferredMonth-help\"")))
                .andExpect(content().string(containsString("/assets/inquiry-dates.js")))
                .andExpect(content().string(containsString("name=\"lang\" value=\"en\"")))
                .andExpect(content().string(containsString("<fieldset class=\"min-w-0 space-y-4\" id=\"exact-travel-dates\"")))
                .andExpect(content().string(containsString("<fieldset class=\"min-w-0\" id=\"preferred-travel-month\"")))
                .andReturn().getResponse().getCookie("language");
        mvc.perform(post("/callback").with(csrf()).cookie(language)
                        .param("submissionKey", key).param("destination", "Armenia").param("partySize", "many"))
                .andExpect(status().isBadRequest())
                .andExpect(content().string(containsString("Enter a whole number from 1 to 999 using digits 0–9.")))
                .andExpect(content().string(containsString("aria-describedby=\"partySize-error\"")))
                .andExpect(content().string(containsString("id=\"partySize-error\"")))
                .andExpect(content().string(containsString("href=\"#partySize\"")))
                .andExpect(content().string(containsString("name=\"partySize\" value=\"many\"")))
                .andExpect(content().string(containsString("name=\"destination\" value=\"Armenia\"")))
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
                        .param("submissionKey", key).param("destination", "Armenia").param("travelerName", "Traveler")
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
                .andExpect(content().string(containsString("name=\"telegram\" value=\"unused contact\"")))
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

        assertThat(handling.transition(id, agent, from, to)).isEqualTo(SUCCESS);
        var updated = workflow.findById(id).orElseThrow();
        assertThat(updated.status()).isEqualTo(to);
        assertThat(updated.closedAt()).isEqualTo(to.closed() ? NOW : null);

        when(clock.instant()).thenReturn(NOW.plusSeconds(1));
        assertThat(handling.transition(id, agent, from, to)).isEqualTo(CONFLICT);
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
                assertThat(handling.transition(id, agent, from, to))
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
        assertThat(handling.claim(id, null)).isEqualTo(FORBIDDEN);
        assertThat(handling.claim(id, editor)).isEqualTo(FORBIDDEN);
        assertThat(handling.claim(id, disabled)).isEqualTo(FORBIDDEN);
        assertThat(handling.claim(id, agent)).isEqualTo(SUCCESS);
        assertThat(handling.transition(id, other, CLAIMED, CONTACTED)).isEqualTo(FORBIDDEN);

        long agentId = accounts.findEnabledAgent(agent).orElseThrow().id();
        accounts.disable(agent);
        assertThat(handling.transition(id, agent, CLAIMED, CONTACTED)).isEqualTo(FORBIDDEN);
        new TransactionTemplate(transactions).executeWithoutResult(transaction ->
                assertThat(workflow.findById(id).orElseThrow().assignedTo(agentId)).isTrue());

        long dualId = submitInquiry();
        assertThat(handling.claim(dualId, dual)).isEqualTo(SUCCESS);
        assertThat(handling.transition(dualId, dual, CLAIMED, CONTACTED)).isEqualTo(SUCCESS);
        assertThat(handling.queue(dual)).extracting(InquiryHandlingService.QueueEntry::status)
                .containsExactly(CLAIMED, CONTACTED);
    }

    @Test
    void shouldHaveExactlyOneWinnerWhenAgentsClaimConcurrently() throws Exception {
        long id = submitInquiry();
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
                var result = handling.claim(id, winner);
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
                    competingResults.add(executor.submit(() -> handling.claim(id, login)));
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
    void shouldEnforceMvcAccessAndRenderRefreshedDetailFragmentForLostClaim() throws Exception {
        String agent = provision("mvc-claim-winner", "agent");
        String other = provision("mvc-claim-loser", "agent", "editor");
        String editor = provision("mvc-claim-editor", "editor");
        String queue = "/staff/agent/inquiries";
        mvc.perform(get(queue).with(user(agent)).param("lang", "en"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("There are no open inquiries.")));
        long id = submitInquiry();
        String path = queue + "/" + id;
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
                .andExpect(content().string(containsString("Queued")))
                .andExpect(content().string(containsString("Armenia")))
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
        var submission = submit(form(keys.issue(), "Armenia", ContactMethod.EMAIL, "a@example.com", true, true),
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
        assertThat(handling.queue(agent)).extracting(InquiryHandlingService.QueueEntry::id)
                .containsExactlyElementsOf(ids.subList(0, 3));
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
        return submit(form(keys.issue(), "Armenia", ContactMethod.EMAIL, "a@example.com", true, true),
                "challenge").inquiryId();
    }

    private void advanceTo(long id, String agent, InquiryStatus status) {
        if (status == QUEUED) {
            return;
        }
        assertThat(handling.claim(id, agent)).isEqualTo(SUCCESS);
        if (status == DECLINED) {
            assertThat(handling.transition(id, agent, CLAIMED, DECLINED)).isEqualTo(SUCCESS);
        }
        if (status == CONTACTED || status == BOOKED) {
            assertThat(handling.transition(id, agent, CLAIMED, CONTACTED)).isEqualTo(SUCCESS);
        }
        if (status == BOOKED) {
            assertThat(handling.transition(id, agent, CONTACTED, BOOKED)).isEqualTo(SUCCESS);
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
        return new InquiryForm(key, destination, "Traveler", 2,
                month ? null : LocalDate.parse("2027-05-01"), month ? null : LocalDate.parse("2027-05-10"),
                month ? YearMonth.parse("2027-05") : null, method,
                method == ContactMethod.EMAIL ? contact : "invalid unused email",
                method == ContactMethod.TELEGRAM ? contact : "invalid unused Telegram",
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
