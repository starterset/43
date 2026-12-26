package am.mghon._43.catalog;

import org.junit.jupiter.api.Test;

import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class TourItineraryTests {
    @Test
    void shouldResolveDecodedActivitiesAcrossInlineFormatting() {
        String itinerary = "<ol><li><strong>Forest</strong>&nbsp;trail</li>"
                + "<li>Day 2: <em>[[lu</em>nch|Soup &amp; bread]]</li></ol>";
        assertThat(TourItinerary.activities(itinerary)).containsExactlyInAnyOrderEntriesOf(
                Map.of("lunch", "Soup & bread"));
        assertThat(TourItinerary.render(itinerary, Map.of("lunch", "<img src=x> Picnic")))
                .isEqualTo("Forest trail\nDay 2: <img src=x> Picnic");
    }

    @Test
    void shouldPreserveLabelFormattingAndInsertReplacementAsText() {
        String itinerary = "<p>[[first|<em>Forest trail</em>]]<br>[[second|Lake]] and [[third|Museum]]</p>"
                + "<script>hidden()</script>";

        assertThat(TourItinerary.renderHtml(itinerary, Map.of("first", "<b>Village</b>", "third", "Gallery")))
                .isEqualTo("<p><em>&lt;b&gt;Village&lt;/b&gt;</em><br>Lake and Gallery</p>");
        assertThat(TourItinerary.activities("<p>[[first|Forest trail]]<br>[[first|Lake]]</p>"))
                .doesNotContainKey("first");
    }

    @Test
    void shouldRenderOrdinaryLinesWithoutOfferingSwaps() {
        String itinerary = "Breakfast\r\nForest trail\r\nDinner";
        assertThat(TourItinerary.activities(itinerary)).isEmpty();
        assertThat(TourItinerary.render(itinerary, Map.of("forest-trail", "Village walk")))
                .isEqualTo("Breakfast\r\nForest trail\r\nDinner");
    }

    @Test
    void shouldSwapOnlyMarkedActivitiesInMixedItineraries() {
        String itinerary = "Forest trail\r\nDay 2: [[lunch|Lunch]]";
        assertThat(TourItinerary.activities(itinerary)).containsExactlyEntriesOf(Map.of("lunch", "Lunch"));
        assertThat(TourItinerary.render(itinerary, Map.of("forest-trail", "Village walk", "lunch", "Picnic")))
                .isEqualTo("Forest trail\r\nDay 2: Picnic");
    }

    @Test
    void shouldUseOnlyExplicitActivityKeysWhenTheEditorHasMarkedTheItinerary() {
        String itinerary = "Forest trail\nDay 2: [[forest-trail|Morning hike]]";
        assertThat(TourItinerary.activities(itinerary)).containsExactlyEntriesOf(Map.of("forest-trail", "Morning hike"));
        assertThat(TourItinerary.render(itinerary, Map.of("forest-trail", "Village walk")))
                .isEqualTo("Forest trail\nDay 2: Village walk");
    }

    @Test
    void shouldOmitImageMarkersFromReadableAndCustomizedItineraries() {
        String itinerary = "<p>Morning walk</p><p>[image:" + UUID.randomUUID() + "]</p><p>[[lunch|Soup]]</p>";

        assertThat(TourItinerary.activities(itinerary)).containsExactlyEntriesOf(Map.of("lunch", "Soup"));
        assertThat(TourItinerary.render(itinerary, Map.of("lunch", "Picnic")))
                .isEqualTo("Morning walk\nPicnic");
        assertThat(TourItinerary.readableText(TourItinerary.renderHtml(itinerary, Map.of("lunch", "Picnic"))))
                .isEqualTo("Morning walk\nPicnic");
    }
}
