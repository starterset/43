package am.mghon._43.inquiry;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
class InquiryRetentionWorker {
    private static final Logger log = LoggerFactory.getLogger(InquiryRetentionWorker.class);

    private final InquiryRetentionService retention;

    InquiryRetentionWorker(InquiryRetentionService retention) {
        this.retention = retention;
    }

    @Scheduled(cron = "${inquiry.retention.cron:0 0 0 * * *}", zone = "${inquiry.retention.zone:UTC}")
    void cleanUp() {
        log.info("Inquiries deleted by retention cleanup: {}", retention.deleteExpired());
    }
}
