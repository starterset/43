package am.mghon._43.catalog;

import am.mghon._43.foundation.RichText;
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
    private static final Pattern NAMED_LINE = Pattern.compile("[A-Za-z0-9]+(?: [A-Za-z0-9]+)*");
    private static final Pattern WHITESPACE = Pattern.compile("(?U)\\s+");

    private TourItinerary() {
    }

    public static Map<String, String> activities(String itinerary) {
        return uniqueActivities(activityRanges(lines(parse(itinerary)))).entrySet().stream()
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
            if (activity.explicit()) {
                activity.line().replace(activity.labelEnd(), activity.end(), "");
                if (replacement != null) {
                    activity.line().replace(activity.labelStart(), activity.labelEnd(), replacement);
                }
                activity.line().replace(activity.start(), activity.labelStart(), "");
            } else if (replacement != null) {
                activity.line().replace(activity.start(), activity.end(), replacement);
            }
        }
        for (Element inline : body.select("strong, em, u, a").reversed()) {
            if (inline.childNodeSize() == 0 || inline.wholeText().isEmpty()) {
                inline.remove();
            }
        }
        return RichText.sanitizeForRender(body.html());
    }

    public static String readableText(String html) {
        return lines(parse(html)).stream()
                .map(line -> normalize(line.text.toString()))
                .filter(line -> !line.isEmpty())
                .collect(Collectors.joining("\n"));
    }

    private static Element parse(String html) {
        var document = Jsoup.parseBodyFragment(RichText.sanitizeForRender(html));
        document.outputSettings().prettyPrint(false);
        Element body = document.body();
        // Preserve line breaks in plain-text itineraries held in older questionnaire sessions.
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
        var named = new ArrayList<Activity>();
        var explicitKeys = new HashSet<String>();
        var exactNamedKeys = new HashSet<String>();
        for (Line line : lines) {
            var matcher = ACTIVITY.matcher(line.text);
            while (matcher.find()) {
                String label = normalize(matcher.group(2));
                explicitKeys.add(matcher.group(1));
                activities.add(new Activity(line, matcher.group(1), label, matcher.start(), matcher.end(),
                        matcher.start(2), matcher.end(2)));
            }
            String label = normalize(line.text.toString());
            if (NAMED_LINE.matcher(label).matches()) {
                String key = label.toLowerCase(Locale.ROOT).replace(' ', '-');
                if (label.contentEquals(line.text)) {
                    exactNamedKeys.add(key);
                }
                named.add(new Activity(line, key, label, 0, line.text.length(), 0, 0));
            }
        }
        // Exact legacy lines take precedence over lines matched after whitespace normalization.
        named.stream().filter(activity -> !explicitKeys.contains(activity.key()))
                .filter(activity -> !exactNamedKeys.contains(activity.key())
                        || activity.label().contentEquals(activity.line().text))
                .forEach(activities::add);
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
        boolean explicit() {
            return labelStart != 0;
        }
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
