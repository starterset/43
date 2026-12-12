package am.mghon._43.catalog;

import am.mghon._43.foundation.RichText;
import org.springframework.context.MessageSource;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Month;
import java.util.*;

@Service
@Transactional(readOnly = true)
public class CatalogService {
    private final TourTranslationRepository translations;
    private final MessageSource messages;
    private final RegionRepository regions;
    private final CountryRepository countries;

    public CatalogService(TourTranslationRepository translations, MessageSource messages,
                          RegionRepository regions, CountryRepository countries) {
        this.messages = messages;
        this.translations = translations;
        this.regions = regions;
        this.countries = countries;
    }

    private static List<DestinationTile> tiles(List<RegionRepository.Tile> tiles, TourLanguage language) {
        return tiles.stream().map(tile -> new DestinationTile(tile.getId(), tile.getNames().in(language),
                tile.getWidth(), tile.getHeight())).toList();
    }

    private static TourCard tourCard(TourTranslation tour) {
        return new TourCard(tour.template().id(), tour.title(), RichText.sanitizeForRender(tour.summary()));
    }

    List<TourCard> list(Locale locale) {
        return translations.findByLanguageAndStatusOrderByTitleAscTemplateIdAsc(TourLanguage.fromLocale(locale),
                        TranslationStatus.PUBLISHED).stream()
                .map(CatalogService::tourCard)
                .toList();
    }

    List<DestinationTile> regions(Locale locale) {
        var language = TourLanguage.fromLocale(locale);
        return tiles(regions.findPublishedTiles(language, TranslationStatus.PUBLISHED), language);
    }

    Optional<RegionPage> region(long id, Locale locale) {
        var language = TourLanguage.fromLocale(locale);
        return regions.findById(id).map(region -> new RegionPage(region.names().in(language),
                tiles(countries.findPublishedTiles(id, language, TranslationStatus.PUBLISHED), language)));
    }

    Optional<CountryPage> country(long regionId, long countryId, Locale locale) {
        var language = TourLanguage.fromLocale(locale);
        return countryInRegion(regionId, countryId).map(country ->
                new CountryPage(country.region().names().in(language), country.names().in(language),
                        translations.findByTemplateCountriesIdAndLanguageAndStatusOrderByTitleAscTemplateIdAsc(
                                        countryId, language, TranslationStatus.PUBLISHED).stream()
                                .map(CatalogService::tourCard).toList()));
    }

    Optional<DestinationCover> regionCover(long id) {
        return regions.findById(id).map(Region::cover);
    }

    Optional<DestinationCover> countryCover(long regionId, long countryId) {
        return countryInRegion(regionId, countryId).map(Country::cover);
    }

    private Optional<Country> countryInRegion(long regionId, long countryId) {
        return countries.findById(countryId).filter(country -> country.region().id() == regionId);
    }

    public record DestinationTile(long id, String name, Integer width, Integer height) {
    }

    record RegionPage(String name, List<DestinationTile> countries) {
    }

    record CountryPage(String regionName, String name, List<TourCard> tours) {
    }

    public Optional<TourDetail> detail(long id, Locale locale) {
        return publishedTranslation(id, locale).map(tour -> {
            var template = tour.template();
            return new TourDetail(id, tour.title(), RichText.sanitizeForRender(tour.summary()),
                    RichText.sanitizeForRender(tour.whomItSuits()), template.pace(),
                    RichText.sanitizeForRender(tour.signatureExperience()),
                    TourItinerary.renderHtml(tour.itinerary(), Map.of()),
                    template.tags().stream().map(Tag::code).sorted()
                            .map(code -> messages.getMessage("catalog.tag." + code, null, null, locale))
                            .filter(Objects::nonNull).toList(),
                    template.suitableMonths().stream().sorted().map(Month::of).toList());
        });
    }

    public Optional<PublishedTour> publishedTour(long id, Locale locale) {
        return publishedTranslation(id, locale)
                .map(tour -> new PublishedTour(id, tour.language(), tour.title()));
    }

    boolean isPublished(long id, Locale locale) {
        return publishedTranslation(id, locale).isPresent();
    }

    private Optional<TourTranslation> publishedTranslation(long id, Locale locale) {
        return translations.findByTemplateIdAndLanguageAndStatus(id, TourLanguage.fromLocale(locale),
                TranslationStatus.PUBLISHED);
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

    public DestinationOptions destinationOptions(Long tourTemplateId, Locale locale) {
        var language = TourLanguage.fromLocale(locale);
        List<CountryRepository.DestinationOptionRow> assigned = tourTemplateId != null
                ? countries.assignedDestinations(tourTemplateId)
                : List.of();
        boolean restrictedToAssigned = !assigned.isEmpty();
        List<CountryRepository.DestinationOptionRow> rows = restrictedToAssigned
                ? assigned
                : countries.allDestinations();
        var byRegion = new LinkedHashMap<Long, List<CountryRepository.DestinationOptionRow>>();
        var regionLabels = new LinkedHashMap<Long, String>();
        for (var row : rows) {
            byRegion.computeIfAbsent(row.getRegionId(), ignored -> new ArrayList<>()).add(row);
            regionLabels.putIfAbsent(row.getRegionId(), row.getRegionNames().in(language));
        }
        var groups = byRegion.entrySet().stream()
                .map(entry -> new RegionDestinationGroup(
                        entry.getKey(),
                        regionLabels.get(entry.getKey()),
                        entry.getValue().stream()
                                .map(row -> new DestinationChoice(countryDestinationKey(row.getCountryId()),
                                        row.getCountryNames().in(language)))
                                .toList()))
                .toList();
        boolean allowDiscuss = !restrictedToAssigned;
        String prefilledKey = restrictedToAssigned && rows.size() == 1
                ? countryDestinationKey(rows.getFirst().getCountryId())
                : null;
        return new DestinationOptions(allowDiscuss, prefilledKey, groups);
    }

    public DestinationResolution resolveDestination(String rawDestination, Long tourTemplateId, Locale locale) {
        String key = rawDestination == null ? "" : rawDestination.strip();
        var language = TourLanguage.fromLocale(locale);
        List<CountryRepository.DestinationOptionRow> assigned = tourTemplateId != null
                ? countries.assignedDestinations(tourTemplateId)
                : List.of();
        if (DISCUSS_DESTINATION_KEY.equals(key)) {
            if (!assigned.isEmpty()) {
                return new DestinationResolution.Invalid();
            }
            return new DestinationResolution.Resolved(DISCUSS_DESTINATION_KEY,
                    messages.getMessage("inquiry.destination.discuss", null, locale));
        }
        Long countryId = parseCountryId(key);
        if (countryId == null) {
            return new DestinationResolution.Invalid();
        }
        var country = countries.findById(countryId).orElse(null);
        if (country == null) {
            return new DestinationResolution.Unavailable();
        }
        if (!assigned.isEmpty() && assigned.stream().noneMatch(row -> row.getCountryId() == countryId)) {
            return new DestinationResolution.Invalid();
        }
        return new DestinationResolution.Resolved(countryDestinationKey(countryId), country.names().in(language));
    }

    public sealed interface DestinationResolution
            permits DestinationResolution.Resolved, DestinationResolution.Invalid, DestinationResolution.Unavailable {
        record Resolved(String key, String label) implements DestinationResolution {
        }

        record Invalid() implements DestinationResolution {
        }

        record Unavailable() implements DestinationResolution {
        }
    }

    public record DestinationChoice(String key, String label) {
    }

    public record RegionDestinationGroup(long regionId, String label, List<DestinationChoice> countries) {
    }

    public record DestinationOptions(boolean allowDiscuss, String prefilledKey, List<RegionDestinationGroup> regions) {
        public int totalCountries() {
            return regions.stream().mapToInt(group -> group.countries().size()).sum();
        }

        public boolean singleCountryOnly() {
            return !allowDiscuss && totalCountries() == 1;
        }
    }

    public record PublishedTour(long templateId, TourLanguage language, String title) {
    }

    public record TourCard(long id, String title, String summary) {
    }

    public record TourDetail(long id, String title, String summary, String whomItSuits, TourPace pace,
                             String signatureExperience, String itinerary, List<String> tags,
                             List<Month> suitableMonths) {
    }
}
