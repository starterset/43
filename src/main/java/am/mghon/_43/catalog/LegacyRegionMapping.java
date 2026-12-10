package am.mghon._43.catalog;

import jakarta.persistence.*;

@Entity
@Table(name = "legacy_region_mapping")
public class LegacyRegionMapping {
    @Id
    @Column(name = "tag_id")
    private Long tagId;

    @OneToOne(fetch = FetchType.LAZY, optional = false)
    @MapsId
    @JoinColumn(name = "tag_id")
    private Tag tag;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "target_region_id")
    private Region targetRegion;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "target_country_id")
    private Country targetCountry;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "target_subregion_id")
    private Subregion targetSubregion;

    @Column(nullable = false)
    private boolean tooBroad;

    @Column(nullable = false)
    private boolean resolved;

    protected LegacyRegionMapping() {
    }

    public LegacyRegionMapping(Tag tag) {
        this.tag = tag;
    }

    void resolveToRegion(Region region) {
        this.targetRegion = region;
        this.targetCountry = null;
        this.targetSubregion = null;
        this.tooBroad = true;
        this.resolved = true;
    }

    void resolveToCountry(Country country) {
        this.targetRegion = null;
        this.targetCountry = country;
        this.targetSubregion = null;
        this.tooBroad = false;
        this.resolved = true;
    }

    void resolveToSubregion(Subregion subregion) {
        this.targetRegion = null;
        this.targetCountry = null;
        this.targetSubregion = subregion;
        this.tooBroad = false;
        this.resolved = true;
    }

    void resolveAsTooBroad() {
        this.targetRegion = null;
        this.targetCountry = null;
        this.targetSubregion = null;
        this.tooBroad = true;
        this.resolved = true;
    }

    void clearResolution() {
        this.targetRegion = null;
        this.targetCountry = null;
        this.targetSubregion = null;
        this.tooBroad = false;
        this.resolved = false;
    }

    public Long tagId() {
        return tagId;
    }

    public Tag tag() {
        return tag;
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

    public boolean tooBroad() {
        return tooBroad;
    }

    public boolean resolved() {
        return resolved;
    }
}
