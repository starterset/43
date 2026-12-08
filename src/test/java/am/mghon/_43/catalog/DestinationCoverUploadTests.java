package am.mghon._43.catalog;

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
    private static void reject(byte[] bytes, String reason) {
        assertThatExceptionOfType(DestinationCoverUpload.InvalidCover.class)
                .isThrownBy(() -> DestinationCoverUpload.read(upload(bytes)))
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
            var cover = DestinationCoverUpload.read(upload(image(format, 1280, 640)));
            assertThat(cover.contentType()).isEqualTo("image/" + format);
            assertThat(cover.width()).isEqualTo(640);
            assertThat(cover.height()).isEqualTo(320);
            assertThat(cover.bytes()).hasSizeLessThanOrEqualTo(DestinationCoverUpload.MAX_BYTES);
        }
    }

    @Test
    void shouldRejectUnsupportedBytesEvenWithJpegContentType() throws IOException {
        reject(image("gif", 10, 10), "type");
    }

    @Test
    void shouldRejectOversizeFileBeforeInspectingItsType() {
        reject(new byte[DestinationCoverUpload.MAX_BYTES + 1], "bytes");
    }

    @Test
    void shouldRejectOversizeDimensionsBeforeReadingTheImage() throws IOException {
        byte[] oversized = image("png", 4097, 1);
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
