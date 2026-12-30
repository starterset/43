package am.mghon._43.pages;

import jakarta.validation.constraints.NotBlank;

import static am.mghon._43.pages.SitePage.ABOUT;

final class SitePageEditorForms {
    private SitePageEditorForms() {
    }

    record SharedContacts(String email, String phone, String telegram, String whatsapp,
                          @NotBlank(message = "{editor.validation.required}") String revision) {
        SitePage.Contacts contacts() {
            return new SitePage.Contacts(email, phone, telegram, whatsapp);
        }
    }

    record LanguageEditionForm(String title, String curators, String selection, String intro, String address, String hours,
                       @NotBlank(message = "{editor.validation.required}") String revision) {
        SitePageLanguageEdition.Copy copy(String key) {
            return ABOUT.equals(key)
                    ? new SitePageLanguageEdition.Copy(title, curators, selection, null, null, null)
                    : new SitePageLanguageEdition.Copy(title, null, null, intro, address, hours);
        }
    }

    record Transition(@NotBlank(message = "{editor.validation.required}") String revision) {
    }
}
