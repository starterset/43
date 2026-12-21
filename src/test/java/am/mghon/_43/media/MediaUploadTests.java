package am.mghon._43.media;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockMultipartFile;

import javax.imageio.ImageIO;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.Arrays;
import java.util.Random;
import java.util.zip.CRC32;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class MediaUploadTests {
    private final MediaUpload uploads = new MediaUpload(2, 5, 15, 15);

    private static MockMultipartFile noisyCover(int amplitude) throws Exception {
        var image = new BufferedImage(1280, 720, BufferedImage.TYPE_INT_RGB);
        var random = new Random(43);
        for (int y = 0; y < image.getHeight(); y++) {
            for (int x = 0; x < image.getWidth(); x++) {
                int gray = 128 + random.nextInt(2 * amplitude) - amplitude;
                image.setRGB(x, y, gray * 0x010101);
            }
        }
        return upload("png", image);
    }

    static MockMultipartFile upload(String format, int width, int height, int type) throws Exception {
        return upload(format, new BufferedImage(width, height, type));
    }

    private static MockMultipartFile upload(String format, BufferedImage image) throws Exception {
        var bytes = new ByteArrayOutputStream();
        ImageIO.write(image, format, bytes);
        return new MockMultipartFile("cover", "cover." + format, "image/" + format, bytes.toByteArray());
    }

    private static MockMultipartFile withJpegOrientation(byte[] jpeg, int orientation) {
        var app1 = ByteBuffer.allocate(36).order(ByteOrder.BIG_ENDIAN);
        app1.putShort((short) 0xffe1).putShort((short) 34);
        app1.putInt(0x45786966).putShort((short) 0);
        app1.putShort((short) 0x4d4d).putShort((short) 42).putInt(8);
        app1.putShort((short) 1).putShort((short) 0x0112).putShort((short) 3).putInt(1);
        app1.putShort((short) orientation).putShort((short) 0).putInt(0);
        var image = ByteBuffer.allocate(jpeg.length + app1.capacity());
        image.put(jpeg, 0, 2).put(app1.array()).put(jpeg, 2, jpeg.length - 2);
        return new MockMultipartFile("cover", "oriented.jpg", "image/jpeg", image.array());
    }

    @Test
    void shouldNormalizeExifOrientationBeforeApplyingCoverMinimums() throws Exception {
        byte[] portrait = upload("jpeg", 720, 1280, BufferedImage.TYPE_INT_RGB).getBytes();
        var result = uploads.prepareCover(withJpegOrientation(portrait, 6));
        assertThat(result.detail().width()).isEqualTo(1280);
        assertThat(result.detail().height()).isEqualTo(720);
        assertThatThrownBy(() -> uploads.prepareCover(withJpegOrientation(portrait, 9)))
                .isInstanceOfSatisfying(ImageUpload.InvalidImage.class,
                        error -> assertThat(error.reason()).isEqualTo("orientation"));
        assertThatThrownBy(() -> uploads.prepareCover(withJpegOrientation(portrait, 1)))
                .isInstanceOfSatisfying(ImageUpload.InvalidImage.class,
                        error -> assertThat(error.reason()).isEqualTo("minimum"));
    }

    @Test
    void shouldRejectSmallInlineImagesAndKeepTheAlphaPreviewOpaqueWhite() throws Exception {
        assertThatThrownBy(() -> uploads.prepareInline(upload("png", 639, 400, BufferedImage.TYPE_INT_ARGB)))
                .isInstanceOfSatisfying(ImageUpload.InvalidImage.class,
                        error -> assertThat(error.reason()).isEqualTo("minimum"));
        var inline = uploads.prepareInline(upload("png", 640, 400, BufferedImage.TYPE_INT_ARGB));
        assertThat(inline.needsPreview()).isTrue();
        assertThat(inline.variants()).allSatisfy(variant -> {
            assertThat(variant.width()).isEqualTo(640);
            assertThat(variant.height()).isEqualTo(400);
            var decoded = ImageIO.read(new ByteArrayInputStream(variant.bytes()));
            assertThat(decoded.getRGB(0, 0)).isEqualTo(Color.WHITE.getRGB());
        });
    }

    @Test
    void shouldResizeOriginalCameraPhotosForInlineUse() throws Exception {
        var original = upload("jpeg", 4624, 3472, BufferedImage.TYPE_BYTE_GRAY);
        var image = uploads.prepareInline(original);

        assertThat(image.variants()).extracting(MediaUpload.Variant::width).containsExactly(640, 1280);
        assertThat(image.variants()).extracting(MediaUpload.Variant::height).containsExactly(481, 961);
    }

    @Test
    void shouldCropAnOffCenterPartOfALargeRotatedAndMirroredOriginal() throws Exception {
        var source = new BufferedImage(3473, 4625, BufferedImage.TYPE_INT_RGB);
        var graphics = source.createGraphics();
        try {
            graphics.setColor(Color.BLUE);
            graphics.fillRect(1800, 925, 720, 640);
            graphics.setColor(Color.RED);
            graphics.fillRect(1800, 1565, 720, 640);
        } finally {
            graphics.dispose();
        }
        var original = withJpegOrientation(upload("jpeg", source).getBytes(), 7);

        var guide = uploads.coverGuide(original);
        assertThat(guide.width()).isEqualTo(4625);
        assertThat(guide.height()).isEqualTo(3473);

        var cover = uploads.prepareCover(original, new CoverCrop(2420, 953, 1280));
        var detail = ImageIO.read(new ByteArrayInputStream(cover.detail().bytes()));
        assertThat(detail.getWidth()).isEqualTo(1280);
        assertThat(detail.getHeight()).isEqualTo(720);
        assertThat(new Color(detail.getRGB(320, 360)).getRed()).isGreaterThan(240);
        assertThat(new Color(detail.getRGB(960, 360)).getBlue()).isGreaterThan(240);
    }

    @Test
    void shouldAcceptOriginalsAtTheInclusiveUploadLimits() throws Exception {
        var atSideLimit = upload("png", 8192, 720, BufferedImage.TYPE_BYTE_GRAY);
        assertThat(uploads.prepareCover(atSideLimit).detail().width()).isEqualTo(1280);

        byte[] png = upload("png", 6000, 4000, BufferedImage.TYPE_BYTE_GRAY).getBytes();
        var exactLimit = ByteBuffer.allocate(5 * 1024 * 1024);
        int endChunkLength = 12;
        exactLimit.put(png, 0, png.length - endChunkLength);
        int padding = exactLimit.remaining() - 12 - endChunkLength;
        exactLimit.putInt(padding);
        int chunkStart = exactLimit.position();
        exactLimit.putInt(0x76704167); // Private ancillary PNG chunk.
        exactLimit.position(exactLimit.position() + padding);
        var crc = new CRC32();
        crc.update(exactLimit.array(), chunkStart, Integer.BYTES + padding);
        exactLimit.putInt((int) crc.getValue());
        exactLimit.put(png, png.length - endChunkLength, endChunkLength);
        var file = new MockMultipartFile("cover", "exact.png", "image/png", exactLimit.array());
        var cover = uploads.prepareCover(file);

        assertThat(cover.uploadBytes()).isEqualTo(5 * 1024 * 1024);
        assertThat(cover.detail().width()).isEqualTo(1280);
    }

    @Test
    void shouldRejectInlineOriginalsOutsideTheDecodeLimits() throws Exception {
        for (var original : new MockMultipartFile[]{
                upload("png", 8193, 640, BufferedImage.TYPE_BYTE_GRAY),
                upload("png", 6000, 4001, BufferedImage.TYPE_BYTE_GRAY)}) {
            assertThatThrownBy(() -> uploads.prepareInline(original))
                    .isInstanceOfSatisfying(ImageUpload.InvalidImage.class,
                            error -> assertThat(error.reason()).isEqualTo("dimensions"));
        }
    }

    @Test
    void shouldUseTheSameOffCenterCropForEveryCoverVariant() throws Exception {
        var source = new BufferedImage(1920, 900, BufferedImage.TYPE_INT_ARGB);
        var graphics = source.createGraphics();
        try {
            graphics.setColor(Color.RED);
            graphics.fillRect(0, 0, 640, 900);
            graphics.setColor(Color.BLUE);
            graphics.fillRect(640, 180, 640, 720);
        } finally {
            graphics.dispose();
        }
        var cover = uploads.prepareCover(upload("png", source), new CoverCrop(640, 180, 1280));
        assertThat(cover.variants()).allSatisfy(variant -> {
            var image = ImageIO.read(new ByteArrayInputStream(variant.bytes()));
            Color left = new Color(image.getRGB(image.getWidth() / 4, image.getHeight() / 2));
            assertThat(left.getBlue()).isGreaterThan(240);
            assertThat(left.getRed()).isLessThan(15);
            assertThat(image.getRGB(3 * image.getWidth() / 4, image.getHeight() / 2)).isEqualTo(Color.WHITE.getRGB());
        });
    }

    @Test
    void shouldRejectTruncatedJpegEvenWhenTheRequestedCropCanBeDecoded() throws Exception {
        byte[] jpeg = upload("jpeg", 1600, 2400, BufferedImage.TYPE_INT_RGB).getBytes();
        byte[] truncated = Arrays.copyOf(jpeg, jpeg.length / 2);
        truncated[truncated.length - 2] = (byte) 0xff;
        truncated[truncated.length - 1] = (byte) 0xd9;
        var original = new MockMultipartFile("cover", "truncated.jpg", "image/jpeg", truncated);

        assertThatThrownBy(() -> uploads.prepareCover(original, new CoverCrop(0, 0, 1280)))
                .isInstanceOfSatisfying(ImageUpload.InvalidImage.class,
                        error -> assertThat(error.reason()).isEqualTo("corrupt"));
    }

    @Test
    void shouldRejectCropsThatDoNotFitTheNormalizedImage() throws Exception {
        var file = upload("jpeg", 1440, 900, BufferedImage.TYPE_INT_RGB);
        for (var crop : new CoverCrop[]{new CoverCrop(0, 0, 1264), new CoverCrop(0, 0, 1281),
                new CoverCrop(161, 0, 1280), new CoverCrop(0, 181, 1280), new CoverCrop(-1, 0, 1280)}) {
            assertThatThrownBy(() -> uploads.prepareCover(file, crop))
                    .isInstanceOfSatisfying(ImageUpload.InvalidImage.class,
                            error -> assertThat(error.reason()).isEqualTo("crop"));
        }
        var portrait = upload("jpeg", 900, 1440, BufferedImage.TYPE_INT_RGB);
        var oriented = withJpegOrientation(portrait.getBytes(), 6);
        var guide = uploads.coverGuide(oriented);
        assertThat(guide.width()).isEqualTo(1440);
        assertThat(guide.height()).isEqualTo(900);
        assertThat(uploads.prepareCover(oriented, new CoverCrop(160, 180, 1280)).detail().width()).isEqualTo(1280);
    }

    @Test
    void shouldAcceptTheLastCompressionSizeAndRejectCoversThatStillExceedTheCap() throws Exception {
        var cover = uploads.prepareCover(noisyCover(80));
        assertThat(cover.variants()).allSatisfy(variant -> {
            assertThat(variant.width()).isEqualTo(variant.kind().width * 7 / 10);
            assertThat(variant.height()).isEqualTo(variant.kind().height * 7 / 10);
            assertThat(variant.quality()).isEqualTo(70);
            assertThat(variant.bytes().length).isLessThanOrEqualTo(variant.kind().byteLimit);
        });
        assertThatThrownBy(() -> uploads.prepareCover(noisyCover(105)))
                .isInstanceOfSatisfying(ImageUpload.InvalidImage.class,
                        error -> assertThat(error.reason()).isEqualTo("encoding"));
    }

    @Test
    void shouldCreateSmallAndCardVariantsWithoutUpscalingTinyCountryCovers() throws Exception {
        var source = upload("png", 1, 1, BufferedImage.TYPE_INT_RGB);
        var prepared = uploads.prepareDestination(source, true).fallback();

        assertThat(prepared.variants()).extracting(MediaUpload.Variant::kind)
                .containsExactly(MediaVariantKind.SMALL, MediaVariantKind.CARD);
        assertThat(prepared.variants()).allSatisfy(variant -> {
            assertThat(variant.width()).isEqualTo(1);
            assertThat(variant.height()).isEqualTo(1);
        });
        assertThat(prepared.sourceDigest()).isEqualTo(MediaUpload.digest(source.getBytes()));
    }

    @Test
    void shouldRequireEnoughPixelsInTheCenteredCountryCropForDetail() throws Exception {
        var shortSource = upload("png", 1280, 719, BufferedImage.TYPE_INT_RGB);
        var qualifyingSource = upload("png", 1281, 720, BufferedImage.TYPE_INT_RGB);

        assertThat(uploads.prepareDestination(shortSource, true).fallback().variants())
                .extracting(MediaUpload.Variant::kind).containsExactly(MediaVariantKind.SMALL, MediaVariantKind.CARD);
        var detail = uploads.prepareDestination(qualifyingSource, true).fallback().detail();
        assertThat(detail.width()).isEqualTo(1280);
        assertThat(detail.height()).isEqualTo(720);
    }
}
