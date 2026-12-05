package am.mghon._43.inquiry;

import am.mghon._43.questionnaire.QuestionnaireSession.ItinerarySelection;
import jakarta.validation.constraints.*;
import org.springframework.format.annotation.DateTimeFormat;

import java.time.LocalDate;
import java.time.YearMonth;
import java.util.List;
import java.util.Set;

record InquiryForm(
        @NotBlank(message = "{inquiry.error.refresh}") String submissionKey,
        @NotBlank(message = "{inquiry.error.destination}") @Size(max = 200, message = "{inquiry.error.destination}")
        String destination,
        @NotBlank(message = "{inquiry.error.name}") @Size(max = 200, message = "{inquiry.error.name}")
        String travelerName,
        @NotNull(message = "{inquiry.error.partySize}") @Positive(message = "{inquiry.error.partySize}") Integer partySize,
        @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate startDate,
        @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate endDate,
        @DateTimeFormat(pattern = "uuuu-MM") YearMonth preferredMonth,
        @NotNull(message = "{inquiry.error.method}") ContactMethod contactMethod,
        String email,
        String telegram,
        String whatsapp,
        String phone,
        @NotNull(message = "{inquiry.error.consent}") @AssertTrue(message = "{inquiry.error.consent}") Boolean consent,
        @Positive(message = "{inquiry.error.tour}") Long tourTemplateId,
        @Positive(message = "{inquiry.error.service}") Long serviceId,
        List<String> optionKeys,
        String itineraryReview
) {
    InquiryForm {
        optionKeys = optionKeys == null ? List.of()
                : optionKeys.stream().filter(key -> key != null && !key.isEmpty()).toList();
    }

    InquiryForm(String submissionKey, String destination, String travelerName, Integer partySize,
                LocalDate startDate, LocalDate endDate, YearMonth preferredMonth, ContactMethod contactMethod,
                String email, String telegram, String whatsapp, String phone, Boolean consent, Long tourTemplateId) {
        this(submissionKey, destination, travelerName, partySize, startDate, endDate, preferredMonth, contactMethod,
                email, telegram, whatsapp, phone, consent, tourTemplateId, null, List.of(), null);
    }

    static InquiryForm empty(String submissionKey, Long tourTemplateId, LocalDate startDate, LocalDate endDate,
                             YearMonth preferredMonth, ItinerarySelection selection) {
        if (selection == null) {
            return empty(submissionKey, tourTemplateId, startDate, endDate, preferredMonth);
        }
        return new InquiryForm(submissionKey, null, null, selection.partySize(), startDate, endDate, preferredMonth,
                null, null, null, null, null, false, tourTemplateId, null, selection.optionKeys(), null);
    }
    static InquiryForm empty(String submissionKey, Long tourTemplateId, LocalDate startDate, LocalDate endDate, YearMonth preferredMonth) {
        return emptyDirect(submissionKey, tourTemplateId, null, startDate, endDate, preferredMonth);
    }

    static InquiryForm emptyDirect(String submissionKey, Long tourTemplateId, Long serviceId, LocalDate startDate,
                                   LocalDate endDate, YearMonth preferredMonth) {
        return new InquiryForm(submissionKey, null, null, null, startDate, endDate, preferredMonth,
                null, null, null, null, null, false, tourTemplateId, serviceId, List.of(), null);
    }

    @AssertTrue(message = "{inquiry.error.serviceSelection}")
    public boolean isServiceSelectionValid() {
        return serviceId == null || tourTemplateId == null;
    }

    Set<String> selectedOptionKeys() {
        return Set.copyOf(optionKeys);
    }

    String selectedContact() {
        return switch (contactMethod) {
            case EMAIL -> email;
            case TELEGRAM -> telegram;
            case WHATSAPP -> whatsapp;
            case PHONE -> phone;
        };
    }
}
