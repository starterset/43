package am.mghon._43.questionnaire;

import am.mghon._43.catalog.Country;
import am.mghon._43.catalog.Region;
import am.mghon._43.catalog.Subregion;
import am.mghon._43.catalog.TourLanguage;
import am.mghon._43.recommendation.TravelerProfile;
import jakarta.persistence.*;

import java.math.BigDecimal;
import java.util.HashSet;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

@Entity
@Table(name = "questionnaire_option")
public class QuestionnaireOption {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "public_id", nullable = false, unique = true, updatable = false)
    private UUID publicId;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "question_id", nullable = false)
    private QuestionnaireQuestion question;

    @Column(name = "option_key", nullable = false, length = 100, updatable = false)
    private String key;

    @Column(nullable = false)
    private int displayOrder;

    @Column(nullable = false)
    private boolean active = true;

    @Column(nullable = false)
    private String labelHy;

    @Column(nullable = false)
    private String labelEn;

    @Column(nullable = false)
    private String labelRu;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "target_region_id")
    private Region targetRegion;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "target_country_id")
    private Country targetCountry;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "target_subregion_id")
    private Subregion targetSubregion;

    @OneToMany(mappedBy = "option", cascade = CascadeType.ALL, orphanRemoval = true)
    private Set<QuestionnaireProfileMapping> mappings = new HashSet<>();

    protected QuestionnaireOption() {
    }

    QuestionnaireOption(QuestionnaireQuestion question, String key, int displayOrder, boolean active,
                        String labelHy, String labelEn, String labelRu) {
        this.publicId = UUID.randomUUID();
        this.question = question;
        this.key = key;
        update(displayOrder, active, labelHy, labelEn, labelRu);
    }

    void update(int displayOrder, boolean active, String labelHy, String labelEn, String labelRu) {
        this.displayOrder = displayOrder;
        this.active = active;
        this.labelHy = labelHy;
        this.labelEn = labelEn;
        this.labelRu = labelRu;
    }

    public Long id() {
        return id;
    }

    public UUID publicId() {
        return publicId;
    }

    void removeMapping(QuestionnaireProfileMapping mapping) {
        mappings.remove(mapping);
    }

    public String key() {
        return key;
    }

    public int displayOrder() {
        return displayOrder;
    }

    public boolean active() {
        return active;
    }

    public String label(TourLanguage language) {
        return switch (language) {
            case HY -> labelHy;
            case EN -> labelEn;
            case RU -> labelRu;
        };
    }

    public Region targetRegion() {
        return targetRegion;
    }

    public Country targetCountry() {
        return targetCountry;
    }

    public Subregion targetSubregion() {
        return targetSubregion;
    }

    public Optional<TravelerProfile.GeographicTarget> geographicTarget() {
        if (targetRegion != null) {
            return Optional.of(new TravelerProfile.RegionTarget(targetRegion.id()));
        }
        if (targetCountry != null) {
            return Optional.of(new TravelerProfile.CountryTarget(targetCountry.id()));
        }
        if (targetSubregion != null) {
            return Optional.of(new TravelerProfile.SubregionTarget(targetSubregion.id()));
        }
        return Optional.empty();
    }

    public String targetKey() {
        if (targetRegion != null) {
            return "region:" + targetRegion.publicId();
        }
        if (targetCountry != null) {
            return "country:" + targetCountry.publicId();
        }
        if (targetSubregion != null) {
            return "subregion:" + targetSubregion.publicId();
        }
        return "";
    }

    public String targetType() {
        if (targetRegion != null) {
            return "region";
        }
        if (targetCountry != null) {
            return "country";
        }
        if (targetSubregion != null) {
            return "subregion";
        }
        return "";
    }

    public String targetName(TourLanguage language) {
        if (targetRegion != null) {
            return targetRegion.names().in(language);
        }
        if (targetCountry != null) {
            return targetCountry.names().in(language) + " (" + targetCountry.region().names().in(language) + ")";
        }
        if (targetSubregion != null) {
            var country = targetSubregion.country();
            return targetSubregion.names().in(language) + " (" + country.names().in(language) + ", "
                    + country.region().names().in(language) + ")";
        }
        return "";
    }

    public void assignRegionTarget(Region region) {
        this.targetRegion = region;
        this.targetCountry = null;
        this.targetSubregion = null;
    }

    public void assignCountryTarget(Country country) {
        this.targetRegion = null;
        this.targetCountry = country;
        this.targetSubregion = null;
    }

    public void assignSubregionTarget(Subregion subregion) {
        this.targetRegion = null;
        this.targetCountry = null;
        this.targetSubregion = subregion;
    }

    public void clearTarget() {
        this.targetRegion = null;
        this.targetCountry = null;
        this.targetSubregion = null;
    }

    public Set<QuestionnaireProfileMapping> mappings() {
        return Set.copyOf(mappings);
    }

    public void addMapping(QuestionnaireTagKey tagKey, BigDecimal weight) {
        mappings.add(new QuestionnaireProfileMapping(this, tagKey, weight));
    }
}
