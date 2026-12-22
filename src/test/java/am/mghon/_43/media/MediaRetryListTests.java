package am.mghon._43.media;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpSession;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class MediaRetryListTests {
    private static final Instant NOW = Instant.parse("2026-12-22T00:00:00Z");

    @Test
    void shouldScopeRetryFilesAndExpireThirtyMinutesAfterRecording() {
        var session = new MockHttpSession();
        var retryList = new MediaRetryList(Clock.fixed(NOW, ZoneOffset.UTC));
        var pending = retryList.recordFailure(session, "editor", MediaService.CoverOwner.ARTICLE, 12,
                List.of("C:\\fakepath\\four.png", "/tmp/five.png"), 15, NOW).pending();
        assertThat(pending.filenames()).containsExactly("four.png", "five.png");

        assertThat(retryList.current(session, "editor", MediaService.CoverOwner.ARTICLE, 12))
                .contains(pending);
        assertThat(retryList.current(session, "another-editor", MediaService.CoverOwner.ARTICLE, 12)).isEmpty();
        assertThat(retryList.current(session, "editor", MediaService.CoverOwner.ARTICLE, 13)).isEmpty();
        assertThat(retryList.current(session, "editor", MediaService.CoverOwner.SERVICE, 12)).isEmpty();

        var beforeExpiry = new MediaRetryList(Clock.fixed(NOW.plus(Duration.ofMinutes(29)), ZoneOffset.UTC));
        assertThat(beforeExpiry.current(session, "editor", MediaService.CoverOwner.ARTICLE, 12)).contains(pending);
        var atExpiry = new MediaRetryList(Clock.fixed(NOW.plus(Duration.ofMinutes(30)), ZoneOffset.UTC));
        assertThat(atExpiry.current(session, "editor", MediaService.CoverOwner.ARTICLE, 12)).isEmpty();
    }

    @Test
    void shouldLeaveNewerRetryUntouchedByStaleRetriesAndCancellations() {
        var session = new MockHttpSession();
        var retryList = new MediaRetryList(Clock.fixed(NOW, ZoneOffset.UTC));
        var previous = retryList.recordFailure(session, "editor", MediaService.CoverOwner.ARTICLE, 12,
                List.of("same.png"), 15, NOW).pending();
        var current = retryList.recordFailure(session, "editor", MediaService.CoverOwner.ARTICLE, 12,
                List.of("same.png"), 15, NOW.plusSeconds(1)).pending();

        assertThat(current.retryId()).isNotEqualTo(previous.retryId());
        var lateFailure = retryList.recordFailure(session, "editor", MediaService.CoverOwner.ARTICLE, 12,
                List.of("same.png"), 15, NOW.plusMillis(500));

        var staleClaim = retryList.claim(session, "editor", MediaService.CoverOwner.ARTICLE, 12,
                previous.retryId());

        assertThat(lateFailure.recorded()).isFalse();
        assertThat(staleClaim.status()).isEqualTo(MediaRetryList.ClaimStatus.STALE);
        assertThat(retryList.cancel(session, "editor", MediaService.CoverOwner.ARTICLE, 12,
                previous.retryId())).isFalse();
        assertThat(retryList.current(session, "editor", MediaService.CoverOwner.ARTICLE, 12)).contains(current);
    }

    @Test
    void shouldKeepNewerListWhenAnOlderInFlightAttemptFinishes() {
        var session = new MockHttpSession();
        var retryList = new MediaRetryList(Clock.fixed(NOW, ZoneOffset.UTC));
        var older = retryList.recordFailure(session, "editor", MediaService.CoverOwner.ARTICLE, 12,
                List.of("same.png"), 0, NOW).pending();
        var claim = retryList.claim(session, "editor", MediaService.CoverOwner.ARTICLE, 12, older.retryId()).claim();
        var newer = retryList.recordFailure(session, "editor", MediaService.CoverOwner.ARTICLE, 12,
                List.of("same.png"), 15, NOW.plusSeconds(1)).pending();

        assertThat(retryList.recordRetryFailure(session, "editor", MediaService.CoverOwner.ARTICLE, 12,
                claim, List.of("same.png"), 15, NOW).recorded()).isFalse();
        assertThat(retryList.recordContinuationFailure(session, "editor", MediaService.CoverOwner.ARTICLE, 12,
                older.retryId(), List.of("same.png"), 15, NOW.plusSeconds(2)).recorded()).isFalse();
        assertThat(retryList.complete(session, "editor", MediaService.CoverOwner.ARTICLE, 12, claim)).isFalse();
        assertThat(retryList.cancel(session, "editor", MediaService.CoverOwner.ARTICLE, 12, older.retryId())).isFalse();
        assertThat(retryList.current(session, "editor", MediaService.CoverOwner.ARTICLE, 12)).contains(newer);
    }

    @Test
    void shouldAllowOnlyOneRetryAndReplaceIdentifierAfterAnInterruptedRetry() {
        var session = new MockHttpSession();
        var writeClock = Clock.fixed(NOW, ZoneOffset.UTC);
        var retryList = new MediaRetryList(writeClock);
        var pending = retryList.recordFailure(session, "editor", MediaService.CoverOwner.ARTICLE, 12,
                List.of("four.png", "five.png"), 15, NOW).pending();
        var afterDelay = new MediaRetryList(Clock.fixed(NOW.plusSeconds(16), ZoneOffset.UTC));
        var claim = afterDelay.claim(session, "editor", MediaService.CoverOwner.ARTICLE, 12,
                pending.retryId()).claim();

        assertThat(afterDelay.claim(session, "editor", MediaService.CoverOwner.ARTICLE, 12,
                pending.retryId()).status()).isEqualTo(MediaRetryList.ClaimStatus.IN_PROGRESS);
        var retryResult = afterDelay.recordRetryFailure(session, "editor", MediaService.CoverOwner.ARTICLE, 12,
                claim, List.of("five.png"), 15, NOW.plusSeconds(16));
        var replacement = retryResult.pending();

        assertThat(retryResult.recorded()).isTrue();
        assertThat(replacement.retryId()).isNotEqualTo(pending.retryId());
        assertThat(replacement.filenames()).containsExactly("five.png");
        assertThat(afterDelay.remainingSeconds(replacement)).isEqualTo(15);
        assertThat(afterDelay.complete(session, "editor", MediaService.CoverOwner.ARTICLE, 12, claim)).isFalse();
        assertThat(afterDelay.current(session, "editor", MediaService.CoverOwner.ARTICLE, 12))
                .contains(replacement);
    }
}