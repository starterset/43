package am.mghon._43.pages;

import am.mghon._43.catalog.LanguageEditionStatus;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import java.util.Optional;
import java.util.stream.Stream;

import static am.mghon._43.catalog.TourLanguage.EN;
import static am.mghon._43.catalog.LanguageEditionStatus.*;
import static am.mghon._43.pages.SitePage.ABOUT;
import static am.mghon._43.pages.SitePage.CONTACTS;
import static am.mghon._43.pages.SitePageEditorService.contactsRevision;
import static am.mghon._43.pages.SitePageEditorService.languageEditionRevision;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.params.provider.Arguments.arguments;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class SitePageEditorServiceTests {
    private static final CopyFixture VALID = new CopyFixture(
            new SitePageLanguageEdition.Copy("About", "Curators", "Selection", null, null, null),
            new SitePageLanguageEdition.Copy("Contacts", null, null, "Intro", null, null));
    private static final SitePage.Contacts EMAIL = new SitePage.Contacts("hello@example.org", null, null, null);

    private final SitePageRepository pages = mock(SitePageRepository.class);
    private final SitePageLanguageEditionRepository translations = mock(SitePageLanguageEditionRepository.class);
    private final SitePageEditorService editor = new SitePageEditorService(pages, translations);
    private final SitePage page = new SitePage();

    static Stream<Arguments> transitions() {
        return Stream.of(ABOUT, CONTACTS).flatMap(key -> Stream.of(null, DRAFT, PUBLISHED, WITHDRAWN)
                .flatMap(from -> Stream.of(LanguageEditionStatus.values()).map(to -> arguments(key, from, to))));
    }

    static Stream<Arguments> blankRequiredFields() {
        return Stream.of(null, "", " ", "\t", "\r\n").flatMap(blank -> Stream.of(
                arguments(ABOUT, new SitePageLanguageEdition.Copy(blank, "Curators", "Selection", null, null, null)),
                arguments(ABOUT, new SitePageLanguageEdition.Copy("About", blank, "Selection", null, null, null)),
                arguments(ABOUT, new SitePageLanguageEdition.Copy("About", "Curators", blank, null, null, null)),
                arguments(CONTACTS, new SitePageLanguageEdition.Copy(blank, null, null, "Intro", null, null)),
                arguments(CONTACTS, new SitePageLanguageEdition.Copy("Contacts", null, null, blank, null, null))));
    }

    static Stream<SitePage.Contacts> validChannels() {
        return Stream.of(EMAIL, new SitePage.Contacts(null, "+374 10 123456", null, null),
                new SitePage.Contacts(null, null, "@agency_tours", null),
                new SitePage.Contacts(" ", null, "agency_tours", null),
                new SitePage.Contacts(null, null, null, "+37499123456"));
    }

    static Stream<Arguments> invalidChannels() {
        return Stream.of(
                arguments(new SitePage.Contacts(null, "", "\t", "\r\n"), "REQUIRED_FOR_PUBLICATION"),
                arguments(new SitePage.Contacts("Name <hello@example.org>", "+37410123456", null, null), "INVALID_VALUE"),
                arguments(new SitePage.Contacts(EMAIL.email(), "010123456", null, null), "INVALID_VALUE"),
                arguments(new SitePage.Contacts(EMAIL.email(), "-+37410123456", null, null), "INVALID_VALUE"),
                arguments(new SitePage.Contacts(EMAIL.email(), null, null, "(+374)99123456"), "INVALID_VALUE"),
                arguments(new SitePage.Contacts(EMAIL.email(), null, "https://t.me/agency", null), "INVALID_VALUE"),
                arguments(new SitePage.Contacts(EMAIL.email(), null, null, "https://wa.me/37499123456"), "INVALID_VALUE"));
    }

    @BeforeEach
    void setUp() {
        when(pages.findForUpdateByKey(ABOUT)).thenReturn(Optional.of(page));
        when(pages.findForUpdateByKey(CONTACTS)).thenReturn(Optional.of(page));
        page.changeContacts(EMAIL);
    }

    @ParameterizedTest
    @MethodSource("transitions")
    void shouldApplyOnlyAllowedTransitions(String key, LanguageEditionStatus from, LanguageEditionStatus to) {
        var translation = from == null ? null : languageEdition(key, from, VALID.forPage(key));
        if ((to == PUBLISHED && (from == DRAFT || from == WITHDRAWN))
                || (to == WITHDRAWN && from == PUBLISHED)) {
            editor.transition(key, EN, original(key), to);
            assertThat(translation.status()).isEqualTo(to);
        } else {
            assertThatThrownBy(() -> editor.transition(key, EN, original(key), to)).hasMessage("INVALID_TRANSITION");
            if (translation != null) {
                assertThat(translation.status()).isEqualTo(from);
            }
        }
    }

    @ParameterizedTest
    @MethodSource("blankRequiredFields")
    void shouldRejectEachBlankRequiredFieldOnPublishRepublishAndPublishedSave(String key, SitePageLanguageEdition.Copy copy) {
        var draft = languageEdition(key, DRAFT, copy);
        assertThatThrownBy(() -> editor.transition(key, EN, original(key), PUBLISHED)).hasMessage("REQUIRED_FOR_PUBLICATION");
        assertThat(draft.status()).isEqualTo(DRAFT);

        draft.changeStatus(WITHDRAWN);
        assertThatThrownBy(() -> editor.transition(key, EN, original(key), PUBLISHED)).hasMessage("REQUIRED_FOR_PUBLICATION");
        assertThat(draft.status()).isEqualTo(WITHDRAWN);

        var published = languageEdition(key, PUBLISHED, VALID.forPage(key));
        assertThatThrownBy(() -> editor.saveLanguageEdition(key, EN, original(key), copy)).hasMessage("REQUIRED_FOR_PUBLICATION");
        assertThat(published.copy()).isEqualTo(VALID.forPage(key));
    }

    @Test
    void shouldSaveSubmittedFixedPageCopyBeforePublishing() {
        var translation = languageEdition(ABOUT, DRAFT, VALID.about());
        var submitted = new SitePageLanguageEdition.Copy("Submitted about", "New curators", "New selection",
                null, null, null);

        editor.saveAndPublishLanguageEdition(ABOUT, EN, original(ABOUT), submitted);

        assertThat(translation.status()).isEqualTo(PUBLISHED);
        assertThat(translation.copy()).isEqualTo(submitted);
    }

    @Test
    void shouldKeepFixedPageDraftUnchangedWhenSubmittedCopyCannotPublish() {
        var draft = languageEdition(ABOUT, DRAFT, VALID.about());
        var incomplete = new SitePageLanguageEdition.Copy("Incomplete replacement", "", "Selection", null, null, null);
        assertThatThrownBy(() -> editor.saveAndPublishLanguageEdition(ABOUT, EN, original(ABOUT), incomplete))
                .hasMessage("REQUIRED_FOR_PUBLICATION");
        assertThat(draft.status()).isEqualTo(DRAFT);
        assertThat(draft.copy()).isEqualTo(VALID.about());
    }

    @ParameterizedTest
    @MethodSource("validChannels")
    void shouldPublishContactsWithAnyOneValidChannel(SitePage.Contacts channels) {
        page.changeContacts(channels);
        var translation = languageEdition(CONTACTS, DRAFT, VALID.contacts());
        editor.transition(CONTACTS, EN, original(CONTACTS), PUBLISHED);
        assertThat(translation.status()).isEqualTo(PUBLISHED);
    }

    @ParameterizedTest
    @MethodSource("invalidChannels")
    void shouldRejectInvalidChannelsOnPublishRepublishPublishedSaveAndSharedEdit(SitePage.Contacts channels, String error) {
        page.changeContacts(channels);
        var translation = languageEdition(CONTACTS, DRAFT, VALID.contacts());
        assertThatThrownBy(() -> editor.transition(CONTACTS, EN, original(CONTACTS), PUBLISHED)).hasMessage(error);
        assertThat(translation.status()).isEqualTo(DRAFT);
        translation.changeStatus(WITHDRAWN);
        assertThatThrownBy(() -> editor.transition(CONTACTS, EN, original(CONTACTS), PUBLISHED)).hasMessage(error);
        assertThat(translation.status()).isEqualTo(WITHDRAWN);
        translation.changeStatus(PUBLISHED);
        var replacement = new SitePageLanguageEdition.Copy("Changed", null, null, "Intro", null, null);
        assertThatThrownBy(() -> editor.saveLanguageEdition(CONTACTS, EN, original(CONTACTS), replacement)).hasMessage(error);
        assertThat(translation.copy()).isEqualTo(VALID.contacts());

        page.changeContacts(EMAIL);
        when(translations.findAllByPageKeyAndStatus(CONTACTS, PUBLISHED)).thenReturn(java.util.List.of(translation));
        assertThatThrownBy(() -> editor.updateContacts(contactsRevision(page.contacts()), channels)).hasMessage(error);
        assertThat(page.contacts()).isEqualTo(EMAIL);
    }

    @Test
    void shouldAllowClearingSharedContactsWithNoPublishedTranslations() {
        var empty = new SitePage.Contacts(null, null, null, null);
        editor.updateContacts(contactsRevision(page.contacts()), empty);
        assertThat(page.contacts()).isEqualTo(empty);
    }

    private String original(String key) {
        return languageEditionRevision(translations.findByPageKeyAndLanguage(key, EN)
                .map(SitePageEditorService.LanguageEditionValues::from));
    }

    private SitePageLanguageEdition languageEdition(String key, LanguageEditionStatus status, SitePageLanguageEdition.Copy copy) {
        var translation = new SitePageLanguageEdition(page, EN, copy);
        translation.changeStatus(status);
        when(translations.findByPageKeyAndLanguage(key, EN)).thenReturn(Optional.of(translation));
        return translation;
    }

    private record CopyFixture(SitePageLanguageEdition.Copy about, SitePageLanguageEdition.Copy contacts) {
        SitePageLanguageEdition.Copy forPage(String key) {
            return ABOUT.equals(key) ? about : contacts;
        }
    }
}
