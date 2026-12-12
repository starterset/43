package am.mghon._43.questionnaire;

import am.mghon._43.catalog.LegacyRegionQuestionLookup;
import am.mghon._43.catalog.TagCategory;
import am.mghon._43.catalog.TourLanguage;
import org.springframework.stereotype.Component;

import java.util.*;

@Component
class QuestionnaireRegionTagLookup implements LegacyRegionQuestionLookup {
    private final QuestionnaireQuestionRepository questions;

    QuestionnaireRegionTagLookup(QuestionnaireQuestionRepository questions) {
        this.questions = questions;
    }

    @Override
    public Map<String, List<OptionLink>> findOptionsForRegionTags(Set<String> tagCodes) {
        if (tagCodes.isEmpty()) {
            return Map.of();
        }
        var result = new HashMap<String, List<OptionLink>>();
        for (var question : questions.findAllByOrderByDisplayOrderAscIdAsc()) {
            for (var option : question.options()) {
                for (var mapping : option.mappings()) {
                    var key = mapping.tagKey();
                    if (key.category() == TagCategory.REGION && tagCodes.contains(key.key())) {
                        result.computeIfAbsent(key.key(), ignored -> new ArrayList<>())
                                .add(new OptionLink(question.id(), question.key(), option.id(), option.key(),
                                        option.label(TourLanguage.HY), option.label(TourLanguage.EN),
                                        option.label(TourLanguage.RU)));
                    }
                }
            }
        }
        return result;
    }

    @Override
    public List<Long> findOptionIdsTargetingRegion(long regionId) {
        return questions.findOptionIdsTargetingRegion(regionId);
    }

    @Override
    public List<Long> findOptionIdsTargetingCountry(long countryId) {
        return questions.findOptionIdsTargetingCountry(countryId);
    }

    @Override
    public List<Long> findOptionIdsTargetingSubregion(long subregionId) {
        return questions.findOptionIdsTargetingSubregion(subregionId);
    }
}
