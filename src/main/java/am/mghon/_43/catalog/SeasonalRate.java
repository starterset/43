package am.mghon._43.catalog;

import jakarta.persistence.*;

import java.time.LocalDate;

@Entity
@Table(name = "seasonal_rate")
public class SeasonalRate {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "tour_template_id", nullable = false)
    private TourTemplate template;

    @Column(name = "start_date", nullable = false)
    private LocalDate startDate;

    @Column(name = "end_date", nullable = false)
    private LocalDate endDate;

    @Column(name = "amount_amd", nullable = false)
    private long amountAmd;

    protected SeasonalRate() {
    }

    public SeasonalRate(TourTemplate template, LocalDate startDate, LocalDate endDate, long amountAmd) {
        this.template = template;
        changeRate(startDate, endDate, amountAmd);
    }

    void changeRate(LocalDate startDate, LocalDate endDate, long amountAmd) {
        this.startDate = startDate;
        this.endDate = endDate;
        this.amountAmd = amountAmd;
    }

    public Long id() {
        return id;
    }

    public TourTemplate template() {
        return template;
    }

    public LocalDate startDate() {
        return startDate;
    }

    public LocalDate endDate() {
        return endDate;
    }

    public long amountAmd() {
        return amountAmd;
    }
}
