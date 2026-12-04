package am.mghon._43.catalog;

import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class TourItineraryTests {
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
