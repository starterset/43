package am.mghon._43.media;

import am.mghon._43.catalog.CatalogEditException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ImageMarkersTests {
    @Test
    void shouldParseStandaloneMarkersAndExcludeThemFromActualText() {
        var parsed = ImageMarkers.parse("<p>Text before.</p><p> \u00a0[image:12]\u00a0 </p>", "body");

        assertThat(parsed.imageIds()).containsExactly(12L);
        assertThat(parsed.hasActualText()).isTrue();
    }

    @Test
    void shouldNotTreatAnImageMarkerAsActualText() {
        var parsed = ImageMarkers.parse("<p>[image:12]</p>", "body");

        assertThat(parsed.imageIds()).containsExactly(12L);
        assertThat(parsed.hasActualText()).isFalse();
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "<p>[image:abc]</p>",
            "<p>[ima</p><p>ge:42]</p>",
            "<p>[image]</p>",
            "<p>[i mage:42]</p>",
            "<p>[image:42</p>",
            "<p>Sentence [image:42]</p>",
            "<p><strong>[image:42]</strong></p>",
            "<blockquote><p>[image:42]</p></blockquote>",
            "<p>[IMAGE:42]</p>",
            "<p>[image:01]</p>",
            "<p>[image:9223372036854775808]</p>",
            "<p>[ima<strong>ge:</strong>42]</p>",
            "<p>[image:42]</p><p>[image:42]</p>"
    })
    void shouldRejectMalformedOrDuplicateMarkers(String body) {
        assertThatThrownBy(() -> ImageMarkers.parse(body, "body"))
                .isInstanceOfSatisfying(CatalogEditException.class, error -> {
                    assertThat(error.code()).isEqualTo(CatalogEditException.Code.INVALID_VALUE);
                    assertThat(error.fields()).containsExactly("body");
                });
    }
}