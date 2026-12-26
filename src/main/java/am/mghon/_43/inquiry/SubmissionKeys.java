package am.mghon._43.inquiry;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.Base64;
import java.util.Optional;
import java.util.UUID;

@Component
class SubmissionKeys {
    static final int CURRENT_NOTICE_VERSION = 1;
    private static final Duration LIFETIME = Duration.ofHours(24);
    private static final String ALGORITHM = "HmacSHA256";

    private final byte[] secret;
    private final Clock clock;

    SubmissionKeys(@Value("${inquiry.submission-secret}") String secret, Clock clock) {
        this.secret = secret.getBytes(StandardCharsets.UTF_8);
        this.clock = clock;
    }

    private static InquiryService.Rejected refresh() {
        return new InquiryService.Rejected("inquiry.error.refresh");
    }

    String issue() {
        return issue(null, null, CURRENT_NOTICE_VERSION);
    }

    String issue(UUID shortlistRevision, UUID tourPublicId) {
        return issue(shortlistRevision, tourPublicId, CURRENT_NOTICE_VERSION);
    }

    String issue(UUID shortlistRevision, UUID tourPublicId, int noticeVersion) {
        if (secret.length < 32) {
            throw new InquiryService.Rejected("inquiry.error.unavailable");
        }
        if (shortlistRevision == null && tourPublicId != null) {
            throw new IllegalArgumentException("An assisted tour reference requires a shortlist revision");
        }
        String payload = UUID.randomUUID() + "~" + clock.instant() + "~" + noticeVersion;
        if (shortlistRevision != null) {
            payload += "~" + shortlistRevision + "~" + (tourPublicId == null ? "" : tourPublicId);
        }
        return payload + "~" + signature(payload);
    }

    Key read(String token) {
        var key = readSigned(token).orElseThrow(SubmissionKeys::refresh);
        if (!clock.instant().isBefore(key.expiresAt())) {
            throw refresh();
        }
        return key;
    }

    Optional<Key> readSigned(String token) {
        if (secret.length < 32) {
            throw new InquiryService.Rejected("inquiry.error.unavailable");
        }
        if (token == null || token.length() > 200) {
            return Optional.empty();
        }
        String[] parts = token.split("~", -1);
        if (parts.length != 4 && parts.length != 6) {
            return Optional.empty();
        }
        try {
            String payload = token.substring(0, token.lastIndexOf('~'));
            byte[] suppliedSignature = Base64.getUrlDecoder().decode(parts[parts.length - 1]);
            if (!MessageDigest.isEqual(sign(payload), suppliedSignature)) {
                return Optional.empty();
            }
            Instant issuedAt = Instant.parse(parts[1]);
            Instant now = clock.instant();
            if (issuedAt.isAfter(now)) {
                return Optional.empty();
            }
            int noticeVersion = Integer.parseInt(parts[2]);
            if (noticeVersion <= 0) {
                return Optional.empty();
            }
            Instant expiresAt = issuedAt.plus(LIFETIME);
            UUID shortlistRevision = parts.length == 6 ? UUID.fromString(parts[3]) : null;
            UUID tourPublicId = parts.length == 6 && !parts[4].isEmpty() ? UUID.fromString(parts[4]) : null;
            return Optional.of(new Key(UUID.fromString(parts[0]), noticeVersion, expiresAt, shortlistRevision,
                    tourPublicId));
        } catch (IllegalArgumentException | DateTimeParseException badToken) {
            return Optional.empty();
        }
    }

    private String signature(String payload) {
        return Base64.getUrlEncoder().withoutPadding().encodeToString(sign(payload));
    }

    private byte[] sign(String payload) {
        try {
            Mac mac = Mac.getInstance(ALGORITHM);
            mac.init(new SecretKeySpec(secret, ALGORITHM));
            return mac.doFinal(payload.getBytes(StandardCharsets.UTF_8));
        } catch (GeneralSecurityException unavailable) {
            throw new IllegalStateException("Cannot sign inquiry submission key", unavailable);
        }
    }

    record Key(UUID submissionUuid, int noticeVersion, Instant expiresAt, UUID shortlistRevision, UUID tourPublicId) {
        boolean assisted() {
            return shortlistRevision != null;
        }
    }
}
