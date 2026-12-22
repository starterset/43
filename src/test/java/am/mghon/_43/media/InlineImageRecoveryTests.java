package am.mghon._43.media;

import am.mghon._43.blog.BlogService;
import am.mghon._43.catalog.CatalogService;
import am.mghon._43.catalog.TourLanguage;
import am.mghon._43.showcase.ServiceShowcaseService;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.web.multipart.MultipartFile;

import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class InlineImageRecoveryTests {
    private static MockMultipartFile file(String filename) {
        return new MockMultipartFile("inlineImage", filename, "image/png", new byte[]{1});
    }

    @Test
    void shouldKeepCompletedImagesAndMarkInterruptedFilesForRetry() {
        MediaService media = mock(MediaService.class);
        when(media.bodyImages(MediaService.CoverOwner.ARTICLE, 12L, TourLanguage.HY)).thenReturn(List.of());
        MediaPreviewConfirmation confirmations = mock(MediaPreviewConfirmation.class);
        var image = new MediaUpload.PreparedImage(1, "digest", false, List.of(), null);
        var calls = new AtomicInteger();
        doAnswer(invocation -> {
            if (calls.incrementAndGet() == 4) {
                throw new MediaUpload.ProcessingBusy(15);
            }
            return new MediaPreviewConfirmation.Review(image, null, null, "digest-" + calls.get());
        }).when(confirmations).reviewInline(any(MultipartFile.class), nullable(String.class), anyString(), anyLong(),
                anyString(), any(), anyBoolean(), any());

        var service = new InlineImageService(media, confirmations, mock(BlogService.class),
                mock(ServiceShowcaseService.class), mock(CatalogService.class), mock(InlineImageRenderer.class));
        List<MultipartFile> files = List.of(file("one.png"), file("two.png"), file("three.png"),
                file("four.png"), file("five.png"));

        var review = service.reviewUploads(files, List.of(), "editor", 12, "revision", List.of(), false);

        assertThat(review.outcomes()).extracting(InlineImageService.UploadOutcome::status)
                .containsExactly("ready", "ready", "ready", "unprocessed", "unprocessed");
        assertThat(review.outcomes()).extracting(InlineImageService.UploadOutcome::filename)
                .containsExactly("one.png", "two.png", "three.png", "four.png", "five.png");
    }
}