package am.mghon._43.recommendation;

import am.mghon._43.catalog.TagCategory;

import java.math.BigDecimal;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * The current selections used for scoring and the independently requested region.
 */
public record TravelerProfile(List<AnswerMapping> selectedMappings, Optional<String> requestedRegionKey) {

    public TravelerProfile {
        selectedMappings = List.copyOf(selectedMappings);
        Objects.requireNonNull(requestedRegionKey);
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
