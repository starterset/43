package am.mghon._43.pages;

import am.mghon._43.PostgresIntegrationTest;
import am.mghon._43.catalog.TourLanguage;
import am.mghon._43.catalog.LanguageEditionStatus;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.annotation.Transactional;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.postgresql.PostgreSQLContainer;

import java.util.Locale;

import static am.mghon._43.catalog.TourLanguage.*;
import static am.mghon._43.catalog.LanguageEditionStatus.*;
import static am.mghon._43.pages.SitePage.ABOUT;
import static am.mghon._43.pages.SitePage.CONTACTS;
import static am.mghon._43.pages.SitePageEditorService.contactsRevision;
import static am.mghon._43.pages.SitePageEditorService.languageEditionRevision;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest(properties = {"inquiry.retention.cron=-", "inquiry.notifications.scheduled=false",
        "inquiry.submission-secret=test-only-key-with-at-least-32-bytes"})
@PostgresIntegrationTest
@Transactional
class SitePagePersistenceTests {
    @Container
    static final PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:17-alpine");

    @Autowired
    SitePageRepository pages;
    @Autowired
    SitePageLanguageEditionRepository translations;
    @Autowired
    SitePageEditorService editor;
    @Autowired
    SitePageService publicPages;

    @DynamicPropertySource
    static void databaseProperties(DynamicPropertyRegistry properties) {
        properties.add("spring.datasource.url", postgres::getJdbcUrl);
        properties.add("spring.datasource.username", postgres::getUsername);
        properties.add("spring.datasource.password", postgres::getPassword);
    }

    @Test
    void shouldSeedOnlyUnpublishedPageIdentities() {
        var seededPages = pages.findAll();
        assertThat(seededPages).extracting(SitePage::key).containsExactlyInAnyOrder(ABOUT, CONTACTS);
        assertThat(seededPages).extracting(SitePage::contacts)
                .containsOnly(new SitePage.Contacts(null, null, null, null));
        assertThat(translations.count()).isZero();
    }

    @Test
    void shouldAllowIncompleteDraftsAndRejectDuplicatePageLanguage() {
        var copy = new SitePageLanguageEdition.Copy(null, "", " ", null, null, null);
        saveLanguageEdition(ABOUT, HY, copy);
        saveLanguageEdition(CONTACTS, HY, copy);
        assertThat(translations.findByPageKeyAndLanguage(ABOUT, HY)).get().satisfies(draft -> {
            assertThat(draft.status()).isEqualTo(DRAFT);
            assertThat(draft.copy()).isEqualTo(copy);
        });
        var about = pages.findById(ABOUT).orElseThrow();
        assertThatThrownBy(() -> translations.saveAndFlush(new SitePageLanguageEdition(about, HY, copy)))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @ParameterizedTest
    @MethodSource("am.mghon._43.pages.SitePageEditorServiceTests#blankRequiredFields")
    void shouldRejectBlankPublishedCopyAtDatabaseBoundary(String key, SitePageLanguageEdition.Copy copy) {
        var invalid = new SitePageLanguageEdition(pages.findById(key).orElseThrow(), RU, copy);
        invalid.changeStatus(PUBLISHED);
        assertThatThrownBy(() -> translations.saveAndFlush(invalid)).isInstanceOf(DataIntegrityViolationException.class)
                .hasRootCauseInstanceOf(java.sql.SQLException.class);
    }

    @Test
    void shouldPublishIndependentlyAndPreservePublishedCopyAndContactsOnRejectedEdits() {
        var about = new SitePageLanguageEdition.Copy("About", "Curators", "Selection", null, null, null);
        var contacts = new SitePageLanguageEdition.Copy("Contacts", null, null, "Intro", null, null);
        var empty = new SitePageLanguageEdition.Copy(null, null, null, null, null, null);
        var channels = new SitePage.Contacts(null, null, null, "+37499123456");
        updateContacts(channels);

        saveLanguageEdition(ABOUT, EN, about);
        saveLanguageEdition(ABOUT, HY, empty);
        transition(ABOUT, EN, PUBLISHED);
        saveLanguageEdition(CONTACTS, EN, contacts);
        saveLanguageEdition(CONTACTS, RU, contacts);
        transition(CONTACTS, EN, PUBLISHED);
        transition(CONTACTS, RU, PUBLISHED);

        assertThat(publicPages.detail(ABOUT, Locale.ENGLISH)).get().extracting(SitePageService.Detail::copy).isEqualTo(about);
        assertThat(publicPages.detail(ABOUT, Locale.forLanguageTag("hy"))).isEmpty();
        assertThat(publicPages.detail(ABOUT, Locale.forLanguageTag("ru"))).isEmpty();

        assertThatThrownBy(() -> saveLanguageEdition(CONTACTS, EN, empty)).hasMessage("REQUIRED_FOR_PUBLICATION");
        assertThatThrownBy(() -> updateContacts(new SitePage.Contacts(null, null, null, null)))
                .hasMessage("REQUIRED_FOR_PUBLICATION");
        assertThat(publicPages.detail(CONTACTS, Locale.ENGLISH)).contains(new SitePageService.Detail(contacts, channels));
        assertThat(publicPages.detail(CONTACTS, Locale.forLanguageTag("ru")))
                .contains(new SitePageService.Detail(contacts, channels));

        transition(CONTACTS, EN, WITHDRAWN);
        assertThat(publicPages.detail(CONTACTS, Locale.ENGLISH)).isEmpty();
        transition(CONTACTS, EN, PUBLISHED);
        assertThat(publicPages.detail(CONTACTS, Locale.ENGLISH)).contains(new SitePageService.Detail(contacts, channels));
    }

    private void saveLanguageEdition(String key, TourLanguage language, SitePageLanguageEdition.Copy copy) {
        editor.saveLanguageEdition(key, language, languageEditionRevision(editor.languageEdition(key, language)), copy);
    }

    private void transition(String key, TourLanguage language, LanguageEditionStatus status) {
        editor.transition(key, language, languageEditionRevision(editor.languageEdition(key, language)), status);
    }

    private void updateContacts(SitePage.Contacts contacts) {
        editor.updateContacts(contactsRevision(editor.contacts()), contacts);
    }
}
