package am.mghon._43.media;

import org.springframework.web.multipart.MultipartFile;

import javax.imageio.ImageIO;
import javax.imageio.stream.MemoryCacheImageInputStream;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.util.zip.CRC32;

public final class ImageUpload {
    private static final int MAX_SIDE = 4096;
    private static final long MAX_PIXELS = 12_000_000;

    private ImageUpload() {
    }

    public static boolean missing(MultipartFile upload) {
        return upload == null || (upload.isEmpty() && "".equals(upload.getOriginalFilename()));
    }

    public static Decoded read(MultipartFile upload, int maxBytes, boolean normalizeOrientation) {
        if (upload.getSize() > maxBytes) {
            throw new InvalidImage("bytes");
        }
        try (var source = upload.getInputStream()) {
            return read(source.readNBytes(maxBytes + 1), maxBytes, normalizeOrientation);
        } catch (IOException | IllegalArgumentException error) {
            throw new InvalidImage("corrupt");
        }
    }

    static Decoded read(byte[] bytes, int maxBytes, boolean normalizeOrientation) {
        if (bytes.length > maxBytes) {
            throw new InvalidImage("bytes");
        }
        boolean jpeg = bytes.length >= 2 && bytes[0] == (byte) 255 && bytes[1] == (byte) 216;
        boolean png = bytes.length >= 8 && bytes[0] == (byte) 137 && bytes[1] == 80
                && bytes[2] == 78 && bytes[3] == 71 && bytes[4] == 13 && bytes[5] == 10
                && bytes[6] == 26 && bytes[7] == 10;
        if (!jpeg && !png) {
            throw new InvalidImage(bytes.length == 0 ? "corrupt" : "type");
        }
        try {
            return new Decoded(bytes, decode(bytes, jpeg, normalizeOrientation), jpeg);
        } catch (IOException | IllegalArgumentException error) {
            throw new InvalidImage("corrupt");
        }
    }

    private static BufferedImage decode(byte[] bytes, boolean jpeg, boolean normalizeOrientation) throws IOException {
        try (var input = new MemoryCacheImageInputStream(new ByteArrayInputStream(bytes))) {
            var readers = ImageIO.getImageReaders(input);
            if (!readers.hasNext()) {
                throw new InvalidImage("corrupt");
            }
            var reader = readers.next();
            try {
                reader.setInput(input, true, true);
                int width = reader.getWidth(0);
                int height = reader.getHeight(0);
                if (width < 1 || height < 1 || width > MAX_SIDE || height > MAX_SIDE
                        || (long) width * height > MAX_PIXELS) {
                    throw new InvalidImage("dimensions");
                }
                boolean complete = jpeg
                        ? bytes[bytes.length - 2] == (byte) 255 && bytes[bytes.length - 1] == (byte) 217
                        : hasValidPngChunks(bytes, normalizeOrientation);
                if (!complete) {
                    throw new InvalidImage("corrupt");
                }
                reader.addIIOReadWarningListener((source, warning) -> {
                    throw new InvalidImage("corrupt");
                });
                BufferedImage image = reader.read(0);
                return normalizeOrientation ? ImageOrientation.normalize(image, bytes, jpeg) : image;
            } finally {
                reader.dispose();
            }
        }
    }

    private static boolean hasValidPngChunks(byte[] bytes, boolean rejectAnimation) {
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
            if (rejectAnimation && type == 0x6163544c) {
                return false;
            }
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

    public record Decoded(byte[] source, BufferedImage image, boolean jpeg) {
    }

    public static final class InvalidImage extends RuntimeException {
        private final String reason;

        public InvalidImage(String reason) {
            this.reason = reason;
        }

        public String reason() {
            return reason;
        }
    }
}
