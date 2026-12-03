package am.mghon._43.questionnaire;

import am.mghon._43.catalog.*;
import com.zaxxer.hikari.HikariDataSource;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.web.util.WebUtils;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import java.net.CookieManager;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.Mockito.doAnswer;

@Testcontainers
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "inquiry.retention.cron=-", "inquiry.notifications.scheduled=false"
})
class QuestionnaireConcurrencyTests {
    @Container
    static final PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:17-alpine");
    @LocalServerPort
    int port;
    @Autowired
    TagRepository tags;
    @Autowired
    TourTemplateRepository templates;
    @Autowired
    TourTranslationRepository translations;
    @Autowired
    QuestionnaireJourneyRepository journeys;
    @MockitoSpyBean
    QuestionnaireService service;
    @Autowired
    QuestionnaireResultsFilter resultsFilter;
    @Autowired
    HikariDataSource dataSource;

    @DynamicPropertySource
    static void databaseProperties(DynamicPropertyRegistry properties) {
        properties.add("spring.datasource.url", postgres::getJdbcUrl);
        properties.add("spring.datasource.username", postgres::getUsername);
        properties.add("spring.datasource.password", postgres::getPassword);
    }

    @Test
    void shouldWaitForSessionMutexWithoutBorrowingAConnection() throws Exception {
        var request = new MockHttpServletRequest("GET", "/questionnaire/results");
        var mutex = new Object();
        request.getSession().setAttribute(WebUtils.SESSION_MUTEX_ATTRIBUTE, mutex);
        var entered = new CountDownLatch(1);
        var render = new FutureTask<Void>(() -> {
            resultsFilter.doFilter(request, new MockHttpServletResponse(), (incoming, response) -> {
                entered.countDown();
                synchronized (mutex) {
                    assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isTrue();
                }
            });
            return null;
        });
        int connections = dataSource.getHikariPoolMXBean().getActiveConnections();
        Thread worker;
        synchronized (mutex) {
            worker = Thread.ofPlatform().start(render);
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
            while (worker.getState() != Thread.State.BLOCKED && !render.isDone() && System.nanoTime() < deadline) {
                Thread.sleep(10);
            }
            assertThat(worker.getState()).isEqualTo(Thread.State.BLOCKED);
            assertThat(dataSource.getHikariPoolMXBean().getActiveConnections()).isEqualTo(connections);
            assertThat(entered.getCount()).isEqualTo(1L);
        }
        render.get(10, TimeUnit.SECONDS);
        assertThat(entered.getCount()).isZero();
    }


    @Test
    void shouldCountOneStartAndPreserveTheFirstSuccessfulRenderAcrossConcurrentRequests() throws Exception {
        var template = templates.save(new TourTemplate(TourPace.RELAXED,
                Set.copyOf(tags.findByCodeIn(Set.of("cultural-heritage"))), Set.of(5)));
        translations.save(new TourTranslation(template, TourLanguage.EN, TranslationStatus.PUBLISHED,
                "Heritage day trip", "Summary", "Travelers", "Experience", "Itinerary"));
        try (var client = HttpClient.newBuilder().cookieHandler(new CookieManager()).build()) {
            assertThat(get(client, "").statusCode()).isEqualTo(302);
            var page = get(client, "/steps/1");
            var csrf = Pattern.compile("name=\"_csrf\"[^>]*value=\"([^\"]+)\"").matcher(page.body());
            assertThat(csrf.find()).isTrue();
            var firstStep = answer(1, csrf.group(1), "interests", "cultural-heritage");
            var start1 = client.sendAsync(firstStep, HttpResponse.BodyHandlers.ofString());
            var start2 = client.sendAsync(firstStep, HttpResponse.BodyHandlers.ofString());
            assertThat(start1.get().statusCode()).isEqualTo(302);
            assertThat(start2.get().statusCode()).isEqualTo(302);
            assertThat(service.journeyCounts()).isEqualTo(new QuestionnaireService.JourneyCounts(1, 0, 0));
            for (var request : new HttpRequest[]{answer(4, csrf.group(1), "group", "no-preference"),
                    answer(5, csrf.group(1), "region", "no-preference")}) {
                assertThat(client.send(request, HttpResponse.BodyHandlers.ofString()).statusCode()).isEqualTo(302);
            }

            var firstRendered = new CountDownLatch(1);
            var secondRecorded = new CountDownLatch(1);
            var firstId = new AtomicReference<UUID>();
            doAnswer(invocation -> {
                boolean empty = invocation.getArgument(1);
                if (!empty) {
                    firstId.set(invocation.getArgument(0));
                    firstRendered.countDown();
                    // Give the competing render time to overtake an unlocked completion.
                    secondRecorded.await(3, TimeUnit.SECONDS);
                }
                var recorded = invocation.callRealMethod();
                if (empty) {
                    secondRecorded.countDown();
                }
                return recorded;
            }).when(service).recordCompletion(any(UUID.class), anyBoolean());

            var english = client.sendAsync(request("/results?lang=en").build(), HttpResponse.BodyHandlers.ofString());
            assertThat(firstRendered.await(15, TimeUnit.SECONDS)).isTrue();
            var armenian = get(client, "/results?lang=hy");
            assertThat(english.get().body()).contains("Heritage day trip");
            assertThat(armenian.body()).contains("Ձեզ համապատասխան տուրեր").doesNotContain("Heritage day trip");
            assertThat(secondRecorded.await(15, TimeUnit.SECONDS)).isTrue();
            assertThat(journeys.findByOpaqueId(firstId.get()).orElseThrow().zeroMatch()).isFalse();
            assertThat(service.journeyCounts()).isEqualTo(new QuestionnaireService.JourneyCounts(1, 1, 0));
        }
    }

    private HttpResponse<String> get(HttpClient client, String path) throws Exception {
        return client.send(request(path).build(), HttpResponse.BodyHandlers.ofString());
    }

    private HttpRequest answer(int step, String csrf, String question, String choice) {
        var body = "_csrf=" + csrf + "&questionKey=traveler-" + question + "&choices=" + choice;
        return request("/steps/" + step).header("Content-Type", "application/x-www-form-urlencoded")
                .POST(HttpRequest.BodyPublishers.ofString(body)).build();
    }

    private HttpRequest.Builder request(String path) {
        return HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/questionnaire" + path))
                .timeout(Duration.ofSeconds(30));
    }
}
