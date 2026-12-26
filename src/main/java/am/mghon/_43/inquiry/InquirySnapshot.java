package am.mghon._43.inquiry;

import am.mghon._43.catalog.*;
import am.mghon._43.catalog.CatalogService.PublishedTour;
import com.fasterxml.jackson.annotation.JsonInclude;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigInteger;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

@JsonInclude(JsonInclude.Include.NON_NULL)
record InquirySnapshot(String destination, String destinationKey, UUID destinationPublicId, int partySize,
                       String startDate, String endDate, String preferredMonth, PublishedTour tour, Estimate estimate,
                       Profile profile, List<RankedResult> rankedResults, String itinerary, List<Choice> choices,
                       AdjustedEstimate adjustedEstimate, ServiceSelection service) {
    static final int SCHEMA_VERSION = 5;

    enum Kind { PRICE, REQUEST_QUOTE }
    enum Basis { DATE, MONTH }

    @JsonInclude(JsonInclude.Include.NON_NULL)
    record Estimate(Kind kind, Long amd, Long rateId, Basis basis) {}

    InquirySnapshot {
        if (destination == null || destination.isBlank() || !isCanonicalDestinationKey(destinationKey)) {
            throw new IllegalArgumentException("Snapshot requires a destination label and canonical destination key");
        }
        if (service != null && (tour != null || estimate != null || profile != null)) {
            throw new IllegalArgumentException("A service snapshot must represent a direct inquiry");
        }
        if (profile != null) {
            rankedResults = List.copyOf(rankedResults);
            if (tour != null) {
                Objects.requireNonNull(estimate);
                Objects.requireNonNull(itinerary);
                choices = List.copyOf(choices);
                Objects.requireNonNull(adjustedEstimate);
            } else if (!rankedResults.isEmpty() || estimate != null || itinerary != null
                    || choices != null || adjustedEstimate != null) {
                throw new IllegalArgumentException("A zero-match snapshot can only carry the profile and empty results");
            }
        } else if (rankedResults != null || itinerary != null || choices != null || adjustedEstimate != null) {
            throw new IllegalArgumentException("An assisted snapshot requires a profile");
        }
    }

    private static boolean isCanonicalDestinationKey(String key) {
        return CatalogService.DISCUSS_DESTINATION_KEY.equals(key) || CatalogService.parseCountryId(key) != null;
    }

    static InquirySnapshot decode(Integer version, String payload, JsonMapper json) {
        if (!Objects.equals(version, SCHEMA_VERSION)) {
            throw new IllegalStateException("Unsupported Inquiry Snapshot version " + version);
        }
        return json.readValue(payload, InquirySnapshot.class);
    }

    static Estimate estimate(CatalogPricing.Result result, Basis basis) {
        return switch (result) {
            case CatalogPricing.Price price -> new Estimate(Kind.PRICE, price.amd(), price.rateId(), basis);
            case CatalogPricing.RequestQuote ignored -> new Estimate(Kind.REQUEST_QUOTE, null, null, basis);
        };
    }

    InquirySnapshot withService(ServiceSelection service) {
        return new InquirySnapshot(destination, destinationKey, destinationPublicId, partySize, startDate, endDate,
                preferredMonth, null, null, null, null, null, null, null, Objects.requireNonNull(service));
    }

    InquirySnapshot withTour(PublishedTour tour, CatalogPricing.Result result) {
        Estimate estimate = estimate(result, preferredMonth == null ? Basis.DATE : Basis.MONTH);
        return new InquirySnapshot(destination, destinationKey, destinationPublicId, partySize, startDate, endDate,
                preferredMonth, tour, estimate, null, null, null, null, null, null);
    }

    Set<String> selectedOptionKeys() {
        // Within the submitted template a stable key identifies one swap or extra.
        return choices == null ? Set.of() : choices.stream().map(Choice::key).collect(Collectors.toUnmodifiableSet());
    }

    record ServiceSelection(long serviceId, UUID publicId, TourLanguage language, String title) {
        ServiceSelection {
            if (serviceId <= 0 || publicId == null || language == null || title == null || title.isBlank()) {
                throw new IllegalArgumentException("A service snapshot requires an ID, public ID, language and title");
            }
        }
    }

    @JsonInclude(JsonInclude.Include.NON_NULL)
    record Profile(List<Answer> answers, String startDate, String endDate, String preferredMonth,
                   List<ProfileWeight> weights) {
        Profile {
            answers = List.copyOf(answers);
            weights = List.copyOf(weights);
        }
    }

    record Answer(String questionKey, String prompt, List<AnswerSelection> selections) {
        Answer {
            selections = List.copyOf(selections);
        }
    }

    record AnswerSelection(String key, String label) {
    }

    record ProfileWeight(TagCategory category, String key, BigInteger weight) {
    }

    @JsonInclude(JsonInclude.Include.NON_NULL)
    record RankedResult(long templateId, TourLanguage language, String title, List<Reason> reasons,
                        Estimate estimate) {
        RankedResult {
            reasons = List.copyOf(reasons);
        }
    }

    record Reason(TagCategory category, String key, String text) {
    }

    SubmissionFields submittedFields() {
        String reference = CatalogService.DISCUSS_DESTINATION_KEY.equals(destinationKey)
                ? destinationKey : Objects.toString(destinationPublicId, null);
        return new SubmissionFields(reference, partySize, startDate, endDate, preferredMonth);
    }

    @JsonInclude(JsonInclude.Include.NON_NULL)
    record Choice(String key, TourOption.Kind kind, String activityKey, String label, long deltaAmd) {
    }

    @JsonInclude(JsonInclude.Include.NON_NULL)
    record AdjustedEstimate(Kind kind, Long partyTotalAmd, Long perPersonAmd) {
        AdjustedEstimate {
            boolean valid = switch (kind) {
                case PRICE -> partyTotalAmd != null && perPersonAmd != null;
                case REQUEST_QUOTE -> partyTotalAmd == null && perPersonAmd == null;
            };
            if (!valid) {
                throw new IllegalArgumentException("Adjusted estimate amounts must match its kind");
            }
        }
    }

    record SubmissionFields(String destinationReference, int partySize, String startDate, String endDate,
                            String preferredMonth) {
        static SubmissionFields from(InquiryForm form, int partySize) {
            String destinationReference = form.destination().strip();
            if (form.preferredMonth() != null && form.startDate() == null && form.endDate() == null) {
                return new SubmissionFields(destinationReference, partySize, null, null, form.preferredMonth().toString());
            }
            if (form.preferredMonth() == null && form.startDate() != null && form.endDate() != null
                    && !form.endDate().isBefore(form.startDate())) {
                return new SubmissionFields(destinationReference, partySize, form.startDate().toString(),
                        form.endDate().toString(), null);
            }
            throw new InquiryService.Rejected("inquiry.error.dates");
        }

        InquirySnapshot snapshot(CatalogService.DestinationResolution.Resolved destination) {
            return new InquirySnapshot(destination.label(), destination.key(), destination.publicId(), partySize,
                    startDate, endDate, preferredMonth, null, null, null, null, null, null, null, null);
        }
    }
}
