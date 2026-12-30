package am.mghon._43.catalog;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static am.mghon._43.catalog.CatalogEditException.Code.*;

@Service
@Transactional
public class TourOptionEditorService {
    private final TourTemplateRepository templates;
    private final TourOptionRepository options;

    private final TourLanguageEditionRepository languageEditions;

    public TourOptionEditorService(TourTemplateRepository templates, TourOptionRepository options,
                                   TourLanguageEditionRepository languageEditions) {
        this.languageEditions = languageEditions;
        this.templates = templates;
        this.options = options;
    }

    private static void validateActivity(TourOption.Values values) {
        if ((values.kind() == TourOption.Kind.SUBSTITUTION) != (values.activityKey() != null)) {
            throw new CatalogEditException(OPTION_ACTIVITY, "activityKey");
        }
    }

    @Transactional(readOnly = true)
    public List<TourOption> list(long templateId) {
        if (!templates.existsById(templateId)) {
            throw new CatalogEditException(NOT_FOUND);
        }
        return options.findAllByTemplateIdOrderById(templateId);
    }

    @Transactional(readOnly = true)
    public List<UnmappedSwap> unmappedSwaps(long templateId, List<TourOption> entries) {
        var swaps = entries.stream().filter(option -> option.values().kind() == TourOption.Kind.SUBSTITUTION).toList();
        if (swaps.isEmpty()) {
            return List.of();
        }
        return languageEditions.findByTemplateIdOrderByLanguage(templateId).stream().flatMap(translation -> {
            var activities = TourItinerary.activities(translation.itinerary());
            return swaps.stream().filter(option -> !activities.containsKey(option.values().activityKey()))
                    .map(option -> new UnmappedSwap(option.optionKey(), option.values().activityKey(), translation.language()));
        }).toList();
    }

    @Transactional(readOnly = true)
    public Optional<TourOption> find(long templateId, UUID optionPublicId) {
        return options.findByTemplateIdAndPublicId(templateId, optionPublicId);
    }

    public long create(long templateId, String optionKey, TourOption.Values values) {
        TourTemplate template = lockTemplate(templateId);
        validateActivity(values);
        if (options.existsByTemplateIdAndOptionKey(templateId, optionKey)) {
            throw new CatalogEditException(DUPLICATE_OPTION_KEY, "optionKey");
        }
        return options.save(new TourOption(template, optionKey, values)).id();
    }

    public void update(long templateId, UUID optionPublicId, TourOption.Values original, TourOption.Values values) {
        TourOption option = lockCurrent(templateId, optionPublicId, original);
        validateActivity(values);
        option.update(values);
    }

    public void remove(long templateId, UUID optionPublicId, TourOption.Values original) {
        options.delete(lockCurrent(templateId, optionPublicId, original));
    }

    private TourOption lockCurrent(long templateId, UUID optionPublicId, TourOption.Values original) {
        lockTemplate(templateId);
        TourOption option = options.findByTemplateIdAndPublicId(templateId, optionPublicId)
                .orElseThrow(() -> new CatalogEditException(NOT_FOUND));
        if (!option.values().equals(original)) {
            throw new CatalogEditException(STALE_EDIT);
        }
        return option;
    }

    private TourTemplate lockTemplate(long templateId) {
        return templates.findForUpdateById(templateId).orElseThrow(() -> new CatalogEditException(NOT_FOUND));
    }

    public record UnmappedSwap(String optionKey, String activityKey, TourLanguage language) {
    }
}
