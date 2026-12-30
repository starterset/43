package am.mghon._43.foundation;

import am.mghon._43.catalog.TourLanguage;
import org.springframework.context.MessageSource;

import java.util.Locale;

public record LanguageEditionWorkbenchLabels(String parentTitle, String languageName, String pageTitle) {
    public static LanguageEditionWorkbenchLabels resolve(MessageSource messages, String parentTitle,
                                                          String fallbackTitleKey, TourLanguage language,
                                                          Locale locale) {
        String resolvedParentTitle = parentTitle;
        if (resolvedParentTitle == null || resolvedParentTitle.isBlank()) {
            resolvedParentTitle = messages.getMessage(fallbackTitleKey, null, locale);
        }
        String languageName = messages.getMessage("editor.languageName." + language.name().toLowerCase(Locale.ROOT),
                null, locale);
        String pageTitle = messages.getMessage("editor.languageEdition.workbenchTitle",
                new Object[]{resolvedParentTitle, languageName}, locale);
        return new LanguageEditionWorkbenchLabels(resolvedParentTitle, languageName, pageTitle);
    }
}