package am.mghon._43.foundation;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Optional;

public final class EditorRevision {
    private EditorRevision() {
    }

    public static String revision(Object... fields) {
        var digest = sha256();
        for (Object field : fields) {
            append(digest, field);
        }
        return HexFormat.of().formatHex(digest.digest());
    }

    public static boolean matches(String submitted, String current) {
        if (submitted == null || current == null) {
            return false;
        }
        return MessageDigest.isEqual(
                submitted.getBytes(StandardCharsets.UTF_8),
                current.getBytes(StandardCharsets.UTF_8));
    }

    private static MessageDigest sha256() {
        try {
            return MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException error) {
            throw new IllegalStateException(error);
        }
    }

    private static void append(MessageDigest digest, Object field) {
        switch (field) {
            case null -> digest.update("N;".getBytes(StandardCharsets.UTF_8));
            case byte[] bytes -> {
                digest.update(("B" + bytes.length + ":").getBytes(StandardCharsets.UTF_8));
                digest.update(bytes);
                digest.update((byte) ';');
            }
            case Optional<?> optional -> {
                digest.update("O(".getBytes(StandardCharsets.UTF_8));
                append(digest, optional.orElse(null));
                digest.update((byte) ')');
            }
            case Iterable<?> items -> {
                digest.update("L(".getBytes(StandardCharsets.UTF_8));
                for (Object item : items) {
                    append(digest, item);
                }
                digest.update((byte) ')');
            }
            default -> {
                byte[] utf8 = String.valueOf(field).getBytes(StandardCharsets.UTF_8);
                digest.update(("S" + utf8.length + ":").getBytes(StandardCharsets.UTF_8));
                digest.update(utf8);
                digest.update((byte) ';');
            }
        }
    }
}
