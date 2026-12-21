package am.mghon._43.media;

import am.mghon._43.catalog.CatalogEditException;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Element;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

@Component
public class InlineImageRenderer {
    private static final Logger LOGGER = LoggerFactory.getLogger(InlineImageRenderer.class);
    private static final Pattern MARKER = Pattern.compile("\\[image:([1-9][0-9]*)]");

    public String render(String sanitizedHtml, List<MediaService.BodyImage> images) {
        ImageMarkers.Parsed parsed;
        try {
            parsed = ImageMarkers.parse(sanitizedHtml, "body");
        } catch (CatalogEditException error) {
            LOGGER.warn("Omitting malformed inline image markers from editorial content");
            return ImageMarkers.removeMarkers(sanitizedHtml);
        }
        Map<Long, MediaService.BodyImage> byId = new HashMap<>();
        images.forEach(image -> byId.put(image.imageId(), image));

        var document = Jsoup.parseBodyFragment(sanitizedHtml);
        document.outputSettings().prettyPrint(false);
        for (Element paragraph : document.body().children().stream().toList()) {
            if (!paragraph.normalName().equals("p") || !ImageMarkers.containsCandidate(paragraph.wholeText())) {
                continue;
            }
            Matcher marker = MARKER.matcher(ImageMarkers.trimWhitespace(paragraph.wholeText()));
            if (!marker.matches()) {
                continue;
            }
            long imageId = Long.parseLong(marker.group(1));
            MediaService.BodyImage image = byId.get(imageId);
            if (image == null || image.variants().isEmpty()) {
                LOGGER.warn("Omitting unresolved inline image from editorial content");
                paragraph.remove();
                continue;
            }
            paragraph.replaceWith(figure(image));
        }
        if (!parsed.imageIds().isEmpty()) {
            return document.body().html();
        }
        return sanitizedHtml;
    }

    private static Element figure(MediaService.BodyImage image) {
        Map<Integer, MediaService.VariantMetadata> previews = new TreeMap<>();
        for (var variant : image.variants()) {
            previews.merge(variant.width(), variant, (current, candidate) ->
                    candidate.byteCount() < current.byteCount()
                            || candidate.byteCount() == current.byteCount() && candidate.quality() > current.quality()
                            ? candidate : current);
        }
        var preview = previews.values().iterator().next();
        var largest = image.variants().stream().max(Comparator
                .comparingLong((MediaService.VariantMetadata variant) -> (long) variant.width() * variant.height())
                .thenComparingInt(MediaService.VariantMetadata::quality)
                .thenComparingInt(MediaService.VariantMetadata::byteCount)).orElseThrow();
        String srcset = previews.values().stream()
                .map(variant -> variant.publicUrl() + " " + variant.width() + "w")
                .collect(java.util.stream.Collectors.joining(", "));

        var figure = new Element("figure").addClass("rich-text-figure");
        var link = new Element("a").addClass("rich-text-image-link").attr("href", largest.publicUrl());
        var img = new Element("img").attr("src", preview.publicUrl()).attr("srcset", srcset)
                .attr("sizes", "(min-width: 48rem) 48rem, 100vw")
                .attr("width", Integer.toString(preview.width())).attr("height", Integer.toString(preview.height()))
                .attr("alt", image.altText()).attr("loading", "lazy").attr("decoding", "async");
        link.appendChild(img);
        figure.appendChild(link);
        if (!image.caption().isBlank()) {
            figure.appendChild(new Element("figcaption").text(image.caption()));
        }
        return figure;
    }
}