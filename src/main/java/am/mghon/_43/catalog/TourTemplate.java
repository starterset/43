package am.mghon._43.catalog;

import jakarta.persistence.*;

import java.util.HashSet;
import java.util.Set;

@Entity
@Table(name = "tour_template")
public class TourTemplate {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private TourPace pace;

    @ManyToMany
    @JoinTable(name = "tour_template_tag", joinColumns = @JoinColumn(name = "tour_template_id"),
            inverseJoinColumns = @JoinColumn(name = "tag_id"))
    private Set<Tag> tags = new HashSet<>();

    @ElementCollection
    @CollectionTable(name = "tour_template_season", joinColumns = @JoinColumn(name = "tour_template_id"))
    @Column(name = "month_number", nullable = false)
    private Set<Integer> suitableMonths = new HashSet<>();

    protected TourTemplate() {
    }

    public TourTemplate(TourPace pace, Set<Tag> tags, Set<Integer> suitableMonths) {
        this.pace = pace;
        this.tags.addAll(tags);
        this.suitableMonths.addAll(suitableMonths);
    }

    public Long id() {
        return id;
    }

    public TourPace pace() {
        return pace;
    }

    public Set<Tag> tags() {
        return Set.copyOf(tags);
    }

    public Set<Integer> suitableMonths() {
        return Set.copyOf(suitableMonths);
    }
}
