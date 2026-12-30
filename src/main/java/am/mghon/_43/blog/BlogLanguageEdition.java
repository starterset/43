package am.mghon._43.blog;

import am.mghon._43.catalog.TourLanguage;
import am.mghon._43.catalog.LanguageEditionStatus;
import jakarta.persistence.*;

@Entity
@Table(name = "blog_translation")
class BlogLanguageEdition {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "blog_article_id", nullable = false)
    private BlogArticle article;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 2)
    private TourLanguage language;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 9)
    private LanguageEditionStatus status = LanguageEditionStatus.DRAFT;

    private String title;
    private String summary;
    private String body;

    protected BlogLanguageEdition() {
    }

    BlogLanguageEdition(BlogArticle article, TourLanguage language, String title, String summary,
                    String body) {
        this.article = article;
        this.language = language;
        changeCopy(title, summary, body);
    }

    void changeCopy(String title, String summary, String body) {
        this.title = title;
        this.summary = summary;
        this.body = body;
    }

    void changeStatus(LanguageEditionStatus status) {
        this.status = status;
    }

    LanguageEditionStatus status() {
        return status;
    }

    BlogArticle article() {
        return article;
    }

    TourLanguage language() {
        return language;
    }

    String title() {
        return title;
    }

    String summary() {
        return summary;
    }

    String body() {
        return body;
    }
}
