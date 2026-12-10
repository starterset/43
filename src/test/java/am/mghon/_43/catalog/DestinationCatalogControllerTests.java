package am.mghon._43.catalog;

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
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import java.util.Locale;
import java.util.Set;

import static am.mghon._43.catalog.CatalogFixtures.translation;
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
@Testcontainers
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
    TourTranslationRepository translations;

    @DynamicPropertySource
    static void databaseProperties(DynamicPropertyRegistry properties) {
        properties.add("spring.datasource.url", postgres::getJdbcUrl);
        properties.add("spring.datasource.username", postgres::getUsername);
        properties.add("spring.datasource.password", postgres::getPassword);
    }

    private static String regionPath(Region region) {
        return "/tours/regions/" + region.id();
    }

    private static String countryPath(Country country) {
        return regionPath(country.region()) + "/countries/" + country.id();
    }

    private static String link(String path) {
        return "href=\"" + path + "\"";
    }

    @Test
    void shouldRenderEmptyRegionIndexAndEmptyCountryWithAnAllToursLink() throws Exception {
        var region = region(null);
        var country = country(region, "Armenia", 1, null);
        mvc.perform(get("/tours").param("lang", "en"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("No regions are available in this language.")))
                .andExpect(content().string(containsString(link("/tours/all"))))
                .andExpect(content().string(not(containsString(link(regionPath(region))))));
        mvc.perform(get(regionPath(region)).param("lang", "en"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("No countries are available in this region.")));
        mvc.perform(get(countryPath(country)).param("lang", "en"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("No tours in this country are available in this language.")))
                .andExpect(content().string(containsString(link(regionPath(region)))))
                .andExpect(content().string(containsString(link("/tours/all"))));
    }

    @Test
    void shouldListTheSameTourInEachAssignedCountryAndKeepTheLegacyDetailUrl() throws Exception {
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
                    .andExpect(content().string(containsString(link("/tours/" + shared.id()))))
                    .andExpect(content().string(not(containsString("Unassigned trip"))));
        }
        mvc.perform(get("/tours/all").param("lang", "en"))
                .andExpect(content().string(containsString("Unassigned trip")));
        mvc.perform(get("/tours/{id}", shared.id()).param("lang", "en"))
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
        translations.save(translation(tour, TourLanguage.HY, TranslationStatus.PUBLISHED, "Լեռնային տուր"));
        translations.save(translation(second, TourLanguage.HY, TranslationStatus.DRAFT, "Վրաստան"));

        mvc.perform(get("/tours").param("lang", "ru"))
                .andExpect(content().string(not(containsString(link(regionPath(region))))));
        mvc.perform(get("/tours").param("lang", "hy"))
                .andExpect(content().string(containsString(link(regionPath(region)))));
        mvc.perform(get(regionPath(region)).param("lang", "hy"))
                .andExpect(content().string(containsString(link(countryPath(armenia)))))
                .andExpect(content().string(not(containsString(link(countryPath(georgia))))));
    }

    @Test
    void shouldReturnLocalizedNotFoundForUnknownDestinationsAndRejectMismatchedParents() throws Exception {
        var region = region(null);
        var country = country(region, "Armenia", 1, null);
        mvc.perform(get("/tours/regions/{id}", Long.MAX_VALUE).param("lang", "en"))
                .andExpect(status().isNotFound());
        var result = mvc.perform(get("/tours/regions/{regionId}/countries/{countryId}", Long.MAX_VALUE, country.id())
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

        for (String path : Set.of(regionPath(region), countryPath(country))) {
            mvc.perform(get(path + "/cover"))
                    .andExpect(status().isOk())
                    .andExpect(header().string("Cache-Control", containsString("max-age=3600")))
                    .andExpect(header().string("Cache-Control", containsString("public")))
                    .andExpect(content().contentType("image/png"))
                    .andExpect(content().bytes(image));
        }
        mvc.perform(get(countryPath(noCover) + "/cover")).andExpect(status().isNotFound());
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

        String singleKey = CatalogService.countryDestinationKey(armenia.id());
        String georgiaKey = CatalogService.countryDestinationKey(georgia.id());
        String coastNorthKey = CatalogService.countryDestinationKey(coastNorth.id());
        String coastSouthKey = CatalogService.countryDestinationKey(coastSouth.id());

        // Package link from /tours/{id} -> /callback?tourTemplateId=... for single-country tour prefills it.
        mvc.perform(get("/tours/{id}", singleTour.id()).param("lang", "en"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString(link("/callback?tourTemplateId=" + singleTour.id()))));
        mvc.perform(get("/callback").param("lang", "en").param("tourTemplateId", Long.toString(singleTour.id())))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString(
                        "<option value=\"" + singleKey + "\" selected=\"selected\">Armenia</option>")))
                .andExpect(content().string(not(containsString("value=\"discuss\""))))
                .andExpect(content().string(not(containsString(georgiaKey))));

        // Multi-country package link opens callback requiring choice among assigned countries only.
        mvc.perform(get("/tours/{id}", multiTour.id()).param("lang", "en"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString(link("/callback?tourTemplateId=" + multiTour.id()))));
        mvc.perform(get("/callback").param("lang", "en").param("tourTemplateId", Long.toString(multiTour.id())))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("value=\"\">Choose a destination</option>")))
                .andExpect(content().string(containsString("<option value=\"" + singleKey + "\">Armenia</option>")))
                .andExpect(content().string(containsString("<option value=\"" + georgiaKey + "\">Georgia</option>")))
                .andExpect(content().string(not(containsString("selected=\"selected\""))))
                .andExpect(content().string(not(containsString("value=\"discuss\""))))
                .andExpect(content().string(not(containsString(coastNorthKey))))
                .andExpect(content().string(not(containsString(coastSouthKey))));

        // Unassigned tour and general /callback include discuss and catalog countries without published tours,
        // disambiguating duplicate slugs across regions by row ID.
        for (var req : Set.of(
                get("/callback").param("lang", "en"),
                get("/callback").param("lang", "en").param("tourTemplateId", Long.toString(unassignedTour.id())))) {
            mvc.perform(req)
                    .andExpect(status().isOk())
                    .andExpect(content().string(containsString("value=\"discuss\">Destination to discuss</option>")))
                    .andExpect(content().string(containsString("<optgroup label=\"Caucasus\">")))
                    .andExpect(content().string(containsString("<optgroup label=\"Middle East\">")))
                    .andExpect(content().string(containsString("<option value=\"" + coastNorthKey + "\">Black Sea Coast</option>")))
                    .andExpect(content().string(containsString("<option value=\"" + coastSouthKey + "\">Red Sea Coast</option>")));
        }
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
        translations.save(translation(template, TourLanguage.EN, TranslationStatus.PUBLISHED, title));
        return template;
    }
}
