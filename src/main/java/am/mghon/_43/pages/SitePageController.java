package am.mghon._43.pages;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.server.ResponseStatusException;

import java.util.Locale;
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

    @GetMapping("/contacts")
    String contacts(Locale locale, Model model) {
        var page = detail(CONTACTS, locale, model);
        model.addAttribute("copy", page.copy());
        model.addAttribute("channels", SitePageService.contactLinks(page.contacts()));
        return "contacts";
    }

    private SitePageService.Detail detail(String key, Locale locale, Model model) {
        var page = pages.detail(key, locale)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
        model.addAttribute("publishedLanguageTags", pages.publishedLanguageTags(key));
        return page;
    }
}
