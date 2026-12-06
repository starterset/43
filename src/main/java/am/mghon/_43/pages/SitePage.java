package am.mghon._43.pages;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

@Entity
@Table(name = "site_page")
class SitePage {
    static final String ABOUT = "about";
    static final String CONTACTS = "contacts";

    @Id
    @Column(name = "page_key")
    private String key;

    private String email;
    private String phone;
    private String telegram;
    private String whatsapp;

    protected SitePage() {
    }

    String key() {
        return key;
    }

    Contacts contacts() {
        return new Contacts(email, phone, telegram, whatsapp);
    }

    void changeContacts(Contacts contacts) {
        email = contacts.email();
        phone = contacts.phone();
        telegram = contacts.telegram();
        whatsapp = contacts.whatsapp();
    }

    record Contacts(String email, String phone, String telegram, String whatsapp) {
    }
}
