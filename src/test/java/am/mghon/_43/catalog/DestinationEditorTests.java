package am.mghon._43.catalog;

import am.mghon._43.PostgresIntegrationTest;
import am.mghon._43.questionnaire.QuestionnaireAnswerType;
import am.mghon._43.questionnaire.QuestionnaireQuestion;
import am.mghon._43.questionnaire.QuestionnaireQuestionRepository;
import am.mghon._43.staff.StaffAccount;
import am.mghon._43.staff.StaffAccountFixtures;
import am.mghon._43.staff.StaffAccountRepository;
import am.mghon._43.staff.StaffAccountService;
import jakarta.servlet.http.Cookie;
import org.jsoup.Jsoup;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockMultipartHttpServletRequestBuilder;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.postgresql.PostgreSQLContainer;

import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;
import java.util.regex.Pattern;

import static am.mghon._43.catalog.DestinationCoverUploadTests.image;
import static am.mghon._43.catalog.DestinationCoverUploadTests.upload;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties = {
        "inquiry.retention.cron=-",
        "inquiry.submission-secret=test-only-key-with-at-least-32-bytes",
        "inquiry.notifications.scheduled=false"
})
@AutoConfigureMockMvc
@PostgresIntegrationTest
class DestinationEditorTests {
    @Container
    static final PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:17-alpine");
    private static final String DESTINATIONS = "/staff/editor/destinations";
    private static final Pattern REVISION = Pattern.compile("name=\"revision\" value=\"([a-f0-9]{64})\"");
    @Autowired
    MockMvc mvc;
    @Autowired
    TourTemplateRepository tours;
    @Autowired
    TourLanguageEditionRepository translations;
    @Autowired
    CountryRepository countries;
    @Autowired
    SubregionRepository subregions;
    @Autowired
    RegionRepository regions;
    @Autowired
    DestinationEditorService editor;
    @Autowired
    StaffAccountRepository accounts;
    @Autowired
    StaffAccountService staffService;
    @Autowired
    JdbcClient jdbc;
    @Autowired
    QuestionnaireQuestionRepository questions;

    @DynamicPropertySource
    static void databaseProperties(DynamicPropertyRegistry properties) {
        properties.add("spring.datasource.url", postgres::getJdbcUrl);
        properties.add("spring.datasource.username", postgres::getUsername);
        properties.add("spring.datasource.password", postgres::getPassword);
    }

    private static MockMultipartHttpServletRequestBuilder destination(String path, String name) {
        return multipart(path).param("hy", "Անվանում").param("en", name).param("ru", "Название")
                .param("displayOrder", "3").cookie(new Cookie("language", "en"));
    }

    private static byte[] jpegWithInvalidOrientation() throws Exception {
        byte[] jpeg = image("jpeg", 16, 16);
        byte[] exif = {
                (byte) 0xFF, (byte) 0xE1, 0x00, 0x22,
                'E', 'x', 'i', 'f', 0x00, 0x00,
                'M', 'M', 0x00, 0x2A, 0x00, 0x00, 0x00, 0x08,
                0x00, 0x01,
                0x01, 0x12, 0x00, 0x03, 0x00, 0x00, 0x00, 0x01, 0x00, 0x09, 0x00, 0x00,
                0x00, 0x00, 0x00, 0x00
        };
        byte[] result = new byte[jpeg.length + exif.length];
        result[0] = jpeg[0];
        result[1] = jpeg[1];
        System.arraycopy(exif, 0, result, 2, exif.length);
        System.arraycopy(jpeg, 2, result, 2 + exif.length, jpeg.length - 2);
        return result;
    }

    private UUID publicId(String path) {
        return UUID.fromString(path.substring(path.lastIndexOf('/') + 1));
    }

    private long id(String path) {
        UUID publicId = publicId(path);
        if (path.contains("/subregions/")) {
            return subregions.findByPublicId(publicId).orElseThrow().id();
        }
        if (path.contains("/countries/")) {
            return countries.findByPublicId(publicId).orElseThrow().id();
        }
        return regions.findByPublicId(publicId).orElseThrow().id();
    }

    private String assignmentPath(long tourId) {
        UUID publicId = tours.findById(tourId).orElseThrow().publicId();
        return "/staff/editor/tours/" + publicId + "/countries";
    }

    @BeforeEach
    void staff() {
        ensureAccount("editor", StaffAccountFixtures::editor);
        ensureAccount("both", StaffAccountFixtures::editorAndAgent);
        ensureAccount("agent", StaffAccountFixtures::agent);
    }

    private void ensureAccount(String login, Supplier<StaffAccount> factory) {
        if (accounts.findByLogin(login).isEmpty()) {
            accounts.save(factory.get());
        }
    }

    @Test
    void shouldEnforceRolesAndCsrfOnDestinationAndAssignmentRoutes() throws Exception {
        String region = create(DESTINATIONS, "Caucasus");
        String country = create(region + "/countries", "Armenia");
        String subregion = create(country + "/subregions", "Lori");
        String assignment = assignmentPath(publish("Lake tour"));
        for (String path : Set.of(DESTINATIONS, DESTINATIONS + "/new", region,
                region + "/countries/new", country, country + "/subregions/new", subregion, assignment)) {
            mvc.perform(get(path)).andExpect(status().is3xxRedirection());
            mvc.perform(get(path).with(user("agent").roles("AGENT"))).andExpect(status().isForbidden());
            mvc.perform(get(path).with(user("editor").roles("EDITOR"))).andExpect(status().isOk());
            mvc.perform(get(path).with(user("both").roles("EDITOR", "AGENT"))).andExpect(status().isOk());
        }
        for (String path : Set.of(DESTINATIONS + "/new", region, region + "/countries/new", country,
                country + "/subregions/new", subregion, assignment)) {
            mvc.perform(post(path).with(user("agent").roles("AGENT")).with(csrf()))
                    .andExpect(status().isForbidden());
            mvc.perform(post(path).with(user("editor").roles("EDITOR"))).andExpect(status().isForbidden());
        }
        mvc.perform(destination(region + "/countries/new", "Georgia").with(user("editor").roles("EDITOR")))
                .andExpect(status().isForbidden());
        mvc.perform(destination(region + "/countries/new", "Georgia").with(user("agent").roles("AGENT")).with(csrf()))
                .andExpect(status().isForbidden());
        mvc.perform(destination(region + "/countries/new", "Georgia").with(user("both").roles("EDITOR", "AGENT"))
                        .with(csrf()))
                .andExpect(status().is3xxRedirection());
    }

    @Test
    void shouldRetireNumericDestinationEditorRoutes() throws Exception {
        String region = create(DESTINATIONS, "Public Region");
        String country = create(region + "/countries", "Public Country");

        mvc.perform(get(DESTINATIONS + "/" + id(region)).with(user("editor").roles("EDITOR")))
                .andExpect(status().isNotFound());
        mvc.perform(get(DESTINATIONS + "/" + id(region) + "/delete").with(user("editor").roles("EDITOR")))
                .andExpect(status().isNotFound());
        mvc.perform(get(DESTINATIONS + "/" + id(region) + "/countries/" + id(country))
                        .with(user("editor").roles("EDITOR")))
                .andExpect(status().isNotFound());
    }

    @Test
    void shouldKeepNestedEditorLinksScopedToPublicParentsForOrdinaryAndEnhancedRequests() throws Exception {
        String region = create(DESTINATIONS, "First Region");
        String otherRegion = create(DESTINATIONS, "Second Region");
        String country = create(region + "/countries", "Same Country");
        String otherCountry = create(otherRegion + "/countries", "Same Country");
        String subregion = create(country + "/subregions", "Same Subregion");

        mvc.perform(get(region).with(user("editor").roles("EDITOR")))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("href=\"" + country + "\"")))
                .andExpect(content().string(not(containsString(otherCountry))));
        mvc.perform(get(country).with(user("editor").roles("EDITOR")))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("href=\"" + subregion + "\"")))
                .andExpect(content().string(containsString("action=\"" + country + "\"")));
        mvc.perform(get(subregion).header("HX-Request", "true").with(user("editor").roles("EDITOR")))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("href=\"" + country + "\"")))
                .andExpect(content().string(containsString("action=\"" + subregion + "\"")));
    }

    @Test
    void shouldRenderDestinationWorkbenchesWithLocalizedHierarchyAndNoPublicationStatus() throws Exception {
        String region = create(DESTINATIONS, "Caucasus");
        String country = create(region + "/countries", "Armenia");
        String subregion = create(country + "/subregions", "Lori Valley");

        var regionPage = Jsoup.parse(mvc.perform(get(region).param("lang", "en")
                        .with(user("editor").roles("EDITOR")))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        assertThat(regionPage.select("h1").text()).isEqualTo("Caucasus");
        assertThat(regionPage.select(".staff-breadcrumbs li").eachText()).containsExactly("Destinations", "Caucasus");
        assertThat(regionPage.select(".staff-breadcrumbs a").eachAttr("href")).containsExactly(DESTINATIONS);
        assertThat(regionPage.select(".staff-workbench-layout.has-rail")).hasSize(1);
        assertThat(regionPage.select(".staff-workbench-rail a[href='" + country + "']")).hasSize(1);
        assertThat(regionPage.select(".staff-record-danger-card")).hasSize(1);
        assertThat(regionPage.select(".staff-workbench-main form")).hasSize(1);
        assertThat(regionPage.select(".staff-workbench-main form input[name=hy], "
                + ".staff-workbench-main form input[name=en], .staff-workbench-main form input[name=ru]")).hasSize(3);
        assertThat(regionPage.select(".staff-workbench-main form input[type=file][name=cover]").attr("aria-describedby"))
                .contains("cover-hint");
        assertThat(regionPage.select(".staff-form-footer a[href='" + DESTINATIONS + "']")).hasSize(1);
        assertThat(regionPage.select("[data-status], .staff-language-rail")).isEmpty();

        var countryPage = Jsoup.parse(mvc.perform(get(country).param("lang", "en")
                        .with(user("editor").roles("EDITOR")))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        assertThat(countryPage.select("h1").text()).isEqualTo("Armenia");
        assertThat(countryPage.select(".staff-breadcrumbs li").eachText())
                .containsExactly("Destinations", "Caucasus", "Armenia");
        assertThat(countryPage.select(".staff-breadcrumbs a").eachAttr("href"))
                .containsExactly(DESTINATIONS, region);
        assertThat(countryPage.select(".staff-workbench-rail a[href='" + subregion + "']")).hasSize(1);
        assertThat(countryPage.select(".staff-workbench-main form")).hasSize(1);
        assertThat(countryPage.select(".staff-workbench-main form input[type=file][name=cover]")).hasSize(1);
        assertThat(countryPage.select(".staff-form-footer a[href='" + region + "']")).hasSize(1);
        assertThat(countryPage.select("[data-status], .staff-language-rail")).isEmpty();

        var subregionPage = Jsoup.parse(mvc.perform(get(subregion).param("lang", "ru")
                        .with(user("editor").roles("EDITOR")))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        assertThat(subregionPage.select("h1").text()).isEqualTo("Название");
        assertThat(subregionPage.select(".staff-breadcrumbs a").eachAttr("href"))
                .containsExactly(DESTINATIONS, region, country);
        assertThat(subregionPage.select(".staff-breadcrumbs li[aria-current=page]").text()).isEqualTo("Название");
        assertThat(subregionPage.select(".staff-workbench-main form")).hasSize(1);
        assertThat(subregionPage.select(".staff-workbench-main form input[type=file][name=cover]")).isEmpty();
        assertThat(subregionPage.select(".staff-form-footer a[href='" + country + "']")).hasSize(1);
        assertThat(subregionPage.select("[data-status], .staff-language-rail")).isEmpty();

        var newRegionPage = Jsoup.parse(mvc.perform(get(DESTINATIONS + "/new").param("lang", "en")
                        .with(user("editor").roles("EDITOR")))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        assertThat(newRegionPage.select(".staff-workbench-layout")).hasSize(1);
        assertThat(newRegionPage.select(".staff-workbench-layout.has-rail, .staff-workbench-rail")).isEmpty();
        assertThat(newRegionPage.select("button:not([type])")).isEmpty();
        assertThat(regionPage.select("button:not([type])")).isEmpty();
        assertThat(countryPage.select("button:not([type])")).isEmpty();
        assertThat(subregionPage.select("button:not([type])")).isEmpty();
    }

    @Test
    void shouldRenderPublicReferencesInDestinationAssignmentSelectors() throws Exception {
        String region = create(DESTINATIONS, "Selector Region");
        String country = create(region + "/countries", "Selector Country");
        String subregionPath = create(country + "/subregions", "Selector Subregion");
        var destination = countries.findById(id(country)).orElseThrow();
        var subregion = subregions.findById(id(subregionPath)).orElseThrow();
        String assignment = assignmentPath(publish("Selector Tour"));

        mvc.perform(get(assignment).with(user("editor").roles("EDITOR")))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("value=\"" + destination.publicId() + "\"")))
                .andExpect(content().string(not(containsString("value=\"" + destination.id() + "\""))))
                .andExpect(content().string(containsString("value=\"" + subregion.publicId() + "\"")))
                .andExpect(content().string(not(containsString("value=\"" + subregion.id() + "\""))));
    }

    @Test
    void shouldRejectNumericDestinationAssignmentReferencesWithoutWriting() throws Exception {
        String region = create(DESTINATIONS, "Numeric Selector Region");
        String country = create(region + "/countries", "Numeric Selector Country");
        long countryId = id(country);
        long tourId = publish("Numeric Selector Tour");
        String assignment = assignmentPath(tourId);

        mvc.perform(post(assignment).param("revision", revision(assignment))
                        .param("countryIds", Long.toString(countryId))
                        .with(user("editor").roles("EDITOR")).with(csrf()))
                .andExpect(status().isOk());
        assertThat(editor.assignment(tourId).countryIds()).isEmpty();
    }

    @Test
    void shouldRenderLocalizedUploadErrorsAndPreserveNames() throws Exception {
        mvc.perform(destination(DESTINATIONS + "/new", "Submitted name").file(upload(image("gif", 10, 10)))
                        .with(user("editor").roles("EDITOR")).with(csrf()))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Upload a JPEG or PNG image.")))
                .andExpect(content().string(containsString("Submitted name")));
        mvc.perform(destination(DESTINATIONS + "/new", "Submitted name")
                        .file(upload(new byte[5 * 1024 * 1024 + 1]))
                        .with(user("editor").roles("EDITOR")).with(csrf()))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Choose an image no larger than 5 MB.")));
        mvc.perform(destination(DESTINATIONS + "/new", "Submitted name")
                        .file(upload(jpegWithInvalidOrientation()))
                        .with(user("editor").roles("EDITOR")).with(csrf()))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("The image has invalid orientation data. Choose another file.")))
                .andExpect(content().string(not(containsString("??"))));
        mvc.perform(destination(DESTINATIONS + "/new", "Submitted name").file(upload(image("png", 8193, 1)))
                        .with(user("editor").roles("EDITOR")).with(csrf()))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Choose an image within 8192 pixels per side")));
        mvc.perform(destination(DESTINATIONS + "/new", "Submitted name")
                        .file(upload(new byte[]{(byte) 255, (byte) 216}))
                        .with(user("editor").roles("EDITOR")).with(csrf()))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("This image could not be read.")));
    }

    @Test
    void shouldPreserveSubmittedValuesOnStaleCountryEdit() throws Exception {
        String region = create(DESTINATIONS, "Caucasus");
        String country = create(region + "/countries", "Armenia");
        String original = revision(country);
        mvc.perform(destination(country, "Saved").param("revision", original)
                        .with(user("editor").roles("EDITOR")).with(csrf()))
                .andExpect(status().is3xxRedirection());
        mvc.perform(destination(country, "Unsaved").param("revision", original)
                        .with(user("editor").roles("EDITOR")).with(csrf()))
                .andExpect(status().isConflict())
                .andExpect(content().string(containsString("Unsaved")))
                .andExpect(content().string(containsString("Reload")));
        assertThat(editor.country(id(region), id(country)).names().en()).isEqualTo("Saved");
    }

    @Test
    void shouldAllowOnlyOneConcurrentRegionEditFromTheSameRevision() throws Exception {
        String path = create(DESTINATIONS, "Caucasus");
        String original = revision(path);
        var start = new CountDownLatch(1);
        try (var pool = Executors.newFixedThreadPool(2)) {
            var first = pool.submit(() -> raceEdit(start, path, original, "First edit"));
            var second = pool.submit(() -> raceEdit(start, path, original, "Second edit"));
            start.countDown();
            int firstStatus = first.get(15, TimeUnit.SECONDS);
            int secondStatus = second.get(15, TimeUnit.SECONDS);
            assertThat(new int[]{firstStatus, secondStatus}).containsExactlyInAnyOrder(302, 409);
            assertThat(editor.region(id(path)).names().en()).isEqualTo(firstStatus == 302 ? "First edit" : "Second edit");
        }
    }

    @Test
    void shouldPublishAssignmentChangesAndReturnToTheFallbackAfterCoverRemoval() throws Exception {
        String region = create(DESTINATIONS, "Caucasus");
        String armenia = create(region + "/countries", "Armenia");
        String georgia = create(region + "/countries", "Georgia");
        String assignment = assignmentPath(publish("Lake tour"));
        String original = revision(assignment);
        mvc.perform(post(assignment).param("revision", original)
                        .param("countryIds", publicId(armenia).toString(), publicId(georgia).toString())
                        .with(user("editor").roles("EDITOR")).with(csrf()))
                .andExpect(status().is3xxRedirection());
        mvc.perform(post(assignment).param("revision", original).with(user("editor").roles("EDITOR")).with(csrf()))
                .andExpect(status().isConflict());
        String publicRegion = "/tours/regions/" + publicId(region);
        String publicArmenia = publicRegion + "/countries/" + publicId(armenia);
        String publicGeorgia = publicRegion + "/countries/" + publicId(georgia);
        for (String path : Set.of(publicArmenia, publicGeorgia)) {
            mvc.perform(get(path).param("lang", "en")).andExpect(content().string(containsString("Lake tour")));
        }

        mvc.perform(destination(armenia, "Armenia").file(upload(image("png", 800, 400)))
                        .param("revision", revision(armenia)).with(user("editor").roles("EDITOR")).with(csrf()))
                .andExpect(status().is3xxRedirection());
        assertThat(jdbc.sql("""
                select variant.kind from media_image image
                join media_variant variant on variant.image_id = image.id
                where image.country_id = :countryId order by variant.kind
                """).param("countryId", id(armenia)).query(String.class).list())
                .containsExactly("CARD", "SMALL");
        var smallCoverPage = org.jsoup.Jsoup.parse(mvc.perform(get(publicArmenia).param("lang", "en"))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        assertThat(smallCoverPage.select("img[src^=/media/]")).isEmpty();
        long derivativeImageId = jdbc.sql("select id from media_image where country_id = :countryId")
                .param("countryId", id(armenia)).query(Long.class).single();
        String initialDigest = jdbc.sql("select source_sha256 from media_image where id = :id")
                .param("id", derivativeImageId).query(String.class).single();
        mvc.perform(get(publicArmenia + "/cover")).andExpect(status().isOk()).andExpect(content().contentType("image/png"));
        mvc.perform(get(publicRegion).param("lang", "en"))
                .andExpect(content().string(containsString(publicArmenia + "/cover")));
        mvc.perform(destination(armenia, "Armenia").file(upload(image("jpeg", 4624, 3472)))
                        .param("revision", revision(armenia)).with(user("editor").roles("EDITOR")).with(csrf()))
                .andExpect(status().is3xxRedirection());
        assertThat(jdbc.sql("select id from media_image where country_id = :countryId")
                .param("countryId", id(armenia)).query(Long.class).single()).isEqualTo(derivativeImageId);
        assertThat(jdbc.sql("select source_sha256 from media_image where id = :id")
                .param("id", derivativeImageId).query(String.class).single()).isNotEqualTo(initialDigest);
        assertThat(jdbc.sql("""
                select variant.kind from media_image image
                join media_variant variant on variant.image_id = image.id
                where image.country_id = :countryId order by variant.kind
                """).param("countryId", id(armenia)).query(String.class).list())
                .containsExactly("CARD", "DETAIL", "SMALL");
        var countryTourPage = org.jsoup.Jsoup.parse(mvc.perform(get(publicArmenia).param("lang", "en"))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        var countryCover = countryTourPage.selectFirst("img[src^=/media/]");
        assertThat(countryCover).isNotNull();
        assertThat(countryCover.attr("src")).contains("/detail/");
        assertThat(countryCover.hasAttr("srcset")).isFalse();
        assertThat(countryCover.attr("width")).isEqualTo("1280");
        mvc.perform(get(countryCover.attr("src"))).andExpect(status().isOk())
                .andExpect(content().contentType("image/jpeg"));

        mvc.perform(destination(armenia, "Armenia").file(upload(image("png", 800, 400)))
                        .param("revision", revision(armenia)).with(user("editor").roles("EDITOR")).with(csrf()))
                .andExpect(status().is3xxRedirection());
        mvc.perform(get(countryCover.attr("src"))).andExpect(status().isNotFound());
        mvc.perform(get(publicArmenia + "/cover")).andExpect(status().isOk());
        mvc.perform(destination(armenia, "Armenia").param("revision", revision(armenia)).param("remove", "true")
                        .with(user("editor").roles("EDITOR")).with(csrf()))
                .andExpect(status().is3xxRedirection());
        assertThat(jdbc.sql("select count(*) from media_image where country_id = :countryId")
                .param("countryId", id(armenia)).query(Long.class).single()).isZero();
        mvc.perform(get(publicArmenia + "/cover")).andExpect(status().isNotFound());
        mvc.perform(get(publicRegion).param("lang", "en"))
                .andExpect(content().string(containsString("Armenia")))
                .andExpect(content().string(not(containsString(publicArmenia + "/cover"))));

        mvc.perform(post(assignment).param("revision", revision(assignment))
                        .param("countryIds", publicId(armenia).toString()).with(user("editor").roles("EDITOR")).with(csrf()))
                .andExpect(status().is3xxRedirection());
        mvc.perform(get(publicGeorgia).param("lang", "en"))
                .andExpect(content().string(not(containsString("Lake tour"))));
    }

    @Test
    void shouldManageSubregionsAndRequireParentCountryOnTourAssignments() throws Exception {
        String region = create(DESTINATIONS, "Caucasus");
        String armenia = create(region + "/countries", "Armenia");
        String georgia = create(region + "/countries", "Georgia");
        String lori = create(armenia + "/subregions", "Lori");
        mvc.perform(get(armenia).param("lang", "en").with(user("editor").roles("EDITOR")))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Lori")));
        String rev = revision(lori);
        mvc.perform(destination(lori, "Lori Province").param("revision", rev)
                        .with(user("editor").roles("EDITOR")).with(csrf()))
                .andExpect(status().is3xxRedirection());
        mvc.perform(destination(lori, "Stale Lori").param("revision", rev)
                        .with(user("editor").roles("EDITOR")).with(csrf()))
                .andExpect(status().isConflict());
        assertThat(editor.subregion(id(region), id(armenia), id(lori)).names().en()).isEqualTo("Lori Province");

        long tourId = publish("Northern tour");
        String assignment = assignmentPath(tourId);
        mvc.perform(post(assignment).param("revision", revision(assignment))
                        .param("countryIds", publicId(georgia).toString())
                        .param("subregionIds", publicId(lori).toString())
                        .cookie(new Cookie("language", "en"))
                        .with(user("editor").roles("EDITOR")).with(csrf()))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Select existing subregions belonging to the selected countries.")));

        mvc.perform(post(assignment).param("revision", revision(assignment))
                        .param("countryIds", publicId(armenia).toString(), publicId(georgia).toString())
                        .param("subregionIds", publicId(lori).toString())
                        .with(user("editor").roles("EDITOR")).with(csrf()))
                .andExpect(status().is3xxRedirection());
        assertThat(editor.assignment(tourId).subregionIds()).containsExactly(publicId(lori).toString());

        // Dropping Armenia alongside Lori succeeds via safe flush ordering when Georgia remains.
        mvc.perform(post(assignment).param("revision", revision(assignment))
                        .param("countryIds", publicId(georgia).toString())
                        .with(user("editor").roles("EDITOR")).with(csrf()))
                .andExpect(status().is3xxRedirection());
        assertThat(editor.assignment(tourId).subregionIds()).isEmpty();

        // Removing the last country of a published tour is rejected.
        mvc.perform(post(assignment).param("revision", revision(assignment))
                        .cookie(new Cookie("language", "en"))
                        .with(user("editor").roles("EDITOR")).with(csrf()))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("A published tour must remain assigned to at least one country.")));
        assertThat(editor.assignment(tourId).countryIds()).containsExactly(publicId(georgia).toString());

        // Drafts may clear their last assigned country.
        var draftTour = tours.save(new TourTemplate(TourPace.RELAXED, Set.of(), Set.of()));
        translations.save(CatalogFixtures.languageEdition(draftTour, TourLanguage.EN, LanguageEditionStatus.DRAFT, "Draft Tour"));
        String draftAssign = assignmentPath(draftTour.id());
        mvc.perform(post(draftAssign).param("revision", revision(draftAssign))
                        .param("countryIds", publicId(armenia).toString())
                        .with(user("editor").roles("EDITOR")).with(csrf()))
                .andExpect(status().is3xxRedirection());
        mvc.perform(post(draftAssign).param("revision", revision(draftAssign))
                        .with(user("editor").roles("EDITOR")).with(csrf()))
                .andExpect(status().is3xxRedirection());
        assertThat(editor.assignment(draftTour.id()).countryIds()).isEmpty();
    }

    @Test
    void shouldRecordCreatorsPreserveAfterDisablementAndRenderUnknownForHistoricalDestinations() throws Exception {
        String creatorLogin = "dest-creator-" + UUID.randomUUID().toString().substring(0, 8);
        accounts.save(StaffAccountFixtures.editor(creatorLogin));
        String region = mvc.perform(destination(DESTINATIONS + "/new", "Creator Region")
                        .with(user(creatorLogin).roles("EDITOR")).with(csrf()))
                .andExpect(status().is3xxRedirection()).andReturn().getResponse().getRedirectedUrl();
        String country = mvc.perform(destination(region + "/countries/new", "Creator Country")
                        .with(user("both").roles("EDITOR", "AGENT")).with(csrf()))
                .andExpect(status().is3xxRedirection()).andReturn().getResponse().getRedirectedUrl();
        String subregion = mvc.perform(destination(country + "/subregions/new", "Creator Subregion")
                        .with(user(creatorLogin).roles("EDITOR")).with(csrf()))
                .andExpect(status().is3xxRedirection()).andReturn().getResponse().getRedirectedUrl();

        staffService.disable(creatorLogin);

        for (String path : List.of(region, region + "/delete", subregion, subregion + "/delete")) {
            mvc.perform(get(path).param("lang", "en").with(user("editor").roles("EDITOR")))
                    .andExpect(status().isOk())
                    .andExpect(content().string(containsString(creatorLogin)));
        }
        mvc.perform(get(country + "/delete").param("lang", "en").with(user("editor").roles("EDITOR")))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("both")));

        var historical = regions.save(new Region(UUID.randomUUID().toString(),
                new DestinationNames("Պատմական", "Historical Region", "Исторический"), 5, null));
        for (String path : List.of(DESTINATIONS + "/" + historical.publicId(),
                DESTINATIONS + "/" + historical.publicId() + "/delete")) {
            mvc.perform(get(path).param("lang", "en").with(user("editor").roles("EDITOR")))
                    .andExpect(status().isOk())
                    .andExpect(content().string(containsString("Unknown creator (historical record)")));
        }
    }

    @Test
    void shouldEnforceRolesCsrfGetSafetyAndDeleteUnreferencedDestinationsWithCovers() throws Exception {
        String region = mvc.perform(destination(DESTINATIONS + "/new", "Cover Region")
                        .file(upload(image("png", 4624, 3472)))
                        .with(user("editor").roles("EDITOR")).with(csrf()))
                .andExpect(status().is3xxRedirection()).andReturn().getResponse().getRedirectedUrl();
        String country = mvc.perform(destination(region + "/countries/new", "Cover Country")
                        .file(upload(image("png", 4624, 3472)))
                        .with(user("editor").roles("EDITOR")).with(csrf()))
                .andExpect(status().is3xxRedirection()).andReturn().getResponse().getRedirectedUrl();
        String subregion = create(country + "/subregions", "Leaf Subregion");

        for (String target : List.of(region, country, subregion)) {
            String deletePath = target + "/delete";
            mvc.perform(get(deletePath)).andExpect(status().is3xxRedirection());
            mvc.perform(get(deletePath).with(user("agent").roles("AGENT"))).andExpect(status().isForbidden());
            mvc.perform(get(deletePath).with(user("editor").roles("EDITOR")).param("lang", "en"))
                    .andExpect(status().isOk());
            mvc.perform(get(deletePath).with(user("both").roles("EDITOR", "AGENT")).param("lang", "en"))
                    .andExpect(status().isOk());
            mvc.perform(post(deletePath).with(user("agent").roles("AGENT")).with(csrf()).param("revision", "x"))
                    .andExpect(status().isForbidden());
            mvc.perform(post(deletePath).with(user("editor").roles("EDITOR")).param("revision", "x"))
                    .andExpect(status().isForbidden());
        }
        // Unblocked leaf confirmation renders CSRF token and GET never deleted anything.
        mvc.perform(get(subregion + "/delete").with(user("editor").roles("EDITOR")).param("lang", "en"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("name=\"_csrf\"")));
        assertThat(editor.subregion(id(region), id(country), id(subregion)).names().en()).isEqualTo("Leaf Subregion");

        String publicRegionCover = "/tours/regions/" + publicId(region) + "/cover";
        String publicCountryCover = "/tours/regions/" + publicId(region) + "/countries/" + publicId(country) + "/cover";
        for (String coverPath : List.of(publicRegionCover, publicCountryCover)) {
            byte[] tile = mvc.perform(get(coverPath)).andExpect(status().isOk())
                    .andReturn().getResponse().getContentAsByteArray();
            assertThat(tile).hasSizeLessThanOrEqualTo(512 * 1024);
            var image = javax.imageio.ImageIO.read(new java.io.ByteArrayInputStream(tile));
            assertThat(image.getWidth()).isEqualTo(640);
            assertThat(image.getHeight()).isEqualTo(481);
        }

        // Delete subregion -> country -> region bottom-up.
        mvc.perform(post(subregion + "/delete").param("revision", revision(subregion + "/delete"))
                        .with(user("both").roles("EDITOR", "AGENT")).with(csrf()))
                .andExpect(redirectedUrl(country));
        mvc.perform(get(subregion).with(user("editor").roles("EDITOR"))).andExpect(status().isNotFound());

        mvc.perform(post(country + "/delete").param("revision", revision(country + "/delete"))
                        .with(user("editor").roles("EDITOR")).with(csrf()))
                .andExpect(redirectedUrl(region));
        mvc.perform(get(country).with(user("editor").roles("EDITOR"))).andExpect(status().isNotFound());
        mvc.perform(get(publicCountryCover)).andExpect(status().isNotFound());

        mvc.perform(post(region + "/delete").param("revision", revision(region + "/delete"))
                        .with(user("editor").roles("EDITOR")).with(csrf()))
                .andExpect(redirectedUrl(DESTINATIONS));
        mvc.perform(get(region).with(user("editor").roles("EDITOR"))).andExpect(status().isNotFound());
        mvc.perform(get(publicRegionCover)).andExpect(status().isNotFound());
    }

    @Test
    void shouldBlockDestinationDeletionForChildrenAssignedToursQuestionnaireMappingsAndReconciliationRecords()
            throws Exception {
        String region = create(DESTINATIONS, "Blocked Region");
        String country = create(region + "/countries", "Blocked Country");
        String subregion = create(country + "/subregions", "Blocked Subregion");

        // Child destinations block region and country deletion (GET hides confirm button; direct POST returns 409).
        mvc.perform(get(region + "/delete").param("lang", "en").with(user("editor").roles("EDITOR")))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Child destinations under this destination")))
                .andExpect(content().string(not(containsString("Delete permanently"))));
        mvc.perform(post(region + "/delete")
                        .param("revision", editor.regionDeletePreview(id(region), TourLanguage.EN).revision())
                        .cookie(new Cookie("language", "en"))
                        .with(user("editor").roles("EDITOR")).with(csrf()))
                .andExpect(status().isConflict())
                .andExpect(content().string(containsString("Child destinations under this destination")));
        mvc.perform(post(country + "/delete")
                        .param("revision", editor.countryDeletePreview(id(region), id(country), TourLanguage.EN).revision())
                        .cookie(new Cookie("language", "en"))
                        .with(user("editor").roles("EDITOR")).with(csrf()))
                .andExpect(status().isConflict())
                .andExpect(content().string(containsString("Child destinations under this destination")));

        // Assigned tour blocks country and subregion deletion.
        long tourId = publish("Assigned Tour");
        String assignPath = assignmentPath(tourId);
        mvc.perform(post(assignPath).param("revision", revision(assignPath))
                        .param("countryIds", publicId(country).toString())
                        .param("subregionIds", publicId(subregion).toString())
                        .with(user("editor").roles("EDITOR")).with(csrf()))
                .andExpect(status().is3xxRedirection());

        mvc.perform(post(subregion + "/delete")
                        .param("revision", editor.subregionDeletePreview(id(region), id(country), id(subregion), TourLanguage.EN).revision())
                        .cookie(new Cookie("language", "en"))
                        .with(user("editor").roles("EDITOR")).with(csrf()))
                .andExpect(status().isConflict())
                .andExpect(content().string(containsString("Tours assigned to this destination")));
        mvc.perform(post(country + "/delete")
                        .param("revision", editor.countryDeletePreview(id(region), id(country), TourLanguage.EN).revision())
                        .cookie(new Cookie("language", "en"))
                        .with(user("editor").roles("EDITOR")).with(csrf()))
                .andExpect(status().isConflict())
                .andExpect(content().string(containsString("Tours assigned to this destination")));

        // Questionnaire option mapping blocks target destination deletion.
        String qRegion = create(DESTINATIONS, "Questionnaire Region");
        var question = new QuestionnaireQuestion("traveler-region", QuestionnaireQuestion.Category.REGION,
                QuestionnaireAnswerType.SINGLE_CHOICE, 1, false, false, "Հ", "Region?", "Р");
        question.addOption("q-target", 1, "Հ", "Q Target", "Ц")
                .assignRegionTarget(regions.findById(id(qRegion)).orElseThrow());
        questions.saveAndFlush(question);
        mvc.perform(post(qRegion + "/delete")
                        .param("revision", editor.regionDeletePreview(id(qRegion), TourLanguage.EN).revision())
                        .cookie(new Cookie("language", "en"))
                        .with(user("editor").roles("EDITOR")).with(csrf()))
                .andExpect(status().isConflict())
                .andExpect(content().string(containsString("Questionnaire option mappings targeting this destination")));
    }

    @Test
    void shouldSerializeConcurrentDestinationEditAndChildCreateAgainstParentDelete() throws Exception {
        // Race 1: Region edit vs region delete.
        String editableRegion = create(DESTINATIONS, "Race Edit Region");
        String editRev = revision(editableRegion);
        String deleteRev = revision(editableRegion + "/delete");
        var startEdit = new CyclicBarrier(2);
        try (var pool = Executors.newFixedThreadPool(2)) {
            var editCall = pool.submit(() -> {
                startEdit.await(5, TimeUnit.SECONDS);
                return mvc.perform(destination(editableRegion, "Edited Name").param("revision", editRev)
                                .with(user("editor").roles("EDITOR")).with(csrf()))
                        .andReturn().getResponse().getStatus();
            });
            var deleteCall = pool.submit(() -> {
                startEdit.await(5, TimeUnit.SECONDS);
                return mvc.perform(post(editableRegion + "/delete").param("revision", deleteRev)
                                .cookie(new Cookie("language", "en"))
                                .with(user("both").roles("EDITOR", "AGENT")).with(csrf()))
                        .andReturn().getResponse().getStatus();
            });
            int editStatus = editCall.get(15, TimeUnit.SECONDS);
            int deleteStatus = deleteCall.get(15, TimeUnit.SECONDS);
            if (editStatus == 302) {
                assertThat(deleteStatus).isEqualTo(409);
                assertThat(editor.region(id(editableRegion)).names().en()).isEqualTo("Edited Name");
            } else {
                assertThat(deleteStatus).isEqualTo(302);
                assertThat(editStatus).isEqualTo(404);
                assertThat(regions.findByPublicId(publicId(editableRegion))).isEmpty();
            }
        }

        // Race 2: Child country creation vs parent region delete.
        String parentRegion = create(DESTINATIONS, "Race Child Region");
        String parentDeleteRev = revision(parentRegion + "/delete");
        var startChild = new CyclicBarrier(2);
        try (var pool = Executors.newFixedThreadPool(2)) {
            var childCall = pool.submit(() -> {
                startChild.await(5, TimeUnit.SECONDS);
                return mvc.perform(destination(parentRegion + "/countries/new", "Racing Country")
                                .with(user("editor").roles("EDITOR")).with(csrf()))
                        .andReturn().getResponse().getStatus();
            });
            var deleteCall = pool.submit(() -> {
                startChild.await(5, TimeUnit.SECONDS);
                return mvc.perform(post(parentRegion + "/delete").param("revision", parentDeleteRev)
                                .cookie(new Cookie("language", "en"))
                                .with(user("both").roles("EDITOR", "AGENT")).with(csrf()))
                        .andReturn().getResponse().getStatus();
            });
            int childStatus = childCall.get(15, TimeUnit.SECONDS);
            int deleteStatus = deleteCall.get(15, TimeUnit.SECONDS);
            if (childStatus == 302) {
                assertThat(deleteStatus).isEqualTo(409);
                assertThat(regions.findByPublicId(publicId(parentRegion))).isPresent();
            } else {
                assertThat(deleteStatus).isEqualTo(302);
                assertThat(childStatus).isEqualTo(404);
                assertThat(regions.findByPublicId(publicId(parentRegion))).isEmpty();
            }
        }
    }

    @Test
    void shouldRenderHistoricalAgentInquiryDetailAfterUnreferencedDestinationIsDeleted() throws Exception {
        String region = create(DESTINATIONS, "Past Region");
        String country = create(region + "/countries", "Past Country");
        long countryId = id(country);

        long inquiryId = jdbc.sql("""
                INSERT INTO inquiry (public_id, submission_uuid, traveler_name)
                VALUES (gen_random_uuid(), :uuid, 'Historical Traveler') RETURNING id
                """).param("uuid", UUID.randomUUID()).query(Long.class).single();
        UUID inquiryPublicId = jdbc.sql("SELECT public_id FROM inquiry WHERE id = :id")
                .param("id", inquiryId).query(UUID.class).single();
        jdbc.sql("""
                        INSERT INTO inquiry_snapshot (inquiry_id, schema_version, payload)
                        VALUES (:id, 5, CAST(:payload AS jsonb))
                        """).param("id", inquiryId)
                .param("payload", "{\"destination\":\"Past Country\",\"destinationKey\":\"country/" + countryId
                        + "\",\"partySize\":2,\"preferredMonth\":\"2027-06\"}")
                .update();
        jdbc.sql("""
                INSERT INTO inquiry_contact (inquiry_id, method, contact_value)
                VALUES (:id, 'EMAIL', 'past@example.com')
                """).param("id", inquiryId).update();
        jdbc.sql("""
                INSERT INTO inquiry_consent (inquiry_id, consented_at, notice_version)
                VALUES (:id, now(), 1)
                """).param("id", inquiryId).update();

        mvc.perform(post(country + "/delete").param("revision", revision(country + "/delete"))
                        .with(user("editor").roles("EDITOR")).with(csrf()))
                .andExpect(redirectedUrl(region));
        mvc.perform(post(region + "/delete").param("revision", revision(region + "/delete"))
                        .with(user("editor").roles("EDITOR")).with(csrf()))
                .andExpect(redirectedUrl(DESTINATIONS));

        mvc.perform(get("/staff/agent/inquiries/" + inquiryPublicId).param("lang", "en")
                        .with(user("agent").roles("AGENT")))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Historical Traveler")))
                .andExpect(content().string(containsString("Past Country")));
    }

    private int raceEdit(CountDownLatch start, String path, String revision, String name) throws Exception {
        assertThat(start.await(5, TimeUnit.SECONDS)).isTrue();
        var result = mvc.perform(destination(path, name).param("revision", revision)
                        .with(user("editor").roles("EDITOR")).with(csrf()))
                .andReturn().getResponse();
        if (result.getStatus() == 409) {
            assertThat(result.getContentAsString()).contains(name, "Reload");
        }
        return result.getStatus();
    }

    private String revision(String path) throws Exception {
        String html = mvc.perform(get(path).param("lang", "en").with(user("editor").roles("EDITOR")))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        var revision = REVISION.matcher(html);
        assertThat(revision.find()).isTrue();
        return revision.group(1);
    }

    private String create(String parent, String name) throws Exception {
        return mvc.perform(destination(parent + "/new", name).with(user("editor").roles("EDITOR")).with(csrf()))
                .andExpect(status().is3xxRedirection()).andReturn().getResponse().getRedirectedUrl();
    }

    private long publish(String title) {
        var tour = tours.save(new TourTemplate(TourPace.RELAXED, Set.of(), Set.of()));
        translations.save(CatalogFixtures.languageEdition(tour, TourLanguage.EN, LanguageEditionStatus.PUBLISHED, title));
        return tour.id();
    }
}
