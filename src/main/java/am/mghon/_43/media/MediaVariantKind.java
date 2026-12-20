package am.mghon._43.media;

import java.util.Locale;

public enum MediaVariantKind {
    SMALL(320, 180, 12),
    CARD(640, 360, 48),
    DETAIL(1280, 720, 180),
    INLINE_SMALL(640, 800, 60),
    INLINE(1280, 1600, 200);

    final int width;
    final int height;
    final int byteLimit;

    MediaVariantKind(int width, int height, int kibibytes) {
        this.width = width;
        this.height = height;
        this.byteLimit = kibibytes * 1024;
    }

    String path() {
        return name().toLowerCase(Locale.ROOT);
    }
}
