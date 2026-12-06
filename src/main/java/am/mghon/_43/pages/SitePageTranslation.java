package am.mghon._43.pages;

import am.mghon._43.catalog.TourLanguage;
import am.mghon._43.catalog.TranslationStatus;
import jakarta.persistence.*;

@Entity
@Table(name = "site_page_translation")
class SitePageTranslation {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "page_key")
    private SitePage page;

    @Enumerated(EnumType.STRING)
    private TourLanguage language;

    @Enumerated(EnumType.STRING)
    private TranslationStatus status = TranslationStatus.DRAFT;

    private String title;
    private String curators;
    private String selection;
    private String intro;
    private String address;
    private String hours;

    protected SitePageTranslation() {
    }

    SitePageTranslation(SitePage page, TourLanguage language, Copy copy) {
        this.page = page;
        this.language = language;
        changeCopy(copy);
    }

    SitePage page() {
        return page;
    }

    TranslationStatus status() {
        return status;
    }

    Copy copy() {
        return new Copy(title, curators, selection, intro, address, hours);
    }

    void changeCopy(Copy copy) {
        title = copy.title();
        curators = copy.curators();
        selection = copy.selection();
        intro = copy.intro();
        address = copy.address();
        hours = copy.hours();
    }

    void changeStatus(TranslationStatus status) {
        this.status = status;
    }

    record Copy(String title, String curators, String selection, String intro, String address, String hours) {
    }
}
