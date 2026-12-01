package am.mghon._43.inquiry;

import am.mghon._43.catalog.CatalogPricing;
import am.mghon._43.catalog.CatalogService.PublishedTour;
import com.fasterxml.jackson.annotation.JsonInclude;

@JsonInclude(JsonInclude.Include.NON_NULL)
record InquirySnapshot(String destination, int partySize, String startDate, String endDate, String preferredMonth,
                       PublishedTour tour, Estimate estimate) {
    enum Kind { PRICE, REQUEST_QUOTE }
    enum Basis { DATE, MONTH }

    @JsonInclude(JsonInclude.Include.NON_NULL)
    record Estimate(Kind kind, Long amd, Long rateId, Basis basis) {}

    InquirySnapshot(String destination, int partySize, String startDate, String endDate, String preferredMonth) {
        this(destination, partySize, startDate, endDate, preferredMonth, null, null);
    }

    InquirySnapshot withTour(PublishedTour tour, CatalogPricing.Result result) {
        Basis basis = preferredMonth == null ? Basis.DATE : Basis.MONTH;
        Estimate estimate = switch (result) {
            case CatalogPricing.Price price -> new Estimate(Kind.PRICE, price.amd(), price.rateId(), basis);
            case CatalogPricing.RequestQuote ignored -> new Estimate(Kind.REQUEST_QUOTE, null, null, basis);
        };
        return new InquirySnapshot(destination, partySize, startDate, endDate, preferredMonth, tour, estimate);
    }

    InquirySnapshot submittedFields() {
        return new InquirySnapshot(destination, partySize, startDate, endDate, preferredMonth);
    }

    int schemaVersion() {
        return tour == null ? 1 : 2;
    }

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
