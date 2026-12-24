package am.mghon._43.catalog;

import am.mghon._43.staff.StaffAccount;
import jakarta.persistence.*;

import java.util.HashSet;
import java.util.Set;
import java.util.UUID;

@Entity
@Table(name = "country", uniqueConstraints = @UniqueConstraint(columnNames = {"region_id", "country_key"}))
public class Country {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "public_id", nullable = false, unique = true, updatable = false)
    private UUID publicId;

    @Column(nullable = false, length = 100, updatable = false)
    private String countryKey;

    @Embedded
    private DestinationNames names;

    @Column(nullable = false)
    private int displayOrder;

    @Embedded
    private DestinationCover cover;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "region_id", nullable = false)
    private Region region;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "created_by", updatable = false)
    private StaffAccount createdBy;

    @ManyToMany(mappedBy = "countries")
    private Set<TourTemplate> templates = new HashSet<>();

    @OneToMany(mappedBy = "country")
    private Set<Subregion> subregions = new HashSet<>();

    protected Country() {
    }

    public Country(Region region, String countryKey, DestinationNames names, int displayOrder, DestinationCover cover) {
        this(region, countryKey, names, displayOrder, cover, null);
    }

    public Country(Region region, String countryKey, DestinationNames names, int displayOrder, DestinationCover cover,
                   StaffAccount createdBy) {
        this.publicId = UUID.randomUUID();
        this.region = region;
        this.countryKey = countryKey;
        this.names = names;
        this.displayOrder = displayOrder;
        this.cover = cover;
        this.createdBy = createdBy;
    }

    void update(DestinationNames names, int displayOrder, DestinationCover cover) {
        this.names = names;
        this.displayOrder = displayOrder;
        this.cover = cover;
    }

    public Long id() {
        return id;
    }

    public UUID publicId() {
        return publicId;
    }

    public String countryKey() {
        return countryKey;
    }

    public DestinationNames names() {
        return names;
    }

    public int displayOrder() {
        return displayOrder;
    }

    public DestinationCover cover() {
        return cover;
    }

    public Region region() {
        return region;
    }

    public StaffAccount createdBy() {
        return createdBy;
    }

    public Set<Subregion> subregions() {
        return Set.copyOf(subregions);
    }
}
