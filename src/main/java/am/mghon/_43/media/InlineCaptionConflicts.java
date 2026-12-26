package am.mghon._43.media;

import am.mghon._43.catalog.TourLanguage;
import jakarta.servlet.http.HttpSession;
import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

@Component
public class InlineCaptionConflicts {
    private static final String SESSION_ATTRIBUTE = InlineCaptionConflicts.class.getName() + ".states";

    private static Map<Key, State> states(HttpSession session) {
        @SuppressWarnings("unchecked")
        Map<Key, State> values = (Map<Key, State>) session.getAttribute(SESSION_ATTRIBUTE);
        if (values == null) {
            values = new LinkedHashMap<>();
            session.setAttribute(SESSION_ATTRIBUTE, values);
        }
        return values;
    }

    private static String plainText(String value) {
        return value == null ? "" : value.replace("\r\n", "\n").replace('\r', '\n');
    }

    public State current(HttpSession session, String editor, MediaService.CoverOwner owner, long ownerId,
                         TourLanguage language) {
        synchronized (session) {
            return states(session).get(new Key(editor, owner, ownerId, language));
        }
    }

    public State updateInput(HttpSession session, String editor, MediaService.CoverOwner owner, long ownerId,
                             TourLanguage language, Map<UUID, String> captions, Map<UUID, String> choices) {
        synchronized (session) {
            Key key = new Key(editor, owner, ownerId, language);
            State current = states(session).get(key);
            if (current == null) {
                return null;
            }
            var updated = new LinkedHashMap<UUID, Conflict>();
            current.conflicts().forEach((imageId, conflict) -> updated.put(imageId, new Conflict(imageId,
                    captions != null && captions.containsKey(imageId) ? plainText(captions.get(imageId))
                            : conflict.pendingCaption(),
                    conflict.reviewedCaption(), choices != null && choices.containsKey(imageId)
                    ? choices.get(imageId) : conflict.choice())));
            State next = new State(current.revision(), current.bodyRevision(), updated);
            states(session).put(key, next);
            return next;
        }
    }

    public State recordReplacement(HttpSession session, String editor, MediaService.CoverOwner owner, long ownerId,
                                   TourLanguage language, String revision, String bodyRevision,
                                   Map<UUID, CaptionChange> changedCaptions, Map<UUID, String> pendingCaptions,
                                   Map<UUID, String> choices) {
        synchronized (session) {
            Key key = new Key(editor, owner, ownerId, language);
            var conflicts = new LinkedHashMap<UUID, Conflict>();
            State previous = states(session).get(key);
            if (previous != null) {
                conflicts.putAll(previous.conflicts());
            }
            changedCaptions.forEach((imageId, change) -> {
                Conflict prior = conflicts.get(imageId);
                String pending = pendingCaptions != null && pendingCaptions.containsKey(imageId)
                        ? plainText(pendingCaptions.get(imageId))
                        : prior == null ? change.previousCaption() : prior.pendingCaption();
                if (!change.previousCaption().equals(change.reviewedCaption())
                        && !pending.equals(change.reviewedCaption())) {
                    String choice = prior != null && prior.reviewedCaption().equals(change.reviewedCaption())
                            ? prior.choice() : choices == null ? null : choices.get(imageId);
                    conflicts.put(imageId, new Conflict(imageId, pending, change.reviewedCaption(), choice));
                } else if (pending.equals(change.reviewedCaption())) {
                    conflicts.remove(imageId);
                }
            });
            if (conflicts.isEmpty()) {
                states(session).remove(key);
                return null;
            }
            State next = new State(revision, bodyRevision, conflicts);
            states(session).put(key, next);
            return next;
        }
    }

    public State rebase(HttpSession session, String editor, MediaService.CoverOwner owner, long ownerId,
                        TourLanguage language, String revision, String bodyRevision) {
        synchronized (session) {
            Key key = new Key(editor, owner, ownerId, language);
            State current = states(session).get(key);
            if (current == null) {
                return null;
            }
            State next = new State(revision, bodyRevision, current.conflicts());
            states(session).put(key, next);
            return next;
        }
    }

    public State refresh(HttpSession session, String editor, MediaService.CoverOwner owner, long ownerId,
                         TourLanguage language, String revision, String bodyRevision,
                         Map<UUID, String> latestCaptions, Map<UUID, String> pendingCaptions,
                         Map<UUID, String> choices) {
        synchronized (session) {
            Key key = new Key(editor, owner, ownerId, language);
            State current = states(session).get(key);
            if (current == null) {
                return null;
            }
            var updated = new LinkedHashMap<UUID, Conflict>();
            current.conflicts().forEach((imageId, conflict) -> {
                boolean changed = latestCaptions.containsKey(imageId);
                String pending = pendingCaptions != null && pendingCaptions.containsKey(imageId)
                        ? plainText(pendingCaptions.get(imageId)) : conflict.pendingCaption();
                updated.put(imageId, new Conflict(imageId, pending,
                        changed ? plainText(latestCaptions.get(imageId)) : conflict.reviewedCaption(),
                        changed ? null : choices != null && choices.containsKey(imageId)
                                ? choices.get(imageId) : conflict.choice()));
            });
            State next = new State(revision, bodyRevision, updated);
            states(session).put(key, next);
            return next;
        }
    }

    public State removeImage(HttpSession session, String editor, MediaService.CoverOwner owner, long ownerId,
                             TourLanguage language, UUID imageId, String revision, String bodyRevision) {
        synchronized (session) {
            Key key = new Key(editor, owner, ownerId, language);
            State current = states(session).get(key);
            if (current == null) {
                return null;
            }
            var updated = new LinkedHashMap<>(current.conflicts());
            updated.remove(imageId);
            if (updated.isEmpty()) {
                states(session).remove(key);
                return null;
            }
            State next = new State(revision, bodyRevision, updated);
            states(session).put(key, next);
            return next;
        }
    }

    public void clear(HttpSession session, String editor, MediaService.CoverOwner owner, long ownerId,
                      TourLanguage language) {
        synchronized (session) {
            states(session).remove(new Key(editor, owner, ownerId, language));
        }
    }

    public record CaptionChange(String previousCaption, String reviewedCaption) {
        public CaptionChange {
            previousCaption = plainText(previousCaption);
            reviewedCaption = plainText(reviewedCaption);
        }
    }

    public record Conflict(UUID imageId, String pendingCaption, String reviewedCaption, String choice) {
        public Conflict {
            pendingCaption = plainText(pendingCaption);
            reviewedCaption = plainText(reviewedCaption);
        }
    }

    public record State(String revision, String bodyRevision, Map<UUID, Conflict> conflicts) {
        public State {
            conflicts = Map.copyOf(conflicts);
        }
    }

    private record Key(String editor, MediaService.CoverOwner owner, long ownerId, TourLanguage language) {
    }
}