package am.mghon._43.inquiry;

import org.springframework.stereotype.Service;

import java.time.Instant;

@Service
public class InquiryConversionService {
    private final InquiryWorkflowRepository inquiries;

    InquiryConversionService(InquiryWorkflowRepository inquiries) {
        this.inquiries = inquiries;
    }

    public CohortCounts countCompletions(Instant fromInclusive, Instant toExclusive) {
        var counts = inquiries.countCompletions(fromInclusive, toExclusive, InquiryStatus.BOOKED);
        return new CohortCounts(counts.getCompletions(), counts.getConvertedCompletions(), counts.getBookedCompletions());
    }

    public record CohortCounts(long completions, long convertedCompletions, long bookedCompletions) {
        public double conversionRate() {
            return completions == 0 ? 0.0 : (double) convertedCompletions / completions;
        }
    }
}
