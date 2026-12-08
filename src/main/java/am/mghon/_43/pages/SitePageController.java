package am.mghon._43.pages;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.server.ResponseStatusException;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.Function;
import java.util.regex.Pattern;

import static am.mghon._43.pages.SitePage.ABOUT;
import static am.mghon._43.pages.SitePage.CONTACTS;

@Controller
class SitePageController {
    private static final Pattern PARAGRAPH_BREAK = Pattern.compile("\\r?\\n(?:[ \\t]*\\r?\\n)+");

    private final SitePageService pages;

    SitePageController(SitePageService pages) {
        this.pages = pages;
    }

    @GetMapping("/about")
    String about(Locale locale, Model model) {
        var copy = detail(ABOUT, locale, model).copy();
        model.addAttribute("copy", copy);
        model.addAttribute("curatorParagraphs", PARAGRAPH_BREAK.split(copy.curators().strip()));
        model.addAttribute("selectionParagraphs", PARAGRAPH_BREAK.split(copy.selection().strip()));
        return "about";
    }

    private static List<ContactLink> contactLinks(SitePage.Contacts contacts) {
        // Publication and edits of published contacts validate every supplied value.
        List<ContactLink> links = new ArrayList<>(4);
        addLink(links, "inquiry.contact.EMAIL", contacts.email(), SitePageController::emailHref);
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

    @GetMapping("/contacts")
    String contacts(Locale locale, Model model) {
        var page = detail(CONTACTS, locale, model);
        model.addAttribute("copy", page.copy());
        model.addAttribute("channels", contactLinks(page.contacts()));
        return "contacts";
    }

    record ContactLink(String label, String value, String href) {
    }

    private SitePageService.Detail detail(String key, Locale locale, Model model) {
        var page = pages.detail(key, locale)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
        model.addAttribute("publishedLanguageTags", pages.publishedLanguageTags(key));
        return page;
    }
}
