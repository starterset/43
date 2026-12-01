package am.mghon._43.inquiry;

import jakarta.validation.constraints.*;
import org.springframework.format.annotation.DateTimeFormat;

import java.time.LocalDate;
import java.time.YearMonth;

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
        @Positive(message = "{inquiry.error.tour}") Long tourTemplateId
) {
    static InquiryForm empty(String submissionKey, Long tourTemplateId, LocalDate startDate, LocalDate endDate, YearMonth preferredMonth) {
        return new InquiryForm(submissionKey, null, null, null, startDate, endDate, preferredMonth,
                null, null, null, null, null, false, tourTemplateId);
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
