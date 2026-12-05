package am.mghon._43.foundation;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;

public final class EditorRevision {
    private EditorRevision() {
    }

    public static String revision(Object... fields) {
        try {
            var digest = MessageDigest.getInstance("SHA-256");
            for (Object field : fields) {
                String value = String.valueOf(field);
                digest.update((value.length() + ":").getBytes(StandardCharsets.UTF_8));
                digest.update(value.getBytes(StandardCharsets.UTF_8));
            }
            return HexFormat.of().formatHex(digest.digest());
        } catch (NoSuchAlgorithmException error) {
            throw new IllegalStateException(error);
        }
    }
}
