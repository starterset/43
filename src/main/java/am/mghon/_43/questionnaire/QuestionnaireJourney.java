package am.mghon._43.questionnaire;

import jakarta.persistence.*;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "questionnaire_journey")
public class QuestionnaireJourney {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, unique = true, updatable = false)
    private UUID opaqueId;

    @Column(nullable = false, updatable = false)
    private Instant startedAt;

    @Column(updatable = false)
    private Instant completedAt;

    @Column(updatable = false)
    private Boolean zeroMatch;

    @Column(nullable = false)
    private boolean archivedConversion;

    @Column(nullable = false)
    private boolean archivedBooking;

    protected QuestionnaireJourney() {
    }

    public QuestionnaireJourney(UUID opaqueId, Instant startedAt) {
        this.opaqueId = opaqueId;
        this.startedAt = startedAt;
    }

    public UUID opaqueId() {
        return opaqueId;
    }

    public Instant startedAt() {
        return startedAt;
    }

    public Instant completedAt() {
        return completedAt;
    }

    public Boolean zeroMatch() {
        return zeroMatch;
    }
}
