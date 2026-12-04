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
        return issue(null, null);
    }

    String issue(UUID shortlistRevision, Long tourTemplateId) {
        if (secret.length < 32) {
            throw new InquiryService.Rejected("inquiry.error.unavailable");
        }
        String payload = UUID.randomUUID() + "~" + clock.instant() + "~" + CURRENT_NOTICE_VERSION;
        if (shortlistRevision != null) {
            payload += "~" + shortlistRevision + "~" + (tourTemplateId == null ? 0 : tourTemplateId);
        }
        return payload + "~" + signature(payload);
    }

    Key read(String token) {
        if (secret.length < 32) {
            throw new InquiryService.Rejected("inquiry.error.unavailable");
        }
        if (token == null || token.length() > 200) {
            throw refresh();
        }
        String[] parts = token.split("~", -1);
        if (parts.length != 4 && parts.length != 6) {
            throw refresh();
        }
        try {
            String payload = token.substring(0, token.lastIndexOf('~'));
            byte[] suppliedSignature = Base64.getUrlDecoder().decode(parts[parts.length - 1]);
            if (!MessageDigest.isEqual(sign(payload), suppliedSignature)) {
                throw refresh();
            }
            Instant issuedAt = Instant.parse(parts[1]);
            Instant now = clock.instant();
            Instant expiresAt = issuedAt.plus(LIFETIME);
            if (issuedAt.isAfter(now) || !now.isBefore(expiresAt)) {
                throw refresh();
            }
            UUID shortlistRevision = parts.length == 6 ? UUID.fromString(parts[3]) : null;
            long templateId = parts.length == 6 ? Long.parseLong(parts[4]) : 0;
            return new Key(UUID.fromString(parts[0]), Integer.parseInt(parts[2]), expiresAt, shortlistRevision,
                    templateId == 0 ? null : templateId);
        } catch (IllegalArgumentException | DateTimeParseException badToken) {
            throw refresh();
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

    record Key(UUID submissionUuid, int noticeVersion, Instant expiresAt, UUID shortlistRevision, Long templateId) {
        boolean assisted() {
            return shortlistRevision != null;
        }
    }
}
