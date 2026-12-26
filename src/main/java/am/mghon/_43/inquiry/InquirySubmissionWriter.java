package am.mghon._43.inquiry;

import am.mghon._43.catalog.CatalogPricing;
import am.mghon._43.catalog.CatalogService;
import am.mghon._43.showcase.ServiceShowcaseService;
import jakarta.servlet.http.HttpSession;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

import java.time.Clock;
import java.util.Locale;
import java.util.Objects;
import java.util.UUID;
import java.util.function.Supplier;

@Service
class InquirySubmissionWriter {
    private final InquiryRepository inquiries;
    private final CatalogService catalog;
    private final CatalogPricing pricing;
    private final Turnstile turnstile;
    private final LeadNotificationRepository notifications;
    private final Clock clock;
    private final JsonMapper json;
    private final AssistedInquiry assisted;
    private final ServiceShowcaseService showcase;

    InquirySubmissionWriter(InquiryRepository inquiries, CatalogService catalog, CatalogPricing pricing,
                            Turnstile turnstile, LeadNotificationRepository notifications, Clock clock, JsonMapper json,
                            AssistedInquiry assisted, ServiceShowcaseService showcase) {
        this.inquiries = inquiries;
        this.catalog = catalog;
        this.pricing = pricing;
        this.turnstile = turnstile;
        this.notifications = notifications;
        this.clock = clock;
        this.json = json;
        this.assisted = assisted;
        this.showcase = showcase;
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW, isolation = Isolation.REPEATABLE_READ)
    InquiryService.Confirmation create(SubmissionKeys.Key key, InquiryForm form,
                                       InquirySnapshot.SubmissionFields fields, String name, ContactMethod method,
                                       String contact, String challenge, Locale locale, Supplier<HttpSession> session) {
        // Claim the signed UUID before reading the catalog or consuming a single-use challenge.
        var inquiry = inquiries.saveAndFlush(new Inquiry(key.submissionUuid(), name));
        InquirySnapshot snapshot;
        UUID completionId = null;
        if (key.assisted()) {
            var currentSession = session.get();
            var context = assisted.context(currentSession, key, form.tourPublicId());
            UUID expectedPublicId = context.tour() == null ? null : context.tour().publicId();
            if (!Objects.equals(form.tourPublicId(), expectedPublicId)) {
                throw new InquiryService.Rejected("inquiry.error.tour");
            }
            Long templateId = context.tour() == null ? null : context.tour().templateId();
            snapshot = resolveDestination(fields, templateId, locale);
            snapshot = assisted.prepare(currentSession, context, key, form, snapshot);
            completionId = context.result().completionId();
        } else if (!form.selectedOptionKeys().isEmpty()) {
            throw new InquiryService.Rejected("inquiry.error.options");
        } else if (form.serviceId() != null) {
            var service = showcase.detail(form.serviceId(), locale)
                    .orElseThrow(() -> new InquiryService.Rejected("inquiry.error.service"));
            snapshot = resolveDestination(fields, null, locale);
            snapshot = snapshot.withService(new InquirySnapshot.ServiceSelection(
                    service.templateId(), service.publicId(), service.language(), service.title()));
        } else if (form.tourTemplateId() != null) {
            long templateId = form.tourTemplateId();
            var tour = catalog.publishedTour(templateId, locale)
                    .orElseThrow(() -> new InquiryService.Rejected("inquiry.error.tour"));
            snapshot = resolveDestination(fields, templateId, locale);
            var estimate = form.startDate() != null ? pricing.resolveForDate(templateId, form.startDate())
                    : pricing.resolveForMonth(templateId, form.preferredMonth());
            snapshot = snapshot.withTour(tour, estimate);
        } else {
            snapshot = resolveDestination(fields, null, locale);
        }
        if (!turnstile.verify(challenge)) {
            throw new InquiryService.Rejected("inquiry.error.turnstile");
        }
        var recordedAt = clock.instant();
        inquiry.completeSubmission(method, contact, recordedAt, key.noticeVersion(), snapshot, completionId, json);
        notifications.save(new LeadNotification(inquiry.id(), recordedAt));
        return new InquiryService.Confirmation(inquiry.id(), key.submissionUuid());
    }

    private InquirySnapshot resolveDestination(InquirySnapshot.SubmissionFields fields, Long tourTemplateId,
                                               Locale locale) {
        return switch (catalog.resolveDestination(fields.destinationReference(), tourTemplateId, locale)) {
            case CatalogService.DestinationResolution.Resolved resolved -> fields.snapshot(resolved);
            case CatalogService.DestinationResolution.Invalid ignored ->
                    throw new InquiryService.Rejected("inquiry.destination.invalid");
            case CatalogService.DestinationResolution.Unavailable ignored ->
                    throw new InquiryService.Rejected("inquiry.destination.unavailable");
        };
    }
}
