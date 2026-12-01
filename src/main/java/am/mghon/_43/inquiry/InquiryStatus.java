package am.mghon._43.inquiry;

import jakarta.persistence.AttributeConverter;

import java.util.List;
import java.util.Locale;

enum InquiryStatus {
    QUEUED, CLAIMED, CONTACTED, BOOKED, DECLINED;

    List<InquiryStatus> nextStatuses() {
        return switch (this) {
            case CLAIMED -> List.of(CONTACTED, DECLINED);
            case CONTACTED -> List.of(BOOKED, DECLINED);
            case QUEUED, BOOKED, DECLINED -> List.of();
        };
    }

    boolean closed() {
        return this == BOOKED || this == DECLINED;
    }

    public static class DatabaseConverter implements AttributeConverter<InquiryStatus, String> {
        @Override
        public String convertToDatabaseColumn(InquiryStatus status) {
            return status.name().toLowerCase(Locale.ROOT);
        }

        @Override
        public InquiryStatus convertToEntityAttribute(String status) {
            return InquiryStatus.valueOf(status.toUpperCase(Locale.ROOT));
        }
    }
}
