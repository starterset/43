package am.mghon._43.showcase;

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

    protected ServiceTemplate() {
    }

    ServiceTemplate(String serviceKey, int displayOrder) {
        this.serviceKey = serviceKey;
        this.displayOrder = displayOrder;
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
}
