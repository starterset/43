package am.mghon._43.inquiry;

import am.mghon._43.catalog.CatalogService;
import am.mghon._43.questionnaire.QuestionnaireSession.ItinerarySelection;
import jakarta.validation.constraints.*;
import org.springframework.format.annotation.DateTimeFormat;

import java.time.LocalDate;
import java.time.YearMonth;
import java.util.List;
import java.util.Set;
import java.util.UUID;

record InquiryForm(
        @NotBlank(message = "{inquiry.error.refresh}") String submissionKey,
        @NotBlank(message = "{inquiry.error.destination}") @Size(max = MAX_DESTINATION_LENGTH, message = "{inquiry.destination.invalid}")
        String destination,
        @NotBlank(message = "{inquiry.error.name}") @Size(max = 200, message = "{inquiry.error.name}")
        String travelerName,
        @NotBlank(message = "{inquiry.error.partySize}") String partySize,
        @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate startDate,
        @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate endDate,
        @DateTimeFormat(pattern = "uuuu-MM") YearMonth preferredMonth,
        @NotNull(message = "{inquiry.error.method}") ContactMethod contactMethod,
        String telegramSubtype,
        String email,
        String telegram,
        String telegramPhone,
        String whatsapp,
        String phone,
        @NotNull(message = "{inquiry.error.consent}") @AssertTrue(message = "{inquiry.error.consent}") Boolean consent,
        @Positive(message = "{inquiry.error.tour}") Long tourTemplateId,
        UUID serviceId,
        List<String> optionKeys,
        String itineraryReview,
        UUID tourPublicId
) {
    private static final int MAX_DESTINATION_LENGTH = 200;
    static final String TELEGRAM_USERNAME = "USERNAME";
    static final String TELEGRAM_PHONE = "PHONE";

    InquiryForm {
        String reference = recognizedDestination(destination);
        if (reference != null) {
            destination = reference;
        }
        telegramSubtype = telegramSubtype == null || telegramSubtype.isBlank() ? null : telegramSubtype.strip();
        optionKeys = optionKeys == null ? List.of()
                : optionKeys.stream().filter(key -> key != null && !key.isEmpty()).toList();
    }

    static String recognizedDestination(String raw) {
        if (raw == null || raw.length() > MAX_DESTINATION_LENGTH) {
            return null;
        }
        String reference = raw.strip();
        if (CatalogService.DISCUSS_DESTINATION_KEY.equals(reference)) {
            return reference;
        }
        UUID countryPublicId = CatalogService.parseCountryPublicId(reference);
        return countryPublicId == null ? null : countryPublicId.toString();
    }

    InquiryForm(String submissionKey, String destination, String travelerName, Integer partySize,
                LocalDate startDate, LocalDate endDate, YearMonth preferredMonth, ContactMethod contactMethod,
                String email, String telegram, String whatsapp, String phone, Boolean consent, Long tourTemplateId) {
        this(submissionKey, destination, travelerName, Integer.toString(partySize), startDate, endDate, preferredMonth,
                contactMethod, null, email, telegram, null, whatsapp, phone, consent, tourTemplateId, null, List.of(),
                null, null);
    }

    InquiryForm(String submissionKey, String destination, String travelerName, Integer partySize,
                LocalDate startDate, LocalDate endDate, YearMonth preferredMonth, ContactMethod contactMethod,
                String telegramSubtype, String email, String telegram, String telegramPhone,
                String whatsapp, String phone, Boolean consent, Long tourTemplateId) {
        this(submissionKey, destination, travelerName, Integer.toString(partySize), startDate, endDate, preferredMonth,
                contactMethod, telegramSubtype, email, telegram, telegramPhone, whatsapp, phone, consent,
                tourTemplateId, null, List.of(), null, null);
    }

    static InquiryForm empty(String submissionKey, Long tourTemplateId, LocalDate startDate, LocalDate endDate,
                             YearMonth preferredMonth, ItinerarySelection selection) {
        if (selection == null) {
            return empty(submissionKey, tourTemplateId, startDate, endDate, preferredMonth);
        }
        return new InquiryForm(submissionKey, null, null, Integer.toString(selection.partySize()), startDate, endDate,
                preferredMonth, null, null, null, null, null, null, null, false, tourTemplateId, null,
                selection.optionKeys(), null, null);
    }

    static InquiryForm emptyDirect(String submissionKey, Long tourTemplateId, UUID serviceId, LocalDate startDate,
                                   LocalDate endDate, YearMonth preferredMonth) {
        return new InquiryForm(submissionKey, null, null, null, startDate, endDate, preferredMonth,
                null, null, null, null, null, null, null, false, tourTemplateId, serviceId, List.of(), null, null);
    }

    static InquiryForm empty(String submissionKey, Long tourTemplateId, LocalDate startDate, LocalDate endDate, YearMonth preferredMonth) {
        return emptyDirect(submissionKey, tourTemplateId, null, startDate, endDate, preferredMonth);
    }

    InquiryForm withDestination(String prefilledDestination) {
        return new InquiryForm(submissionKey, prefilledDestination, travelerName, partySize, startDate, endDate,
                preferredMonth, contactMethod, telegramSubtype, email, telegram, telegramPhone, whatsapp, phone,
                consent, tourTemplateId, serviceId, optionKeys, itineraryReview, tourPublicId);
    }

    InquiryForm withTour(Long templateId, UUID publicId) {
        return new InquiryForm(submissionKey, destination, travelerName, partySize, startDate, endDate, preferredMonth,
                contactMethod, telegramSubtype, email, telegram, telegramPhone, whatsapp, phone, consent, templateId,
                serviceId, optionKeys, itineraryReview, publicId);
    }

    @AssertTrue(message = "{inquiry.error.serviceSelection}")
    public boolean isServiceSelectionValid() {
        return serviceId == null || tourTemplateId == null;
    }

    @AssertTrue(message = "{inquiry.error.method}")
    public boolean isContactMethodSelectable() {
        return contactMethod == null || contactMethod.isFormOption();
    }

    Set<String> selectedOptionKeys() {
        return Set.copyOf(optionKeys);
    }

    ContactMethod resolveContactMethod() {
        if (contactMethod == null || !contactMethod.isFormOption()) {
            return null;
        }
        if (contactMethod != ContactMethod.TELEGRAM) {
            return contactMethod;
        }
        return switch (telegramSubtype) {
            case TELEGRAM_USERNAME -> ContactMethod.TELEGRAM;
            case TELEGRAM_PHONE -> ContactMethod.TELEGRAM_PHONE;
            case null, default -> null;
        };
    }

    String selectedContact(ContactMethod resolved) {
        return switch (resolved) {
            case EMAIL -> email;
            case TELEGRAM -> telegram;
            case TELEGRAM_PHONE -> telegramPhone;
            case WHATSAPP -> whatsapp;
            case PHONE -> phone;
        };
    }
}
