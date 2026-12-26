package am.mghon._43.media;

import org.jsoup.Jsoup;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static am.mghon._43.media.MediaVariantKind.INLINE;
import static am.mghon._43.media.MediaVariantKind.INLINE_SMALL;
import static java.util.Objects.requireNonNull;
import static org.assertj.core.api.Assertions.assertThat;

class InlineImageRendererTests {
    private final InlineImageRenderer renderer = new InlineImageRenderer();

    @Test
    void shouldChooseTheSmallerEqualWidthPreviewAndEscapeLocalizedText() {
        UUID publicId = UUID.fromString("6c81e592-51ba-4c54-9eb3-88e784f3e758");
        var small = new MediaService.VariantMetadata(42, publicId, INLINE_SMALL, 10, "small-digest", 640, 400,
                18_000, 75, Instant.EPOCH);
        var large = new MediaService.VariantMetadata(42, publicId, INLINE, 11, "large-digest", 640, 400,
                32_000, 85, Instant.EPOCH);
        var image = new MediaService.BodyImage(42, publicId, 0, "source-digest", Instant.EPOCH,
                "A \"view\" <script>", "Snow & \"sun\" <script>alert(1)</script>", List.of(small, large));

        var rendered = Jsoup.parseBodyFragment(renderer.render("<p>Story</p><p>[image:" + publicId + "]</p>", List.of(image)));
        var figure = requireNonNull(rendered.selectFirst("figure"));
        var link = requireNonNull(figure.selectFirst("a"));
        var img = requireNonNull(figure.selectFirst("img"));

        assertThat(img.attr("src")).isEqualTo(small.publicUrl());
        assertThat(img.attr("srcset")).isEqualTo(small.publicUrl() + " 640w");
        assertThat(link.attr("href")).isEqualTo(large.publicUrl());
        assertThat(link.hasAttr("data-gallery-image")).isTrue();
        assertThat(img.attr("alt")).isEqualTo("A \"view\" <script>");
        assertThat(figure.select("script")).isEmpty();
        assertThat(requireNonNull(figure.selectFirst("figcaption")).text())
                .isEqualTo("Snow & \"sun\" <script>alert(1)</script>");
    }

    @Test
    void shouldOmitMalformedImageMarkersWithoutDroppingOrdinaryCopy() {
        String rendered = renderer.render("<p>Visible copy.</p><p>[image:abc]</p>", List.of());

        assertThat(Jsoup.parseBodyFragment(rendered).body().text()).isEqualTo("Visible copy.");
        assertThat(rendered).doesNotContain("[image:");
    }
}