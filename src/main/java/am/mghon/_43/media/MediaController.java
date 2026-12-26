package am.mghon._43.media;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.context.request.ServletWebRequest;
import org.springframework.web.multipart.MultipartFile;

import java.security.Principal;
import java.util.Arrays;
import java.util.Optional;
import java.util.UUID;

@RestController
class MediaController {
    private static final String PUBLIC_CACHE = "public, no-cache, must-revalidate, no-transform";
    private final MediaService media;
    private final InlineImageService inlineImages;
    private final MediaPreviewConfirmation confirmations;
    private final MediaUpload uploads;

    MediaController(MediaService media, InlineImageService inlineImages, MediaPreviewConfirmation confirmations,
                    MediaUpload uploads) {
        this.media = media;
        this.inlineImages = inlineImages;
        this.confirmations = confirmations;
        this.uploads = uploads;
    }

    private static Optional<MediaService.VariantMetadata> resolve(String id, String kind, VariantLookup lookup) {
        try {
            UUID publicId = UUID.fromString(id);
            if (!publicId.toString().equalsIgnoreCase(id)) {
                return Optional.empty();
            }
            return Arrays.stream(MediaVariantKind.values()).filter(value -> value.path().equals(kind)).findFirst()
                    .flatMap(value -> lookup.find(publicId, value));
        } catch (IllegalArgumentException error) {
            return Optional.empty();
        }
    }

    private static ResponseEntity<byte[]> missing() {
        return ResponseEntity.status(404).header(HttpHeaders.CACHE_CONTROL, "no-store").build();
    }

    @GetMapping(MediaUrls.PUBLIC_ROOT + "/{id}/{kind}/{digest}.jpg")
    ResponseEntity<byte[]> publicMedia(@PathVariable String id, @PathVariable String kind, @PathVariable String digest,
                                       HttpServletRequest request, HttpServletResponse response) {
        var variant = resolve(id, kind, (publicId, variantKind) -> media.publicVariant(publicId, variantKind, digest)
                .or(() -> inlineImages.publicVariant(publicId, variantKind, digest)));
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

    @PostMapping("/staff/editor/{section:blog|services|tours}/cover-source")
    ResponseEntity<byte[]> coverSource(@RequestParam("cover") MultipartFile file) {
        try {
            var guide = uploads.coverGuide(file);
            if (guide == null) {
                return ResponseEntity.badRequest().cacheControl(CacheControl.noStore()).build();
            }
            return ResponseEntity.ok().cacheControl(CacheControl.noStore().cachePrivate())
                    .contentType(MediaType.IMAGE_JPEG)
                    .header("Cover-Width", Integer.toString(guide.width()))
                    .header("Cover-Height", Integer.toString(guide.height()))
                    .body(guide.jpeg());
        } catch (ImageUpload.InvalidImage error) {
            return ResponseEntity.badRequest().cacheControl(CacheControl.noStore()).build();
        } catch (MediaUpload.ProcessingBusy error) {
            return ResponseEntity.status(503).cacheControl(CacheControl.noStore())
                    .header("Retry-After", Integer.toString(error.retrySeconds())).build();
        }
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
        Optional<MediaService.VariantMetadata> find(UUID publicId, MediaVariantKind kind);
    }
}
