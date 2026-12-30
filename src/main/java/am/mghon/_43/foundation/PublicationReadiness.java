package am.mghon._43.foundation;

import java.util.List;

public record PublicationReadiness(List<String> blockers, List<String> advisories) {
    public PublicationReadiness {
        blockers = List.copyOf(blockers);
        advisories = List.copyOf(advisories);
    }

    public static String fieldKey(String field) {
        return switch (field) {
            case "contactChannels" -> "editor.readiness.contactChannels";
            case "countries" -> "editor.readiness.countries";
            default -> "editor.field." + field;
        };
    }
}