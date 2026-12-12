package am.mghon._43.catalog;

import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class TourItineraryTests {
    @Test
    void shouldResolveDecodedActivitiesAcrossInlineFormatting() {
        String itinerary = "<ol><li><strong>Forest</strong>&nbsp;trail</li>"
                + "<li>Day 2: <em>[[lu</em>nch|Soup &amp; bread]]</li></ol>";
        assertThat(TourItinerary.activities(itinerary)).containsExactlyInAnyOrderEntriesOf(
                Map.of("forest-trail", "Forest trail", "lunch", "Soup & bread"));
        assertThat(TourItinerary.render(itinerary, Map.of("lunch", "<img src=x> Picnic")))
                .isEqualTo("Forest trail\nDay 2: <img src=x> Picnic");
    }

    @Test
    void shouldPreserveLabelFormattingAndInsertReplacementAsText() {
        String itinerary = "<p>[[first|<em>Forest trail</em>]]<br>[[second|Lake]] and [[third|Museum]]</p>";

        assertThat(TourItinerary.renderHtml(itinerary, Map.of("first", "<b>Village</b>", "third", "Gallery")))
                .isEqualTo("<p><em>&lt;b&gt;Village&lt;/b&gt;</em><br>Lake and Gallery</p>");
        assertThat(TourItinerary.activities("<p>[[first|Forest trail]]<br>[[first|Lake]]</p>"))
                .doesNotContainKey("first");
    }

    @Test
    void shouldReplaceAnExistingUniquelyNamedActivityLine() {
        String itinerary = "Breakfast\r\nForest trail\r\nDinner";
        assertThat(TourItinerary.activities(itinerary)).containsEntry("forest-trail", "Forest trail");
        assertThat(TourItinerary.render(itinerary, Map.of("forest-trail", "Village walk")))
                .isEqualTo("Breakfast\r\nVillage walk\r\nDinner");
        assertThat(TourItinerary.activities("Forest trail\nForest trail")).doesNotContainKey("forest-trail");
    }

    @Test
    void shouldKeepIndependentLegacyActivitiesWhenAnotherActivityIsMarked() {
        String itinerary = "Forest trail\r\nDay 2: [[lunch|Lunch]]";
        assertThat(TourItinerary.activities(itinerary)).containsEntry("forest-trail", "Forest trail");
        assertThat(TourItinerary.render(itinerary, Map.of("forest-trail", "Village walk", "lunch", "Picnic")))
                .isEqualTo("Village walk\r\nDay 2: Picnic");
    }

    @Test
    void shouldUseOnlyExplicitActivityKeysWhenTheEditorHasMarkedTheItinerary() {
        String itinerary = "Forest trail\nDay 2: [[forest-trail|Morning hike]]";
        assertThat(TourItinerary.activities(itinerary)).containsExactlyEntriesOf(Map.of("forest-trail", "Morning hike"));
        assertThat(TourItinerary.render(itinerary, Map.of("forest-trail", "Village walk")))
                .isEqualTo("Forest trail\nDay 2: Village walk");
    }
}
