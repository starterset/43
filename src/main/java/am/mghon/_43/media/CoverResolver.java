package am.mghon._43.media;

import am.mghon._43.catalog.TourLanguageEditionRepository;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
public class CoverResolver {
    private static final List<MediaVariantKind> DETAIL_ONLY = List.of(MediaVariantKind.DETAIL);

    private final TourLanguageEditionRepository languageEditions;
    private final MediaVariantRepository variants;

    public CoverResolver(TourLanguageEditionRepository languageEditions, MediaVariantRepository variants) {
        this.languageEditions = languageEditions;
        this.variants = variants;
    }

    private static Map<Long, VariantCandidate> byOwner(List<VariantCandidate> candidates) {
        return candidates.stream().collect(Collectors.toMap(VariantCandidate::ownerId, Function.identity()));
    }

    public Map<Long, ResolvedCover> resolve(List<Long> tourIds) {
        var ids = tourIds.stream().distinct().toList();
        if (ids.isEmpty()) {
            return Map.of();
        }

        var explicit = byOwner(variants.findTourCoverVariants(ids, MediaImage.Role.COVER, DETAIL_ONLY));
        var countries = languageEditions.findTourCoverCandidates(ids);
        var countryIds = countries.stream()
                .map(TourLanguageEditionRepository.CountryCoverCandidate::countryId).distinct().toList();
        var countryVariants = countryIds.isEmpty() ? Map.<Long, VariantCandidate>of()
                : byOwner(variants.findCountryCoverVariants(countryIds, MediaImage.Role.COVER, DETAIL_ONLY));

        var resolved = new LinkedHashMap<Long, ResolvedCover>();
        explicit.forEach((tourId, candidate) -> resolved.put(tourId, candidate.cover()));
        for (var country : countries) {
            var candidate = countryVariants.get(country.countryId());
            if (candidate != null) {
                resolved.putIfAbsent(country.tourId(), candidate.cover());
            }
        }
        return Map.copyOf(resolved);
    }

    public record ResolvedCover(String src, int width, int height) {
    }

    public record VariantCandidate(long ownerId, long imageId, UUID publicId, MediaVariantKind kind, long payloadId,
                                   String digest, int width, int height, int byteCount, int quality,
                                   Instant modifiedAt) {
        ResolvedCover cover() {
            return new ResolvedCover(metadata().publicUrl(), width, height);
        }

        MediaService.VariantMetadata metadata() {
            return new MediaService.VariantMetadata(imageId, publicId, kind, payloadId, digest, width, height,
                    byteCount, quality, modifiedAt);
        }
    }
}
