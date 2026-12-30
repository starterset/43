package am.mghon._43.catalog;

import am.mghon._43.PostgresIntegrationTest;
import jakarta.servlet.RequestDispatcher;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.postgresql.PostgreSQLContainer;

import java.util.Locale;
import java.util.Set;

import static am.mghon._43.catalog.CatalogFixtures.languageEdition;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties = {
        "inquiry.retention.cron=-",
        "inquiry.submission-secret=test-only-key-with-at-least-32-bytes",
        "inquiry.notifications.scheduled=false"
})
@AutoConfigureMockMvc
@PostgresIntegrationTest
@Transactional
class DestinationCatalogControllerTests {
    @Container
    static final PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:17-alpine");

    @Autowired
    MockMvc mvc;
    @Autowired
    RegionRepository regions;
    @Autowired
    CountryRepository countries;
    @Autowired
    TourTemplateRepository templates;
    @Autowired
    TourLanguageEditionRepository translations;

    @DynamicPropertySource
    static void databaseProperties(DynamicPropertyRegistry properties) {
        properties.add("spring.datasource.url", postgres::getJdbcUrl);
        properties.add("spring.datasource.username", postgres::getUsername);
        properties.add("spring.datasource.password", postgres::getPassword);
    }

    private static String regionPath(Region region) {
        return "/tours/regions/" + region.publicId();
    }

    private static String regionSlugPath(Region region) {
        return "/tours/regions/" + region.regionKey();
    }

    private static String countryPath(Country country) {
        return regionPath(country.region()) + "/countries/" + country.publicId();
    }

    private static String countrySlugPath(Country country) {
        return regionSlugPath(country.region()) + "/countries/" + country.countryKey();
    }

    private static String link(String path) {
        return "href=\"" + path + "\"";
    }

    @Test
    void shouldRenderEmptyRegionIndexAndReturnNotFoundForIneligibleDestinations() throws Exception {
        var region = region(null);
        var country = country(region, "Armenia", 1, null);
        mvc.perform(get("/tours").param("lang", "en"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("No regions are available in this language.")))
                .andExpect(content().string(containsString(link("/tours/all"))))
                .andExpect(content().string(not(containsString(link(regionPath(region))))));
        mvc.perform(get(regionPath(region)).param("lang", "en"))
                .andExpect(status().isNotFound());
        mvc.perform(get(countryPath(country)).param("lang", "en"))
                .andExpect(status().isNotFound());
    }

    @Test
    void shouldListTheSameTourInEachAssignedCountryAndLinkToItsDetail() throws Exception {
        var region = region(null);
        var armenia = country(region, "Armenia", 1, null);
        var georgia = country(region, "Georgia", 2, new DestinationCover(new byte[]{1}, "image/png", 320, 180));
        var shared = publish("Mountain trip", armenia, georgia);
        publish("Unassigned trip");

        mvc.perform(get("/tours").param("lang", "en"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString(link(regionPath(region)))))
                .andExpect(content().string(not(containsString(regionPath(region) + "/cover"))));
        mvc.perform(get(regionPath(region)).param("lang", "en"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString(link(countryPath(armenia)))))
                .andExpect(content().string(containsString(link(countryPath(georgia)))))
                .andExpect(content().string(containsString("src=\"" + countryPath(georgia) + "/cover\"")))
                .andExpect(content().string(containsString("loading=\"lazy\"")))
                .andExpect(content().string(containsString("width=\"320\"")))
                .andExpect(content().string(containsString("height=\"180\"")));
        for (var country : Set.of(armenia, georgia)) {
            mvc.perform(get(countryPath(country)).param("lang", "en"))
                    .andExpect(status().isOk())
                    .andExpect(content().string(containsString(link("/tours/" + shared.publicId()))))
                    .andExpect(content().string(not(containsString("Unassigned trip"))));
        }
        mvc.perform(get("/tours/all").param("lang", "en"))
                .andExpect(content().string(not(containsString("Unassigned trip"))));
        mvc.perform(get("/tours/{publicId}", shared.publicId()).param("lang", "en"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Mountain trip")));
    }

    @Test
    void shouldHideBranchesWithoutPublishedToursInTheActiveLanguage() throws Exception {
        var region = region(null);
        var armenia = country(region, "Armenia", 1, null);
        var georgia = country(region, "Georgia", 2, null);
        var tour = publish("Mountain trip", armenia);
        var second = publish("Georgia trip", georgia);
        translations.save(languageEdition(tour, TourLanguage.HY, LanguageEditionStatus.PUBLISHED, "Լեռնային տուր"));
        translations.save(languageEdition(second, TourLanguage.HY, LanguageEditionStatus.DRAFT, "Վրաստան"));

        mvc.perform(get("/tours").param("lang", "ru"))
                .andExpect(content().string(not(containsString(link(regionPath(region))))));
        mvc.perform(get("/tours").param("lang", "hy"))
                .andExpect(content().string(containsString(link(regionPath(region)))));
        mvc.perform(get(regionPath(region)).param("lang", "hy"))
                .andExpect(content().string(containsString(link(countryPath(armenia)))))
                .andExpect(content().string(not(containsString(link(countryPath(georgia))))));
    }

    @Test
    void shouldUsePublicReferencesForDestinationHierarchyAndRejectNumericPaths() throws Exception {
        var region = region(null);
        var country = country(region, "Armenia", 1, new DestinationCover(new byte[]{1}, "image/png", 320, 180));
        publish("Mountain trip", country);
        var otherRegion = regions.save(new Region("other-caucasus",
                new DestinationNames("Այլ շրջան", "Other region", "Другой регион"), 2, null));
        var sameSlugCountry = countries.save(new Country(otherRegion, country.countryKey(), country.names(), 1, null));
        publish("Other trip", sameSlugCountry);
        String regionReference = region.publicId().toString();
        String countryReference = country.publicId().toString();
        String publicRegionPath = "/tours/regions/" + regionReference;
        String publicCountryPath = publicRegionPath + "/countries/" + countryReference;
        String otherCountryPath = countryPath(sameSlugCountry);

        mvc.perform(get("/tours").param("lang", "en"))
                .andExpect(content().string(containsString(link(publicRegionPath))))
                .andExpect(content().string(containsString(link(regionPath(otherRegion)))))
                .andExpect(content().string(not(containsString(link("/tours/regions/" + region.id())))));
        mvc.perform(get(publicRegionPath).param("lang", "en"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString(link(publicCountryPath))))
                .andExpect(content().string(containsString("src=\"" + publicCountryPath + "/cover\"")));
        mvc.perform(get(publicCountryPath).param("lang", "en"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Mountain trip")))
                .andExpect(content().string(not(containsString("Other trip"))));
        mvc.perform(get(otherCountryPath).param("lang", "en"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Other trip")))
                .andExpect(content().string(not(containsString("Mountain trip"))));
        mvc.perform(get("/tours/regions/" + region.id()).param("lang", "en"))
                .andExpect(status().isNotFound());
        mvc.perform(get("/tours/regions/" + region.id() + "/countries/" + country.id()).param("lang", "en"))
                .andExpect(status().isNotFound());
    }

    @Test
    void shouldResolveEligibleDestinationSlugsAndRejectUnknownIneligibleOrWrongRegionPaths() throws Exception {
        var caucasus = region(null);
        var armenia = country(caucasus, "Armenia", 1, null);
        publish("Caucasus trip", armenia);
        var unpublishedCountry = country(caucasus, "Hidden", 2, null);
        var draftTour = new TourTemplate(TourPace.RELAXED, Set.of(), Set.of());
        draftTour.assignCountries(Set.of(unpublishedCountry));
        templates.save(draftTour);
        translations.save(languageEdition(draftTour, TourLanguage.EN, LanguageEditionStatus.DRAFT, "Draft trip"));

        var middleEast = regions.save(new Region("middle-east",
                new DestinationNames("Մերձավոր Արևելք", "Middle East", "Ближний Восток"), 2, null));
        var sameSlugCountry = country(middleEast, "Armenia", 1, null);
        publish("Middle East trip", sameSlugCountry);
        var otherCountry = country(middleEast, "Jordan", 2, null);
        publish("Jordan trip", otherCountry);

        var unpublishedRegion = regions.save(new Region("unpublished-region",
                new DestinationNames("Չհրապարակված", "Unpublished", "Не опубликован"), 3, null));
        var unpublishedRegionCountry = country(unpublishedRegion, "Hidden", 1, null);
        var unpublishedTour = new TourTemplate(TourPace.RELAXED, Set.of(), Set.of());
        unpublishedTour.assignCountries(Set.of(unpublishedRegionCountry));
        templates.save(unpublishedTour);
        translations.save(languageEdition(unpublishedTour, TourLanguage.EN, LanguageEditionStatus.DRAFT, "Hidden draft"));

        mvc.perform(get(regionSlugPath(caucasus)).param("lang", "en"))
                .andExpect(status().isOk());
        mvc.perform(get(countrySlugPath(armenia)).param("lang", "en"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Caucasus trip")))
                .andExpect(content().string(not(containsString("Middle East trip"))));
        mvc.perform(get(countrySlugPath(sameSlugCountry)).param("lang", "en"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Middle East trip")))
                .andExpect(content().string(not(containsString("Caucasus trip"))));
        mvc.perform(get(regionSlugPath(caucasus) + "/countries/jordan").param("lang", "en"))
                .andExpect(status().isNotFound());
        mvc.perform(get("/tours/regions/unknown-region").param("lang", "en"))
                .andExpect(status().isNotFound());
        mvc.perform(get(countrySlugPath(unpublishedCountry)).param("lang", "en"))
                .andExpect(status().isNotFound());
        mvc.perform(get(regionSlugPath(unpublishedRegion)).param("lang", "en"))
                .andExpect(status().isNotFound());
    }

    @Test
    void shouldReturnLocalizedNotFoundForUnknownDestinationsAndRejectMismatchedParents() throws Exception {
        var region = region(null);
        var country = country(region, "Armenia", 1, null);
        mvc.perform(get("/tours/regions/{id}", Long.MAX_VALUE).param("lang", "en"))
                .andExpect(status().isNotFound());
        var otherRegion = regions.save(new Region("other-region",
                new DestinationNames("Այլ շրջան", "Other region", "Другой регион"), 2, null));
        var result = mvc.perform(get("/tours/regions/{regionId}/countries/{countryId}",
                        otherRegion.publicId(), country.publicId())
                        .param("lang", "en"))
                .andExpect(status().isNotFound()).andReturn();
        mvc.perform(get("/error").param("lang", "en").accept("text/html")
                        .requestAttr(RequestDispatcher.ERROR_STATUS_CODE, result.getResponse().getStatus())
                        .requestAttr(RequestDispatcher.ERROR_REQUEST_URI, result.getRequest().getRequestURI()))
                .andExpect(status().isNotFound())
                .andExpect(content().string(containsString("<title>Page not found</title>")));
    }

    @Test
    void shouldServeStoredCoversWithCacheHeadersAndReturnNotFoundForMissingCovers() throws Exception {
        byte[] image = {1, 2, 3};
        var cover = new DestinationCover(image, "image/png", 320, 180);
        var region = region(cover);
        var country = country(region, "Armenia", 1, cover);
        var noCover = country(region, "Georgia", 2, null);

        for (String path : Set.of(regionPath(region), regionSlugPath(region), countryPath(country),
                countrySlugPath(country))) {
            mvc.perform(get(path + "/cover"))
                    .andExpect(status().isOk())
                    .andExpect(header().string("Cache-Control", containsString("max-age=3600")))
                    .andExpect(header().string("Cache-Control", containsString("public")))
                    .andExpect(content().contentType("image/png"))
                    .andExpect(content().bytes(image));
        }
        mvc.perform(get(countryPath(noCover) + "/cover")).andExpect(status().isNotFound());
        mvc.perform(get(countrySlugPath(noCover) + "/cover")).andExpect(status().isNotFound());
        mvc.perform(get("/tours/regions/{id}/cover", Long.MAX_VALUE)).andExpect(status().isNotFound());
        mvc.perform(get(regionPath(region) + "/countries/{id}/cover", Long.MAX_VALUE))
                .andExpect(status().isNotFound());
    }

    @Test
    void shouldFollowTourDetailPackageLinksAndExposeCatalogDestinationsWithoutPublishedTours() throws Exception {
        var caucasus = region(null);
        var middleEast = regions.save(new Region("middle-east",
                new DestinationNames("Մերձավոր Արևելք", "Middle East", "Ближний Восток"), 2, null));
        var armenia = country(caucasus, "Armenia", 1, null);
        var georgia = country(caucasus, "Georgia", 2, null);
        var coastNorth = countries.save(new Country(caucasus, "coast",
                new DestinationNames("Սև ծով", "Black Sea Coast", "Черное море"), 3, null));
        var coastSouth = countries.save(new Country(middleEast, "coast",
                new DestinationNames("Կարմիր ծով", "Red Sea Coast", "Красное море"), 1, null));

        var singleTour = publish("Single country trip", armenia);
        var multiTour = publish("Multi country trip", armenia, georgia);
        var unassignedTour = publish("Unassigned trip");

        String singleKey = armenia.publicId().toString();
        String georgiaKey = georgia.publicId().toString();
        String coastNorthKey = coastNorth.publicId().toString();
        String coastSouthKey = coastSouth.publicId().toString();

        // Package link from /tours/{publicId} -> /callback?tourPublicId=... prefills a single-country tour.
        mvc.perform(get("/tours/{publicId}", singleTour.publicId()).param("lang", "en"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString(link("/callback?tourPublicId=" + singleTour.publicId()
                        + "&amp;lang=en"))));
        mvc.perform(get("/callback").param("lang", "en").param("tourPublicId", singleTour.publicId().toString()))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString(
                        "<option value=\"" + singleKey + "\" selected=\"selected\">Armenia</option>")))
                .andExpect(content().string(not(containsString("value=\"discuss\""))))
                .andExpect(content().string(not(containsString(georgiaKey))));

        // Multi-country package link opens callback requiring choice among assigned countries only.
        mvc.perform(get("/tours/{publicId}", multiTour.publicId()).param("lang", "en"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString(link("/callback?tourPublicId=" + multiTour.publicId()
                        + "&amp;lang=en"))));
        mvc.perform(get("/callback").param("lang", "en").param("tourPublicId", multiTour.publicId().toString()))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("value=\"\">Choose a destination</option>")))
                .andExpect(content().string(containsString("<option value=\"" + singleKey + "\">Armenia</option>")))
                .andExpect(content().string(containsString("<option value=\"" + georgiaKey + "\">Georgia</option>")))
                .andExpect(content().string(not(containsString("selected=\"selected\""))))
                .andExpect(content().string(not(containsString("value=\"discuss\""))))
                .andExpect(content().string(not(containsString(coastNorthKey))))
                .andExpect(content().string(not(containsString(coastSouthKey))));

        mvc.perform(get("/callback").param("lang", "en").param("tourPublicId", unassignedTour.publicId().toString()))
                .andExpect(status().isNotFound());

        // General callbacks include discuss and countries without published tours.
        mvc.perform(get("/callback").param("lang", "en"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("value=\"discuss\">Destination to discuss</option>")))
                .andExpect(content().string(containsString("<optgroup label=\"Caucasus\">")))
                .andExpect(content().string(containsString("<optgroup label=\"Middle East\">")))
                .andExpect(content().string(containsString("<option value=\"" + coastNorthKey + "\">Black Sea Coast</option>")))
                .andExpect(content().string(containsString("<option value=\"" + coastSouthKey + "\">Red Sea Coast</option>")));
    }

    private Region region(DestinationCover cover) {
        return regions.save(new Region("caucasus", new DestinationNames("Կովկաս", "Caucasus", "Кавказ"), 1, cover));
    }

    private Country country(Region region, String name, int order, DestinationCover cover) {
        return countries.save(new Country(region, name.toLowerCase(Locale.ROOT), new DestinationNames(name, name, name),
                order, cover));
    }

    private TourTemplate publish(String title, Country... destinations) {
        var template = new TourTemplate(TourPace.RELAXED, Set.of(), Set.of());
        template.assignCountries(Set.of(destinations));
        templates.save(template);
        translations.save(languageEdition(template, TourLanguage.EN, LanguageEditionStatus.PUBLISHED, title));
        return template;
    }
}
