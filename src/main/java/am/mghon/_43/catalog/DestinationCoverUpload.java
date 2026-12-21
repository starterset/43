package am.mghon._43.catalog;

import am.mghon._43.media.ImageUpload;
import am.mghon._43.media.MediaUpload;
import org.springframework.web.multipart.MultipartFile;

final class DestinationCoverUpload {
    private DestinationCoverUpload() {
    }

    static DestinationCover read(MultipartFile upload, MediaUpload uploads) {
        var prepared = prepare(upload, uploads, false);
        return prepared == null ? null : tile(prepared.tile());
    }

    static CountryUpload readCountry(MultipartFile upload, MediaUpload uploads) {
        var prepared = prepare(upload, uploads, true);
        return prepared == null ? null : new CountryUpload(tile(prepared.tile()), prepared.fallback());
    }

    private static MediaUpload.DestinationUpload prepare(MultipartFile upload, MediaUpload uploads, boolean country) {
        try {
            return uploads.prepareDestination(upload, country);
        } catch (ImageUpload.InvalidImage error) {
            throw new InvalidCover(error.reason());
        }
    }

    private static DestinationCover tile(MediaUpload.Tile tile) {
        return new DestinationCover(tile.bytes(), tile.contentType(), tile.width(), tile.height());
    }

    record CountryUpload(DestinationCover tile, MediaUpload.PreparedImage variants) {
    }

    static final class InvalidCover extends RuntimeException {
        private final String reason;

        InvalidCover(String reason) {
            this.reason = reason;
        }

        String messageKey() {
            return "editor.destination.cover." + reason;
        }
    }
}
