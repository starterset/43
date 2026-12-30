package am.mghon._43.catalog;

import am.mghon._43.foundation.RichText;
import am.mghon._43.media.CoverResolver;
import org.jsoup.Jsoup;
import org.springframework.context.MessageSource;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.text.Collator;
import java.time.Month;
import java.util.*;

@Service
@Transactional(readOnly = true)
public class CatalogService {
    private final TourLanguageEditionRepository languageEditions;
    private final TourTemplateRepository templates;
    private final MessageSource messages;
    private final RegionRepository regions;
    private final CountryRepository countries;
    private final CoverResolver covers;

    public CatalogService(TourLanguageEditionRepository languageEditions, TourTemplateRepository templates, MessageSource messages,
                          RegionRepository regions, CountryRepository countries, CoverResolver covers) {
        this.messages = messages;
        this.languageEditions = languageEditions;
        this.templates = templates;
        this.regions = regions;
        this.countries = countries;
        this.covers = covers;
    }

    private static List<DestinationTile> tiles(List<RegionRepository.Tile> tiles, TourLanguage language) {
        return tiles.stream().map(tile -> new DestinationTile(tile.getPublicId(), tile.getNames().in(language),
                tile.getWidth(), tile.getHeight())).toList();
    }

    private static PublishedTour publishedTour(TourLanguageEdition tour) {
        return new PublishedTour(tour.template().id(), tour.template().publicId(), tour.language(), tour.title());
    }

    List<TourCard> list(Locale locale) {
        return tourCards(languageEditions.findByLanguageAndStatusAndTemplateCountriesIsNotEmptyOrderByTitleAscTemplateIdAsc(
                TourLanguage.fromLocale(locale), LanguageEditionStatus.PUBLISHED));
    }

    public Map<Long, CoverResolver.ResolvedCover> resolveCovers(List<Long> tourIds) {
        return covers.resolve(tourIds);
    }

    private static PublicTour publicTour(TourLanguageEdition tour) {
        return new PublicTour(tour.template().id(), tour.template().publicId(), tour.language(), tour.title());
    }

    public record HomeTours(List<InterestFilter> filters, String selectedCode, int total,
                            List<HomeTourCard> cards, boolean showReset) {
    }

    public record InterestFilter(String code, String label) {
    }

    private static UUID destinationPublicId(String reference) {
        try {
            return UUID.fromString(reference);
        } catch (IllegalArgumentException invalidReference) {
            return null;
        }
    }

    List<DestinationTile> regions(Locale locale) {
        var language = TourLanguage.fromLocale(locale);
        return tiles(regions.findPublishedTiles(language, LanguageEditionStatus.PUBLISHED), language);
    }

    private static boolean numericReference(String reference) {
        return reference.matches("[0-9]+");
    }

    private List<TourCard> tourCards(List<TourLanguageEdition> tours) {
        var coversByTour = covers.resolve(tours.stream().map(tour -> tour.template().id()).toList());
        return tours.stream().map(tour -> new TourCard(tour.template().publicId(), tour.title(),
                RichText.sanitizeForRender(tour.summary()), coversByTour.get(tour.template().id()))).toList();
    }

    public HomeTours homeTours(Locale locale, String requestedCode) {
        var language = TourLanguage.fromLocale(locale);
        var eligible = languageEditions
                .findHomeToursByLanguageAndStatusAndTemplateFeaturedTrueAndTemplateCountriesIsNotEmptyOrderByTitleAscTemplateIdAsc(
                        language, LanguageEditionStatus.PUBLISHED);
        var filters = eligible.stream()
                .flatMap(tour -> tour.template().tags().stream())
                .filter(tag -> tag.category() == TagCategory.INTEREST)
                .map(tag -> new InterestFilter(tag.code(), tag.label(language)))
                .distinct()
                .sorted(Comparator.comparing(InterestFilter::label, Collator.getInstance(locale))
                        .thenComparing(InterestFilter::code))
                .toList();
        String selectedCode = requestedCode == null || requestedCode.isBlank() ? null : requestedCode;
        var preview = eligible.stream()
                .filter(tour -> selectedCode == null || tour.template().tags().stream()
                        .anyMatch(tag -> tag.category() == TagCategory.INTEREST && tag.code().equals(selectedCode)))
                .limit(6)
                .toList();
        var coversByTour = covers.resolve(preview.stream().map(tour -> tour.template().id()).toList());
        var cards = preview.stream().map(tour -> {
            long id = tour.template().id();
            String summary = Jsoup.parseBodyFragment(RichText.sanitizeForRender(tour.summary())).body().text();
            return new HomeTourCard(tour.template().publicId(), tour.title(), summary, coversByTour.get(id));
        }).toList();
        return new HomeTours(filters, selectedCode, eligible.size(), cards,
                requestedCode != null && (selectedCode == null || cards.isEmpty()));
    }

    public Optional<TourDetail> detail(long id, Locale locale) {
        return publishedLanguageEdition(id, locale).map(tour -> tourDetail(tour, locale));
    }

    public List<String> publishedInlineFields(long tourId) {
        return languageEditions.findByTemplateIdOrderByLanguage(tourId).stream()
                .filter(translation -> translation.status() == LanguageEditionStatus.PUBLISHED
                        && !translation.template().countries().isEmpty())
                .flatMap(translation -> java.util.stream.Stream.of(
                        translation.signatureExperience(), translation.itinerary()))
                .toList();
    }

    Optional<CountryPage> country(String regionReference, String countryReference, Locale locale) {
        var language = TourLanguage.fromLocale(locale);
        return countryInRegion(regionReference, countryReference).flatMap(country -> {
            var tours = languageEditions.findByTemplateCountriesIdAndLanguageAndStatusOrderByTitleAscTemplateIdAsc(
                    country.id(), language, LanguageEditionStatus.PUBLISHED);
            if (tours.isEmpty()) {
                return Optional.empty();
            }
            return Optional.of(new CountryPage(country.region().publicId(), country.publicId(),
                    country.region().names().in(language), country.names().in(language), tourCards(tours)));
        });
    }

    Optional<RegionPage> region(String reference, Locale locale) {
        var language = TourLanguage.fromLocale(locale);
        return findRegion(reference).flatMap(region -> {
            var countries = tiles(this.countries.findPublishedTiles(region.id(), language, LanguageEditionStatus.PUBLISHED),
                    language);
            if (countries.isEmpty()) {
                return Optional.empty();
            }
            return Optional.of(new RegionPage(region.publicId(), region.names().in(language), countries));
        });
    }

    Optional<DestinationCover> regionCover(String reference) {
        return findRegion(reference).map(Region::cover);
    }

    Optional<DestinationCover> countryCover(String regionReference, String countryReference) {
        return countryInRegion(regionReference, countryReference).map(Country::cover);
    }

    private Optional<Region> findRegion(String reference) {
        if (numericReference(reference)) {
            return Optional.empty();
        }
        UUID publicId = destinationPublicId(reference);
        if (publicId != null) {
            var byPublicId = regions.findByPublicId(publicId);
            if (byPublicId.isPresent()) {
                return byPublicId;
            }
        }
        return regions.findByRegionKey(reference);
    }

    private Optional<Country> countryInRegion(String regionReference, String countryReference) {
        return findRegion(regionReference).flatMap(region -> countryInRegion(region, countryReference));
    }

    private Optional<Country> countryInRegion(Region region, String reference) {
        if (numericReference(reference)) {
            return Optional.empty();
        }
        UUID publicId = destinationPublicId(reference);
        if (publicId != null) {
            var byPublicId = countries.findByPublicId(publicId);
            if (byPublicId.isPresent()) {
                return byPublicId.filter(country -> country.region().id().equals(region.id()));
            }
        }
        return countries.findByRegionAndCountryKey(region, reference);
    }

    public record DestinationTile(UUID publicId, String name, Integer width, Integer height) {
    }

    record RegionPage(UUID publicId, String name, List<DestinationTile> countries) {
    }

    record CountryPage(UUID regionPublicId, UUID publicId, String regionName, String name, List<TourCard> tours) {
    }

    public Optional<TourDetail> detail(UUID publicId, Locale locale) {
        return publishedLanguageEdition(publicId, locale).map(tour -> tourDetail(tour, locale));
    }

    private TourDetail tourDetail(TourLanguageEdition tour, Locale locale) {
        var template = tour.template();
        long id = template.id();
        return new TourDetail(id, template.publicId(), tour.title(), RichText.sanitizeForRender(tour.summary()),
                RichText.sanitizeForRender(tour.whomItSuits()), template.pace(),
                RichText.sanitizeForRender(tour.signatureExperience()), TourItinerary.renderHtml(tour.itinerary(), Map.of()),
                template.tags().stream().map(Tag::code).sorted()
                        .map(code -> messages.getMessage("catalog.tag." + code, null, null, locale))
                        .filter(Objects::nonNull).toList(),
                template.suitableMonths().stream().sorted().map(Month::of).toList(), covers.resolve(List.of(id)).get(id));
    }

    public Optional<PublishedTour> publishedTour(long id, Locale locale) {
        return publishedLanguageEdition(id, locale).map(CatalogService::publishedTour);
    }

    public Optional<PublicTour> publicTour(UUID publicId, Locale locale) {
        return publishedLanguageEdition(publicId, locale).map(CatalogService::publicTour);
    }

    public Optional<UUID> publicId(long id) {
        return templates.findById(id).map(TourTemplate::publicId);
    }

    boolean isPublished(long id, Locale locale) {
        return publishedLanguageEdition(id, locale).isPresent();
    }

    public Optional<Long> tourId(UUID publicId) {
        return templates.findByPublicId(publicId).map(TourTemplate::id);
    }

    private Optional<TourLanguageEdition> publishedLanguageEdition(long id, Locale locale) {
        return languageEditions.findByTemplateIdAndLanguageAndStatusAndTemplateCountriesIsNotEmpty(
                id, TourLanguage.fromLocale(locale), LanguageEditionStatus.PUBLISHED);
    }

    private Optional<TourLanguageEdition> publishedLanguageEdition(UUID publicId, Locale locale) {
        return languageEditions.findByTemplatePublicIdAndLanguageAndStatusAndTemplateCountriesIsNotEmpty(
                publicId, TourLanguage.fromLocale(locale), LanguageEditionStatus.PUBLISHED);
    }

    public record HomeTourCard(UUID publicId, String title, String summary, CoverResolver.ResolvedCover cover) {
    }

    public static final String DISCUSS_DESTINATION_KEY = "discuss";
    private static final String COUNTRY_KEY_PREFIX = "country/";

    public static String countryDestinationKey(long countryId) {
        return COUNTRY_KEY_PREFIX + countryId;
    }

    public static Long parseCountryId(String raw) {
        if (raw == null || !raw.startsWith(COUNTRY_KEY_PREFIX)) {
            return null;
        }
        String suffix = raw.substring(COUNTRY_KEY_PREFIX.length());
        if (suffix.isEmpty() || suffix.charAt(0) < '1' || suffix.charAt(0) > '9') {
            return null;
        }
        for (int i = 1; i < suffix.length(); i++) {
            if (suffix.charAt(i) < '0' || suffix.charAt(i) > '9') {
                return null;
            }
        }
        try {
            return Long.parseLong(suffix);
        } catch (NumberFormatException overflow) {
            return null;
        }
    }

    public static UUID parseCountryPublicId(String reference) {
        if (reference == null || reference.length() != 36) {
            return null;
        }
        try {
            UUID publicId = UUID.fromString(reference);
            return publicId.toString().equalsIgnoreCase(reference) ? publicId : null;
        } catch (IllegalArgumentException invalid) {
            return null;
        }
    }

    public DestinationOptions destinationOptions(Long tourTemplateId, Locale locale) {
        var language = TourLanguage.fromLocale(locale);
        boolean packageCallback = tourTemplateId != null;
        List<CountryRepository.DestinationOptionRow> rows = packageCallback
                ? countries.assignedDestinations(tourTemplateId)
                : countries.allDestinations();
        var byRegion = new LinkedHashMap<Long, List<CountryRepository.DestinationOptionRow>>();
        var regionLabels = new LinkedHashMap<Long, String>();
        for (var row : rows) {
            byRegion.computeIfAbsent(row.getRegionId(), ignored -> new ArrayList<>()).add(row);
            regionLabels.putIfAbsent(row.getRegionId(), row.getRegionNames().in(language));
        }
        var groups = byRegion.entrySet().stream()
                .map(entry -> new RegionDestinationGroup(
                        regionLabels.get(entry.getKey()),
                        entry.getValue().stream()
                                .map(row -> new DestinationChoice(row.getCountryPublicId().toString(),
                                        row.getCountryNames().in(language)))
                                .toList()))
                .toList();
        boolean allowDiscuss = !packageCallback;
        String prefilledKey = packageCallback && rows.size() == 1
                ? rows.getFirst().getCountryPublicId().toString()
                : null;
        return new DestinationOptions(allowDiscuss, prefilledKey, groups);
    }

    public DestinationResolution resolveDestination(String rawDestination, Long tourTemplateId, Locale locale) {
        String key = rawDestination == null ? "" : rawDestination.strip();
        var language = TourLanguage.fromLocale(locale);
        if (DISCUSS_DESTINATION_KEY.equals(key)) {
            if (tourTemplateId != null) {
                return new DestinationResolution.Invalid();
            }
            return new DestinationResolution.Resolved(DISCUSS_DESTINATION_KEY, null,
                    messages.getMessage("inquiry.destination.discuss", null, locale));
        }
        UUID publicId = parseCountryPublicId(key);
        if (publicId == null) {
            return new DestinationResolution.Invalid();
        }
        var country = countries.findByPublicId(publicId).orElse(null);
        if (country == null) {
            return new DestinationResolution.Unavailable();
        }
        if (tourTemplateId != null && countries.assignedDestinations(tourTemplateId).stream()
                .noneMatch(row -> publicId.equals(row.getCountryPublicId()))) {
            return new DestinationResolution.Invalid();
        }
        return new DestinationResolution.Resolved(countryDestinationKey(country.id()), publicId,
                country.names().in(language));
    }

    public sealed interface DestinationResolution
            permits DestinationResolution.Resolved, DestinationResolution.Invalid, DestinationResolution.Unavailable {
        record Resolved(String key, UUID publicId, String label) implements DestinationResolution {
        }

        record Invalid() implements DestinationResolution {
        }

        record Unavailable() implements DestinationResolution {
        }
    }

    public record DestinationChoice(String key, String label) {
    }

    public record RegionDestinationGroup(String label, List<DestinationChoice> countries) {
    }

    public record DestinationOptions(boolean allowDiscuss, String prefilledKey, List<RegionDestinationGroup> regions) {
        public int totalCountries() {
            return regions.stream().mapToInt(group -> group.countries().size()).sum();
        }

        public boolean singleCountryOnly() {
            return !allowDiscuss && totalCountries() == 1;
        }
    }

    public record PublishedTour(long templateId, UUID publicId, TourLanguage language, String title) {
        public PublishedTour(long templateId, TourLanguage language, String title) {
            this(templateId, null, language, title);
        }
    }

    public record PublicTour(long templateId, UUID publicId, TourLanguage language, String title) {
    }

    public record TourCard(UUID publicId, String title, String summary, CoverResolver.ResolvedCover cover) {
    }

    public record TourDetail(long id, UUID publicId, String title, String summary, String whomItSuits, TourPace pace,
                             String signatureExperience, String itinerary, List<String> tags,
                             List<Month> suitableMonths, CoverResolver.ResolvedCover cover) {
    }
}
