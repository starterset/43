package am.mghon._43.media;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import javax.imageio.IIOImage;
import javax.imageio.ImageIO;
import javax.imageio.ImageWriteParam;
import javax.imageio.stream.MemoryCacheImageOutputStream;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.List;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;

@Service
public class MediaUpload {
    private static final int MAX_BYTES = 5 * 1024 * 1024;
    private final Semaphore processing;
    private final Semaphore waiting;
    private final int waitSeconds;
    private final int retrySeconds;

    MediaUpload(@Value("${media.processing.slots:2}") int slots,
                @Value("${media.processing.queue:5}") int queue,
                @Value("${media.processing.wait-seconds:15}") int waitSeconds,
                @Value("${media.processing.retry-seconds:15}") int retrySeconds) {
        if (slots < 1 || queue < 0 || waitSeconds < 0 || retrySeconds < 1) {
            throw new IllegalArgumentException("Invalid media processing limits");
        }
        this.processing = new Semaphore(slots, true);
        this.waiting = new Semaphore(queue);
        this.waitSeconds = waitSeconds;
        this.retrySeconds = retrySeconds;
    }

    private static List<Variant> coverVariants(BufferedImage crop) throws IOException {
        return List.of(encode(crop, MediaVariantKind.SMALL), encode(crop, MediaVariantKind.CARD),
                encode(crop, MediaVariantKind.DETAIL));
    }

    private static BufferedImage centeredWideCrop(BufferedImage source) {
        int width = source.getWidth();
        int height = source.getHeight();
        int units = Math.min(width / 16, height / 9);
        if (units >= 80) {
            width = units * 16;
            height = units * 9;
        } else if ((long) width * 9 > (long) height * 16) {
            width = Math.max(1, height * 16 / 9);
        } else {
            height = Math.max(1, width * 9 / 16);
        }
        return source.getSubimage((source.getWidth() - width) / 2, (source.getHeight() - height) / 2,
                width, height);
    }

    private static List<Variant> inlineVariants(BufferedImage source) throws IOException {
        if (source.getWidth() < 640) {
            throw new ImageUpload.InvalidImage("minimum");
        }
        return List.of(encode(source, MediaVariantKind.INLINE_SMALL), encode(source, MediaVariantKind.INLINE));
    }

    private static Variant encode(BufferedImage crop, MediaVariantKind kind) throws IOException {
        double fit = Math.min(1, Math.min((double) kind.width / crop.getWidth(),
                (double) kind.height / crop.getHeight()));
        int width = scaled(crop.getWidth(), fit);
        int height = scaled(crop.getHeight(), fit);
        for (int quality : new int[]{85, 80, 75, 70}) {
            Variant variant = attempt(crop, kind, width, height, quality);
            if (variant != null) {
                return variant;
            }
        }
        for (double scale : new double[]{0.9, 0.8, 0.7}) {
            Variant variant = attempt(crop, kind, scaled(width, scale), scaled(height, scale), 70);
            if (variant != null) {
                return variant;
            }
        }
        throw new ImageUpload.InvalidImage("encoding");
    }

    private static int scaled(int dimension, double scale) {
        return Math.max(1, (int) Math.round(dimension * scale));
    }

    private static Variant attempt(BufferedImage crop, MediaVariantKind kind, int width, int height, int quality)
            throws IOException {
        byte[] bytes = jpeg(crop, width, height, quality);
        return bytes.length <= kind.byteLimit ? new Variant(kind, width, height, quality, bytes) : null;
    }

    private static byte[] jpeg(BufferedImage crop, int width, int height, int quality) throws IOException {
        var image = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
        var graphics = image.createGraphics();
        try {
            graphics.setColor(Color.WHITE);
            graphics.fillRect(0, 0, width, height);
            graphics.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
            graphics.drawImage(crop, 0, 0, width, height, null);
        } finally {
            graphics.dispose();
        }

        var writer = ImageIO.getImageWritersByFormatName("jpeg").next();
        var bytes = new ByteArrayOutputStream();
        try (var stream = new MemoryCacheImageOutputStream(bytes)) {
            writer.setOutput(stream);
            var options = writer.getDefaultWriteParam();
            options.setCompressionMode(ImageWriteParam.MODE_EXPLICIT);
            options.setCompressionQuality(quality / 100f);
            writer.write(null, new IIOImage(image, null, null), options);
        } finally {
            writer.dispose();
        }
        return bytes.toByteArray();
    }

    static String digest(byte[] bytes) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
        } catch (NoSuchAlgorithmException error) {
            throw new IllegalStateException(error);
        }
    }

    public PreparedImage prepareCover(MultipartFile file) {
        return prepareCover(file, null);
    }

    public PreparedImage prepareCover(MultipartFile file, CoverCrop crop) {
        return prepare(file, crop == null ? CoverCrop.CENTERED : crop);
    }

    public PreparedImage prepareCountryCover(ImageUpload.Decoded decoded) {
        return process(() -> decoded, source -> {
            var normalized = ImageOrientation.normalize(source.image(), source.source(), source.jpeg());
            var crop = centeredWideCrop(normalized);
            var variants = crop.getWidth() >= 1280 && crop.getHeight() >= 720
                    ? coverVariants(crop)
                    : List.of(encode(crop, MediaVariantKind.SMALL), encode(crop, MediaVariantKind.CARD));
            return new PreparedImage(source.source().length, digest(source.source()), false, variants, null);
        });
    }

    PreparedImage prepareInline(MultipartFile file) {
        return prepare(file, null);
    }

    private PreparedImage prepare(MultipartFile file, CoverCrop crop) {
        return process(file, decoded -> {
            BufferedImage source = decoded.image();
            boolean preview = !decoded.jpeg() && source.getColorModel().hasAlpha();
            CoverCrop.Rectangle rectangle = crop == null ? null : crop.resolve(source);
            List<Variant> variants = rectangle == null ? inlineVariants(source)
                    : coverVariants(rectangle.select(source));
            return new PreparedImage(decoded.source().length, digest(decoded.source()), preview, variants, rectangle);
        });
    }

    public CropGuide coverGuide(MultipartFile file) {
        return process(file, decoded -> {
            BufferedImage source = decoded.image();
            CoverCrop.CENTERED.resolve(source);
            double fit = Math.min(1, 640.0 / Math.max(source.getWidth(), source.getHeight()));
            return new CropGuide(source.getWidth(), source.getHeight(),
                    jpeg(source, scaled(source.getWidth(), fit), scaled(source.getHeight(), fit), 75));
        });
    }

    private <T> T process(MultipartFile file, ImageProcessing<T> operation) {
        if (ImageUpload.missing(file)) {
            return null;
        }
        if (file.getSize() > MAX_BYTES) {
            throw new ImageUpload.InvalidImage("bytes");
        }
        return process(() -> ImageUpload.read(file, MAX_BYTES, true), operation);
    }

    private <T> T process(ImageDecoding source, ImageProcessing<T> operation) {
        acquireSlot();
        try {
            return operation.apply(source.decode());
        } catch (IOException error) {
            throw new ImageUpload.InvalidImage("encoding");
        } finally {
            processing.release();
        }
    }

    private void acquireSlot() {
        try {
            if (processing.tryAcquire(0, TimeUnit.SECONDS)) {
                return;
            }
            if (waiting.tryAcquire()) {
                try {
                    if (processing.tryAcquire(waitSeconds, TimeUnit.SECONDS)) {
                        return;
                    }
                } finally {
                    waiting.release();
                }
            }
        } catch (InterruptedException error) {
            Thread.currentThread().interrupt();
        }
        throw new ProcessingBusy(retrySeconds);
    }

    @FunctionalInterface
    private interface ImageProcessing<T> {
        T apply(ImageUpload.Decoded source) throws IOException;
    }

    @FunctionalInterface
    private interface ImageDecoding {
        ImageUpload.Decoded decode() throws IOException;
    }

    public record CropGuide(int width, int height, byte[] jpeg) {
    }

    public record PreparedImage(int uploadBytes, String sourceDigest, boolean needsPreview,
                                List<Variant> variants, CoverCrop.Rectangle crop) {
        public PreparedImage {
            variants = List.copyOf(variants);
        }

        public Variant detail() {
            return variants.stream().filter(variant -> variant.kind() == MediaVariantKind.DETAIL)
                    .findFirst().orElseThrow();
        }
    }

    public record Variant(MediaVariantKind kind, int width, int height, int quality, byte[] bytes) {
        public Variant {
            bytes = bytes.clone();
        }

        @Override
        public byte[] bytes() {
            return bytes.clone();
        }

        public String digest() {
            return MediaUpload.digest(bytes);
        }
    }

    public static final class ProcessingBusy extends RuntimeException {
        private final int retrySeconds;

        ProcessingBusy(int retrySeconds) {
            this.retrySeconds = retrySeconds;
        }

        public int retrySeconds() {
            return retrySeconds;
        }
    }
}
