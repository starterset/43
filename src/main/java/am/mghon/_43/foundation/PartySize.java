package am.mghon._43.foundation;

import java.util.regex.Pattern;

public final class PartySize {
    private static final Pattern ASCII_DIGITS = Pattern.compile("[0-9]+");

    private PartySize() {
    }

    public static Integer parseNew(String input) {
        if (input == null || !ASCII_DIGITS.matcher(input).matches()) {
            return null;
        }
        try {
            int count = Integer.parseInt(input);
            return count >= 1 && count <= 999 ? count : null;
        } catch (NumberFormatException overflow) {
            return null;
        }
    }
}
