package am.mghon._43.questionnaire;

import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Size;

import java.time.LocalDate;
import java.time.YearMonth;
import java.time.format.DateTimeParseException;
import java.util.List;

public record QuestionnaireForm(String questionKey,
                                @NotEmpty(groups = RequiredChoice.class, message = "{questionnaire.error.required}")
                                @Size(max = 100, message = "{questionnaire.error.choice}") List<String> choices,
                                String departureDate, String preferredMonth) {

    public QuestionnaireForm {
        choices = choices == null ? List.of() : List.copyOf(choices);
        departureDate = departureDate == null ? "" : departureDate;
        preferredMonth = preferredMonth == null ? "" : preferredMonth;
    }

    @AssertTrue(groups = RequiredDate.class, message = "{questionnaire.error.required}")
    public boolean isDateSelected() {
        return !departureDate.isEmpty() || !preferredMonth.isEmpty();
    }

    @AssertTrue(message = "{questionnaire.error.date}")
    public boolean isDateSelectionValid() {
        try {
            return (departureDate.isEmpty() || preferredMonth.isEmpty())
                    && (departureDate.isEmpty() || departureDate.matches("[0-9]{4}-[0-9]{2}-[0-9]{2}")
                    && date().getYear() > 0)
                    && (preferredMonth.isEmpty() || preferredMonth.matches("[0-9]{4}-[0-9]{2}")
                    && month().getYear() > 0);
        } catch (DateTimeParseException ignored) {
            return false;
        }
    }

    LocalDate date() {
        return departureDate.isEmpty() ? null : LocalDate.parse(departureDate);
    }

    YearMonth month() {
        return preferredMonth.isEmpty() ? null : YearMonth.parse(preferredMonth);
    }

    interface RequiredChoice {
    }

    interface RequiredDate {
    }
}
