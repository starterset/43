package am.mghon._43.pages;

import am.mghon._43.catalog.TourLanguage;
import am.mghon._43.catalog.LanguageEditionStatus;
import jakarta.persistence.*;

@Entity
@Table(name = "site_page_translation")
class SitePageLanguageEdition {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "page_key")
    private SitePage page;

    @Enumerated(EnumType.STRING)
    private TourLanguage language;

    @Enumerated(EnumType.STRING)
    private LanguageEditionStatus status = LanguageEditionStatus.DRAFT;

    private String title;
    private String curators;
    private String selection;
    private String intro;
    private String address;
    private String hours;

    protected SitePageLanguageEdition() {
    }

    SitePageLanguageEdition(SitePage page, TourLanguage language, Copy copy) {
        this.page = page;
        this.language = language;
        changeCopy(copy);
    }

    SitePage page() {
        return page;
    }

    TourLanguage language() {
        return language;
    }

    LanguageEditionStatus status() {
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

    void changeStatus(LanguageEditionStatus status) {
        this.status = status;
    }

    record Copy(String title, String curators, String selection, String intro, String address, String hours) {
    }
}
