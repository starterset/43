package am.mghon._43.inquiry;

import jakarta.validation.Validator;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

import java.time.Clock;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

@Service
class InquiryService {
    private final SubmissionKeys keys;
    private final Validator validator;
    private final InquiryRepository inquiries;
    private final InquiryDetailsRepository details;
    private final LeadNotificationRepository notifications;
    private final Turnstile turnstile;
    private final Clock clock;
    private final JsonMapper json;

    InquiryService(SubmissionKeys keys, Validator validator, InquiryRepository inquiries,
                   InquiryDetailsRepository details, LeadNotificationRepository notifications,
                   Turnstile turnstile, Clock clock, JsonMapper json) {
        this.keys = keys;
        this.validator = validator;
        this.inquiries = inquiries;
        this.details = details;
        this.notifications = notifications;
        this.turnstile = turnstile;
        this.clock = clock;
        this.json = json;
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    Confirmation submit(InquiryForm form, String challenge) {
        var key = keys.read(form.submissionKey());
        validator.validate(form).stream().findFirst().ifPresent(violation -> {
            String template = violation.getMessageTemplate();
            throw new Rejected(template.substring(1, template.length() - 1));
        });
        InquirySnapshot snapshot = InquirySnapshot.from(form);
        ContactMethod method = form.contactMethod();
        String contact = method.normalize(form.selectedContact());
        if (contact == null) {
            throw new Rejected("inquiry.error.contact");
        }
        String name = form.travelerName().strip();
        // Reserve the UUID before consuming the single-use Turnstile token. PostgreSQL waits for a
        // concurrent reservation to commit or roll back, and a rejected challenge rolls back ours.
        var reservation = inquiries.insertInquiry(key.submissionUuid(), name);
        if (reservation.isEmpty()) {
            Detail original = details.findBySubmissionUuid(key.submissionUuid()).orElseThrow().detail(json);
            if (!original.travelerName().equals(name) || original.contactMethod() != method
                    || !original.contactValue().equals(contact) || original.noticeVersion() != key.noticeVersion()
                    || !original.snapshot().equals(snapshot)) {
                throw new Rejected("inquiry.error.conflict");
            }
            return new Confirmation(original.id(), key.submissionUuid());
        }
        if (!turnstile.verify(challenge)) {
            throw new Rejected("inquiry.error.turnstile");
        }
        long id = reservation.get();
        Instant recordedAt = clock.instant();
        inquiries.completeSubmission(id, method, contact, recordedAt, key.noticeVersion(), snapshot);
        notifications.save(new LeadNotification(id, recordedAt));
        return new Confirmation(id, key.submissionUuid());
    }

    Optional<Detail> detail(long id) {
        return details.findById(id).map(inquiry -> inquiry.detail(json));
    }

    boolean confirmed(UUID submissionUuid) {
        return details.existsBySubmissionUuid(submissionUuid);
    }

    record Confirmation(long inquiryId, UUID submissionUuid) {
    }

    record Detail(long id, String travelerName, ContactMethod contactMethod, String contactValue,
                  Instant consentedAt, int noticeVersion, InquirySnapshot snapshot) {
    }

    static final class Rejected extends RuntimeException {
        Rejected(String messageKey) {
            super(messageKey);
        }
    }
}
