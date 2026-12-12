package am.mghon._43.foundation;

import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;
import org.jsoup.nodes.Entities;
import org.jsoup.safety.Cleaner;
import org.jsoup.safety.Safelist;

import java.net.IDN;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Optional;

public final class RichText {
    private static final String FORBIDDEN_ELEMENTS = String.join(", ",
            "script", "style", "noscript", "template",
            "iframe", "frame", "frameset", "object", "embed", "applet",
            "audio", "video", "source", "track", "canvas", "svg", "math",
            "img", "picture", "map", "area",
            "meta", "link", "base", "title");

    private static final Safelist SAFELIST = Safelist.none()
            .addTags("p", "br", "strong", "em", "u", "h2", "h3", "ul", "ol", "li", "a", "blockquote")
            .addAttributes("a", "href")
            .addProtocols("a", "href", "http", "https")
            .addEnforcedAttribute("a", "rel", "noopener noreferrer");

    private static final Document.OutputSettings OUTPUT_SETTINGS = new Document.OutputSettings()
            .prettyPrint(false)
            .escapeMode(Entities.EscapeMode.base)
            .charset(StandardCharsets.UTF_8);

    private RichText() {
    }

    public static String sanitize(String raw) {
        if (raw == null) {
            return null;
        }
        Document dirty = Jsoup.parseBodyFragment(raw);
        Element body = dirty.body();

        body.select(FORBIDDEN_ELEMENTS).remove();
        for (Element bold : body.select("b")) {
            bold.tagName("strong");
        }
        for (Element italic : body.select("i")) {
            italic.tagName("em");
        }

        List<Element> links = new ArrayList<>(body.select("a"));
        Collections.reverse(links);
        for (Element link : links) {
            Optional<String> validHref = normalizeHttpUrl(link.attr("href"));
            if (validHref.isPresent()) {
                link.attr("href", validHref.get());
            } else {
                link.unwrap();
            }
        }

        Document cleaned = new Cleaner(SAFELIST).clean(dirty);
        cleaned.outputSettings(OUTPUT_SETTINGS);
        if (!hasVisibleText(cleaned.body().wholeText())) {
            return "";
        }
        return cleaned.body().html();
    }

    public static String sanitizeForRender(String raw) {
        String sanitized = sanitize(raw);
        return sanitized == null ? "" : sanitized;
    }

    public static boolean isBlank(String raw) {
        String sanitized = sanitize(raw);
        return sanitized == null || sanitized.isEmpty();
    }

    public static boolean isValidHttpUrl(String rawHref) {
        return normalizeHttpUrl(rawHref).isPresent();
    }

    private static Optional<String> normalizeHttpUrl(String rawHref) {
        if (rawHref == null) {
            return Optional.empty();
        }
        String trimmed = rawHref.strip();
        if (trimmed.isEmpty()) {
            return Optional.empty();
        }
        for (int i = 0; i < trimmed.length(); i++) {
            char ch = trimmed.charAt(i);
            if (ch <= 0x1F || ch == 0x7F) {
                return Optional.empty();
            }
        }
        URI uri;
        try {
            uri = URI.create(trimmed);
        } catch (IllegalArgumentException ignored) {
            return Optional.empty();
        }
        if (!uri.isAbsolute()) {
            return Optional.empty();
        }
        String scheme = uri.getScheme();
        if (scheme == null || (!scheme.equalsIgnoreCase("http") && !scheme.equalsIgnoreCase("https"))) {
            return Optional.empty();
        }
        if (!hasValidHost(uri)) {
            return Optional.empty();
        }
        int port = uri.getPort();
        if (port == 0 || port > 65535) {
            return Optional.empty();
        }
        return Optional.of(trimmed);
    }

    private static boolean hasValidHost(URI uri) {
        String host = uri.getHost();
        if (host != null && !host.isBlank()) {
            return true;
        }
        String rawAuthority = uri.getRawAuthority();
        if (rawAuthority == null || rawAuthority.isBlank()) {
            return false;
        }
        String hostPort = rawAuthority;
        int atIndex = hostPort.lastIndexOf('@');
        if (atIndex >= 0) {
            hostPort = hostPort.substring(atIndex + 1);
        }
        if (hostPort.isBlank() || hostPort.startsWith(":")) {
            return false;
        }
        String candidateHost = hostPort;
        if (!hostPort.startsWith("[")) {
            int colonIndex = hostPort.lastIndexOf(':');
            if (colonIndex >= 0) {
                candidateHost = hostPort.substring(0, colonIndex);
                String portPart = hostPort.substring(colonIndex + 1);
                try {
                    int parsedPort = Integer.parseInt(portPart);
                    if (parsedPort < 1 || parsedPort > 65535) {
                        return false;
                    }
                } catch (NumberFormatException ignored) {
                    return false;
                }
            }
        }
        if (candidateHost.isBlank()) {
            return false;
        }
        try {
            String asciiHost = IDN.toASCII(candidateHost);
            if (asciiHost.isBlank()) {
                return false;
            }
            URI asciiUri = new URI(uri.getScheme(), null, asciiHost, -1, null, null, null);
            return asciiUri.getHost() != null && !asciiUri.getHost().isBlank();
        } catch (Exception ignored) {
            return false;
        }
    }

    private static boolean hasVisibleText(String text) {
        if (text == null || text.isEmpty()) {
            return false;
        }
        return text.codePoints().anyMatch(cp -> !isBlankCodePoint(cp));
    }

    private static boolean isBlankCodePoint(int cp) {
        return Character.isWhitespace(cp)
                || Character.isSpaceChar(cp)
                || cp == '\u200B'
                || cp == '\uFEFF';
    }
}
