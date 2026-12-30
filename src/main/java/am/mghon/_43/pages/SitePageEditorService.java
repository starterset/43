package am.mghon._43.pages;

import am.mghon._43.catalog.CatalogEditException;
import am.mghon._43.catalog.TourLanguage;
import am.mghon._43.catalog.LanguageEditionStatus;
import am.mghon._43.foundation.LanguageEditionSummary;
import am.mghon._43.foundation.PublicationReadiness;
import jakarta.mail.internet.AddressException;
import jakarta.mail.internet.InternetAddress;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;

import static am.mghon._43.catalog.CatalogEditException.Code.*;
import static am.mghon._43.catalog.LanguageEditionStatus.*;
import static am.mghon._43.foundation.EditorRevision.revision;
import static am.mghon._43.pages.SitePage.ABOUT;
import static am.mghon._43.pages.SitePage.CONTACTS;

@Service
@Transactional(readOnly = true)
public class SitePageEditorService {
    private static final Pattern INTERNATIONAL_NUMBER = Pattern.compile("\\+[1-9][0-9]{1,14}");
    private static final Pattern PHONE_SEPARATORS = Pattern.compile("[ ()-]");
    private static final Pattern TELEGRAM_USERNAME = Pattern.compile("@?[a-zA-Z0-9_]{5,32}");

    private final SitePageRepository pages;
    private final SitePageLanguageEditionRepository languageEditions;

    SitePageEditorService(SitePageRepository pages, SitePageLanguageEditionRepository languageEditions) {
        this.pages = pages;
        this.languageEditions = languageEditions;
    }

    static String contactsRevision(SitePage.Contacts contacts) {
        return revision(Optional.ofNullable(contacts.email()), Optional.ofNullable(contacts.phone()),
                Optional.ofNullable(contacts.telegram()), Optional.ofNullable(contacts.whatsapp()));
    }

    static String languageEditionRevision(Optional<LanguageEditionValues> current) {
        return current.map(value -> {
            var copy = value.copy();
            return revision(value.status(), Optional.ofNullable(copy.title()), Optional.ofNullable(copy.curators()),
                    Optional.ofNullable(copy.selection()), Optional.ofNullable(copy.intro()),
                    Optional.ofNullable(copy.address()), Optional.ofNullable(copy.hours()));
        }).orElseGet(() -> revision());
    }

    private static void requireOriginal(String original, String current) {
        if (!current.equals(original)) {
            throw new CatalogEditException(STALE_EDIT);
        }
    }

    private static void validatePublication(String key, SitePageLanguageEdition.Copy copy, SitePage.Contacts contacts) {
        List<String> missing = missingPublicationFields(key, copy);
        if (!missing.isEmpty()) {
            throw new CatalogEditException(REQUIRED_FOR_PUBLICATION, missing);
        }
        if (CONTACTS.equals(key)) {
            validateChannels(contacts);
        }
    }

    private static List<String> missingPublicationFields(String key, SitePageLanguageEdition.Copy copy) {
        List<String> missing = new ArrayList<>();
        requireText(missing, "title", copy.title());
        if (CONTACTS.equals(key)) {
            requireText(missing, "intro", copy.intro());
        } else {
            requireText(missing, "curators", copy.curators());
            requireText(missing, "selection", copy.selection());
        }
        return missing;
    }

    private static void requireText(List<String> missing, String field, String value) {
        if (blank(value)) {
            missing.add(field);
        }
    }

    private static void validateChannels(SitePage.Contacts contacts) {
        if (blank(contacts.email()) && blank(contacts.phone())
                && blank(contacts.telegram()) && blank(contacts.whatsapp())) {
            throw new CatalogEditException(REQUIRED_FOR_PUBLICATION, "contactChannels");
        }
        List<String> invalid = new ArrayList<>();
        if (!blank(contacts.email()) && !validEmail(contacts.email().strip())) {
            invalid.add("email");
        }
        if (!blank(contacts.phone()) && !validNumber(contacts.phone())) {
            invalid.add("phone");
        }
        if (!blank(contacts.telegram()) && !TELEGRAM_USERNAME.matcher(contacts.telegram().strip()).matches()) {
            invalid.add("telegram");
        }
        if (!blank(contacts.whatsapp()) && !validNumber(contacts.whatsapp())) {
            invalid.add("whatsapp");
        }
        if (!invalid.isEmpty()) {
            throw new CatalogEditException(INVALID_VALUE, invalid);
        }
    }

    private static boolean blank(String value) {
        return value == null || value.isBlank();
    }

    private static boolean validNumber(String value) {
        String number = value.strip();
        return number.startsWith("+") && INTERNATIONAL_NUMBER.matcher(PHONE_SEPARATORS.matcher(number).replaceAll("")).matches();
    }

    private static boolean validEmail(String value) {
        if (value.length() > 254 || value.codePoints().anyMatch(Character::isISOControl)) {
            return false;
        }
        try {
            InternetAddress address = new InternetAddress(value, true);
            address.validate();
            return !address.isGroup() && value.equals(address.getAddress());
        } catch (AddressException invalidAddress) {
            return false;
        }
    }

    SitePage.Contacts contacts() {
        return pages.findById(CONTACTS).orElseThrow(() -> new CatalogEditException(NOT_FOUND)).contacts();
    }

    public Map<String, Set<TourLanguage>> fixedPageSavedLanguages() {
        List<String> keys = List.of(ABOUT, CONTACTS);
        Map<String, Set<TourLanguage>> savedLanguages = new HashMap<>();
        keys.forEach(key -> savedLanguages.put(key, EnumSet.noneOf(TourLanguage.class)));
        for (SitePageLanguageEdition edition : languageEditions.findAllByPageKeyIn(keys)) {
            savedLanguages.get(edition.page().key()).add(edition.language());
        }
        Map<String, Set<TourLanguage>> immutableSavedLanguages = new HashMap<>();
        savedLanguages.forEach((key, languages) -> immutableSavedLanguages.put(key, Set.copyOf(languages)));
        return Map.copyOf(immutableSavedLanguages);
    }

    Optional<LanguageEditionValues> languageEdition(String key, TourLanguage language) {
        if (!pages.existsById(key)) {
            throw new CatalogEditException(NOT_FOUND);
        }
        return languageEditions.findByPageKeyAndLanguage(key, language).map(LanguageEditionValues::from);
    }

    List<LanguageEditionSummary> languageEditionSummaries(String key) {
        if (!pages.existsById(key)) {
            throw new CatalogEditException(NOT_FOUND);
        }
        var editions = languageEditions.findAllByPageKeyIn(List.of(key));
        return LanguageEditionSummary.build(editions, SitePageLanguageEdition::language,
                SitePageLanguageEdition::status, edition -> edition.copy().title());
    }

    @Transactional
    void saveLanguageEdition(String key, TourLanguage language, String original, SitePageLanguageEdition.Copy copy) {
        SitePage page = lockPage(key);
        var current = languageEditions.findByPageKeyAndLanguage(key, language);
        requireOriginal(original, languageEditionRevision(current.map(LanguageEditionValues::from)));
        if (current.isEmpty()) {
            languageEditions.save(new SitePageLanguageEdition(page, language, copy));
            return;
        }
        var translation = current.orElseThrow();
        if (translation.status() == PUBLISHED) {
            validatePublication(key, copy, page.contacts());
        }
        translation.changeCopy(copy);
    }

    @Transactional
    void saveAndPublishLanguageEdition(String key, TourLanguage language, String original,
                                       SitePageLanguageEdition.Copy copy) {
        SitePage page = lockPage(key);
        var current = languageEditions.findByPageKeyAndLanguage(key, language);
        requireOriginal(original, languageEditionRevision(current.map(LanguageEditionValues::from)));
        SitePageLanguageEdition translation = current.orElseThrow(() -> new CatalogEditException(INVALID_TRANSITION));
        if (translation.status() != DRAFT && translation.status() != WITHDRAWN) {
            throw new CatalogEditException(INVALID_TRANSITION);
        }
        validatePublication(key, copy, page.contacts());
        translation.changeCopy(copy);
        translation.changeStatus(PUBLISHED);
    }

    @Transactional(readOnly = true)
    List<String> publicationBlockers(String key, SitePageLanguageEdition.Copy copy) {
        SitePage page = pages.findById(key).orElseThrow(() -> new CatalogEditException(NOT_FOUND));
        var blockers = new LinkedHashSet<String>();
        missingPublicationFields(key, copy).stream().map(PublicationReadiness::fieldKey).forEach(blockers::add);
        if (CONTACTS.equals(key)) {
            try {
                validateChannels(page.contacts());
            } catch (CatalogEditException invalidChannels) {
                blockers.add(invalidChannels.code() == REQUIRED_FOR_PUBLICATION
                        ? "editor.readiness.contactChannels" : "editor.readiness.validChannels");
            }
        }
        return List.copyOf(blockers);
    }

    @Transactional
    void transition(String key, TourLanguage language, String original, LanguageEditionStatus target) {
        SitePage page = lockPage(key);
        var current = languageEditions.findByPageKeyAndLanguage(key, language);
        requireOriginal(original, languageEditionRevision(current.map(LanguageEditionValues::from)));
        var translation = current.orElseThrow(() -> new CatalogEditException(INVALID_TRANSITION));
        LanguageEditionStatus status = translation.status();
        if (target == PUBLISHED && (status == DRAFT || status == WITHDRAWN)) {
            validatePublication(key, translation.copy(), page.contacts());
        } else if (target != WITHDRAWN || status != PUBLISHED) {
            throw new CatalogEditException(INVALID_TRANSITION);
        }
        translation.changeStatus(target);
    }

    @Transactional
    void updateContacts(String original, SitePage.Contacts contacts) {
        SitePage page = lockPage(CONTACTS);
        requireOriginal(original, contactsRevision(page.contacts()));
        for (var translation : languageEditions.findAllByPageKeyAndStatus(CONTACTS, PUBLISHED)) {
            validatePublication(CONTACTS, translation.copy(), contacts);
        }
        page.changeContacts(contacts);
    }

    private SitePage lockPage(String key) {
        return pages.findForUpdateByKey(key).orElseThrow(() -> new CatalogEditException(NOT_FOUND));
    }

    record LanguageEditionValues(LanguageEditionStatus status, SitePageLanguageEdition.Copy copy) {
        static LanguageEditionValues from(SitePageLanguageEdition translation) {
            return new LanguageEditionValues(translation.status(), translation.copy());
        }
    }
}
