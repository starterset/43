package am.mghon._43.blog;

import am.mghon._43.staff.StaffAccount;
import jakarta.persistence.*;

import java.time.LocalDate;
import java.util.UUID;

@Entity
@Table(name = "blog_article")
class BlogArticle {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "public_id", nullable = false, unique = true, updatable = false)
    private UUID publicId;

    @Column(nullable = false)
    private LocalDate articleDate;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "created_by", updatable = false)
    private StaffAccount createdBy;

    protected BlogArticle() {
    }

    BlogArticle(LocalDate articleDate) {
        this(articleDate, null);
    }

    BlogArticle(LocalDate articleDate, StaffAccount createdBy) {
        this.publicId = UUID.randomUUID();
        this.articleDate = articleDate;
        this.createdBy = createdBy;
    }

    public LocalDate articleDate() {
        return articleDate;
    }

    void changeDate(LocalDate articleDate) {
        this.articleDate = articleDate;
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
