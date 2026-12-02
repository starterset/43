package am.mghon._43.catalog;

import jakarta.persistence.*;

@Entity
@Table(name = "tour_translation")
public class TourTranslation {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "tour_template_id", nullable = false)
    private TourTemplate template;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private TourLanguage language;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private TranslationStatus status;

    @Column(nullable = false)
    private String title;

    @Column(nullable = false)
    private String summary;

    @Column(nullable = false)
    private String whomItSuits;

    @Column(nullable = false)
    private String signatureExperience;

    @Column(nullable = false)
    private String itinerary;

    protected TourTranslation() {
    }

    public TourTranslation(TourTemplate template, TourLanguage language, TranslationStatus status,
                           String title, String summary, String whomItSuits, String signatureExperience,
                           String itinerary) {
        this.template = template;
        this.language = language;
        this.status = status;
        changeCopy(title, summary, whomItSuits, signatureExperience, itinerary);
    }

    void changeCopy(String title, String summary, String whomItSuits, String signatureExperience, String itinerary) {
        this.title = title;
        this.summary = summary;
        this.whomItSuits = whomItSuits;
        this.signatureExperience = signatureExperience;
        this.itinerary = itinerary;
    }

    void changeStatus(TranslationStatus status) {
        this.status = status;
    }

    public Long id() {
        return id;
    }

    public TourTemplate template() {
        return template;
    }

    public TourLanguage language() {
        return language;
    }

    public TranslationStatus status() {
        return status;
    }

    public String title() {
        return title;
    }

    public String summary() {
        return summary;
    }

    public String whomItSuits() {
        return whomItSuits;
    }

    public String signatureExperience() {
        return signatureExperience;
    }

    public String itinerary() {
        return itinerary;
    }
}
