package am.mghon._43.showcase;

import am.mghon._43.staff.StaffAccount;
import jakarta.persistence.*;

@Entity
@Table(name = "service_template")
class ServiceTemplate {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, unique = true, updatable = false)
    private String serviceKey;

    @Column(nullable = false)
    private int displayOrder;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "created_by", updatable = false)
    private StaffAccount createdBy;

    protected ServiceTemplate() {
    }

    ServiceTemplate(String serviceKey, int displayOrder) {
        this(serviceKey, displayOrder, null);
    }

    ServiceTemplate(String serviceKey, int displayOrder, StaffAccount createdBy) {
        this.serviceKey = serviceKey;
        this.displayOrder = displayOrder;
        this.createdBy = createdBy;
    }

    public String serviceKey() {
        return serviceKey;
    }

    public int displayOrder() {
        return displayOrder;
    }

    void changeDisplayOrder(int displayOrder) {
        this.displayOrder = displayOrder;
    }

    public Long id() {
        return id;
    }

    public StaffAccount createdBy() {
        return createdBy;
    }
}
