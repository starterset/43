package am.mghon._43.staff;

import org.springframework.stereotype.Component;

import java.io.Console;
import java.util.Arrays;
import java.util.EnumSet;
import java.util.Locale;
import java.util.Set;

@Component
public class StaffOperatorCommand {
    private static final String USAGE = """
            staff provision LOGIN editor|agent [editor|agent]
            staff assign-roles LOGIN editor|agent [editor|agent]
            staff reset-password LOGIN
            staff disable LOGIN
            """;

    private final StaffAccountService service;

    StaffOperatorCommand(StaffAccountService service) {
        this.service = service;
    }

    private static Set<StaffRole> parseRoles(String[] args) {
        if (args.length < 3 || args.length > 4) {
            throw new IllegalArgumentException(USAGE);
        }
        Set<StaffRole> roles = EnumSet.noneOf(StaffRole.class);
        for (int index = 2; index < args.length; index++) {
            roles.add(StaffRole.valueOf(args[index].toUpperCase(Locale.ROOT)));
        }
        return roles;
    }

    private static void requireNoExtraArguments(String[] args) {
        if (args.length != 2) {
            throw new IllegalArgumentException(USAGE);
        }
    }

    private static char[] readPassword(Console console) {
        if (console == null || !console.isTerminal()) {
            throw new IllegalStateException("A terminal is required to read a password.");
        }
        char[] password = console.readPassword("Password: ");
        if (password == null) {
            throw new IllegalArgumentException("Password input ended.");
        }
        return password;
    }

    public void execute(String[] args, Console console) {
        if (args.length < 2 || args[1].isBlank() || !args[1].equals(args[1].trim())) {
            throw new IllegalArgumentException(USAGE);
        }
        String login = args[1];
        switch (args[0]) {
            case "provision" -> {
                Set<StaffRole> roles = parseRoles(args);
                char[] password = readPassword(console);
                try {
                    service.provision(login, password, roles);
                } finally {
                    Arrays.fill(password, '\0');
                }
            }
            case "assign-roles" -> service.assignRoles(login, parseRoles(args));
            case "reset-password" -> {
                requireNoExtraArguments(args);
                char[] password = readPassword(console);
                try {
                    service.resetPassword(login, password);
                } finally {
                    Arrays.fill(password, '\0');
                }
            }
            case "disable" -> {
                requireNoExtraArguments(args);
                service.disable(login);
            }
            default -> throw new IllegalArgumentException(USAGE);
        }
    }
}
