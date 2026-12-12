package am.mghon._43.staff;

import java.util.Set;

public final class StaffAccountFixtures {
    private StaffAccountFixtures() {
    }

    public static StaffAccount editor() {
        return editor("editor");
    }

    public static StaffAccount editor(String login) {
        return new StaffAccount(login, "unused", Set.of(StaffRole.EDITOR));
    }

    public static StaffAccount agent() {
        return new StaffAccount("agent", "unused", Set.of(StaffRole.AGENT));
    }

    public static StaffAccount editorAndAgent() {
        return new StaffAccount("both", "unused", Set.of(StaffRole.EDITOR, StaffRole.AGENT));
    }

    public static StaffAccount disabledEditor() {
        var account = new StaffAccount("disabled", "unused", Set.of(StaffRole.EDITOR));
        account.disable();
        return account;
    }
}
