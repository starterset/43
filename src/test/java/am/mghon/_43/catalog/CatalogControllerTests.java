package am.mghon._43.catalog;

import am.mghon._43.PostgresIntegrationTest;
import am.mghon._43.media.MediaService;
import am.mghon._43.media.MediaUpload;
import am.mghon._43.media.MediaVariantKind;
import am.mghon._43.staff.StaffAccountFixtures;
import am.mghon._43.staff.StaffAccountRepository;
import jakarta.servlet.RequestDispatcher;
import jakarta.servlet.http.Cookie;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Element;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.annotation.Transactional;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.postgresql.PostgreSQLContainer;

import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;

import static java.util.Objects.requireNonNull;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.*;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties = {
        "inquiry.retention.cron=-",
        "inquiry.submission-secret=test-only-key-with-at-least-32-bytes",
        "inquiry.notifications.scheduled=false"
})
@AutoConfigureMockMvc
@PostgresIntegrationTest
@Transactional
class CatalogControllerTests {
    private static final Pattern REVISION = Pattern.compile("name=\"revision\" value=\"([a-f0-9]+)\"");

    @Container
    static final PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:17-alpine");
    @Autowired
    MockMvc mvc;
    @Autowired
    TourTemplateRepository templates;
    @Autowired
    TourLanguageEditionRepository translations;
    @Autowired
    SeasonalRateRepository rates;
    @Autowired
    TagRepository tags;
    @Autowired
    RegionRepository regions;
    @Autowired
    CountryRepository countries;
    @Autowired
    StaffAccountRepository staff;
    @Autowired
    MediaService media;
    private CatalogFixtures fixtures;
    private Country destination;

    @DynamicPropertySource
    static void databaseProperties(DynamicPropertyRegistry properties) {
        properties.add("spring.datasource.url", postgres::getJdbcUrl);
        properties.add("spring.datasource.username", postgres::getUsername);
        properties.add("spring.datasource.password", postgres::getPassword);
    }

    @BeforeEach
    void createTours() {
        fixtures = CatalogFixtures.persist(templates, translations, rates, tags);
        var region = regions.save(new Region("catalog-region",
                new DestinationNames("Շրջան", "Region", "Регион"), 1, null));
        destination = countries.save(new Country(region, "catalog-country",
                new DestinationNames("Երկիր", "Country", "Страна"), 1, null));
        for (var tour : List.of(fixtures.gap(), fixtures.partialMonth(), fixtures.splitMonth(),
                fixtures.fullMonth(), fixtures.noRates())) {
            tour.assignCountries(Set.of(destination));
        }
    }

    private String tourLink(long id) {
        return "href=\"" + tourPath(id) + "\"";
    }

    private String tourPath(long id) {
        return templates.findById(id).map(tour -> "/tours/" + tour.publicId())
                .orElseGet(() -> "/tours/" + UUID.randomUUID());
    }

    private String tourPublicId(long id) {
        return templates.findById(id).orElseThrow().publicId().toString();
    }

    @Test
    void shouldShowLocalizedEmptyHomeCatalogAndResetAnEmptyFilter() throws Exception {
        translations.deleteAll();

        var section = homeTours("en", null);
        assertThat(section.select("article")).isEmpty();
        assertThat(section.text()).contains("No featured tours match this selection.");
        assertThat(section.select("a[href=/callback]")).isNotEmpty();
        assertThat(section.select("a[href=/questionnaire]")).isEmpty();
        assertThat(homeTours("en", "stale").select("a").eachText()).contains("Reset filters");
    }

    @Test
    void shouldShowEmptyStateOnHomeWhenOnlyUnfeaturedToursExistInCatalog() throws Exception {
        var section = homeTours("en", null);
        assertThat(section.select("article")).isEmpty();
        assertThat(section.text()).contains("No featured tours match this selection.");
        assertThat(homeTours("hy", null).text()).contains("Առաջարկվող տուրեր այս պահին չկան։");
        assertThat(homeTours("ru", null).text()).contains("Нет рекомендованных туров по этому выбору.");
        assertThat(section.select("[aria-current=true]").eachText()).containsExactly("All (0)");
        assertThat(section.select("a[href=/tours]").eachText()).containsExactly("Browse destinations");

        mvc.perform(get("/tours/all").param("lang", "en"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Spring hike")));
    }

    @Test
    void shouldShowOnlyEligibleToursAndUsePlainTextWithAnUncoveredTile() throws Exception {
        fixtures.fullMonth().changeDetails(fixtures.fullMonth().pace(), fixtures.fullMonth().suitableMonths(), true);
        fixtures.partialMonth().changeDetails(fixtures.partialMonth().pace(), fixtures.partialMonth().suitableMonths(), true);
        fixtures.noRates().changeDetails(fixtures.noRates().pace(), fixtures.noRates().suitableMonths(), true);
        fixtures.splitMonth().changeDetails(fixtures.splitMonth().pace(), fixtures.splitMonth().suitableMonths(), true);
        fixtures.partialMonth().assignCountries(Set.of());
        fixtures.noRates().assignCountries(Set.of());
        var translation = translations.findByTemplateIdAndLanguage(fixtures.fullMonth().id(), TourLanguage.EN)
                .orElseThrow();
        String title = "Long title " + "unbroken".repeat(18);
        translation.changeCopy(title, "<p>A <b>guided</b> walk &amp; picnic</p><script>hidden()</script>",
                translation.whomItSuits(), translation.signatureExperience(), translation.itinerary());
        var noCountry = homeTemplate(Set.of(), Set.of());
        translations.save(CatalogFixtures.languageEdition(noCountry, TourLanguage.EN, LanguageEditionStatus.PUBLISHED,
                "Unassigned tour"));

        var section = homeTours("en", null);
        assertThat(section.select("article h3").eachText()).containsExactly(title);
        assertThat(section.select("article").text()).contains("A guided walk & picnic", "43 Travel")
                .doesNotContain("hidden()", "AMD");
        assertThat(section.select("article strong, article img")).isEmpty();
        assertThat(section.select("article a").eachAttr("href")).containsExactly(tourPath(fixtures.fullMonth().id()));
        assertThat(section.select("a[href=/tours]").eachText()).containsExactly("Browse destinations");
        assertThat(homeTours("ru", null).select("article h3").eachText()).containsExactly("Озёрный маршрут");
    }

    @Test
    void shouldFilterBeforeLimitingAndBreakTitleTiesByTourId() throws Exception {
        for (var tour : List.of(fixtures.partialMonth(), fixtures.noRates(), fixtures.fullMonth())) {
            tour.changeDetails(tour.pace(), tour.suitableMonths(), true);
        }
        var interest = tags.save(new Tag("home-interest", TagCategory.INTEREST, "Պատմություն", "History", "История"));
        var first = homeTemplate(Set.of(interest), Set.of(destination));
        var second = homeTemplate(Set.of(interest), Set.of(destination));
        translations.save(CatalogFixtures.languageEdition(second, TourLanguage.EN, LanguageEditionStatus.PUBLISHED, "Z Walk"));
        translations.save(CatalogFixtures.languageEdition(first, TourLanguage.EN, LanguageEditionStatus.PUBLISHED, "Z Walk"));
        for (int index = 1; index <= 3; index++) {
            var tour = homeTemplate(Set.of(), Set.of(destination));
            translations.save(CatalogFixtures.languageEdition(tour, TourLanguage.EN, LanguageEditionStatus.PUBLISHED,
                    "A Tour " + index));
        }

        var all = homeTours("en", null);
        assertThat(all.select("article h3").eachText())
                .containsExactly("A Tour 1", "A Tour 2", "A Tour 3", "Forest walk", "Spring hike", "Valley walk");
        assertThat(all.select("[aria-current=true]").eachText()).containsExactly("All (8)");
        var filtered = homeTours("en", "home-interest");
        assertThat(filtered.select("[aria-current=true]").eachText()).containsExactly("History");
        assertThat(filtered.select("article a").eachAttr("href")).containsExactly(
                tourPath(first.id()), tourPath(second.id()));
        first.assignCountries(Set.of());
        second.assignCountries(Set.of());
        var stale = homeTours("en", "home-interest");
        assertThat(stale.select("nav a").eachText()).contains("All (6)").doesNotContain("History");
        assertThat(stale.select("article")).isEmpty();
        assertThat(stale.text()).contains("No featured tours match this selection.");
        assertThat(stale.select("a[href='/#tours']").eachText()).contains("Reset filters");
        assertThat(stale.select("a[href=/tours]").eachText()).containsExactly("Browse destinations");

        var six = homeTours("en", null);
        assertThat(six.select("article")).hasSize(6);
        assertThat(six.select("[aria-current=true]").eachText()).containsExactly("All (6)");
    }

    @Test
    void shouldCountMultiCountryTourOnceAndRenderLocalizedInterestLabels() throws Exception {
        for (var tour : List.of(fixtures.partialMonth(), fixtures.noRates(), fixtures.fullMonth())) {
            tour.changeDetails(tour.pace(), tour.suitableMonths(), true);
        }
        var names = new DestinationNames("Երկիր", "Country", "Страна");
        var cover = new DestinationCover(new byte[]{1}, "image/jpeg", 480, 320);
        var firstCovered = countries.save(new Country(destination.region(), "first-covered", names, 8, cover));
        var lastCovered = countries.save(new Country(destination.region(), "last-covered", names, 2, cover));
        var interest = tags.save(new Tag("home-nature", TagCategory.INTEREST, "Բնություն", "Nature", "Природа"));
        var group = tags.save(new Tag("home-group", TagCategory.GROUP_TYPE, "Խումբ", "Group", "Группа"));
        var tour = homeTemplate(Set.of(interest, group), Set.of(lastCovered, destination, firstCovered));
        translations.save(CatalogFixtures.languageEdition(tour, TourLanguage.HY, LanguageEditionStatus.PUBLISHED, "Բնության շրջագայություն"));
        translations.save(CatalogFixtures.languageEdition(tour, TourLanguage.EN, LanguageEditionStatus.PUBLISHED, "Nature tour"));
        translations.save(CatalogFixtures.languageEdition(tour, TourLanguage.RU, LanguageEditionStatus.PUBLISHED, "Тур на природу"));

        assertThat(homeTours("hy", null).select("a[href='/?interest=home-nature#tours']").eachText()).containsExactly("Բնություն");
        assertThat(homeTours("ru", null).select("a[href='/?interest=home-nature#tours']").eachText()).containsExactly("Природа");
        var section = homeTours("en", null);
        assertThat(section.select("a[href='/?interest=home-nature#tours']").eachText()).containsExactly("Nature");
        assertThat(section.select("a[href*=home-group]")).isEmpty();
        assertThat(section.select("[aria-current=true]").eachText()).containsExactly("All (4)");
        assertThat(section.select("article a").eachAttr("href")).containsOnlyOnce(tourPath(tour.id()));
        var image = section.selectFirst("article img");
        assertThat(image).isNull();
    }

    @Test
    void shouldSkipLegacyCountryCoversOnEveryTourSurface() throws Exception {
        var names = new DestinationNames("Երկիր", "Country", "Страна");
        var cover = new DestinationCover(new byte[]{1}, "image/jpeg", 480, 320);
        var earlierCountry = countries.save(new Country(destination.region(), "earlier-covered", names, 8, cover));
        var laterCountry = countries.save(new Country(destination.region(), "later-covered", names, 2, cover));
        var tour = homeTemplate(Set.of(), Set.of(destination, laterCountry, earlierCountry));
        translations.save(CatalogFixtures.languageEdition(tour, TourLanguage.EN, LanguageEditionStatus.PUBLISHED,
                "Country fallback trip"));
        String expectedCover = "/tours/regions/" + destination.region().publicId() + "/countries/"
                + earlierCountry.publicId() + "/cover";

        var allTours = Jsoup.parse(mvc.perform(get("/tours/all").param("lang", "en"))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        assertThat(allTours.select("img").eachAttr("src")).doesNotContain(expectedCover);

        var countryTours = Jsoup.parse(mvc.perform(get("/tours/regions/{regionId}/countries/{countryId}",
                        destination.region().publicId(), laterCountry.publicId()).param("lang", "en"))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        assertThat(countryTours.select("img").eachAttr("src")).doesNotContain(expectedCover);

        assertThat(homeTours("en", null).select("article img").eachAttr("src")).doesNotContain(expectedCover);

        var detail = Jsoup.parse(mvc.perform(get(tourPath(tour.id())).param("lang", "en"))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        assertThat(detail.select("img").eachAttr("src")).doesNotContain(expectedCover);
    }

    @Test
    void shouldRenderSafeFormattedTourCopyOnListAndDetail() throws Exception {
        long id = fixtures.fullMonth().id();
        var translation = translations.findByTemplateIdAndLanguage(id, TourLanguage.EN).orElseThrow();
        translation.changeCopy(translation.title(), "<p><b>Curated route</b><script>hidden()</script></p>",
                "<p><em>Families</em></p>", "<blockquote>Mountain picnic</blockquote>",
                "<ul><li>Day 1: [[first-stop|<u>Lake walk</u>]]</li></ul>");
        mvc.perform(get("/tours/all").param("lang", "en"))
                .andExpect(content().string(containsString("<strong>Curated route</strong>")))
                .andExpect(content().string(not(containsString("hidden()"))));
        mvc.perform(get(tourPath(id)).param("lang", "en"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("<em>Families</em>")))
                .andExpect(content().string(containsString("<blockquote>Mountain picnic</blockquote>")))
                .andExpect(content().string(containsString("<li>Day 1: <u>Lake walk</u></li>")))
                .andExpect(content().string(not(containsString("[[first-stop"))));
    }

    @Test
    void shouldListOnlyPublishedToursInTheActiveLanguage() throws Exception {
        mvc.perform(get("/tours/all"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Լեռնային արահետներ")))
                .andExpect(content().string(not(containsString("Spring hike"))))
                .andExpect(content().string(not(containsString("Озёрный маршрут"))));

        mvc.perform(get("/tours/all").param("lang", "en"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Spring hike")))
                .andExpect(content().string(containsString("Forest walk")))
                .andExpect(content().string(containsString("Valley walk")))
                .andExpect(content().string(not(containsString("Mountain trails"))))
                .andExpect(content().string(not(containsString("Լեռնային արահետներ"))))
                .andExpect(content().string(not(containsString("Озёрный маршрут"))));

        mvc.perform(get("/tours/all").cookie(new Cookie("language", "ru")))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Озёрный маршрут")))
                .andExpect(content().string(not(containsString("Горные тропы"))))
                .andExpect(content().string(not(containsString("Spring hike"))));
    }

    @Test
    void shouldRenderTheLocalizedEmptyCatalog() throws Exception {
        translations.deleteAll();

        mvc.perform(get("/tours/all").param("lang", "en"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("No tours are available in this language.")))
                .andExpect(content().string(not(containsString(tourLink(fixtures.fullMonth().id())))));
    }

    @Test
    void shouldReturnNotFoundForUnavailableTranslationsAndUnknownTours() throws Exception {
        assertUnavailable(fixtures.gap().id(), "en"); // Draft
        assertUnavailable(fixtures.gap().id(), "ru"); // Withdrawn
        assertUnavailable(fixtures.fullMonth().id(), "hy"); // Missing translation
        assertUnavailable(Long.MAX_VALUE, "en");
    }

    @Test
    void shouldRenderNotFoundGuidanceForUnknownToursAndUnpublishedTranslations() throws Exception {
        assertNotFoundView("not-a-uuid", "en", "Page not found",
                "You can return to the home page, browse tours, or request a callback for help planning your trip.",
                "Browse tours", "Request a callback");
        assertNotFoundView(tourPublicId(fixtures.gap().id()), "en", "Page not found",
                "You can return to the home page, browse tours, or request a callback for help planning your trip.",
                "Browse tours", "Request a callback");
        assertNotFoundView(tourPublicId(fixtures.gap().id()), "ru", "Страница не найдена",
                "Вы можете вернуться на главную страницу, посмотреть туры или заказать обратный звонок, чтобы обсудить поездку.",
                "Каталог туров", "Заказать обратный звонок");
        assertNotFoundView(tourPublicId(fixtures.fullMonth().id()), "hy", "Էջը չի գտնվել",
                "Կարող եք վերադառնալ գլխավոր էջ, դիտել շրջագայությունները կամ հետադարձ զանգ խնդրել՝ ձեր ուղևորությունը քննարկելու համար։",
                "Դիտել շրջագայությունները", "Զանգի հայտ ուղարկել");
    }

    private void assertNotFoundView(String reference, String language, String title, String guidance,
                                    String toursLabel, String callbackLabel) throws Exception {
        var request = mvc.perform(get("/tours/{reference}", reference).cookie(new Cookie("language", language)))
                .andExpect(status().isNotFound()).andReturn();

        // MockMvc leaves the servlet container's error dispatch to the test.
        mvc.perform(get("/error").cookie(new Cookie("language", language)).accept("text/html")
                        .requestAttr(RequestDispatcher.ERROR_STATUS_CODE, request.getResponse().getStatus())
                        .requestAttr(RequestDispatcher.ERROR_REQUEST_URI, request.getRequest().getRequestURI()))
                .andExpect(status().isNotFound())
                .andExpect(content().string(containsString("<title>" + title + "</title>")))
                .andExpect(content().string(matchesPattern(
                        "(?s)(?:(?!<h1\\b).)*<h1\\b[^>]*>" + title + "</h1>(?:(?!<h1\\b).)*")))
                .andExpect(content().string(containsString("<p>" + guidance + "</p>")))
                .andExpect(content().string(containsString("href=\"#main-content\"")))
                .andExpect(content().string(containsString("href=\"/?lang=" + language + "\">")))
                .andExpect(content().string(containsString("href=\"/tours?lang=" + language + "\">" + toursLabel + "</a>")))
                .andExpect(content().string(containsString("href=\"/callback?lang=" + language + "\">"
                        + callbackLabel + "</a>")));
    }

    private TourTemplate homeTemplate(Set<Tag> assignedTags, Set<Country> assignedCountries) {
        var tour = templates.save(new TourTemplate(TourPace.MODERATE, assignedTags, Set.of(5)));
        tour.changeDetails(TourPace.MODERATE, Set.of(5), true);
        tour.assignCountries(assignedCountries);
        return tour;
    }

    private Element homeTours(String language, String interest) throws Exception {
        var request = get("/").cookie(new Cookie("language", language));
        if (interest != null) {
            request.param("interest", interest);
        }
        var response = mvc.perform(request).andExpect(status().isOk()).andReturn().getResponse();
        var section = Jsoup.parse(response.getContentAsString()).selectFirst("section#tours");
        assertThat(section).as("homepage tours section").isNotNull();
        return section;
    }

    @Test
    void shouldRenderTourDetailsAndKeepInquiryAvailableBeforeSelection() throws Exception {
        long id = fixtures.fullMonth().id();
        String publicId = tourPublicId(id);
        mvc.perform(get(tourPath(id)).param("lang", "en"))
                .andExpect(status().isOk())
                .andExpect(content().string(stringContainsInOrder(
                        "A picnic at the summit", "Travelers who enjoy hiking", "Moderate",
                        "Follow the trail to the summit.", "Estimated package price")))
                .andExpect(content().string(containsString("Hiking")))
                .andExpect(content().string(containsString("May")))
                .andExpect(content().string(containsString("June")))
                .andExpect(content().string(containsString("hx-get=\"/tours/" + publicId + "/price\"")))
                .andExpect(content().string(containsString("action=\"/tours/" + publicId + "\"")))
                .andExpect(content().string(containsString("aria-live=\"polite\"")))
                .andExpect(content().string(containsString(inquiryLink(id, "", "en"))))
                .andExpect(content().string(not(containsString("150,000 AMD"))))
                .andExpect(content().string(not(containsString("Request a quote"))));
    }

    @Test
    void shouldBrowseAndCalculatePricesUsingTheTourPublicUuid() throws Exception {
        var tour = fixtures.fullMonth();
        tour.changeDetails(tour.pace(), tour.suitableMonths(), true);
        String publicId = tour.publicId().toString();

        assertThat(homeTours("en", null).select("a[href='/tours/" + publicId + "']")).hasSize(1);
        var listing = Jsoup.parse(mvc.perform(get("/tours/all").param("lang", "en"))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        assertThat(listing.select("a[href='/tours/" + publicId + "']")).hasSize(1);

        String detail = mvc.perform(get("/tours/{reference}", publicId).param("lang", "en"))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        assertThat(detail).contains("hx-get=\"/tours/" + publicId + "/price\"",
                "action=\"/tours/" + publicId + "\"");

        String estimate = mvc.perform(get("/tours/{reference}/price", publicId).param("lang", "en")
                        .param("date", "2027-05-01").header("HX-Request", "true"))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        assertThat(estimate).contains("150,000 AMD", "tourPublicId=" + publicId)
                .doesNotContain("tourTemplateId=" + tour.id());

        var callback = Jsoup.parse(mvc.perform(get("/callback").param("tourPublicId", publicId).param("lang", "en"))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        assertThat(callback.select("input[name=tourPublicId]").val()).isEqualTo(publicId);
        assertThat(callback.select("input[name=tourTemplateId]")).isEmpty();
    }

    @Test
    void shouldReturnNotFoundForInvalidAndNumericTourReferences() throws Exception {
        long id = fixtures.fullMonth().id();
        mvc.perform(get("/tours/{reference}", id)).andExpect(status().isNotFound());
        mvc.perform(get("/tours/{reference}/price", id)).andExpect(status().isNotFound());
        mvc.perform(get("/tours/{reference}", "not-a-uuid")).andExpect(status().isNotFound());
        mvc.perform(get("/tours/{reference}/price", "not-a-uuid")).andExpect(status().isNotFound());
        mvc.perform(get("/callback").param("tourPublicId", Long.toString(id)))
                .andExpect(status().isNotFound());
    }

    private static MediaUpload.PreparedImage coverImage(String sourceDigest) {
        byte[] bytes = {1, 2, 3, 4};
        return new MediaUpload.PreparedImage(bytes.length, sourceDigest, false, List.of(
                new MediaUpload.Variant(MediaVariantKind.SMALL, 320, 180, 80, bytes),
                new MediaUpload.Variant(MediaVariantKind.CARD, 640, 360, 80, bytes),
                new MediaUpload.Variant(MediaVariantKind.DETAIL, 1280, 720, 80, bytes)), null);
    }

    @Test
    void shouldKeepTourCountryAndBrandedFallbacksOutsideTheLightboxGallery() throws Exception {
        destination.update(destination.names(), destination.displayOrder(),
                new DestinationCover(new byte[]{1}, "image/jpeg", 480, 320));
        countries.saveAndFlush(destination);
        media.addCover(MediaService.CoverOwner.COUNTRY, destination.id(), coverImage("e".repeat(64)));
        var countryFallback = Jsoup.parse(mvc.perform(get(tourPath(fixtures.fullMonth().id())).param("lang", "en"))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        assertThat(countryFallback.select("main a[data-gallery-image]")).isEmpty();
        assertThat(countryFallback.select("main img[src^=/media/]")).hasSize(1);

        media.changeCountryCover(destination.id(), null);
        destination.update(destination.names(), destination.displayOrder(), null);
        countries.saveAndFlush(destination);
        var brandedFallback = Jsoup.parse(mvc.perform(get(tourPath(fixtures.fullMonth().id())).param("lang", "en"))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        assertThat(brandedFallback.select("main a[data-gallery-image]")).isEmpty();
        assertThat(brandedFallback.select("main span[aria-hidden=true]")).isNotEmpty();
    }

    private static MediaUpload.PreparedImage inlineImage(String sourceDigest) {
        byte[] bytes = {1, 2, 3, 4};
        return new MediaUpload.PreparedImage(bytes.length, sourceDigest, false, List.of(
                new MediaUpload.Variant(MediaVariantKind.INLINE_SMALL, 640, 800, 80, bytes),
                new MediaUpload.Variant(MediaVariantKind.INLINE, 1280, 1600, 80, bytes)), null);
    }

    @Test
    void shouldExposeAnExplicitTourCoverAsAHighQualityGalleryLink() throws Exception {
        long id = fixtures.fullMonth().id();
        media.addCover(MediaService.CoverOwner.TOUR, id, coverImage("f".repeat(64)));

        var page = Jsoup.parse(mvc.perform(get(tourPath(id)).param("lang", "en"))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        var link = page.selectFirst("main a[data-gallery-image]");

        assertThat(link).isNotNull();
        assertThat(requireNonNull(link).attr("href")).contains("/detail/");
        assertThat(page.select("dialog[data-gallery-dialog]")).hasSize(1);
    }

    @Test
    void shouldKeepPriceControlsOutsideTheLiveEstimateAndRenderASelectedMonthWithoutJavaScript() throws Exception {
        long id = fixtures.fullMonth().id();
        String publicId = tourPublicId(id);
        var response = mvc.perform(get(tourPath(id)).param("lang", "en").param("month", "2027-05"))
                .andExpect(status().isOk())
                .andReturn().getResponse();
        var page = Jsoup.parse(response.getContentAsString());

        assertThat(page.select("main nav[aria-label] ol li[aria-current=page]")).hasSize(1);
        assertThat(page.select("#tour-price-form[method=get][hx-trigger='submit, change']"
                + " label input.field-design[name=month][value='2027-05']")).hasSize(1);
        assertThat(page.select("#tour-price-form button[type=submit]")).hasSize(1);
        assertThat(page.select("#tour-price[aria-live=polite] input")).isEmpty();
        assertThat(page.select("#tour-price a.button-ember").eachAttr("href"))
                .containsExactly("/callback?tourPublicId=" + publicId + "&preferredMonth=2027-05&lang=en");
    }

    @Test
    void shouldRenderDatePriceAndInquiryLink() throws Exception {
        long id = fixtures.fullMonth().id();
        matchingPreview(id, "en", "date", "2027-05-01")
                .andExpect(content().string(containsString("150,000 AMD for the whole package, based on the selected departure date.")))
                .andExpect(content().string(containsString(inquiryLink(id, "&amp;startDate=2027-05-01", "en"))));
    }

    @Test
    void shouldRenderFullMonthPriceAndInquiryLink() throws Exception {
        long id = fixtures.fullMonth().id();
        matchingPreview(id, "en", "month", "2027-05")
                .andExpect(content().string(containsString("150,000 AMD for the whole package, based on the selected month.")))
                .andExpect(content().string(containsString(inquiryLink(id, "&amp;preferredMonth=2027-05", "en"))));
    }

    @Test
    void shouldRequestQuoteForSplitMonthAndKeepInquiryLink() throws Exception {
        long id = fixtures.splitMonth().id();
        matchingPreview(id, "ru", "month", "2027-05")
                .andExpect(content().string(containsString("Запросить расчёт стоимости")))
                .andExpect(content().string(not(containsString("AMD"))))
                .andExpect(content().string(containsString(inquiryLink(id, "&amp;preferredMonth=2027-05", "ru"))));
    }

    @Test
    void shouldRequestQuoteWithoutRatesAndKeepInquiryLink() throws Exception {
        long id = fixtures.noRates().id();
        matchingPreview(id, "en", "date", "2027-05-01")
                .andExpect(content().string(containsString("Request a quote")))
                .andExpect(content().string(not(containsString("AMD"))))
                .andExpect(content().string(containsString(inquiryLink(id, "&amp;startDate=2027-05-01", "en"))));
    }

    @Test
    void shouldRequestQuoteForPartialMonthAndKeepInquiryLink() throws Exception {
        long id = fixtures.partialMonth().id();
        matchingPreview(id, "en", "month", "2027-05")
                .andExpect(content().string(containsString("Request a quote")))
                .andExpect(content().string(not(containsString("AMD"))))
                .andExpect(content().string(containsString(inquiryLink(id, "&amp;preferredMonth=2027-05", "en"))));
    }

    @Test
    void shouldShowGuidanceForInvalidDateAndMonthWithoutPricing() throws Exception {
        assertInvalidSelection("date", "2027-02-29");
        assertInvalidSelection("month", "2027-13");
    }

    private void assertInvalidSelection(String parameter, String value) throws Exception {
        long id = fixtures.fullMonth().id();
        matchingPreview(id, "en", parameter, value)
                .andExpect(content().string(containsString("Enter one valid departure date or preferred month.")))
                .andExpect(content().string(not(containsString("AMD"))))
                .andExpect(content().string(not(containsString("Request a quote"))))
                .andExpect(content().string(containsString(inquiryLink(id, "", "en"))));
    }

    @Test
    void shouldHideTagsWithoutALocalizedLabel() throws Exception {
        var tag = tags.save(new Tag("untranslated-tag"));
        var tour = templates.save(new TourTemplate(TourPace.ACTIVE, Set.of(tag), Set.of()));
        tour.assignCountries(Set.of(destination));
        translations.save(CatalogFixtures.languageEdition(tour, TourLanguage.EN, LanguageEditionStatus.PUBLISHED, "Tour"));
        mvc.perform(get(tourPath(tour.id())).param("lang", "en"))
                .andExpect(status().isOk())
                .andExpect(content().string(not(containsString("untranslated-tag"))));
    }

    @Test
    void shouldExcludePublishedTourWithoutAnAssignedCountry() throws Exception {
        var tour = templates.save(new TourTemplate(TourPace.RELAXED, Set.of(), Set.of(5)));
        translations.save(CatalogFixtures.languageEdition(tour, TourLanguage.EN, LanguageEditionStatus.PUBLISHED,
                "Unassigned Tour"));

        assertOmittedFromList(tour.id(), "en");
        assertUnavailable(tour.id(), "en");
        mvc.perform(get("/callback").param("tourTemplateId", Long.toString(tour.id())).param("lang", "en"))
                .andExpect(status().isNotFound());
    }

    @Test
    void shouldUpdatePublicVisibilityOnlyInTheLanguagePublishedOrWithdrawnByAnEditor() throws Exception {
        staff.save(StaffAccountFixtures.editor());
        var interest = tags.save(new Tag("wildlife", TagCategory.INTEREST, "Կենդանիներ", "Wildlife", "Животные"));
        var region = regions.saveAndFlush(new Region("caucasus",
                new DestinationNames("Կովկաս", "Caucasus", "Кавказ"), 10, null));
        var country = countries.saveAndFlush(new Country(region, "armenia",
                new DestinationNames("Հայաստան", "Armenia", "Армения"), 10, null));
        var tour = templates.save(new TourTemplate(TourPace.MODERATE, Set.of(interest), Set.of(5)));
        tour.changeDetails(TourPace.MODERATE, Set.of(5), true);
        tour.assignCountries(Set.of(country));
        templates.saveAndFlush(tour);
        String armenianTitle = "Անտառի արահետը";
        String englishTitle = "Woodland trail";
        translations.save(CatalogFixtures.languageEdition(tour, TourLanguage.HY, LanguageEditionStatus.DRAFT, armenianTitle));
        translations.save(CatalogFixtures.languageEdition(tour, TourLanguage.EN, LanguageEditionStatus.DRAFT, englishTitle));
        long id = tour.id();

        changePublication(id, TourLanguage.HY, "publish");
        assertPublished(id, "hy", armenianTitle);
        assertUnavailable(id, "en");
        assertUnavailable(id, "ru");
        assertOmittedFromList(id, "en");
        assertOmittedFromList(id, "ru");

        changePublication(id, TourLanguage.EN, "publish");
        assertPublished(id, "en", englishTitle);
        assertThat(homeTours("en", "wildlife").select("article h3").eachText()).containsExactly(englishTitle);

        changePublication(id, TourLanguage.EN, "withdraw");
        assertUnavailable(id, "en");
        assertOmittedFromList(id, "en");
        assertPublished(id, "hy", armenianTitle);
        assertThat(homeTours("en", "wildlife").select("article h3").eachText()).doesNotContain(englishTitle);
        assertThat(homeTours("hy", "wildlife").select("article h3").eachText()).containsExactly(armenianTitle);
    }

    private void changePublication(long id, TourLanguage language, String action) throws Exception {
        String path = "/staff/editor/tours/" + tourPublicId(id) + "/editions/" + language;
        var response = mvc.perform(get(path).with(user("editor")))
                .andExpect(status().isOk()).andReturn().getResponse();
        String pageHtml = response.getContentAsString();
        var revision = REVISION.matcher(pageHtml);
        assertTrue(revision.find(), "Missing form revision for " + path);
        var request = post(path + "/" + action).with(user("editor")).with(csrf())
                .param("revision", revision.group(1));
        if ("withdraw".equals(action)) {
            request.param("withdrawalChoice", "confirm");
            var form = Jsoup.parse(pageHtml).selectFirst("form[data-language-edition-form]");
            assertThat(form).isNotNull();
            for (var field : form.select("input[name], textarea[name], select[name]")) {
                if (!List.of("revision", "_csrf").contains(field.attr("name"))) {
                    request.param(field.attr("name"), field.val());
                }
            }
        }
        mvc.perform(request)
                .andExpect(redirectedUrl(path));
    }

    private void assertPublished(long id, String language, String title) throws Exception {
        mvc.perform(get("/tours/all").param("lang", language))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString(tourLink(id))))
                .andExpect(content().string(containsString(title)));
        mvc.perform(get(tourPath(id)).param("lang", language))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString(title)));
    }

    private void assertOmittedFromList(long id, String language) throws Exception {
        mvc.perform(get("/tours/all").param("lang", language))
                .andExpect(status().isOk())
                .andExpect(content().string(not(containsString(tourLink(id)))));
    }

    private void assertUnavailable(long id, String language) throws Exception {
        mvc.perform(get("/callback").param("tourTemplateId", Long.toString(id))
                        .cookie(new Cookie("language", language)))
                .andExpect(status().isNotFound());
        mvc.perform(get(tourPath(id)).cookie(new Cookie("language", language)))
                .andExpect(status().isNotFound());
        mvc.perform(get(tourPath(id) + "/price").cookie(new Cookie("language", language))
                        .param("date", "2027-05-01"))
                .andExpect(status().isNotFound());
    }

    private ResultActions matchingPreview(long id, String language, String parameter, String value) throws Exception {
        var preview = mvc.perform(get(tourPath(id) + "/price").cookie(new Cookie("language", language))
                        .header("HX-Request", "true").param(parameter, value))
                .andExpect(status().isOk())
                .andExpect(content().string(not(containsString("<html"))));
        String fragment = preview.andReturn().getResponse().getContentAsString().strip();
        mvc.perform(get(tourPath(id)).cookie(new Cookie("language", language)).param(parameter, value))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString(fragment)));
        return preview;
    }

    private String inquiryLink(long id, String selection, String language) {
        return "href=\"/callback?tourPublicId=" + tourPublicId(id) + selection + "&amp;lang=" + language + "\"";
    }

    @Test
    void shouldRenderOwnerImagesInTourSignatureAndItinerary() throws Exception {
        long id = fixtures.fullMonth().id();
        var translation = translations.findByTemplateIdAndLanguage(id, TourLanguage.EN).orElseThrow();
        long signatureImage = media.addBodyImage(MediaService.CoverOwner.TOUR, id, TourLanguage.EN, inlineImage("a".repeat(64)),
                "Summit viewpoint", "At the summit");
        long itineraryImage = media.addBodyImage(MediaService.CoverOwner.TOUR, id, TourLanguage.EN, inlineImage("b".repeat(64)),
                "Forest trail", null);
        UUID signaturePublicId = media.bodyImages(MediaService.CoverOwner.TOUR, id, TourLanguage.EN).get(0).publicId();
        UUID itineraryPublicId = media.bodyImages(MediaService.CoverOwner.TOUR, id, TourLanguage.EN).get(1).publicId();
        translation.changeCopy(translation.title(), translation.summary(), translation.whomItSuits(),
                "<p>Views from the ridge.</p><p>[image:" + signaturePublicId + "]</p>",
                "<p>Follow the trail.</p><p>[image:" + itineraryPublicId + "]</p>");

        String html = mvc.perform(get(tourPath(id)).param("lang", "en"))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        var document = Jsoup.parse(html);
        assertThat(document.select("figure.rich-text-figure")).hasSize(2);
        assertThat(document.select("figure.rich-text-figure img").eachAttr("alt"))
                .containsExactly("Summit viewpoint", "Forest trail");
        assertThat(document.text()).doesNotContain("[image:");
    }
}
