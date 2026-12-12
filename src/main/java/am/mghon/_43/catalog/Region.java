package am.mghon._43.catalog;

import am.mghon._43.staff.StaffAccount;
import jakarta.persistence.*;

import java.util.HashSet;
import java.util.Set;

@Entity
@Table(name = "region")
public class Region {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, unique = true, length = 100, updatable = false)
    private String regionKey;

    @Embedded
    private DestinationNames names;

    @Column(nullable = false)
    private int displayOrder;

    @Embedded
    private DestinationCover cover;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "created_by", updatable = false)
    private StaffAccount createdBy;

    @OneToMany(mappedBy = "region")
    private Set<Country> countries = new HashSet<>();

    protected Region() {
    }

    public Region(String regionKey, DestinationNames names, int displayOrder, DestinationCover cover) {
        this(regionKey, names, displayOrder, cover, null);
    }

    public Region(String regionKey, DestinationNames names, int displayOrder, DestinationCover cover,
                  StaffAccount createdBy) {
        this.regionKey = regionKey;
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

    public String regionKey() {
        return regionKey;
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

    public StaffAccount createdBy() {
        return createdBy;
    }
}
