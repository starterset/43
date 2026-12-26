package am.mghon._43.inquiry;

import am.mghon._43.foundation.PartySize;
import jakarta.servlet.http.HttpSession;
import jakarta.validation.Validator;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import tools.jackson.databind.json.JsonMapper;

import java.time.Instant;
import java.util.*;
import java.util.function.Supplier;

@Service
class InquiryService {
    private final SubmissionKeys keys;
    private final Validator validator;
    private final InquiryDetailsRepository details;
    private final InquirySubmissionWriter writer;
    private final JsonMapper json;

    InquiryService(SubmissionKeys keys, Validator validator, InquiryDetailsRepository details,
                   InquirySubmissionWriter writer, JsonMapper json) {
        this.keys = keys;
        this.validator = validator;
        this.details = details;
        this.writer = writer;
        this.json = json;
    }

    Confirmation submit(InquiryForm form, String challenge, Locale locale) {
        return submit(form, challenge, locale, () -> null);
    }

    Confirmation submit(InquiryForm form, String challenge, Locale locale, Supplier<HttpSession> session) {
        var key = keys.read(form.submissionKey());
        var original = details.findBySubmissionUuid(key.submissionUuid());
        Integer partySize = PartySize.parseNew(form.partySize());
        if (partySize == null) {
            throw new Rejected("inquiry.error.partySize");
        }
        validator.validate(form).stream().findFirst().ifPresent(violation -> {
            String template = violation.getMessageTemplate();
            throw new Rejected(template.substring(1, template.length() - 1));
        });
        if (key.assisted() && form.serviceId() != null) {
            throw new Rejected("inquiry.error.serviceSelection");
        }
        var submittedFields = InquirySnapshot.SubmissionFields.from(form, partySize);
        ContactMethod method = form.resolveContactMethod();
        if (method == null) {
            throw new Rejected("inquiry.error.telegramSubtype");
        }
        String contact = method.normalize(form.selectedContact(method));
        if (contact == null) {
            throw new Rejected("inquiry.error.contact");
        }
        String name = form.travelerName().strip();
        Inquiry committed;
        if (original.isPresent()) {
            committed = original.get();
        } else {
            try {
                return writer.create(key, form, submittedFields, name, method, contact, challenge, locale, session);
            } catch (DataIntegrityViolationException failure) {
                // A competing insert can win after our lookup. The writer has rolled back,
                // so this lookup can see the winner. Translate concurrent tour/service deletion
                // FK violations and propagate unrelated persistence failures.
                var winner = details.findBySubmissionUuid(key.submissionUuid());
                if (winner.isPresent()) {
                    committed = winner.get();
                } else {
                    var fk = am.mghon._43.catalog.CatalogEditException.foreignKeyConstraint(failure);
                    if (fk.isPresent()) {
                        String constraint = fk.get();
                        if (constraint.contains("tour_template_id")
                                || (constraint.isEmpty() && form.tourTemplateId() != null)) {
                            throw new Rejected("inquiry.error.tour");
                        }
                        if (constraint.contains("service_id")
                                || (constraint.isEmpty() && form.serviceId() != null)) {
                            throw new Rejected("inquiry.error.service");
                        }
                    }
                    throw failure;
                }
            }
        }
        Detail stored = committed.detail(json);
        var storedService = stored.snapshot().service();
        UUID storedServicePublicId = storedService == null ? null : storedService.publicId();
        var storedTour = stored.snapshot().tour();
        UUID storedTourPublicId = storedTour == null ? null : storedTour.publicId();
        Long submittedTourTemplateId = form.tourTemplateId();
        if (key.assisted()) {
            boolean samePublicReference = Objects.equals(key.tourPublicId(), form.tourPublicId())
                    && Objects.equals(storedTourPublicId, form.tourPublicId());
            submittedTourTemplateId = samePublicReference && storedTour != null ? storedTour.templateId() : null;
        }
        if (!stored.travelerName().equals(name) || stored.contactMethod() != method
                || !stored.contactValue().equals(contact) || stored.noticeVersion() != key.noticeVersion()
                || !Objects.equals(stored.tourTemplateId(), submittedTourTemplateId)
                || !Objects.equals(storedServicePublicId, form.serviceId())
                || !stored.snapshot().submittedFields().equals(submittedFields)
                || !stored.snapshot().selectedOptionKeys().equals(form.selectedOptionKeys())) {
            throw new Rejected("inquiry.error.conflict");
        }
        return new Confirmation(stored.id(), key.submissionUuid());
    }

    Optional<Detail> detail(long id) {
        return details.findById(id).map(inquiry -> inquiry.detail(json));
    }

    Optional<Detail> detail(UUID publicId) {
        return details.findByPublicId(publicId).map(inquiry -> inquiry.detail(json));
    }

    List<Detail> details(Collection<Long> ids) {
        return details.findByIdIn(ids).stream().map(inquiry -> inquiry.detail(json)).toList();
    }

    Optional<PublicConfirmation> confirmationFor(UUID submissionUuid) {
        return details.findBySubmissionUuid(submissionUuid).map(inquiry -> {
            var stored = inquiry.detail(json);
            var snapshot = stored.snapshot();
            boolean quoteRequested = snapshot.adjustedEstimate() != null
                    ? snapshot.adjustedEstimate().kind() == InquirySnapshot.Kind.REQUEST_QUOTE
                    : snapshot.estimate() != null && snapshot.estimate().kind() == InquirySnapshot.Kind.REQUEST_QUOTE;
            return new PublicConfirmation(inquiry.contactMethod(), quoteRequested);
        });
    }

    record PublicConfirmation(ContactMethod contactMethod, boolean quoteRequested) {
    }

    record Confirmation(long inquiryId, UUID submissionUuid) {
    }

    record Detail(UUID publicId, long id, String travelerName, ContactMethod contactMethod, String contactValue,
                  Instant consentedAt, int noticeVersion, Long tourTemplateId, Long serviceId, int schemaVersion,
                  InquirySnapshot snapshot) {
    }

    static final class Rejected extends RuntimeException {
        Rejected(String messageKey) {
            super(messageKey);
        }
    }
}
