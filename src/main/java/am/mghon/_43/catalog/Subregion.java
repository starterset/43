package am.mghon._43.catalog;

import am.mghon._43.staff.StaffAccount;
import jakarta.persistence.*;

import java.util.HashSet;
import java.util.Set;

@Entity
@Table(name = "subregion", uniqueConstraints = @UniqueConstraint(columnNames = {"country_id", "subregion_key"}))
public class Subregion {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "subregion_key", nullable = false, length = 100, updatable = false)
    private String subregionKey;

    @Embedded
    private DestinationNames names;

    @Column(nullable = false)
    private int displayOrder;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "country_id", nullable = false)
    private Country country;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "created_by", updatable = false)
    private StaffAccount createdBy;

    @ManyToMany(mappedBy = "subregions")
    private Set<TourTemplate> templates = new HashSet<>();

    protected Subregion() {
    }

    public Subregion(Country country, String subregionKey, DestinationNames names, int displayOrder) {
        this(country, subregionKey, names, displayOrder, null);
    }

    public Subregion(Country country, String subregionKey, DestinationNames names, int displayOrder,
                     StaffAccount createdBy) {
        this.country = country;
        this.subregionKey = subregionKey;
        this.names = names;
        this.displayOrder = displayOrder;
        this.createdBy = createdBy;
    }

    void update(DestinationNames names, int displayOrder) {
        this.names = names;
        this.displayOrder = displayOrder;
    }

    public Long id() {
        return id;
    }

    public String subregionKey() {
        return subregionKey;
    }

    public DestinationNames names() {
        return names;
    }

    public int displayOrder() {
        return displayOrder;
    }

    public Country country() {
        return country;
    }

    public StaffAccount createdBy() {
        return createdBy;
    }
}
