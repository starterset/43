package am.mghon._43.media;

import am.mghon._43.catalog.CatalogEditException;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Element;
import org.jsoup.nodes.TextNode;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static am.mghon._43.catalog.CatalogEditException.Code.INVALID_VALUE;

public final class ImageMarkers {
    private static final Pattern MARKER = Pattern.compile("\\[image:([1-9][0-9]*)]");
    private static final Pattern CANDIDATE = Pattern.compile("\\[\\s*i\\s*m\\s*a\\s*g\\s*e\\b",
            Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CHARACTER_CLASS);

    private ImageMarkers() {
    }

    public static Parsed parse(String sanitizedHtml, String field) {
        var body = Jsoup.parseBodyFragment(sanitizedHtml == null ? "" : sanitizedHtml).body();
        List<Long> imageIds = new ArrayList<>();
        Set<Long> uniqueIds = new HashSet<>();
        int markerPrefixes = countCandidates(body.wholeText());

        for (Element paragraph : body.children()) {
            String text = paragraph.wholeText();
            if (!containsCandidate(text)) {
                continue;
            }
            if (!paragraph.normalName().equals("p")
                    || paragraph.childNodes().stream().anyMatch(node -> !(node instanceof TextNode))) {
                throw invalid(field);
            }
            Matcher marker = MARKER.matcher(trimWhitespace(text));
            if (!marker.matches()) {
                throw invalid(field);
            }
            long id;
            try {
                id = Long.parseLong(marker.group(1));
            } catch (NumberFormatException error) {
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
        return new Parsed(imageIds, hasVisibleText(body.wholeText()));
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

    public record Parsed(List<Long> imageIds, boolean hasActualText) {
        public Parsed {
            imageIds = List.copyOf(imageIds);
        }
    }
}