package am.mghon._43.catalog;

import am.mghon._43.media.ImageUpload;
import am.mghon._43.media.MediaUpload;
import org.springframework.web.multipart.MultipartFile;

import javax.imageio.ImageIO;
import javax.imageio.stream.MemoryCacheImageOutputStream;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;

final class DestinationCoverUpload {
    static final int MAX_BYTES = 512 * 1024;
    private static final int TILE_SIDE = 640;

    private DestinationCoverUpload() {
    }

    static DestinationCover read(MultipartFile upload) {
        if (ImageUpload.missing(upload)) {
            return null;
        }
        try {
            var decoded = ImageUpload.read(upload, MAX_BYTES, false);
            return encode(decoded.image(), decoded.jpeg());
        } catch (ImageUpload.InvalidImage error) {
            throw new InvalidCover(error.reason());
        } catch (IOException error) {
            throw new InvalidCover("corrupt");
        }
    }

    static CountryUpload readCountry(MultipartFile upload, MediaUpload uploads) {
        if (ImageUpload.missing(upload)) {
            return null;
        }
        try {
            var decoded = ImageUpload.read(upload, MAX_BYTES, false);
            var variants = uploads.prepareCountryCover(decoded);
            return new CountryUpload(encode(decoded.image(), decoded.jpeg()), variants);
        } catch (ImageUpload.InvalidImage error) {
            throw new InvalidCover(error.reason());
        } catch (MediaUpload.ProcessingBusy error) {
            throw new InvalidCover("busy");
        } catch (IOException error) {
            throw new InvalidCover("corrupt");
        }
    }

    record CountryUpload(DestinationCover tile, MediaUpload.PreparedImage variants) {
    }

    private static DestinationCover encode(BufferedImage image, boolean jpeg) throws IOException {
        for (int side = TILE_SIDE; ; side /= 2) {
            double scale = Math.min(1, (double) side / Math.max(image.getWidth(), image.getHeight()));
            int width = Math.max(1, (int) Math.round(image.getWidth() * scale));
            int height = Math.max(1, (int) Math.round(image.getHeight() * scale));
            var tile = new BufferedImage(width, height,
                    jpeg ? BufferedImage.TYPE_INT_RGB : BufferedImage.TYPE_INT_ARGB);
            var graphics = tile.createGraphics();
            try {
                graphics.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
                graphics.drawImage(image, 0, 0, width, height, null);
            } finally {
                graphics.dispose();
            }
            var bytes = new ByteArrayOutputStream();
            try (var output = new MemoryCacheImageOutputStream(bytes)) {
                ImageIO.write(tile, jpeg ? "jpeg" : "png", output);
            }
            if (bytes.size() <= MAX_BYTES) {
                return new DestinationCover(bytes.toByteArray(), jpeg ? "image/jpeg" : "image/png", width, height);
            }
        }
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
