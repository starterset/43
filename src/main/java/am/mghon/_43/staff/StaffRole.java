package am.mghon._43.staff;

import java.util.Locale;

enum StaffRole {
    EDITOR, AGENT;

    String databaseValue() {
        return name().toLowerCase(Locale.ROOT);
    }
}
