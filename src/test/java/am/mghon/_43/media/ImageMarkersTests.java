package am.mghon._43.media;

import am.mghon._43.catalog.CatalogEditException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ImageMarkersTests {
    private static final UUID IMAGE_ID = UUID.fromString("6c81e592-51ba-4c54-9eb3-88e784f3e758");

    @Test
    void shouldParseStandaloneMarkersAndExcludeThemFromActualText() {
        var parsed = ImageMarkers.parse("<p>Text before.</p><p> \u00a0[image:"
                + IMAGE_ID.toString().toUpperCase(java.util.Locale.ROOT) + "]\u00a0 </p>", "body");

        assertThat((Object) parsed.imageIds()).isEqualTo(java.util.List.of(IMAGE_ID));
        assertThat(parsed.hasActualText()).isTrue();
    }

    @Test
    void shouldNotTreatAnImageMarkerAsActualText() {
        var parsed = ImageMarkers.parse("<p>[image:" + IMAGE_ID + "]</p>", "body");

        assertThat((Object) parsed.imageIds()).isEqualTo(java.util.List.of(IMAGE_ID));
        assertThat(parsed.hasActualText()).isFalse();
    }

    @Test
    void shouldMatchImageReferencesRegardlessOfUuidCase() {
        String marker = "[image:" + IMAGE_ID.toString().toUpperCase(java.util.Locale.ROOT) + "]";

        assertThat(ImageMarkers.references("<p>" + marker + "</p>", IMAGE_ID, false)).isTrue();
        assertThat(ImageMarkers.references("<p>caption " + marker + "</p>", IMAGE_ID, true)).isTrue();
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
            "<p>[image:6c81e592-51ba-4c54-9eb3-88e784f3e758]</p><p>[image:6c81e592-51ba-4c54-9eb3-88e784f3e758]</p>",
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