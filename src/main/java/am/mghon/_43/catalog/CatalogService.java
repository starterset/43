package am.mghon._43.catalog;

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
        return new TourCard(tour.template().id(), tour.title(), tour.summary());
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
            return new TourDetail(id, tour.title(), tour.summary(), tour.whomItSuits(), template.pace(),
                    tour.signatureExperience(), TourItinerary.render(tour.itinerary(), Map.of()),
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

    public record PublishedTour(long templateId, TourLanguage language, String title) {
    }

    public record TourCard(long id, String title, String summary) {
    }

    public record TourDetail(long id, String title, String summary, String whomItSuits, TourPace pace,
                             String signatureExperience, String itinerary, List<String> tags,
                             List<Month> suitableMonths) {
    }
}
