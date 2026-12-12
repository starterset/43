package am.mghon._43.questionnaire;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

@Entity
@Table(name = "questionnaire_definition")
public class QuestionnaireDefinition {
    public static final short SINGLETON_ID = 1;

    @Id
    private short id = SINGLETON_ID;

    @Column(nullable = false)
    private boolean available;

    @Column(nullable = false)
    private long revision;

    protected QuestionnaireDefinition() {
    }

    QuestionnaireDefinition(boolean available, long revision) {
        this.id = SINGLETON_ID;
        this.available = available;
        this.revision = revision;
    }

    public static QuestionnaireDefinition unavailable() {
        return new QuestionnaireDefinition(false, 1L);
    }

    public short id() {
        return id;
    }

    public boolean available() {
        return available;
    }

    public long revision() {
        return revision;
    }

    void markAvailable() {
        this.available = true;
    }

    void markUnavailable() {
        this.available = false;
    }

    void bumpRevision() {
        this.revision = Math.incrementExact(this.revision);
    }
}
