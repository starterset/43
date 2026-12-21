package am.mghon._43.catalog;

import am.mghon._43.foundation.RichText;
import am.mghon._43.media.ImageMarkers;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Element;
import org.jsoup.nodes.Node;
import org.jsoup.nodes.TextNode;

import java.util.*;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * A translated itinerary may identify an activity as [[stable-key|localized text]].
 */
public final class TourItinerary {
    private static final Pattern ACTIVITY = Pattern.compile("\\[\\[([a-z0-9]+(?:-[a-z0-9]+)*)\\|([^]]+)]]");
    private static final Pattern WHITESPACE = Pattern.compile("(?U)\\s+");

    private TourItinerary() {
    }

    public static Map<String, String> activities(String itinerary) {
        return uniqueActivities(activityRanges(lines(parseText(itinerary)))).entrySet().stream()
                .collect(Collectors.toMap(Map.Entry::getKey, entry -> entry.getValue().label()));
    }

    public static String render(String itinerary, Map<String, String> substitutions) {
        String text = readableText(renderHtml(itinerary, substitutions));
        if (itinerary != null && !itinerary.contains("<") && itinerary.contains("\r\n")) {
            return text.replace("\n", "\r\n");
        }
        return text;
    }

    public static String renderHtml(String itinerary, Map<String, String> substitutions) {
        Element body = parse(itinerary);
        var ranges = activityRanges(lines(body));
        var unique = uniqueActivities(ranges);
        // Work from the end so edits preserve the offsets of earlier ranges in each text node.
        for (var activity : ranges.reversed()) {
            String replacement = unique.containsKey(activity.key()) ? substitutions.get(activity.key()) : null;
            activity.line().replace(activity.labelEnd(), activity.end(), "");
            if (replacement != null) {
                activity.line().replace(activity.labelStart(), activity.labelEnd(), replacement);
            }
            activity.line().replace(activity.start(), activity.labelStart(), "");
        }
        for (Element inline : body.select("strong, em, u, a").reversed()) {
            if (inline.childNodeSize() == 0 || inline.wholeText().isEmpty()) {
                inline.remove();
            }
        }
        return RichText.sanitizeForRender(body.html());
    }

    public static String readableText(String html) {
        return lines(parseText(html)).stream()
                .map(line -> normalize(line.text.toString()))
                .filter(line -> !line.isEmpty())
                .collect(Collectors.joining("\n"));
    }

    private static Element parse(String html) {
        return parseSanitized(RichText.sanitizeForRender(html));
    }

    private static Element parseText(String html) {
        return parseSanitized(ImageMarkers.removeMarkers(RichText.sanitizeForRender(html)));
    }

    private static Element parseSanitized(String html) {
        var document = Jsoup.parseBodyFragment(html);
        document.outputSettings().prettyPrint(false);
        Element body = document.body();
        // Preserve line breaks in plain-text itineraries.
        if (body.children().isEmpty() && body.wholeText().contains("\n")) {
            String[] lines = body.wholeText().split("\\R", -1);
            body.empty();
            for (int i = 0; i < lines.length; i++) {
                if (i > 0) {
                    body.appendElement("br");
                }
                body.appendText(lines[i]);
            }
        }
        return body;
    }

    private static List<Line> lines(Element body) {
        var lines = new ArrayList<Line>();
        lines.add(new Line());
        for (Node child : body.childNodes()) {
            collectLines(child, lines);
        }
        return lines;
    }

    private static void collectLines(Node node, List<Line> lines) {
        if (node instanceof TextNode text) {
            lines.getLast().append(text);
        } else if (node instanceof Element element) {
            boolean boundary = element.tag().isBlock() || element.normalName().equals("br");
            if (boundary && !lines.getLast().text.isEmpty()) {
                lines.add(new Line());
            }
            for (Node child : element.childNodes()) {
                collectLines(child, lines);
            }
            if (boundary && !lines.getLast().text.isEmpty()) {
                lines.add(new Line());
            }
        }
    }

    private static List<Activity> activityRanges(List<Line> lines) {
        var activities = new ArrayList<Activity>();
        for (Line line : lines) {
            var matcher = ACTIVITY.matcher(line.text);
            while (matcher.find()) {
                String label = normalize(matcher.group(2));
                activities.add(new Activity(line, matcher.group(1), label, matcher.start(), matcher.end(),
                        matcher.start(2), matcher.end(2)));
            }
        }
        return activities;
    }

    private static Map<String, Activity> uniqueActivities(List<Activity> activities) {
        var unique = new HashMap<String, Activity>();
        var duplicates = new HashSet<String>();
        for (Activity activity : activities) {
            if (unique.put(activity.key(), activity) != null || activity.label().isEmpty()) {
                duplicates.add(activity.key());
            }
        }
        unique.keySet().removeAll(duplicates);
        return unique;
    }

    private static String normalize(String text) {
        return WHITESPACE.matcher(text).replaceAll(" ").strip();
    }

    private record Activity(Line line, String key, String label, int start, int end, int labelStart, int labelEnd) {
    }

    private record Segment(TextNode node, int start, int end) {
    }

    private static final class Line {
        private final StringBuilder text = new StringBuilder();
        private final List<Segment> segments = new ArrayList<>();

        private void append(TextNode node) {
            int start = text.length();
            text.append(node.getWholeText());
            segments.add(new Segment(node, start, text.length()));
        }

        private void replace(int start, int end, String replacement) {
            for (Segment segment : segments) {
                int from = Math.max(start, segment.start());
                int to = Math.min(end, segment.end());
                if (from < to) {
                    String value = segment.node().getWholeText();
                    segment.node().text(value.substring(0, from - segment.start())
                            + (from == start ? replacement : "")
                            + value.substring(to - segment.start()));
                }
            }
        }
    }
}
