package am.mghon._43.showcase;

import am.mghon._43.catalog.TourLanguage;
import am.mghon._43.catalog.LanguageEditionStatus;
import jakarta.persistence.*;

@Entity
@Table(name = "service_translation")
class ServiceLanguageEdition {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "service_template_id", nullable = false)
    private ServiceTemplate template;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 2)
    private TourLanguage language;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 9)
    private LanguageEditionStatus status = LanguageEditionStatus.DRAFT;

    private String title;
    private String summary;
    private String description;
    private String callToAction;

    protected ServiceLanguageEdition() {
    }

    ServiceLanguageEdition(ServiceTemplate template, TourLanguage language, String title, String summary,
                       String description, String callToAction) {
        this.template = template;
        this.language = language;
        changeCopy(title, summary, description, callToAction);
    }

    void changeCopy(String title, String summary, String description, String callToAction) {
        this.title = title;
        this.summary = summary;
        this.description = description;
        this.callToAction = callToAction;
    }

    void changeStatus(LanguageEditionStatus status) {
        this.status = status;
    }

    LanguageEditionStatus status() {
        return status;
    }

    long templateId() {
        return template.id();
    }

    TourLanguage language() {
        return language;
    }

    String title() {
        return title;
    }

    String summary() {
        return summary;
    }

    String description() {
        return description;
    }

    String callToAction() {
        return callToAction;
    }
}
