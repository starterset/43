package am.mghon._43.media;

import am.mghon._43.foundation.EditorRevision;
import org.springframework.stereotype.Component;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;

@Component
public class MediaPreviewConfirmation {
    private static final int CAPACITY = 64;
    private static final Duration LIFETIME = Duration.ofMinutes(10);
    private static final String ALGORITHM = "HmacSHA256";
    private final SecretKeySpec key;
    private final Map<String, Preview> previews = new LinkedHashMap<>();

    MediaPreviewConfirmation() {
        byte[] secret = new byte[32];
        new SecureRandom().nextBytes(secret);
        key = new SecretKeySpec(secret, ALGORITHM);
    }

    public String issue(String editor, Long owner, String revision, Object formValues,
                        MediaUpload.PreparedImage cover) {
        String payload = EditorRevision.revision(editor, owner, revision, formValues, cover.sourceDigest(),
                cover.variants().stream().map(MediaUpload.Variant::digest).toList());
        try {
            Mac mac = Mac.getInstance(ALGORITHM);
            mac.init(key);
            return HexFormat.of().formatHex(mac.doFinal(payload.getBytes(StandardCharsets.UTF_8)));
        } catch (GeneralSecurityException error) {
            throw new IllegalStateException(error);
        }
    }

    public synchronized String show(String token, String editor, MediaUpload.PreparedImage cover) {
        expirePreviews();
        previews.remove(token);
        if (previews.size() == CAPACITY) {
            previews.remove(previews.keySet().iterator().next());
        }
        previews.put(token, new Preview(editor, cover.detail().bytes(), Instant.now().plus(LIFETIME)));
        return MediaUrls.pendingPreview(token);
    }

    public synchronized boolean hasPreview(String token, String editor) {
        expirePreviews();
        return previews.containsKey(token) && previews.get(token).editor().equals(editor);
    }

    synchronized Optional<byte[]> read(String token, String editor) {
        return hasPreview(token, editor) ? Optional.of(previews.get(token).bytes().clone()) : Optional.empty();
    }

    public synchronized void discard(String token, String editor) {
        if (hasPreview(token, editor)) {
            previews.remove(token);
        }
    }

    private void expirePreviews() {
        Instant now = Instant.now();
        previews.values().removeIf(preview -> !preview.expiresAt().isAfter(now));
    }

    private record Preview(String editor, byte[] bytes, Instant expiresAt) {
    }
}
