package am.mghon._43.media;

import org.springframework.web.multipart.MultipartFile;

import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.stream.MemoryCacheImageInputStream;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.util.zip.CRC32;

public final class ImageUpload {
    static final int MAX_BYTES = 5 * 1024 * 1024;
    private static final int MAX_SIDE = 8192;
    private static final long MAX_PIXELS = 24_000_000;
    private static final long SUBSAMPLING_THRESHOLD = 12_000_000;

    private ImageUpload() {
    }

    public static boolean missing(MultipartFile upload) {
        return upload == null || (upload.isEmpty() && "".equals(upload.getOriginalFilename()));
    }

    static String filename(String original) {
        String path = original == null ? "" : original.replace('\\', '/');
        return path.substring(path.lastIndexOf('/') + 1);
    }

    static <T> T read(MultipartFile upload, Processing<T> operation) throws IOException {
        byte[] bytes;
        try (var source = upload.getInputStream()) {
            bytes = source.readNBytes(MAX_BYTES + 1);
        } catch (IOException error) {
            throw new InvalidImage("corrupt");
        }
        if (bytes.length > MAX_BYTES) {
            throw new InvalidImage("bytes");
        }
        boolean jpeg = bytes.length >= 2 && bytes[0] == (byte) 255 && bytes[1] == (byte) 216;
        boolean png = bytes.length >= 8 && bytes[0] == (byte) 137 && bytes[1] == 80
                && bytes[2] == 78 && bytes[3] == 71 && bytes[4] == 13 && bytes[5] == 10
                && bytes[6] == 26 && bytes[7] == 10;
        if (!jpeg && !png) {
            throw new InvalidImage(bytes.length == 0 ? "corrupt" : "type");
        }
        try (var input = new MemoryCacheImageInputStream(new ByteArrayInputStream(bytes))) {
            var readers = ImageIO.getImageReaders(input);
            if (!readers.hasNext()) {
                throw new InvalidImage("corrupt");
            }
            var reader = readers.next();
            try {
                var source = inspect(reader, input, bytes, jpeg);
                return operation.apply(source);
            } finally {
                reader.dispose();
            }
        }
    }

    private static Source inspect(ImageReader reader, MemoryCacheImageInputStream input, byte[] bytes, boolean jpeg) {
        try {
            reader.setInput(input, false, true);
            int width = reader.getWidth(0);
            int height = reader.getHeight(0);
            if (width < 1 || height < 1 || width > MAX_SIDE || height > MAX_SIDE
                    || (long) width * height > MAX_PIXELS) {
                throw new InvalidImage("dimensions");
            }
            boolean complete = jpeg
                    ? bytes[bytes.length - 2] == (byte) 255 && bytes[bytes.length - 1] == (byte) 217
                    : hasValidPngChunks(bytes);
            if (!complete) {
                throw new InvalidImage("corrupt");
            }
            reader.addIIOReadWarningListener((_, _) -> {
                throw new InvalidImage("corrupt");
            });
            return new Source(reader, bytes, jpeg, ImageOrientation.read(bytes, jpeg), width, height);
        } catch (IOException | IllegalArgumentException error) {
            throw new InvalidImage("corrupt");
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
            if (type == 0x6163544c) {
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

    @FunctionalInterface
    interface Processing<T> {
        T apply(Source source) throws IOException;
    }

    record Source(ImageReader reader, byte[] bytes, boolean jpeg, int orientation, int encodedWidth,
                  int encodedHeight) {
        int width() {
            return orientation >= 5 ? encodedHeight : encodedWidth;
        }

        int height() {
            return orientation >= 5 ? encodedWidth : encodedHeight;
        }

        BufferedImage decode() {
            return decode(new Rectangle(0, 0, encodedWidth, encodedHeight));
        }

        BufferedImage decode(CoverCrop.Rectangle crop) {
            return decode(ImageOrientation.encodedRegion(crop, orientation, width(), height()));
        }

        void verifyOutsideCrop(CoverCrop.Rectangle crop) {
            if (crop.width() != width() || crop.height() != height()) {
                // A regional read can skip corrupt data outside the selected crop.
                read(new Rectangle(0, 0, encodedWidth, encodedHeight), 8, 1);
            }
        }

        private BufferedImage decode(Rectangle region) {
            int step = (long) region.width * region.height > SUBSAMPLING_THRESHOLD ? 2 : 1;
            return ImageOrientation.normalize(read(region, step, step), orientation);
        }

        private BufferedImage read(Rectangle region, int horizontalStep, int verticalStep) {
            try {
                var parameters = reader.getDefaultReadParam();
                parameters.setSourceRegion(region);
                parameters.setSourceSubsampling(horizontalStep, verticalStep, 0, 0);
                return reader.read(0, parameters);
            } catch (IOException | IllegalArgumentException error) {
                throw new InvalidImage("corrupt");
            }
        }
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
