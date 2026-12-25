package am.mghon._43.media;

import am.mghon._43.foundation.EditorRevision;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.util.*;
import java.util.function.Consumer;

@Service
public class MediaPreviewConfirmation {
    private static final int CAPACITY = 64;
    private static final Duration LIFETIME = Duration.ofMinutes(10);
    private static final String ALGORITHM = "HmacSHA256";
    private final SecretKeySpec key;
    private final MediaUpload uploads;
    private final Map<String, Preview> previews = new LinkedHashMap<>();

    MediaPreviewConfirmation(MediaUpload uploads) {
        this.uploads = uploads;
        byte[] secret = new byte[32];
        new SecureRandom().nextBytes(secret);
        key = new SecretKeySpec(secret, ALGORITHM);
    }

    public Review review(MultipartFile file, CoverCrop crop, String submitted, String editor, Long owner,
                         String revision, Object formValues, boolean previewRequested) {
        var cover = uploads.prepareCover(file, crop);
        if (cover == null) {
            if (previewRequested || (submitted != null && !submitted.isBlank())) {
                throw new ImageUpload.InvalidImage("reselect");
            }
            return new Review(null, null, null, null);
        }

        String payload = EditorRevision.revision(editor, owner, revision, formValues, cover.sourceDigest(),
                cover.crop(), cover.variants().stream().map(MediaUpload.Variant::digest).toList());
        return resolve(submitted, editor, owner, previewRequested, cover, cover.detail(), payload, cover.sourceDigest());
    }

    public Review reviewInline(MultipartFile file, String submitted, String editor, Long owner,
                               String revision, Object formValues, boolean previewRequested, Consumer<String> checkSource) {
        var image = uploads.prepareInline(file, checkSource);
        if (image == null) {
            if (previewRequested || (submitted != null && !submitted.isBlank())) {
                throw new ImageUpload.InvalidImage("reselect");
            }
            return new Review(null, null, null, null);
        }
        var variants = image.variants().stream()
                .map(variant -> List.of(variant.kind(), variant.width(), variant.height(), variant.quality(),
                        variant.digest()))
                .toList();
        String payload = EditorRevision.revision(editor, owner, revision, formValues, image.sourceDigest(), variants);
        var preview = image.variants().stream()
                .filter(variant -> variant.kind() == MediaVariantKind.INLINE_SMALL).findFirst().orElseThrow();
        return resolve(submitted, editor, owner, previewRequested, image, preview, payload, image.sourceDigest());
    }

    private synchronized Review resolve(String submitted, String editor, Long owner, boolean previewRequested,
                                        MediaUpload.PreparedImage image, MediaUpload.Variant preview, String payload,
                                        String sourceDigest) {
        expirePreviews();
        Preview previous = previews.get(submitted);
        if (previous != null && previous.editor().equals(editor)) {
            previews.remove(submitted);
            if (!previewRequested && EditorRevision.matches(submitted, issue(payload, previous.nonce()))) {
                return new Review(image, null, null, sourceDigest);
            }
        }
        UUID nonce = UUID.randomUUID();
        String token = issue(payload, nonce);
        if (previews.size() == CAPACITY) {
            previews.remove(previews.keySet().iterator().next());
        }
        previews.put(token, new Preview(editor, owner, preview.bytes(), Instant.now().plus(LIFETIME), nonce));
        return new Review(null, token, MediaUrls.pendingPreview(token), sourceDigest);
    }

    private String issue(String payload, UUID nonce) {
        try {
            Mac mac = Mac.getInstance(ALGORITHM);
            mac.init(key);
            return HexFormat.of().formatHex(mac.doFinal(EditorRevision.revision(payload, nonce).getBytes(StandardCharsets.UTF_8)));
        } catch (GeneralSecurityException error) {
            throw new IllegalStateException(error);
        }
    }

    private boolean hasPreview(String token, String editor) {
        expirePreviews();
        return previews.containsKey(token) && previews.get(token).editor().equals(editor);
    }

    public record Review(MediaUpload.PreparedImage approved, String token, String previewUrl, String sourceDigest) {
        public boolean readyToSave() {
            return previewUrl == null;
        }
    }

    synchronized Optional<byte[]> read(String token, String editor) {
        return hasPreview(token, editor) ? Optional.of(previews.get(token).bytes().clone()) : Optional.empty();
    }

    public synchronized Optional<String> previewUrl(String token, String editor) {
        return hasPreview(token, editor) ? Optional.of(MediaUrls.pendingPreview(token)) : Optional.empty();
    }

    public synchronized void discard(String token, String editor) {
        if (hasPreview(token, editor)) {
            previews.remove(token);
        }
    }

    public synchronized void discardOwner(String editor, long owner) {
        expirePreviews();
        previews.entrySet().removeIf(entry -> entry.getValue().editor().equals(editor)
                && Objects.equals(entry.getValue().owner(), owner));
    }

    private void expirePreviews() {
        Instant now = Instant.now();
        previews.values().removeIf(preview -> !preview.expiresAt().isAfter(now));
    }

    private record Preview(String editor, Long owner, byte[] bytes, Instant expiresAt, UUID nonce) {
    }
}
