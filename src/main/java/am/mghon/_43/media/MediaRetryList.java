package am.mghon._43.media;

import jakarta.servlet.http.HttpSession;
import org.springframework.stereotype.Service;
import org.springframework.web.util.WebUtils;

import java.io.Serializable;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.*;

@Service
public class MediaRetryList {
    private static final String SESSION_ATTRIBUTE = MediaRetryList.class.getName() + ".pending";
    private static final Duration LIFETIME = Duration.ofMinutes(30);
    private final Clock clock;

    public MediaRetryList() {
        this(Clock.systemUTC());
    }

    MediaRetryList(Clock clock) {
        this.clock = clock;
    }

    private static List<String> safeFilenames(List<String> filenames) {
        if (filenames == null) {
            return List.of();
        }
        return filenames.stream().map(ImageUpload::filename).toList();
    }

    private static boolean matches(Entry entry, Claim claim) {
        return entry != null && claim != null && entry.retryId().equals(claim.retryId())
                && claim.attemptId().equals(entry.attemptId());
    }

    private static void put(HttpSession session, Key key, Entry entry) {
        Map<Key, Entry> entries = entries(session);
        if (entries == null) {
            entries = new LinkedHashMap<>();
        }
        entries.put(key, entry);
        save(session, entries);
    }

    private static void remove(HttpSession session, Key key) {
        Map<Key, Entry> entries = entries(session);
        if (entries != null) {
            entries.remove(key);
            save(session, entries);
        }
    }

    @SuppressWarnings("unchecked")
    private static Map<Key, Entry> entries(HttpSession session) {
        Object value = session.getAttribute(SESSION_ATTRIBUTE);
        if (value instanceof Map<?, ?> map) {
            return (Map<Key, Entry>) map;
        }
        return null;
    }

    private static void save(HttpSession session, Map<Key, Entry> entries) {
        if (entries.isEmpty()) {
            session.removeAttribute(SESSION_ATTRIBUTE);
        } else {
            session.setAttribute(SESSION_ATTRIBUTE, entries);
        }
    }

    public Instant now() {
        return clock.instant();
    }

    public Optional<Pending> current(HttpSession session, String editor, MediaService.CoverOwner owner,
                                     long ownerId) {
        synchronized (WebUtils.getSessionMutex(session)) {
            Key key = new Key(editor, owner, ownerId);
            Entry entry = activeEntry(session, key);
            return entry == null ? Optional.empty() : Optional.of(entry.pending());
        }
    }

    public ClaimResult claim(HttpSession session, String editor, MediaService.CoverOwner owner, long ownerId,
                             String retryId) {
        synchronized (WebUtils.getSessionMutex(session)) {
            Key key = new Key(editor, owner, ownerId);
            Entry entry = activeEntry(session, key);
            if (entry == null || !entry.retryId().equals(retryId)) {
                return new ClaimResult(ClaimStatus.STALE, null, entry == null ? null : entry.pending(), 0);
            }
            int remaining = remainingSeconds(entry.retryAt());
            if (remaining > 0) {
                return new ClaimResult(ClaimStatus.TOO_EARLY, null, entry.pending(), remaining);
            }
            if (entry.attemptId() != null) {
                return new ClaimResult(ClaimStatus.IN_PROGRESS, null, entry.pending(), 0);
            }
            UUID attemptId = UUID.randomUUID();
            Entry claimed = entry.withAttempt(attemptId);
            put(session, key, claimed);
            return new ClaimResult(ClaimStatus.CLAIMED, new Claim(retryId, attemptId), claimed.pending(), 0);
        }
    }

    public RecordResult recordFailure(HttpSession session, String editor, MediaService.CoverOwner owner,
                                      long ownerId, List<String> filenames, int retryAfterSeconds,
                                      Instant batchStartedAt) {
        List<String> safeFilenames = safeFilenames(filenames);
        if (safeFilenames.isEmpty()) {
            return new RecordResult(null, false);
        }
        synchronized (WebUtils.getSessionMutex(session)) {
            Key key = new Key(editor, owner, ownerId);
            Entry previous = activeEntry(session, key);
            if (previous != null && previous.batchStartedAt().isAfter(batchStartedAt)) {
                return new RecordResult(previous.pending(), false);
            }
            Entry entry = newEntry(safeFilenames, retryAfterSeconds, batchStartedAt);
            put(session, key, entry);
            return new RecordResult(entry.pending(), true);
        }
    }

    public RecordResult recordContinuationFailure(HttpSession session, String editor, MediaService.CoverOwner owner,
                                                  long ownerId, String retryId, List<String> filenames,
                                                  int retryAfterSeconds, Instant batchStartedAt) {
        synchronized (WebUtils.getSessionMutex(session)) {
            Key key = new Key(editor, owner, ownerId);
            Entry current = activeEntry(session, key);
            if (current == null || !current.retryId().equals(retryId) || current.attemptId() != null) {
                return new RecordResult(current == null ? null : current.pending(), false);
            }
            Entry replacement = newEntry(safeFilenames(filenames), retryAfterSeconds, batchStartedAt);
            put(session, key, replacement);
            return new RecordResult(replacement.pending(), true);
        }
    }

    public RecordResult recordRetryFailure(HttpSession session, String editor, MediaService.CoverOwner owner,
                                           long ownerId, Claim claim, List<String> filenames,
                                           int retryAfterSeconds, Instant batchStartedAt) {
        List<String> safeFilenames = safeFilenames(filenames);
        synchronized (WebUtils.getSessionMutex(session)) {
            Key key = new Key(editor, owner, ownerId);
            Entry current = activeEntry(session, key);
            if (!matches(current, claim)) {
                return new RecordResult(current == null ? null : current.pending(), false);
            }
            if (safeFilenames.isEmpty()) {
                remove(session, key);
                return new RecordResult(null, true);
            }
            Entry replacement = newEntry(safeFilenames, retryAfterSeconds, batchStartedAt);
            put(session, key, replacement);
            return new RecordResult(replacement.pending(), true);
        }
    }

    public boolean complete(HttpSession session, String editor, MediaService.CoverOwner owner, long ownerId,
                            Claim claim) {
        synchronized (WebUtils.getSessionMutex(session)) {
            Key key = new Key(editor, owner, ownerId);
            Entry current = activeEntry(session, key);
            if (!matches(current, claim)) {
                return false;
            }
            remove(session, key);
            return true;
        }
    }

    public boolean cancel(HttpSession session, String editor, MediaService.CoverOwner owner, long ownerId,
                          String retryId) {
        synchronized (WebUtils.getSessionMutex(session)) {
            Key key = new Key(editor, owner, ownerId);
            Entry current = activeEntry(session, key);
            if (current == null || !current.retryId().equals(retryId) || current.attemptId() != null) {
                return false;
            }
            remove(session, key);
            return true;
        }
    }

    public void release(HttpSession session, String editor, MediaService.CoverOwner owner, long ownerId,
                        Claim claim) {
        synchronized (WebUtils.getSessionMutex(session)) {
            Key key = new Key(editor, owner, ownerId);
            Entry current = activeEntry(session, key);
            if (matches(current, claim)) {
                put(session, key, current.withAttempt(null));
            }
        }
    }

    public int remainingSeconds(Pending pending) {
        return pending == null ? 0 : remainingSeconds(pending.retryAt());
    }

    private int remainingSeconds(Instant retryAt) {
        Duration remaining = Duration.between(clock.instant(), retryAt);
        if (remaining.isNegative()) {
            return 0;
        }
        long seconds = remaining.getSeconds() + (remaining.getNano() == 0 ? 0 : 1);
        return (int) Math.min(Integer.MAX_VALUE, seconds);
    }

    private Entry newEntry(List<String> filenames, int retryAfterSeconds, Instant batchStartedAt) {
        Instant recordedAt = clock.instant();
        return new Entry(UUID.randomUUID().toString(), filenames, recordedAt, recordedAt.plus(LIFETIME),
                recordedAt.plusSeconds(retryAfterSeconds), batchStartedAt, null);
    }

    private Entry activeEntry(HttpSession session, Key key) {
        Map<Key, Entry> entries = entries(session);
        if (entries == null) {
            return null;
        }
        Instant now = clock.instant();
        boolean expired = entries.entrySet().removeIf(item -> !item.getValue().expiresAt().isAfter(now));
        if (expired) {
            save(session, entries);
        }
        return entries.get(key);
    }

    public enum ClaimStatus {
        CLAIMED, STALE, TOO_EARLY, IN_PROGRESS
    }

    public record ClaimResult(ClaimStatus status, Claim claim, Pending pending, int retryAfterSeconds) {
    }

    public record RecordResult(Pending pending, boolean recorded) {
    }

    public record Claim(String retryId, UUID attemptId) {
    }

    public record Pending(String retryId, List<String> filenames, Instant expiresAt, Instant retryAt,
                          boolean inProgress) {
        public Pending {
            filenames = List.copyOf(filenames);
        }
    }

    private record Key(String editor, MediaService.CoverOwner owner, long ownerId) implements Serializable {
    }

    private record Entry(String retryId, List<String> filenames, Instant recordedAt, Instant expiresAt,
                         Instant retryAt, Instant batchStartedAt, UUID attemptId) implements Serializable {
        private Entry {
            filenames = List.copyOf(filenames);
        }

        private Pending pending() {
            return new Pending(retryId, filenames, expiresAt, retryAt, attemptId != null);
        }

        private Entry withAttempt(UUID replacement) {
            return new Entry(retryId, filenames, recordedAt, expiresAt, retryAt, batchStartedAt, replacement);
        }
    }
}