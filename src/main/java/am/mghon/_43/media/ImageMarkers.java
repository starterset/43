package am.mghon._43.media;

import am.mghon._43.catalog.CatalogEditException;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Element;
import org.jsoup.nodes.TextNode;

import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static am.mghon._43.catalog.CatalogEditException.Code.INVALID_VALUE;

public final class ImageMarkers {
    private static final Pattern MARKER = Pattern.compile("\\[image:([0-9a-fA-F]{8}-(?:[0-9a-fA-F]{4}-){3}[0-9a-fA-F]{12})]");
    private static final Pattern CANDIDATE = Pattern.compile("\\[\\s*i\\s*m\\s*a\\s*g\\s*e\\b",
            Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CHARACTER_CLASS);

    private ImageMarkers() {
    }

    public static Parsed parse(String sanitizedHtml, String field) {
        var body = Jsoup.parseBodyFragment(sanitizedHtml == null ? "" : sanitizedHtml).body();
        body.ownerDocument().outputSettings().prettyPrint(false);
        List<UUID> imageIds = new ArrayList<>();
        Set<UUID> uniqueIds = new HashSet<>();
        int markerPrefixes = countCandidates(body.wholeText());

        for (Element paragraph : body.children()) {
            String text = paragraph.wholeText();
            if (!containsCandidate(text)) {
                continue;
            }
            if (!isMarkerParagraph(paragraph)) {
                throw invalid(field);
            }
            Matcher marker = MARKER.matcher(trimWhitespace(text));
            if (!marker.matches()) {
                throw invalid(field);
            }
            UUID id;
            try {
                id = UUID.fromString(marker.group(1));
            } catch (IllegalArgumentException error) {
                throw invalid(field);
            }
            if (!uniqueIds.add(id)) {
                throw invalid(field);
            }
            imageIds.add(id);
        }

        if (imageIds.size() != markerPrefixes) {
            throw invalid(field);
        }
        body.select("p").stream().filter(paragraph -> {
            Matcher marker = MARKER.matcher(trimWhitespace(paragraph.wholeText()));
            return marker.matches() && paragraph.parent() == body
                    && paragraph.childNodes().stream().allMatch(TextNode.class::isInstance);
        }).toList().forEach(Element::remove);
        return new Parsed(imageIds, hasVisibleText(body.wholeText()), body.html());
    }

    static boolean references(String html, UUID imageId, boolean submitted) {
        var body = Jsoup.parseBodyFragment(html == null ? "" : html).body();
        if (submitted) {
            Matcher markers = MARKER.matcher(body.wholeText());
            while (markers.find()) {
                if (UUID.fromString(markers.group(1)).equals(imageId)) {
                    return true;
                }
            }
            return false;
        }
        return body.children().stream().anyMatch(paragraph -> isMarkerParagraph(paragraph)
                && matchesMarker(paragraph.wholeText(), imageId));
    }

    private static boolean matchesMarker(String text, UUID imageId) {
        Matcher marker = MARKER.matcher(trimWhitespace(text));
        return marker.matches() && UUID.fromString(marker.group(1)).equals(imageId);
    }

    private static boolean isMarkerParagraph(Element element) {
        return element.normalName().equals("p")
                && element.childNodes().stream().allMatch(TextNode.class::isInstance);
    }

    public static String removeMarkers(String sanitizedHtml) {
        String source = sanitizedHtml == null ? "" : sanitizedHtml;
        try {
            return parse(source, "body").html();
        } catch (CatalogEditException ignored) {
            var body = Jsoup.parseBodyFragment(source).body();
            body.ownerDocument().outputSettings().prettyPrint(false);
            body.select("p").stream().filter(paragraph -> containsCandidate(paragraph.wholeText()))
                    .toList().forEach(Element::remove);
            body.children().stream().filter(element -> containsCandidate(element.wholeText()))
                    .toList().forEach(Element::remove);
            body.childNodes().stream().filter(node -> containsCandidate(node instanceof TextNode text
                    ? text.getWholeText() : "")).toList().forEach(org.jsoup.nodes.Node::remove);
            return body.html();
        }
    }

    public static void requireUniquePlacement(Map<String, Parsed> fields) {
        Map<UUID, String> placedIn = new LinkedHashMap<>();
        fields.forEach((field, parsed) -> parsed.imageIds().forEach(imageId -> {
            String previous = placedIn.putIfAbsent(imageId, field);
            if (previous != null) {
                throw new CatalogEditException(INVALID_VALUE, previous, field);
            }
        }));
    }

    public static boolean containsCandidate(String text) {
        return text != null && CANDIDATE.matcher(text).find();
    }

    private static int countCandidates(String text) {
        if (text == null) {
            return 0;
        }
        int count = 0;
        Matcher matcher = CANDIDATE.matcher(text);
        while (matcher.find()) {
            count++;
        }
        return count;
    }

    public static boolean hasVisibleText(String text) {
        return text != null && text.codePoints().anyMatch(codePoint -> !isBlank(codePoint));
    }

    public static String trimWhitespace(String text) {
        if (text == null) {
            return "";
        }
        int start = 0;
        int end = text.length();
        while (start < end) {
            int codePoint = text.codePointAt(start);
            if (!isBlank(codePoint)) {
                break;
            }
            start += Character.charCount(codePoint);
        }
        while (end > start) {
            int codePoint = text.codePointBefore(end);
            if (!isBlank(codePoint)) {
                break;
            }
            end -= Character.charCount(codePoint);
        }
        return text.substring(start, end);
    }

    private static boolean isBlank(int codePoint) {
        return Character.isWhitespace(codePoint) || Character.isSpaceChar(codePoint)
                || codePoint == '\u200B' || codePoint == '\uFEFF';
    }

    private static CatalogEditException invalid(String field) {
        return new CatalogEditException(INVALID_VALUE, field);
    }

    public record Parsed(List<UUID> imageIds, boolean hasActualText, String html) {
        public Parsed {
            imageIds = List.copyOf(imageIds);
        }
    }
}