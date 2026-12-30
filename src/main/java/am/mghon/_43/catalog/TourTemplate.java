package am.mghon._43.catalog;

import am.mghon._43.staff.StaffAccount;
import jakarta.persistence.*;

import java.util.HashSet;
import java.util.Set;
import java.util.UUID;

@Entity
@Table(name = "tour_template")
public class TourTemplate {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "public_id", nullable = false, unique = true, updatable = false)
    private UUID publicId;

    @Enumerated(EnumType.STRING)
    private TourPace pace;

    @Column(nullable = false)
    private boolean featured;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "created_by", updatable = false)
    private StaffAccount createdBy;

    @ManyToMany
    @JoinTable(name = "tour_template_tag", joinColumns = @JoinColumn(name = "tour_template_id"),
            inverseJoinColumns = @JoinColumn(name = "tag_id"))
    private Set<Tag> tags = new HashSet<>();

    @ManyToMany
    @JoinTable(name = "tour_template_country", joinColumns = @JoinColumn(name = "tour_template_id"),
            inverseJoinColumns = @JoinColumn(name = "country_id"))
    private Set<Country> countries = new HashSet<>();

    @ManyToMany
    @JoinTable(name = "tour_template_subregion", joinColumns = @JoinColumn(name = "tour_template_id"),
            inverseJoinColumns = @JoinColumn(name = "subregion_id"))
    private Set<Subregion> subregions = new HashSet<>();

    @OneToMany(mappedBy = "template")
    private Set<TourLanguageEdition> languageEditions = new HashSet<>();

    @ElementCollection
    @CollectionTable(name = "tour_template_season", joinColumns = @JoinColumn(name = "tour_template_id"))
    @Column(name = "month_number", nullable = false)
    private Set<Integer> suitableMonths = new HashSet<>();

    protected TourTemplate() {
    }

    public TourTemplate(TourPace pace, Set<Tag> tags, Set<Integer> suitableMonths) {
        this(pace, tags, suitableMonths, null);
    }

    public TourTemplate(TourPace pace, Set<Tag> tags, Set<Integer> suitableMonths, StaffAccount createdBy) {
        this(pace, tags, suitableMonths, createdBy, false);
    }

    TourTemplate(TourPace pace, Set<Tag> tags, Set<Integer> suitableMonths, StaffAccount createdBy,
                 boolean featured) {
        this.publicId = UUID.randomUUID();
        this.createdBy = createdBy;
        this.tags.addAll(tags);
        changeDetails(pace, suitableMonths, featured);
    }

    void changeDetails(TourPace pace, Set<Integer> suitableMonths, boolean featured) {
        this.pace = pace;
        this.suitableMonths.clear();
        this.suitableMonths.addAll(suitableMonths);
        this.featured = featured;
    }

    void assignTags(Set<Tag> tags) {
        this.tags.clear();
        this.tags.addAll(tags);
    }

    public void assignCountries(Set<Country> countries) {
        this.countries.clear();
        this.countries.addAll(countries);
    }

    public Set<Country> countries() {
        return Set.copyOf(countries);
    }

    public void assignSubregions(Set<Subregion> subregions) {
        this.subregions.clear();
        this.subregions.addAll(subregions);
    }

    public Set<Subregion> subregions() {
        return Set.copyOf(subregions);
    }

    public Long id() {
        return id;
    }

    public UUID publicId() {
        return publicId;
    }

    public TourPace pace() {
        return pace;
    }

    public boolean featured() {
        return featured;
    }

    public StaffAccount createdBy() {
        return createdBy;
    }

    public Set<Tag> tags() {
        return Set.copyOf(tags);
    }

    public Set<Integer> suitableMonths() {
        return Set.copyOf(suitableMonths);
    }

    Set<TourLanguageEdition> languageEditions() {
        return Set.copyOf(languageEditions);
    }
}
