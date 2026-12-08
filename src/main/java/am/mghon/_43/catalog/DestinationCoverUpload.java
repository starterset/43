package am.mghon._43.catalog;

import org.springframework.web.multipart.MultipartFile;

import javax.imageio.ImageIO;
import javax.imageio.stream.MemoryCacheImageInputStream;
import javax.imageio.stream.MemoryCacheImageOutputStream;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.util.zip.CRC32;

final class DestinationCoverUpload {
    static final int MAX_BYTES = 512 * 1024;
    private static final int MAX_SIDE = 4096;
    private static final long MAX_PIXELS = 12_000_000;
    private static final int TILE_SIDE = 640;

    private DestinationCoverUpload() {
    }

    static DestinationCover read(MultipartFile upload) {
        if (upload == null || (upload.isEmpty() && "".equals(upload.getOriginalFilename()))) {
            return null;
        }
        if (upload.getSize() > MAX_BYTES) {
            throw new InvalidCover("bytes");
        }
        try (var source = upload.getInputStream()) {
            byte[] bytes = source.readNBytes(MAX_BYTES + 1);
            if (bytes.length > MAX_BYTES) {
                throw new InvalidCover("bytes");
            }
            boolean jpeg = bytes.length >= 2 && bytes[0] == (byte) 255 && bytes[1] == (byte) 216;
            boolean png = bytes.length >= 8 && bytes[0] == (byte) 137 && bytes[1] == 80
                    && bytes[2] == 78 && bytes[3] == 71 && bytes[4] == 13 && bytes[5] == 10
                    && bytes[6] == 26 && bytes[7] == 10;
            if (!jpeg && !png) {
                throw new InvalidCover(bytes.length == 0 ? "corrupt" : "type");
            }
            return decode(bytes, jpeg);
        } catch (IOException | IllegalArgumentException error) {
            throw new InvalidCover("corrupt");
        }
    }

    private static DestinationCover decode(byte[] bytes, boolean jpeg) throws IOException {
        try (var input = new MemoryCacheImageInputStream(new ByteArrayInputStream(bytes))) {
            var readers = ImageIO.getImageReaders(input);
            if (!readers.hasNext()) {
                throw new InvalidCover("corrupt");
            }
            var reader = readers.next();
            try {
                reader.setInput(input, true, true);
                int width = reader.getWidth(0);
                int height = reader.getHeight(0);
                if (width < 1 || height < 1 || width > MAX_SIDE || height > MAX_SIDE
                        || (long) width * height > MAX_PIXELS) {
                    throw new InvalidCover("dimensions");
                }
                boolean complete = jpeg
                        ? bytes[bytes.length - 2] == (byte) 255 && bytes[bytes.length - 1] == (byte) 217
                        : hasValidPngChunks(bytes);
                if (!complete) {
                    throw new InvalidCover("corrupt");
                }
                reader.addIIOReadWarningListener((source, warning) -> {
                    throw new InvalidCover("corrupt");
                });
                return encode(reader.read(0), jpeg);
            } finally {
                reader.dispose();
            }
        }
    }

    private static boolean hasValidPngChunks(byte[] bytes) {
        var chunks = ByteBuffer.wrap(bytes);
        chunks.position(8);
        var checksum = new CRC32();
        while (chunks.remaining() >= 12) {
            int length = chunks.getInt();
            if (length < 0 || length > chunks.remaining() - 8) {
                return false;
            }
            int chunkStart = chunks.position();
            int type = chunks.getInt();
            checksum.reset();
            checksum.update(bytes, chunkStart, Integer.BYTES + length);
            chunks.position(chunks.position() + length);
            if (checksum.getValue() != Integer.toUnsignedLong(chunks.getInt())) {
                return false;
            }
            if (type == 0x49454e44) { // IEND
                return length == 0 && !chunks.hasRemaining();
            }
        }
        return false;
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
