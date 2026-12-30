package am.mghon._43.media;

import am.mghon._43.catalog.TourLanguageEditionRepository;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class CoverResolverTests {
    private final TourLanguageEditionRepository translations = mock(TourLanguageEditionRepository.class);
    private final MediaVariantRepository variants = mock(MediaVariantRepository.class);
    private final CoverResolver resolver = new CoverResolver(translations, variants);

    private static CoverResolver.VariantCandidate variant(long ownerId, long imageId, MediaVariantKind kind,
                                                          int width, int height, int byteCount, int quality) {
        UUID publicId = UUID.fromString("00000000-0000-4000-8000-%012d".formatted(imageId));
        return new CoverResolver.VariantCandidate(ownerId, imageId, publicId, kind, imageId + 1000,
                "digest-" + imageId, width, height, byteCount, quality, Instant.EPOCH);
    }

    private static String url(CoverResolver.VariantCandidate variant) {
        return MediaUrls.PUBLIC_ROOT + "/" + variant.publicId() + "/" + variant.kind().path()
                + "/" + variant.digest() + ".jpg";
    }

    @Test
    void shouldPreferExplicitDetailAndSelectLowestCountryWithDetail() {
        var tourIds = List.of(1L, 2L, 3L);
        var explicit = variant(1, 101, MediaVariantKind.DETAIL, 896, 504, 120_000, 70);
        var fallback = variant(20, 202, MediaVariantKind.DETAIL, 1280, 720, 80_000, 85);
        var later = variant(30, 303, MediaVariantKind.DETAIL, 1280, 720, 80_000, 85);
        var kinds = List.of(MediaVariantKind.DETAIL);
        when(variants.findTourCoverVariants(tourIds, MediaImage.Role.COVER, kinds)).thenReturn(List.of(explicit));
        when(translations.findTourCoverCandidates(tourIds)).thenReturn(List.of(
                new TourLanguageEditionRepository.CountryCoverCandidate(1, 20),
                new TourLanguageEditionRepository.CountryCoverCandidate(2, 10),
                new TourLanguageEditionRepository.CountryCoverCandidate(2, 20),
                new TourLanguageEditionRepository.CountryCoverCandidate(2, 30),
                new TourLanguageEditionRepository.CountryCoverCandidate(3, 10)));
        when(variants.findCountryCoverVariants(List.of(20L, 10L, 30L), MediaImage.Role.COVER, kinds))
                .thenReturn(List.of(later, fallback));

        var covers = resolver.resolve(tourIds);

        assertThat(covers.get(1L)).isEqualTo(new CoverResolver.ResolvedCover(url(explicit), 896, 504));
        assertThat(covers.get(2L).src()).isEqualTo(url(fallback));
        assertThat(covers).doesNotContainKey(3L);
    }
}
