package am.mghon._43.media;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.context.request.ServletWebRequest;

import java.security.Principal;
import java.util.Arrays;
import java.util.Optional;

@RestController
class MediaController {
    private static final String PUBLIC_CACHE = "public, no-cache, must-revalidate, no-transform";
    private final MediaService media;
    private final MediaPreviewConfirmation confirmations;

    MediaController(MediaService media, MediaPreviewConfirmation confirmations) {
        this.media = media;
        this.confirmations = confirmations;
    }

    private static Optional<MediaService.VariantMetadata> resolve(String id, String kind, VariantLookup lookup) {
        try {
            long imageId = Long.parseLong(id);
            return Arrays.stream(MediaVariantKind.values()).filter(value -> value.path().equals(kind)).findFirst()
                    .flatMap(value -> lookup.find(imageId, value));
        } catch (NumberFormatException error) {
            return Optional.empty();
        }
    }

    private static ResponseEntity<byte[]> missing() {
        return ResponseEntity.status(404).header(HttpHeaders.CACHE_CONTROL, "no-store").build();
    }

    @GetMapping(MediaUrls.PUBLIC_ROOT + "/{id}/{kind}/{digest}.jpg")
    ResponseEntity<byte[]> publicMedia(@PathVariable String id, @PathVariable String kind, @PathVariable String digest,
                                       HttpServletRequest request, HttpServletResponse response) {
        var variant = resolve(id, kind, (imageId, variantKind) -> media.publicVariant(imageId, variantKind, digest));
        if (variant.isEmpty()) {
            return missing();
        }
        var metadata = variant.orElseThrow();
        response.setHeader(HttpHeaders.CACHE_CONTROL, PUBLIC_CACHE);
        if (new ServletWebRequest(request, response).checkNotModified(
                "\"" + metadata.digest() + "\"", metadata.modifiedAt().toEpochMilli())) {
            return ResponseEntity.status(response.getStatus()).build();
        }
        return jpeg(request, metadata, PUBLIC_CACHE);
    }

    @GetMapping(MediaUrls.EDITOR_ROOT + "/{id}/{kind}")
    ResponseEntity<byte[]> privateMedia(@PathVariable String id, @PathVariable String kind, HttpServletRequest request) {
        return resolve(id, kind, media::preview)
                .map(variant -> jpeg(request, variant, "private, no-store"))
                .orElseGet(MediaController::missing);
    }

    @GetMapping(MediaUrls.EDITOR_ROOT + "/pending/{token}.jpg")
    ResponseEntity<byte[]> pendingPreview(@PathVariable String token, Principal principal,
                                          HttpServletRequest request) {
        return confirmations.read(token, principal.getName()).map(bytes -> {
            var result = ResponseEntity.ok().header(HttpHeaders.CACHE_CONTROL, "private, no-store")
                    .header(HttpHeaders.CONTENT_TYPE, "image/jpeg").contentLength(bytes.length);
            return "HEAD".equals(request.getMethod()) ? result.<byte[]>build() : result.body(bytes);
        }).orElseGet(MediaController::missing);
    }

    private ResponseEntity<byte[]> jpeg(HttpServletRequest request, MediaService.VariantMetadata variant, String cache) {
        var result = ResponseEntity.ok().header(HttpHeaders.CACHE_CONTROL, cache)
                .header(HttpHeaders.CONTENT_TYPE, "image/jpeg").contentLength(variant.byteCount());
        if ("HEAD".equals(request.getMethod())) {
            return result.build();
        }
        return media.read(variant).map(result::body).orElseGet(MediaController::missing);
    }

    @GetMapping(MediaUrls.PUBLIC_ROOT + "/**")
    ResponseEntity<byte[]> unknownMedia() {
        return missing();
    }

    private interface VariantLookup {
        Optional<MediaService.VariantMetadata> find(long id, MediaVariantKind kind);
    }
}
