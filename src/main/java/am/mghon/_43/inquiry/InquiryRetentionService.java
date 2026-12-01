package am.mghon._43.inquiry;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;

@Service
class InquiryRetentionService {
    private final InquiryWorkflowRepository inquiries;
    private final Clock clock;

    InquiryRetentionService(InquiryWorkflowRepository inquiries, Clock clock) {
        this.inquiries = inquiries;
        this.clock = clock;
    }

    @Transactional
    int deleteExpired() {
        // Floor the bound to PostgreSQL precision so the driver cannot round it up.
        Instant cutoff = clock.instant().minus(Duration.ofDays(90)).truncatedTo(ChronoUnit.MICROS);
        return inquiries.deleteClosedThrough(List.of(InquiryStatus.BOOKED, InquiryStatus.DECLINED), cutoff);
    }
}
