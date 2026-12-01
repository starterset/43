package am.mghon._43.inquiry;

import am.mghon._43.catalog.CatalogPricing;
import am.mghon._43.catalog.CatalogService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

import java.time.Clock;
import java.util.Locale;

@Service
class InquirySubmissionWriter {
    private final InquiryRepository inquiries;
    private final CatalogService catalog;
    private final CatalogPricing pricing;
    private final Turnstile turnstile;
    private final LeadNotificationRepository notifications;
    private final Clock clock;
    private final JsonMapper json;

    InquirySubmissionWriter(InquiryRepository inquiries, CatalogService catalog, CatalogPricing pricing,
                            Turnstile turnstile, LeadNotificationRepository notifications, Clock clock, JsonMapper json) {
        this.inquiries = inquiries;
        this.catalog = catalog;
        this.pricing = pricing;
        this.turnstile = turnstile;
        this.notifications = notifications;
        this.clock = clock;
        this.json = json;
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW, isolation = Isolation.REPEATABLE_READ)
    InquiryService.Confirmation create(SubmissionKeys.Key key, InquiryForm form, InquirySnapshot snapshot,
                                       String name, String contact, String challenge, Locale locale) {
        // Claim the signed UUID before reading the catalog or consuming a single-use challenge.
        var inquiry = inquiries.saveAndFlush(new Inquiry(key.submissionUuid(), name));
        if (form.tourTemplateId() != null) {
            long templateId = form.tourTemplateId();
            var tour = catalog.publishedTour(templateId, locale)
                    .orElseThrow(() -> new InquiryService.Rejected("inquiry.error.tour"));
            var estimate = form.startDate() != null ? pricing.resolveForDate(templateId, form.startDate())
                    : pricing.resolveForMonth(templateId, form.preferredMonth());
            snapshot = snapshot.withTour(tour, estimate);
        }
        if (!turnstile.verify(challenge)) {
            throw new InquiryService.Rejected("inquiry.error.turnstile");
        }
        var recordedAt = clock.instant();
        inquiry.completeSubmission(form.contactMethod(), contact, recordedAt, key.noticeVersion(), snapshot, json);
        notifications.save(new LeadNotification(inquiry.id(), recordedAt));
        return new InquiryService.Confirmation(inquiry.id(), key.submissionUuid());
    }
}
