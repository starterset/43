package am.mghon._43.showcase;

import am.mghon._43.staff.StaffAccount;
import jakarta.persistence.*;

import java.util.UUID;

@Entity
@Table(name = "service_template")
class ServiceTemplate {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "public_id", nullable = false, unique = true, updatable = false)
    private UUID publicId;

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
        this.publicId = UUID.randomUUID();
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

    public UUID publicId() {
        return publicId;
    }

    public StaffAccount createdBy() {
        return createdBy;
    }
}
