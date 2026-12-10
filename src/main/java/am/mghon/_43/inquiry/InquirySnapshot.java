package am.mghon._43.inquiry;

import am.mghon._43.catalog.*;
import am.mghon._43.catalog.CatalogService.PublishedTour;
import com.fasterxml.jackson.annotation.JsonInclude;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigInteger;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

@JsonInclude(JsonInclude.Include.NON_NULL)
record InquirySnapshot(String destination, String destinationKey, int partySize, String startDate, String endDate,
                       String preferredMonth, PublishedTour tour, Estimate estimate, Profile profile,
                       List<RankedResult> rankedResults, String itinerary, List<Choice> choices,
                       AdjustedEstimate adjustedEstimate, ServiceSelection service) {
    enum Kind { PRICE, REQUEST_QUOTE }
    enum Basis { DATE, MONTH }

    @JsonInclude(JsonInclude.Include.NON_NULL)
    record Estimate(Kind kind, Long amd, Long rateId, Basis basis) {}

    InquirySnapshot {
        if (destinationKey != null && !isCanonicalDestinationKey(destinationKey)) {
            throw new IllegalArgumentException("Snapshot destination key must be discuss or country/<id>");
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

    InquirySnapshot(String destination, int partySize, String startDate, String endDate, String preferredMonth,
                    PublishedTour tour, Estimate estimate, Profile profile, List<RankedResult> rankedResults,
                    String itinerary, List<Choice> choices, AdjustedEstimate adjustedEstimate) {
        this(destination, null, partySize, startDate, endDate, preferredMonth, tour, estimate, profile, rankedResults,
                itinerary, choices, adjustedEstimate, null);
    }

    static boolean isCanonicalDestinationKey(String key) {
        return CatalogService.DISCUSS_DESTINATION_KEY.equals(key) || CatalogService.parseCountryId(key) != null;
    }

    static InquirySnapshot decode(Integer version, String payload, JsonMapper json) {
        return switch (version) {
            case 1 -> json.readValue(payload, V1.class).snapshot();
            case 2 -> json.readValue(payload, V2.class).snapshot();
            case 3 -> json.readValue(payload, V3.class).snapshot();
            case 4 -> json.readValue(payload, V4.class).snapshot();
            case 5 -> json.readValue(payload, V5.class).snapshot();
            case null, default -> throw new IllegalStateException("Unsupported Inquiry Snapshot version " + version);
        };
    }

    InquirySnapshot(String destination, int partySize, String startDate, String endDate, String preferredMonth) {
        this(destination, partySize, startDate, endDate, preferredMonth, null, null, null, null, null, null, null);
    }

    static Estimate estimate(CatalogPricing.Result result, Basis basis) {
        return switch (result) {
            case CatalogPricing.Price price -> new Estimate(Kind.PRICE, price.amd(), price.rateId(), basis);
            case CatalogPricing.RequestQuote ignored -> new Estimate(Kind.REQUEST_QUOTE, null, null, basis);
        };
    }

    InquirySnapshot withDestination(String resolvedDestination, String resolvedKey) {
        return new InquirySnapshot(resolvedDestination, resolvedKey, partySize, startDate, endDate, preferredMonth,
                tour, estimate, profile, rankedResults, itinerary, choices, adjustedEstimate, service);
    }

    InquirySnapshot withService(ServiceSelection service) {
        return new InquirySnapshot(destination, destinationKey, partySize, startDate, endDate, preferredMonth,
                null, null, null, null, null, null, null, Objects.requireNonNull(service));
    }

    InquirySnapshot withTour(PublishedTour tour, CatalogPricing.Result result) {
        Estimate estimate = estimate(result, preferredMonth == null ? Basis.DATE : Basis.MONTH);
        return new InquirySnapshot(destination, destinationKey, partySize, startDate, endDate, preferredMonth, tour,
                estimate, null, null, null, null, null, null);
    }

    int schemaVersion() {
        if (destinationKey != null) {
            return 5;
        }
        if (profile != null) {
            return 3;
        }
        if (service != null) {
            return 4;
        }
        return tour == null ? 1 : 2;
    }

    Set<String> selectedOptionKeys() {
        // Within the submitted template a stable key identifies one swap or extra.
        return choices == null ? Set.of() : choices.stream().map(Choice::key).collect(Collectors.toUnmodifiableSet());
    }

    boolean matchesSubmittedFields(int storedSchemaVersion, InquirySnapshot incoming) {
        String expectedDestination = storedSchemaVersion >= 5
                ? destinationKey
                : (destination == null ? null : destination.strip());
        String actualDestination = incoming.destination() == null ? null : incoming.destination().strip();
        return Objects.equals(expectedDestination, actualDestination)
                && partySize == incoming.partySize()
                && Objects.equals(startDate, incoming.startDate())
                && Objects.equals(endDate, incoming.endDate())
                && Objects.equals(preferredMonth, incoming.preferredMonth());
    }

    record ServiceSelection(long serviceId, TourLanguage language, String title) {
        ServiceSelection {
            if (serviceId <= 0 || language == null || title == null || title.isBlank()) {
                throw new IllegalArgumentException("A service snapshot requires an ID, language and title");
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

    InquirySnapshot submittedFields() {
        return new InquirySnapshot(destination, partySize, startDate, endDate, preferredMonth);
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

    private record V1(String destination, int partySize, String startDate, String endDate, String preferredMonth) {
        InquirySnapshot snapshot() {
            return new InquirySnapshot(destination, partySize, startDate, endDate, preferredMonth);
        }
    }

    private record V2(String destination, int partySize, String startDate, String endDate, String preferredMonth,
                      PublishedTour tour, Estimate estimate) {
        InquirySnapshot snapshot() {
            return new InquirySnapshot(destination, partySize, startDate, endDate, preferredMonth, tour, estimate,
                    null, null, null, null, null);
        }
    }

    private record V3(String destination, int partySize, String startDate, String endDate, String preferredMonth,
                      PublishedTour tour, Estimate estimate, Profile profile, List<RankedResult> rankedResults,
                      String itinerary, List<Choice> choices, AdjustedEstimate adjustedEstimate) {
        InquirySnapshot snapshot() {
            if (profile == null) {
                throw new IllegalStateException("Inquiry Snapshot version 3 requires a profile");
            }
            return new InquirySnapshot(destination, partySize, startDate, endDate, preferredMonth, tour, estimate,
                    profile, rankedResults, itinerary, choices, adjustedEstimate);
        }
    }

    private record V4(String destination, int partySize, String startDate, String endDate, String preferredMonth,
                      ServiceSelection service) {
        InquirySnapshot snapshot() {
            if (service == null) {
                throw new IllegalStateException("Inquiry Snapshot version 4 requires a service");
            }
            return new InquirySnapshot(destination, partySize, startDate, endDate, preferredMonth).withService(service);
        }
    }

    private record V5(String destination, String destinationKey, int partySize, String startDate, String endDate,
                      String preferredMonth, PublishedTour tour, Estimate estimate, Profile profile,
                      List<RankedResult> rankedResults, String itinerary, List<Choice> choices,
                      AdjustedEstimate adjustedEstimate, ServiceSelection service) {
        InquirySnapshot snapshot() {
            if (destination == null || destination.isBlank() || !isCanonicalDestinationKey(destinationKey)) {
                throw new IllegalStateException("Inquiry Snapshot version 5 requires a destination and canonical destination key");
            }
            try {
                return new InquirySnapshot(destination, destinationKey, partySize, startDate, endDate, preferredMonth,
                        tour, estimate, profile, rankedResults, itinerary, choices, adjustedEstimate, service);
            } catch (IllegalArgumentException invalid) {
                throw new IllegalStateException("Invalid Inquiry Snapshot version 5 payload", invalid);
            }
        }
    }

    static InquirySnapshot from(InquiryForm form, int partySize) {
        if (form.preferredMonth() != null && form.startDate() == null && form.endDate() == null) {
            return new InquirySnapshot(form.destination().strip(), partySize, null, null,
                    form.preferredMonth().toString());
        }
        if (form.preferredMonth() == null && form.startDate() != null && form.endDate() != null
                && !form.endDate().isBefore(form.startDate())) {
            return new InquirySnapshot(form.destination().strip(), partySize, form.startDate().toString(),
                    form.endDate().toString(), null);
        }
        throw new InquiryService.Rejected("inquiry.error.dates");
    }
}
