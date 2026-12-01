package am.mghon._43.inquiry;

import com.fasterxml.jackson.annotation.JsonInclude;

@JsonInclude(JsonInclude.Include.NON_NULL)
record InquirySnapshot(String destination, int partySize, String startDate, String endDate, String preferredMonth) {
    static final int SCHEMA_VERSION = 1;

    static InquirySnapshot from(InquiryForm form) {
        if (form.preferredMonth() != null && form.startDate() == null && form.endDate() == null) {
            return new InquirySnapshot(form.destination().strip(), form.partySize(), null, null,
                    form.preferredMonth().toString());
        }
        if (form.preferredMonth() == null && form.startDate() != null && form.endDate() != null
                && !form.endDate().isBefore(form.startDate())) {
            return new InquirySnapshot(form.destination().strip(), form.partySize(), form.startDate().toString(),
                    form.endDate().toString(), null);
        }
        throw new InquiryService.Rejected("inquiry.error.dates");
    }
}
