package am.mghon._43.recommendation;

import am.mghon._43.catalog.TagCategory;
import am.mghon._43.catalog.TourPace;
import am.mghon._43.recommendation.TravelerProfile.TagKey;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.util.*;
import java.util.stream.Stream;

public final class LevelAScoringEngine {
    private static final int SHORTLIST_LIMIT = 3;
    private static final Comparator<TagKey> REASON_ORDER = Comparator.comparing(TagKey::category)
            .thenComparing(TagKey::key);
    private static final Comparator<RankedResult> RANK_ORDER =
            Comparator.<RankedResult, BigInteger>comparing(result -> result.score().numerator())
                    .reversed()
                    .thenComparingLong(RankedResult::templateId);

    static Map<TagKey, BigInteger> fixedPointWeights(TravelerProfile profile,
                                                             Map<TagKey, BigDecimal> scoringWeights) {
        Map<TagKey, BigDecimal> mappingSums = new HashMap<>();
        for (var mapping : profile.selectedMappings()) {
            if (mapping.tagKey().category() != TagCategory.REGION) {
                mappingSums.merge(mapping.tagKey(), mapping.weight(), BigDecimal::add);
            }
        }

        Map<TagKey, BigDecimal> products = new HashMap<>();
        int scale = 0;
        for (var mapping : mappingSums.entrySet()) {
            var weight = scoringWeights.getOrDefault(mapping.getKey(), BigDecimal.ZERO);
            if (weight.signum() < 0) {
                throw new IllegalArgumentException("Scoring weights must be nonnegative");
            }
            var product = mapping.getValue().multiply(weight).stripTrailingZeros();
            if (product.signum() > 0) {
                products.put(mapping.getKey(), product);
                scale = Math.max(scale, product.scale());
            }
        }

        // Align exact decimal products to one scale so all score arithmetic uses integer units.
        Map<TagKey, BigInteger> profileWeights = new HashMap<>();
        for (var product : products.entrySet()) {
            profileWeights.put(product.getKey(), product.getValue().setScale(scale).unscaledValue());
        }
        return profileWeights;
    }

    private static RankedResult score(Candidate candidate, Map<TagKey, BigInteger> profileWeights,
                                      BigInteger denominator) {
        var nonPaceTags = candidate.tagKeys().stream()
                .filter(key -> key.category() != TagCategory.PACE && key.category() != TagCategory.REGION);
        var pace = new TagKey(TagCategory.PACE, candidate.pace().tagCode());
        var reasons = Stream.concat(nonPaceTags, Stream.of(pace))
                .filter(profileWeights::containsKey)
                .sorted(REASON_ORDER)
                .toList();
        var numerator = reasons.stream().map(profileWeights::get).reduce(BigInteger.ZERO, BigInteger::add);
        return new RankedResult(candidate.templateId(), new Score(numerator, denominator), reasons);
    }

    /**
     * Ranks candidates already filtered for publication in the requested language.
     */
    public List<RankedResult> rank(TravelerProfile profile, Collection<Candidate> candidates,
                                   Map<TagKey, BigDecimal> scoringWeights) {
        return rankWithProfileWeights(profile, candidates, fixedPointWeights(profile, scoringWeights));
    }

    List<RankedResult> rankWithProfileWeights(TravelerProfile profile, Collection<Candidate> candidates,
                                              Map<TagKey, BigInteger> profileWeights) {
        if (profileWeights.isEmpty()) {
            return List.of();
        }

        var denominator = profileWeights.values().stream().reduce(BigInteger.ZERO, BigInteger::add);
        var target = profile.requestedTarget().orElse(null);
        return candidates.stream()
                .filter(candidate -> candidate.matches(target))
                .map(candidate -> score(candidate, profileWeights, denominator))
                .filter(result -> result.score().numerator().signum() > 0)
                .sorted(RANK_ORDER)
                .limit(SHORTLIST_LIMIT)
                .toList();
    }

    public record Candidate(long templateId, Set<TagKey> tagKeys, TourPace pace,
                            Set<Long> regionIds, Set<Long> countryIds, Set<Long> subregionIds) {

        public Candidate {
            tagKeys = Set.copyOf(tagKeys);
            Objects.requireNonNull(pace);
            regionIds = Set.copyOf(regionIds);
            countryIds = Set.copyOf(countryIds);
            subregionIds = Set.copyOf(subregionIds);
        }

        public Candidate(long templateId, Set<TagKey> tagKeys, TourPace pace) {
            this(templateId, tagKeys, pace, Set.of(), Set.of(), Set.of());
        }

        boolean matches(TravelerProfile.GeographicTarget target) {
            return switch (target) {
                case null -> true;
                case TravelerProfile.RegionTarget(long regionId) -> regionIds.contains(regionId);
                case TravelerProfile.CountryTarget(long countryId) -> countryIds.contains(countryId);
                case TravelerProfile.SubregionTarget(long subregionId) -> subregionIds.contains(subregionId);
            };
        }
    }

    /**
     * Exact fraction with the same denominator for every result in a shortlist.
     */
    public record Score(BigInteger numerator, BigInteger denominator) {
    }

    public record RankedResult(long templateId, Score score, List<TagKey> contributingKeys) {

        public RankedResult {
            contributingKeys = List.copyOf(contributingKeys);
        }
    }
}
