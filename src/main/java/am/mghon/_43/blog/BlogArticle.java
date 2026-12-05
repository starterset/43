package am.mghon._43.blog;

import jakarta.persistence.*;

import java.time.LocalDate;

@Entity
@Table(name = "blog_article")
class BlogArticle {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false)
    private LocalDate articleDate;

    protected BlogArticle() {
    }

    BlogArticle(LocalDate articleDate) {
        this.articleDate = articleDate;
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
}
