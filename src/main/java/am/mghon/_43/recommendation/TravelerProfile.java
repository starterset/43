package am.mghon._43.recommendation;

import am.mghon._43.catalog.TagCategory;

import java.math.BigDecimal;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * The current selections used for scoring and the independently requested destination target.
 */
public record TravelerProfile(List<AnswerMapping> selectedMappings, Optional<GeographicTarget> requestedTarget) {

    public TravelerProfile {
        selectedMappings = List.copyOf(selectedMappings);
        Objects.requireNonNull(requestedTarget);
    }

    public sealed interface GeographicTarget permits RegionTarget, CountryTarget, SubregionTarget {
    }

    public record RegionTarget(long regionId) implements GeographicTarget {
    }

    public record CountryTarget(long countryId) implements GeographicTarget {
    }

    public record SubregionTarget(long subregionId) implements GeographicTarget {
    }

    public record TagKey(TagCategory category, String key) {

        public TagKey {
            Objects.requireNonNull(category);
            Objects.requireNonNull(key);
        }
    }

    public record AnswerMapping(TagKey tagKey, BigDecimal weight) {

        public AnswerMapping {
            Objects.requireNonNull(tagKey);
            weight = Objects.requireNonNullElse(weight, BigDecimal.ZERO);
            if (weight.signum() < 0) {
                throw new IllegalArgumentException("Answer mapping weights must be nonnegative");
            }
        }
    }
}
