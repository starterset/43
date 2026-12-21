package am.mghon._43.media;

import org.springframework.stereotype.Repository;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;

@Repository
class PostgresMediaStorage implements MediaStorage {
    private final MediaVariantRepository variants;
    private final MediaPayloadRepository payloads;

    PostgresMediaStorage(MediaVariantRepository variants, MediaPayloadRepository payloads) {
        this.variants = variants;
        this.payloads = payloads;
    }

    @Override
    public void store(MediaImage image, MediaUpload.PreparedImage cover) {
        List<StoredPayload> stored = new ArrayList<>();
        for (var variant : cover.variants()) {
            byte[] bytes = variant.bytes();
            var payload = stored.stream()
                    .filter(candidate -> candidate.payload().width == variant.width()
                            && candidate.payload().height == variant.height()
                            && Arrays.equals(candidate.bytes(), bytes))
                    .map(StoredPayload::payload)
                    .findFirst()
                    .orElseGet(() -> {
                        var newPayload = payloads.save(new MediaVariantPayload(image.id, variant, bytes));
                        stored.add(new StoredPayload(newPayload, bytes));
                        return newPayload;
                    });
            variants.save(new MediaVariant(image, payload, variant, image.modifiedAt));
        }
    }

    @Override
    public void replace(MediaImage image, MediaUpload.PreparedImage cover) {
        variants.deleteForImage(image.id);
        payloads.deleteForImage(image.id);
        store(image, cover);
    }

    @Override
    public Optional<byte[]> read(long imageId, MediaVariantKind kind, long payloadId, String digest) {
        return variants.findBytes(imageId, kind, payloadId, digest).map(byte[]::clone);
    }

    private record StoredPayload(MediaVariantPayload payload, byte[] bytes) {
    }
}
