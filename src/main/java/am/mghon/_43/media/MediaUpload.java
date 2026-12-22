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
import java.util.function.Consumer;

@Service
public class MediaUpload {
    private static final int TILE_MAX_BYTES = 512 * 1024;
    private static final int TILE_MAX_SIDE = 640;
    private final Semaphore processing;
    private final Semaphore waiting;
    private final int waitSeconds;
    private final int retrySeconds;

    public MediaUpload(@Value("${media.processing.slots:2}") int slots,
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

    private static CoverCrop.Rectangle centeredWideCrop(int sourceWidth, int sourceHeight) {
        if (sourceWidth >= 1280 && sourceHeight >= 720) {
            return CoverCrop.CENTERED.resolve(sourceWidth, sourceHeight);
        }
        int width = sourceWidth;
        int height = sourceHeight;
        if ((long) width * 9 > (long) height * 16) {
            width = Math.max(1, height * 16 / 9);
        } else {
            height = Math.max(1, width * 9 / 16);
        }
        return new CoverCrop.Rectangle((sourceWidth - width) / 2, (sourceHeight - height) / 2, width, height);
    }

    private static Variant encode(BufferedImage crop, MediaVariantKind kind) throws IOException {
        return encode(crop, crop.getWidth(), crop.getHeight(), kind);
    }

    private static Variant encode(BufferedImage crop, int sourceWidth, int sourceHeight, MediaVariantKind kind)
            throws IOException {
        double fit = Math.min(1, Math.min((double) kind.width / sourceWidth, (double) kind.height / sourceHeight));
        int width = scaled(sourceWidth, fit);
        int height = scaled(sourceHeight, fit);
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

    private static Tile destinationTile(BufferedImage image, int sourceWidth, int sourceHeight, boolean jpeg)
            throws IOException {
        for (int side = TILE_MAX_SIDE; ; side /= 2) {
            double scale = Math.min(1, (double) side / Math.max(sourceWidth, sourceHeight));
            int width = scaled(sourceWidth, scale);
            int height = scaled(sourceHeight, scale);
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
            if (bytes.size() <= TILE_MAX_BYTES) {
                return new Tile(bytes.toByteArray(), jpeg ? "image/jpeg" : "image/png", width, height);
            }
        }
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

    private static PreparedImage countryFallback(ImageUpload.Source source) throws IOException {
        var rectangle = centeredWideCrop(source.width(), source.height());
        var crop = source.decode(rectangle);
        var variants = rectangle.width() >= 1280 && rectangle.height() >= 720
                ? coverVariants(crop)
                : List.of(encode(crop, MediaVariantKind.SMALL), encode(crop, MediaVariantKind.CARD));
        return prepared(source, false, variants, null);
    }

    private static PreparedImage prepared(ImageUpload.Source source, boolean preview, List<Variant> variants,
                                          CoverCrop.Rectangle rectangle) {
        return new PreparedImage(source.bytes().length, digest(source.bytes()), preview, variants, rectangle);
    }

    public PreparedImage prepareCover(MultipartFile file, CoverCrop crop) {
        CoverCrop selection = crop == null ? CoverCrop.CENTERED : crop;
        return process(file, source -> {
            var rectangle = selection.resolve(source.width(), source.height());
            source.verifyOutsideCrop(rectangle);
            var image = source.decode(rectangle);
            return prepared(source, image.getColorModel().hasAlpha(), coverVariants(image), rectangle);
        });
    }

    public DestinationUpload prepareDestination(MultipartFile file, boolean country) {
        return process(file, source -> {
            var tile = destinationTile(source.decode(), source.width(), source.height(), source.jpeg());
            var fallback = country ? countryFallback(source) : null;
            return new DestinationUpload(tile, fallback);
        });
    }

    PreparedImage prepareInline(MultipartFile file) {
        return prepareInline(file, _ -> {
        });
    }

    PreparedImage prepareInline(MultipartFile file, Consumer<String> checkSource) {
        return process(file, source -> {
            String sourceDigest = digest(source.bytes());
            checkSource.accept(sourceDigest);
            if (source.width() < 640) {
                throw new ImageUpload.InvalidImage("minimum");
            }
            var image = source.decode();
            var variants = List.of(
                    encode(image, source.width(), source.height(), MediaVariantKind.INLINE_SMALL),
                    encode(image, source.width(), source.height(), MediaVariantKind.INLINE));
            return new PreparedImage(source.bytes().length, sourceDigest, image.getColorModel().hasAlpha(), variants, null);
        });
    }

    public CropGuide coverGuide(MultipartFile file) {
        return process(file, source -> {
            CoverCrop.CENTERED.resolve(source.width(), source.height());
            double fit = Math.min(1, 640.0 / Math.max(source.width(), source.height()));
            return new CropGuide(source.width(), source.height(),
                    jpeg(source.decode(), scaled(source.width(), fit), scaled(source.height(), fit), 75));
        });
    }

    private <T> T process(MultipartFile file, ImageUpload.Processing<T> operation) {
        if (ImageUpload.missing(file)) {
            return null;
        }
        if (file.getSize() > ImageUpload.MAX_BYTES) {
            throw new ImageUpload.InvalidImage("bytes");
        }
        acquireSlot();
        try {
            return ImageUpload.read(file, operation);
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
            if (waitSeconds > 0 && waiting.tryAcquire()) {
                try {
                    long waitNanos = TimeUnit.SECONDS.toNanos(waitSeconds);
                    long startedAt = System.nanoTime();
                    if (processing.tryAcquire(waitNanos, TimeUnit.NANOSECONDS)) {
                        if (System.nanoTime() - startedAt < waitNanos) {
                            return;
                        }
                        processing.release();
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

    public record DestinationUpload(Tile tile, PreparedImage fallback) {
    }

    public record Tile(byte[] bytes, String contentType, int width, int height) {
        public Tile {
            bytes = bytes.clone();
        }

        @Override
        public byte[] bytes() {
            return bytes.clone();
        }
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
