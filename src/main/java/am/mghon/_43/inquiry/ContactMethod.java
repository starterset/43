package am.mghon._43.inquiry;

import jakarta.mail.internet.AddressException;
import jakarta.mail.internet.InternetAddress;

import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

enum ContactMethod {
    EMAIL, TELEGRAM, TELEGRAM_PHONE, WHATSAPP, PHONE;

    private static final List<ContactMethod> FORM_OPTIONS = List.of(EMAIL, TELEGRAM, WHATSAPP, PHONE);
    private static final Pattern TELEGRAM_USERNAME = Pattern.compile("@?[a-zA-Z0-9_]{5,32}");
    private static final Pattern INTERNATIONAL_NUMBER = Pattern.compile("\\+[1-9][0-9]{1,14}");
    private static final Pattern PHONE_SEPARATORS = Pattern.compile("[ ()-]");

    static List<ContactMethod> formOptions() {
        return FORM_OPTIONS;
    }

    boolean isFormOption() {
        return this != TELEGRAM_PHONE;
    }

    private static String singleEmail(String value) {
        if (value.length() > 254 || value.codePoints().anyMatch(Character::isISOControl)) {
            return null;
        }
        try {
            InternetAddress address = new InternetAddress(value, true);
            address.validate();
            if (address.isGroup() || !value.equals(address.getAddress())) {
                return null;
            }
            int domainStart = value.lastIndexOf('@') + 1;
            return value.substring(0, domainStart) + value.substring(domainStart).toLowerCase(Locale.ROOT);
        } catch (AddressException invalidAddress) {
            return null;
        }
    }

    String normalize(String input) {
        if (input == null) {
            return null;
        }
        String value = input.strip();
        return switch (this) {
            case EMAIL -> singleEmail(value);
            case TELEGRAM -> TELEGRAM_USERNAME.matcher(value).matches()
                    ? value.replaceFirst("^@", "").toLowerCase(Locale.ROOT) : null;
            case TELEGRAM_PHONE, WHATSAPP, PHONE -> {
                String number = PHONE_SEPARATORS.matcher(value).replaceAll("");
                yield INTERNATIONAL_NUMBER.matcher(number).matches() ? number : null;
            }
        };
    }
}
