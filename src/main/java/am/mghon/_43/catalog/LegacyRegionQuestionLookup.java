package am.mghon._43.catalog;

import java.util.List;
import java.util.Map;
import java.util.Set;

public interface LegacyRegionQuestionLookup {
    Map<String, List<OptionLink>> findOptionsForRegionTags(Set<String> tagCodes);

    List<Long> findOptionIdsTargetingRegion(long regionId);

    List<Long> findOptionIdsTargetingCountry(long countryId);

    List<Long> findOptionIdsTargetingSubregion(long subregionId);

    record OptionLink(long questionId, String questionKey, long optionId, String optionKey,
                      String labelHy, String labelEn, String labelRu) {
        public String label(TourLanguage language) {
            return switch (language) {
                case HY -> labelHy;
                case EN -> labelEn;
                case RU -> labelRu;
            };
        }
    }
}
