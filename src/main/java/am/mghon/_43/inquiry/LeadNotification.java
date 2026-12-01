package am.mghon._43.inquiry;

import jakarta.persistence.*;

import java.time.Instant;
import java.util.Locale;
import java.util.UUID;

@Entity
@Table(name = "lead_notification")
public class LeadNotification {
    @Id
    @Column(name = "inquiry_id")
    private Long inquiryId;
    @Convert(converter = StateConverter.class)
    @Column(name = "delivery_state", nullable = false)
    private State state;
    @Column(name = "attempt_count", nullable = false)
    private int attemptCount;
    @Column(name = "next_attempt_at")
    private Instant nextAttemptAt;
    @Column(name = "lease_token")
    private UUID leaseToken;
    @Column(name = "lease_expires_at")
    private Instant leaseExpiresAt;

    protected LeadNotification() {
    }

    LeadNotification(long inquiryId, Instant nextAttemptAt) {
        this.inquiryId = inquiryId;
        this.state = State.PENDING;
        this.nextAttemptAt = nextAttemptAt;
    }

    long inquiryId() {
        return inquiryId;
    }

    int attemptCount() {
        return attemptCount;
    }

    UUID leaseToken() {
        return leaseToken;
    }

    Instant leaseExpiresAt() {
        return leaseExpiresAt;
    }

    public enum State {
        PENDING, IN_FLIGHT, SENT, TERMINAL_FAILURE
    }

    static class StateConverter implements AttributeConverter<State, String> {
        @Override
        public String convertToDatabaseColumn(State state) {
            return state.name().toLowerCase(Locale.ROOT);
        }

        @Override
        public State convertToEntityAttribute(String value) {
            return State.valueOf(value.toUpperCase(Locale.ROOT));
        }
    }
}
