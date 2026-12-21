package am.mghon._43.catalog;

import am.mghon._43.media.MediaUpload;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockMultipartFile;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.Arrays;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;

class DestinationCoverUploadTests {
    private static final MediaUpload UPLOADS = new MediaUpload(2, 5, 15, 15);

    private static void reject(byte[] bytes, String reason) {
        assertThatExceptionOfType(DestinationCoverUpload.InvalidCover.class)
                .isThrownBy(() -> DestinationCoverUpload.read(upload(bytes), UPLOADS))
                .satisfies(error -> assertThat(error.messageKey()).isEqualTo("editor.destination.cover." + reason));
    }

    static MockMultipartFile upload(byte[] bytes) {
        return new MockMultipartFile("cover", "cover.jpg", "image/jpeg", bytes);
    }

    static byte[] image(String format, int width, int height) throws IOException {
        var output = new ByteArrayOutputStream();
        ImageIO.write(new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB), format, output);
        return output.toByteArray();
    }

    @Test
    void shouldDecodeAndResizeJpegAndPng() throws IOException {
        for (String format : new String[]{"jpeg", "png"}) {
            var cover = DestinationCoverUpload.read(upload(image(format, 4624, 3472)), UPLOADS);
            assertThat(cover.contentType()).isEqualTo("image/" + format);
            assertThat(cover.width()).isEqualTo(640);
            assertThat(cover.height()).isEqualTo(481);
            assertThat(cover.bytes()).hasSizeLessThanOrEqualTo(512 * 1024);
        }
    }

    @Test
    void shouldRejectUnsupportedBytesEvenWithJpegContentType() throws IOException {
        reject(image("gif", 10, 10), "type");
    }

    @Test
    void shouldRejectOversizeFileBeforeInspectingItsType() {
        reject(new byte[5 * 1024 * 1024 + 1], "bytes");
    }

    @Test
    void shouldRejectOversizeDimensionsBeforeReadingTheImage() throws IOException {
        byte[] oversized = image("png", 8193, 1);
        reject(Arrays.copyOf(oversized, 33), "dimensions");
    }

    @Test
    void shouldRejectTruncatedJpegAndPng() throws IOException {
        byte[] png = image("png", 16, 16);
        reject(Arrays.copyOf(png, png.length - 12), "corrupt");
        reject(new byte[]{(byte) 255, (byte) 216}, "corrupt");
    }

    @Test
    void shouldRejectPngWithACorruptChunkChecksum() throws IOException {
        byte[] png = image("png", 16, 16);
        png[32] ^= 1;
        reject(png, "corrupt");
    }
}
