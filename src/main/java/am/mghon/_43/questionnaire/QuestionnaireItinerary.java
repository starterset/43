package am.mghon._43.questionnaire;

import am.mghon._43.catalog.CatalogPricing;
import am.mghon._43.catalog.LevelBEstimateCalculator;
import am.mghon._43.catalog.TourItinerary;
import am.mghon._43.catalog.TourOption;
import am.mghon._43.foundation.RichText;
import am.mghon._43.media.ImageMarkers;
import am.mghon._43.questionnaire.QuestionnaireSession.ItineraryOption;
import am.mghon._43.questionnaire.QuestionnaireSession.ItinerarySelection;
import am.mghon._43.questionnaire.QuestionnaireSession.Shortlist;
import am.mghon._43.recommendation.RecommendationService.Recommendation;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import org.jsoup.nodes.Entities;
import org.springframework.context.MessageSource;
import org.springframework.stereotype.Service;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.stream.Collectors;

@Service
public class QuestionnaireItinerary {
    private final LevelBEstimateCalculator calculator;
    private final MessageSource messages;

    QuestionnaireItinerary(LevelBEstimateCalculator calculator, MessageSource messages) {
        this.messages = messages;
        this.calculator = calculator;
    }

    private static boolean isSwap(ItineraryOption option) {
        return option.kind() == TourOption.Kind.SUBSTITUTION;
    }

    boolean update(QuestionnaireSession state, Shortlist shortlist, SelectionForm form, int partySize) {
        var options = shortlist.options().get(form.templateId());
        if (options == null) {
            return false;
        }
        var selection = new ItinerarySelection(partySize, form.optionKeys());
        var tour = shortlist.tours().stream().filter(candidate -> candidate.templateId() == form.templateId())
                .findFirst().orElseThrow();
        try {
            if (preview(tour, options, selection) == null) {
                return false;
            }
        } catch (ArithmeticException overflow) {
            return false;
        }
        state.selections.put(form.templateId(), selection);
        return true;
    }

    Preview preview(QuestionnaireSession state, Shortlist shortlist, Recommendation tour) {
        var options = shortlist.options().get(tour.templateId());
        var selection = state.selections.getOrDefault(tour.templateId(), ItinerarySelection.DEFAULT);
        try {
            var preview = preview(tour, options, selection);
            if (preview != null) {
                return preview;
            }
        } catch (ArithmeticException overflow) {
            // A rebuilt shortlist may have different pricing.
        }
        var reset = new ItinerarySelection(selection.partySize(), List.of());
        state.selections.put(tour.templateId(), reset);
        return preview(tour, options, reset);
    }

    private Preview preview(Recommendation tour, List<ItineraryOption> options, ItinerarySelection selection) {
        var selected = options.stream().filter(option -> selection.optionKeys().contains(option.key())).toList();
        var swaps = selected.stream().filter(QuestionnaireItinerary::isSwap).toList();
        if (selected.size() != selection.optionKeys().size()
                || swaps.stream().map(ItineraryOption::activityKey).distinct().count() != swaps.size()) {
            return null;
        }

        Long base = tour.indicativePrice().orElse(null) instanceof CatalogPricing.Price price ? price.amd() : null;
        var estimate = calculator.calculate(base, selected.stream().map(ItineraryOption::deltaAmd).toList());
        var price = estimate instanceof LevelBEstimateCalculator.Price amount ? amount : null;
        var groups = options.stream().filter(QuestionnaireItinerary::isSwap)
                .collect(Collectors.groupingBy(ItineraryOption::activityKey, LinkedHashMap::new, Collectors.toList()));
        var extras = options.stream().filter(option -> !isSwap(option)).toList();
        return new Preview(selection, groups, extras, renderHtml(tour, selected), price == null ? null : price.amd(),
                price == null ? null : price.perPersonAmd(selection.partySize()));
    }

    public String renderHtml(Recommendation tour, List<ItineraryOption> selected) {
        var swaps = selected.stream().filter(QuestionnaireItinerary::isSwap)
                .collect(Collectors.toMap(ItineraryOption::activityKey, ItineraryOption::label));
        var text = new StringBuilder(TourItinerary.renderHtml(tour.itinerary(), swaps));
        var locale = Locale.forLanguageTag(tour.language().name());
        for (var option : selected) {
            if (!isSwap(option)) {
                String extra = messages.getMessage("inquiry.itinerary.extra", new Object[]{option.label()}, locale);
                text.append("<p>").append(Entities.escape(extra)).append("</p>");
            }
        }
        return ImageMarkers.removeMarkers(RichText.sanitizeForRender(text.toString()));
    }

    record SelectionForm(@NotNull UUID revision, @NotNull @Positive Long templateId,
                         @NotBlank(message = "{inquiry.error.partySize}") String partySize,
                         List<String> optionKeys) {
        SelectionForm {
            optionKeys = optionKeys == null ? List.of()
                    : optionKeys.stream().filter(key -> key != null && !key.isEmpty()).toList();
        }
    }

    record Preview(ItinerarySelection selection, LinkedHashMap<String, List<ItineraryOption>> swapGroups,
                   List<ItineraryOption> extras, String itinerary, Long total, Long perPerson) {
    }
}
