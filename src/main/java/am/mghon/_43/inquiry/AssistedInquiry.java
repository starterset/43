package am.mghon._43.inquiry;

import am.mghon._43.catalog.CatalogPricing;
import am.mghon._43.catalog.CatalogService.PublishedTour;
import am.mghon._43.catalog.LevelBEstimateCalculator;
import am.mghon._43.catalog.TourItinerary;
import am.mghon._43.catalog.TourOption;
import am.mghon._43.questionnaire.QuestionnaireDefinition;
import am.mghon._43.questionnaire.QuestionnaireDefinitionRepository;
import am.mghon._43.questionnaire.QuestionnaireItinerary;
import am.mghon._43.questionnaire.QuestionnaireSession;
import am.mghon._43.questionnaire.QuestionnaireSession.DisplayedResult;
import am.mghon._43.questionnaire.QuestionnaireSession.ItineraryOption;
import am.mghon._43.questionnaire.QuestionnaireSession.Shortlist;
import am.mghon._43.recommendation.RecommendationService.Recommendation;
import jakarta.servlet.http.HttpSession;
import org.springframework.stereotype.Service;
import org.springframework.web.util.WebUtils;

import java.time.Clock;
import java.time.Instant;
import java.util.*;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static am.mghon._43.inquiry.InquirySnapshot.*;

@Service
class AssistedInquiry {
    private static final String REVIEWS = AssistedInquiry.class.getName() + ".reviews";

    private final LevelBEstimateCalculator calculator;
    private final QuestionnaireItinerary itinerary;
    private final QuestionnaireDefinitionRepository definitions;
    private final Clock clock;

    AssistedInquiry(LevelBEstimateCalculator calculator, QuestionnaireItinerary itinerary,
                    QuestionnaireDefinitionRepository definitions, Clock clock) {
        this.calculator = calculator;
        this.itinerary = itinerary;
        this.definitions = definitions;
        this.clock = clock;
    }

    private DisplayedResult requireDisplayedResult(HttpSession session) {
        var result = QuestionnaireSession.displayedResult(session);
        if (result == null) {
            throw new InquiryService.Rejected("inquiry.error.shortlist");
        }
        var definition = definitions.findById(QuestionnaireDefinition.SINGLETON_ID)
                .orElseGet(QuestionnaireDefinition::unavailable);
        if (!definition.available()) {
            throw new InquiryService.Rejected("questionnaire.definition.unavailable");
        }
        if (result.shortlist().definitionRevision() != definition.revision()) {
            throw new InquiryService.Rejected("questionnaire.definition.changed");
        }
        return result;
    }

    private static Basis basis(Shortlist shortlist) {
        return shortlist.month() == null ? Basis.DATE : Basis.MONTH;
    }

    private static Profile profile(Shortlist shortlist) {
        var answers = shortlist.answers().stream().map(answer -> new Answer(answer.key(), answer.prompt(),
                answer.selections().stream().map(selection -> new AnswerSelection(selection.key(), selection.label()))
                        .toList())).toList();
        var weights = shortlist.weights().entrySet().stream().map(entry ->
                        new ProfileWeight(entry.getKey().category(), entry.getKey().key(), entry.getValue()))
                .sorted(Comparator.comparing(ProfileWeight::category).thenComparing(ProfileWeight::key)).toList();
        return new Profile(answers, Objects.toString(shortlist.date(), null), null,
                Objects.toString(shortlist.month(), null), weights);
    }

    Context open(HttpSession session, UUID tourPublicId, UUID revision, String selectionRevision) {
        var context = context(session, tourPublicId, revision);
        if (context.tour() != null
                && !context.result().selection(context.tour().templateId()).revision().equals(selectionRevision)) {
            throw new InquiryService.Rejected("inquiry.error.shortlist");
        }
        return context;
    }

    private Context context(HttpSession session, UUID tourPublicId, UUID revision) {
        var result = requireDisplayedResult(session);
        if (!result.shortlist().revision().equals(revision)) {
            throw new InquiryService.Rejected("inquiry.error.shortlist");
        }
        return context(result, tourPublicId);
    }

    private Context context(DisplayedResult result, UUID tourPublicId) {
        var shortlist = result.shortlist();
        if (tourPublicId == null && shortlist.tours().isEmpty()) {
            return new Context(result, null, List.of());
        }
        var tour = shortlist.tours().stream().filter(candidate -> candidate.publicId().equals(tourPublicId))
                .findFirst().orElseThrow(() -> new InquiryService.Rejected("inquiry.error.tour"));
        return new Context(result, tour, shortlist.options().get(tour.templateId()));
    }

    Context context(HttpSession session, SubmissionKeys.Key key, UUID tourPublicId) {
        if (!Objects.equals(key.tourPublicId(), tourPublicId)) {
            throw new InquiryService.Rejected("inquiry.error.tour");
        }
        return context(session, tourPublicId, key.shortlistRevision());
    }

    InquirySnapshot prepare(HttpSession session, Context context, SubmissionKeys.Key key,
                            InquiryForm form, InquirySnapshot fields) {
        var shortlist = context.result().shortlist();
        if (shortlist.date() != null && !shortlist.date().equals(form.startDate())
                || shortlist.month() != null && !shortlist.month().equals(form.preferredMonth())) {
            throw new InquiryService.Rejected("inquiry.error.profileDates");
        }

        var profile = profile(shortlist);
        var ranked = shortlist.tours().stream().map(tour -> new RankedResult(tour.templateId(), tour.language(),
                tour.title(), tour.reasons().stream().map(reason -> new Reason(reason.key().category(),
                reason.key().key(), reason.label())).toList(),
                tour.indicativePrice().map(price -> estimate(price, basis(shortlist)))
                        .orElseGet(() -> estimate(CatalogPricing.RequestQuote.INSTANCE, null)))).toList();
        if (context.tour() == null) {
            if (!form.selectedOptionKeys().isEmpty()) {
                throw new InquiryService.Rejected("inquiry.error.options");
            }
            return new InquirySnapshot(fields.destination(), fields.destinationKey(), fields.destinationPublicId(),
                    fields.partySize(), fields.startDate(), fields.endDate(), fields.preferredMonth(), null, null,
                    profile, ranked, null, null, null, null);
        }

        var tour = context.tour();
        var base = context.baseEstimate();
        if (base == null) {
            base = estimate(CatalogPricing.RequestQuote.INSTANCE, fields.preferredMonth() == null ? Basis.DATE : Basis.MONTH);
        }
        var customization = customize(context, form.selectedOptionKeys(), fields.partySize());
        var snapshot = new InquirySnapshot(fields.destination(), fields.destinationKey(), fields.destinationPublicId(),
                fields.partySize(), fields.startDate(), fields.endDate(), fields.preferredMonth(),
                new PublishedTour(tour.templateId(), tour.publicId(), tour.language(), tour.title()), base,
                profile, ranked, TourItinerary.readableText(customization.itineraryHtml()),
                customization.choices(), customization.estimate(), null);
        requireReview(session, context, key, form, snapshot, customization.itineraryHtml());
        return snapshot;
    }

    Customization customize(Context context, Set<String> selectedKeys, int partySize) {
        var displayedOptions = Stream.concat(context.swapGroups().stream().flatMap(group -> group.options().stream()),
                context.extras().stream());
        var selected = displayedOptions.filter(option -> selectedKeys.contains(option.key())).toList();
        var choices = selected.stream()
                .map(option -> new Choice(option.key(), option.kind(), option.activityKey(), option.label(), option.deltaAmd()))
                .toList();
        var swaps = choices.stream().filter(choice -> choice.kind() == TourOption.Kind.SUBSTITUTION).toList();
        if (choices.size() != selectedKeys.size()
                || swaps.stream().map(Choice::activityKey).distinct().count() != swaps.size()) {
            throw new InquiryService.Rejected("inquiry.error.options");
        }

        var base = context.baseEstimate();
        Long baseAmd = base == null ? null : base.amd();
        LevelBEstimateCalculator.Result calculated;
        try {
            calculated = calculator.calculate(baseAmd, choices.stream().map(Choice::deltaAmd).toList());
        } catch (ArithmeticException overflow) {
            throw new InquiryService.Rejected("inquiry.error.options");
        }
        AdjustedEstimate adjusted = switch (calculated) {
            case LevelBEstimateCalculator.Price price ->
                    new AdjustedEstimate(Kind.PRICE, price.amd(), price.perPersonAmd(partySize));
            case LevelBEstimateCalculator.RequestQuote ignored -> new AdjustedEstimate(Kind.REQUEST_QUOTE, null, null);
        };
        return new Customization(itinerary.renderHtml(context.tour(), selected), choices, adjusted);
    }

    private void requireReview(HttpSession session, Context context, SubmissionKeys.Key key,
                               InquiryForm form, InquirySnapshot snapshot, String itineraryHtml) {
        var selectedKeys = form.selectedOptionKeys();
        synchronized (WebUtils.getSessionMutex(session)) {
            var reviews = (Reviews) session.getAttribute(REVIEWS);
            if (reviews == null) {
                reviews = new Reviews(new HashMap<>());
                session.setAttribute(REVIEWS, reviews);
            }
            Instant now = clock.instant();
            reviews.bySubmission().values().removeIf(review -> !now.isBefore(review.expiresAt()));
            var last = reviews.bySubmission().get(key.submissionUuid());
            if (last != null && last.token().equals(form.itineraryReview())
                    && last.partySize() == snapshot.partySize() && last.optionKeys().equals(selectedKeys)) {
                return;
            }
            String token = UUID.randomUUID().toString();
            reviews.bySubmission().put(key.submissionUuid(), new Review(token, snapshot.partySize(), selectedKeys, key.expiresAt()));
            throw new ReviewRequired(context, snapshot, token, itineraryHtml);
        }
    }

    record Customization(String itineraryHtml, List<Choice> choices, AdjustedEstimate estimate) {
    }

    record Context(DisplayedResult result, Recommendation tour, List<ItineraryOption> options) {
        Estimate baseEstimate() {
            return tour.indicativePrice().map(price -> estimate(price, basis(result.shortlist()))).orElse(null);
        }

        List<ItineraryOption> extras() {
            return options.stream().filter(option -> option.kind() == TourOption.Kind.EXTRA).toList();
        }

        List<SwapGroup> swapGroups() {
            return options.stream().filter(option -> option.kind() == TourOption.Kind.SUBSTITUTION)
                    .collect(Collectors.groupingBy(ItineraryOption::activityKey, LinkedHashMap::new,
                            Collectors.toList())).entrySet().stream()
                    .map(entry -> new SwapGroup(entry.getValue().getFirst().activityLabel(), entry.getValue())).toList();
        }
    }

    record SwapGroup(String activityLabel, List<ItineraryOption> options) {
    }

    private record Reviews(Map<UUID, Review> bySubmission) {
    }

    private record Review(String token, int partySize, Set<String> optionKeys, Instant expiresAt) {
    }

    static final class ReviewRequired extends RuntimeException {
        final Context context;
        final InquirySnapshot snapshot;
        final String token;

        final String itineraryHtml;

        ReviewRequired(Context context, InquirySnapshot snapshot, String token, String itineraryHtml) {
            this.itineraryHtml = itineraryHtml;
            this.context = context;
            this.snapshot = snapshot;
            this.token = token;
        }
    }
}
