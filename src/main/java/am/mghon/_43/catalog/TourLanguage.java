package am.mghon._43.catalog;

import java.util.Locale;

public enum TourLanguage {
    HY, EN, RU;

    public static TourLanguage fromLocale(Locale locale) {
        // The MVC locale resolver only supplies supported languages.
        return valueOf(locale.getLanguage().toUpperCase(Locale.ROOT));
    }
}
