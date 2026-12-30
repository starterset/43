package am.mghon._43.pages;

import am.mghon._43.catalog.TourLanguage;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.function.Function;

import static am.mghon._43.catalog.LanguageEditionStatus.PUBLISHED;

@Service
@Transactional(readOnly = true)
public class SitePageService {
    private final SitePageLanguageEditionRepository languageEditions;

    SitePageService(SitePageLanguageEditionRepository languageEditions) {
        this.languageEditions = languageEditions;
    }

    Optional<Detail> detail(String key, Locale locale) {
        return languageEditions.findByPageKeyAndLanguageAndStatus(key, TourLanguage.fromLocale(locale), PUBLISHED)
                .map(translation -> new Detail(translation.copy(), translation.page().contacts()));
    }

    public List<String> publishedKeys(Locale locale) {
        return languageEditions.findPageKeys(TourLanguage.fromLocale(locale), PUBLISHED);
    }

    List<String> publishedLanguageTags(String key) {
        return languageEditions.findLanguages(key, PUBLISHED).stream()
                .sorted()
                .map(language -> language.name().toLowerCase(Locale.ROOT))
                .toList();
    }

    static List<ContactLink> contactLinks(SitePage.Contacts contacts) {
        // Publication and edits of published contacts validate every supplied value.
        List<ContactLink> links = new ArrayList<>(4);
        addLink(links, "inquiry.contact.EMAIL", contacts.email(), SitePageService::emailHref);
        addLink(links, "inquiry.contact.PHONE", contacts.phone(),
                phone -> "tel:+" + phone.replaceAll("[^0-9]", ""));
        addLink(links, "inquiry.contact.TELEGRAM", contacts.telegram(),
                username -> "https://t.me/" + username.replaceFirst("^@", ""));
        addLink(links, "inquiry.contact.WHATSAPP", contacts.whatsapp(),
                phone -> "https://wa.me/" + phone.replaceAll("[^0-9]", ""));
        return links;
    }

    private static void addLink(List<ContactLink> links, String label, String value, Function<String, String> href) {
        if (value != null && !value.isBlank()) {
            String text = value.strip();
            links.add(new ContactLink(label, text, href.apply(text)));
        }
    }

    private static String emailHref(String address) {
        int separator = address.lastIndexOf('@');
        String localPart = encodeEmailPart(address.substring(0, separator));
        String domain = encodeEmailPart(address.substring(separator + 1));
        return "mailto:" + localPart + "@" + domain;
    }

    private static String encodeEmailPart(String part) {
        return URLEncoder.encode(part, StandardCharsets.UTF_8).replace("+", "%20");
    }

    @SuppressWarnings("unused") // Called by the shared Thymeleaf footer.
    public List<ContactLink> publishedContactLinks(Locale locale) {
        return detail(SitePage.CONTACTS, locale)
                .map(page -> contactLinks(page.contacts()))
                .orElseGet(List::of);
    }

    public record ContactLink(String label, String value, String href) {
    }

    record Detail(SitePageLanguageEdition.Copy copy, SitePage.Contacts contacts) {
    }
}
