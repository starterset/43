package am.mghon._43.catalog;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * A translated itinerary may identify an activity as [[stable-key|localized text]].
 */
public final class TourItinerary {
    private static final Pattern ACTIVITY = Pattern.compile("\\[\\[([a-z0-9]+(?:-[a-z0-9]+)*)\\|([^\\]\\r\\n]+)]]");

    private static final Pattern NAMED_LINE = Pattern.compile("^[A-Za-z0-9]+(?: [A-Za-z0-9]+)*$", Pattern.MULTILINE);

    private TourItinerary() {
    }

    public static Map<String, String> activities(String itinerary) {
        var labels = new HashMap<String, String>();
        var duplicates = new HashSet<String>();
        var matcher = activityMatcher(itinerary);
        while (matcher.find()) {
            if (labels.put(matcher.group(1), matcher.group(2)) != null) {
                duplicates.add(matcher.group(1));
            }
        }
        labels.keySet().removeAll(duplicates);
        return labels;
    }

    public static String render(String itinerary, Map<String, String> substitutions) {
        return activityMatcher(itinerary).replaceAll(match -> Matcher.quoteReplacement(
                substitutions.getOrDefault(match.group(1), match.group(2))));
    }

    private static Matcher activityMatcher(String itinerary) {
        var explicit = ACTIVITY.matcher(itinerary);
        var explicitKeys = new HashSet<String>();
        while (explicit.find()) {
            explicitKeys.add(explicit.group(1));
        }
        // Older translations can identify an activity by a complete named line, e.g. "Forest trail".
        var marked = NAMED_LINE.matcher(itinerary).replaceAll(line -> {
            String label = line.group();
            String key = label.toLowerCase(Locale.ROOT).replace(' ', '-');
            return explicitKeys.contains(key) ? label : "[[" + key + "|" + label + "]]";
        });
        return ACTIVITY.matcher(marked);
    }

}
