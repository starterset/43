package am.mghon._43.media;

import java.util.Optional;

interface MediaStorage {
    void store(MediaImage image, MediaUpload.PreparedImage cover);

    void replace(MediaImage image, MediaUpload.PreparedImage cover);

    Optional<byte[]> read(long imageId, MediaVariantKind kind, long payloadId, String digest);
}
