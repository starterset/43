package am.mghon._43.media;

import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.core.env.MapPropertySource;
import org.springframework.mock.web.MockMultipartFile;

import java.io.IOException;
import java.io.InputStream;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

class MediaProcessingQueueTests {
    private static void verifyQueue(Map<String, Object> properties, int active, int waiting,
                                    int waitSeconds, int retrySeconds) throws Exception {
        try (var context = new AnnotationConfigApplicationContext()) {
            context.getEnvironment().getPropertySources().addFirst(new MapPropertySource("limits", properties));
            context.register(MediaUpload.class);
            context.refresh();
            var uploads = context.getBean(MediaUpload.class);
            var processing = new CountDownLatch(active);
            var release = new CountDownLatch(1);
            List<Worker> activeWorkers = new ArrayList<>();
            List<Worker> queued = new ArrayList<>();
            try {
                for (int index = 0; index < active; index++) {
                    activeWorkers.add(start(uploads, new BlockingFile(processing, release)));
                }
                assertThat(processing.await(5, TimeUnit.SECONDS)).isTrue();

                for (int index = 0; index < waiting; index++) {
                    Worker worker = start(uploads, new MockMultipartFile("inlineImage", "waiting.png",
                            "image/png", new byte[]{1}));
                    queued.add(worker);
                    awaitWaiting(worker);
                }

                var rejected = start(uploads, new MockMultipartFile("inlineImage", "extra.png",
                        "image/png", new byte[]{1}));
                assertThat(rejected.result().get(700, TimeUnit.MILLISECONDS).retrySeconds()).isEqualTo(retrySeconds);

                for (Worker worker : queued) {
                    var completed = worker.result().get(waitSeconds + 5, TimeUnit.SECONDS);
                    assertThat(completed.retrySeconds()).isEqualTo(retrySeconds);
                    assertThat(completed.elapsed()).isGreaterThanOrEqualTo(Duration.ofMillis(waitSeconds * 1000L - 100));
                }
            } finally {
                release.countDown();
                for (Worker worker : queued) {
                    worker.thread().interrupt();
                    worker.thread().join(1000);
                }
                for (Worker worker : activeWorkers) {
                    // Invalid image bytes show that the active operation reached processing.
                    assertThat(worker.result().get(5, TimeUnit.SECONDS).retrySeconds()).isZero();
                }
            }
            assertThat(start(uploads, new MockMultipartFile("inlineImage", "next.png", "image/png", new byte[]{1}))
                    .result().get(5, TimeUnit.SECONDS).retrySeconds()).isZero();
        }
    }

    private static Worker start(MediaUpload uploads, MockMultipartFile file) {
        long startedAt = System.nanoTime();
        var result = new FutureTask<>(() -> {
            try {
                uploads.prepareInline(file);
                throw new AssertionError("Expected invalid image bytes");
            } catch (MediaUpload.ProcessingBusy busy) {
                return new Completion(busy.retrySeconds(), Duration.ofNanos(System.nanoTime() - startedAt));
            } catch (ImageUpload.InvalidImage invalid) {
                return new Completion(0, Duration.ofNanos(System.nanoTime() - startedAt));
            }
        });
        Thread thread = Thread.ofVirtual().start(result);
        return new Worker(thread, result);
    }

    private static void awaitWaiting(Worker worker) throws InterruptedException {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(3);
        while (worker.thread().getState() != Thread.State.TIMED_WAITING
                && !worker.result().isDone() && System.nanoTime() < deadline) {
            Thread.sleep(5);
        }
        assertThat(worker.thread().getState()).isEqualTo(Thread.State.TIMED_WAITING);
    }

    @Test
    void shouldDefaultToTwoActiveSlotsFiveWaitersAndFifteenSecondDelays() throws Exception {
        verifyQueue(Map.of(), 2, 5, 15, 15);
    }

    @Test
    void shouldConfigureActiveSlotsWaitingSlotsTimeoutAndRetryDelayIndependently() throws Exception {
        verifyQueue(Map.of("media.processing.slots", "1", "media.processing.queue", "1",
                "media.processing.wait-seconds", "1", "media.processing.retry-seconds", "7"), 1, 1, 1, 7);
    }

    private record Worker(Thread thread, FutureTask<Completion> result) {
    }

    private record Completion(int retrySeconds, Duration elapsed) {
    }

    private static class BlockingFile extends MockMultipartFile {
        private final CountDownLatch processing;
        private final CountDownLatch release;

        BlockingFile(CountDownLatch processing, CountDownLatch release) {
            super("inlineImage", "active.png", "image/png", new byte[]{1});
            this.processing = processing;
            this.release = release;
        }

        @Override
        public InputStream getInputStream() throws IOException {
            processing.countDown();
            try {
                if (!release.await(25, TimeUnit.SECONDS)) {
                    throw new AssertionError("Processing slot was not released by the test");
                }
            } catch (InterruptedException error) {
                Thread.currentThread().interrupt();
                throw new AssertionError(error);
            }
            return super.getInputStream();
        }
    }
}
