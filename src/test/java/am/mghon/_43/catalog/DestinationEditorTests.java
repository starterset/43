package am.mghon._43.catalog;

import am.mghon._43.staff.StaffAccountFixtures;
import am.mghon._43.staff.StaffAccountRepository;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockMultipartHttpServletRequestBuilder;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;

import static am.mghon._43.catalog.DestinationCoverUploadTests.image;
import static am.mghon._43.catalog.DestinationCoverUploadTests.upload;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = {
        "inquiry.retention.cron=-",
        "inquiry.submission-secret=test-only-key-with-at-least-32-bytes",
        "inquiry.notifications.scheduled=false"
})
@AutoConfigureMockMvc
@Testcontainers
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
    TourTranslationRepository translations;
    @Autowired
    TagRepository tags;
    @Autowired
    LegacyRegionMappingRepository legacyMappings;
    @Autowired
    DestinationEditorService editor;
    @MockitoBean
    StaffAccountRepository accounts;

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

    private static long id(String path) {
        return Long.parseLong(path.substring(path.lastIndexOf('/') + 1));
    }

    private static String assignmentPath(long tourId) {
        return "/staff/editor/tours/" + tourId + "/countries";
    }

    @BeforeEach
    void staff() {
        when(accounts.findByLogin("editor")).thenReturn(Optional.of(StaffAccountFixtures.editor()));
        when(accounts.findByLogin("both")).thenReturn(Optional.of(StaffAccountFixtures.editorAndAgent()));
        when(accounts.findByLogin("agent")).thenReturn(Optional.of(StaffAccountFixtures.agent()));
    }

    @Test
    void shouldEnforceRolesAndCsrfOnDestinationAndAssignmentRoutes() throws Exception {
        String region = create(DESTINATIONS, "Caucasus");
        String country = create(region + "/countries", "Armenia");
        String subregion = create(country + "/subregions", "Lori");
        String assignment = assignmentPath(publish("Lake tour"));
        for (String path : Set.of(DESTINATIONS, DESTINATIONS + "/new", DESTINATIONS + "/reconciliation", region,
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
    void shouldRenderLocalizedUploadErrorsAndPreserveNames() throws Exception {
        mvc.perform(destination(DESTINATIONS + "/new", "Submitted name").file(upload(image("gif", 10, 10)))
                        .with(user("editor").roles("EDITOR")).with(csrf()))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Upload a JPEG or PNG image.")))
                .andExpect(content().string(containsString("Submitted name")));
        mvc.perform(destination(DESTINATIONS + "/new", "Submitted name")
                        .file(upload(new byte[DestinationCoverUpload.MAX_BYTES + 1]))
                        .with(user("editor").roles("EDITOR")).with(csrf()))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Choose an image no larger than 512 KiB.")));
        mvc.perform(destination(DESTINATIONS + "/new", "Submitted name").file(upload(image("png", 4097, 1)))
                        .with(user("editor").roles("EDITOR")).with(csrf()))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Choose an image within 4096 pixels per side")));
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
                        .param("countryIds", Long.toString(id(armenia)), Long.toString(id(georgia)))
                        .with(user("editor").roles("EDITOR")).with(csrf()))
                .andExpect(status().is3xxRedirection());
        mvc.perform(post(assignment).param("revision", original).with(user("editor").roles("EDITOR")).with(csrf()))
                .andExpect(status().isConflict());
        String publicRegion = "/tours/regions/" + id(region);
        String publicArmenia = publicRegion + "/countries/" + id(armenia);
        String publicGeorgia = publicRegion + "/countries/" + id(georgia);
        for (String path : Set.of(publicArmenia, publicGeorgia)) {
            mvc.perform(get(path).param("lang", "en")).andExpect(content().string(containsString("Lake tour")));
        }

        mvc.perform(destination(armenia, "Armenia").file(upload(image("png", 800, 400)))
                        .param("revision", revision(armenia)).with(user("editor").roles("EDITOR")).with(csrf()))
                .andExpect(status().is3xxRedirection());
        mvc.perform(get(publicArmenia + "/cover")).andExpect(status().isOk()).andExpect(content().contentType("image/png"));
        mvc.perform(get(publicRegion).param("lang", "en"))
                .andExpect(content().string(containsString(publicArmenia + "/cover")));
        mvc.perform(destination(armenia, "Armenia").param("revision", revision(armenia)).param("remove", "true")
                        .with(user("editor").roles("EDITOR")).with(csrf()))
                .andExpect(status().is3xxRedirection());
        mvc.perform(get(publicArmenia + "/cover")).andExpect(status().isNotFound());
        mvc.perform(get(publicRegion).param("lang", "en"))
                .andExpect(content().string(containsString("Armenia")))
                .andExpect(content().string(not(containsString(publicArmenia + "/cover"))));

        mvc.perform(post(assignment).param("revision", revision(assignment))
                        .param("countryIds", Long.toString(id(armenia))).with(user("editor").roles("EDITOR")).with(csrf()))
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
                        .param("countryIds", Long.toString(id(georgia)))
                        .param("subregionIds", Long.toString(id(lori)))
                        .cookie(new Cookie("language", "en"))
                        .with(user("editor").roles("EDITOR")).with(csrf()))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Select existing subregions belonging to the selected countries.")));

        mvc.perform(post(assignment).param("revision", revision(assignment))
                        .param("countryIds", Long.toString(id(armenia)), Long.toString(id(georgia)))
                        .param("subregionIds", Long.toString(id(lori)))
                        .with(user("editor").roles("EDITOR")).with(csrf()))
                .andExpect(status().is3xxRedirection());
        assertThat(editor.assignment(tourId).subregionIds()).containsExactly(id(lori));

        // Dropping Armenia alongside Lori succeeds via safe flush ordering when Georgia remains.
        mvc.perform(post(assignment).param("revision", revision(assignment))
                        .param("countryIds", Long.toString(id(georgia)))
                        .with(user("editor").roles("EDITOR")).with(csrf()))
                .andExpect(status().is3xxRedirection());
        assertThat(editor.assignment(tourId).subregionIds()).isEmpty();

        // Removing the last country of a published tour is rejected.
        mvc.perform(post(assignment).param("revision", revision(assignment))
                        .cookie(new Cookie("language", "en"))
                        .with(user("editor").roles("EDITOR")).with(csrf()))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("A published tour must remain assigned to at least one country.")));
        assertThat(editor.assignment(tourId).countryIds()).containsExactly(id(georgia));

        // Drafts may clear their last assigned country.
        var draftTour = tours.save(new TourTemplate(TourPace.RELAXED, Set.of(), Set.of()));
        translations.save(CatalogFixtures.translation(draftTour, TourLanguage.EN, TranslationStatus.DRAFT, "Draft Tour"));
        String draftAssign = assignmentPath(draftTour.id());
        mvc.perform(post(draftAssign).param("revision", revision(draftAssign))
                        .param("countryIds", Long.toString(id(armenia)))
                        .with(user("editor").roles("EDITOR")).with(csrf()))
                .andExpect(status().is3xxRedirection());
        mvc.perform(post(draftAssign).param("revision", revision(draftAssign))
                        .with(user("editor").roles("EDITOR")).with(csrf()))
                .andExpect(status().is3xxRedirection());
        assertThat(editor.assignment(draftTour.id()).countryIds()).isEmpty();
    }

    @Test
    void shouldRenderAndSaveLegacyRegionReconciliationRequiringCountriesForBroadTags() throws Exception {
        String region = create(DESTINATIONS, "South Caucasus");
        String armenia = create(region + "/countries", "Armenia");
        String lori = create(armenia + "/subregions", "Lori");
        var legacyTag = tags.save(new Tag("caucasus-broad", TagCategory.REGION, "Կովկաս", "Caucasus Wide", "Весь Кавказ"));
        legacyMappings.save(new LegacyRegionMapping(legacyTag));
        var tour = tours.save(new TourTemplate(TourPace.RELAXED, Set.of(legacyTag), Set.of()));
        translations.save(CatalogFixtures.translation(tour, TourLanguage.EN, TranslationStatus.DRAFT, "Broad Legacy Tour"));

        mvc.perform(get(DESTINATIONS + "/reconciliation").param("lang", "en").with(user("editor").roles("EDITOR")))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("lori-region")))
                .andExpect(content().string(containsString("Caucasus Wide")))
                .andExpect(content().string(containsString("Broad Legacy Tour")))
                .andExpect(content().string(containsString("Unresolved")));

        var row = editor.reconciliation(TourLanguage.EN).rows().stream()
                .filter(candidate -> candidate.tagId() == legacyTag.id())
                .findFirst().orElseThrow();
        String postPath = DESTINATIONS + "/reconciliation/" + legacyTag.id();
        mvc.perform(post(postPath).param("revision", row.revision()).param("target", "region:" + id(region))
                        .with(user("editor").roles("EDITOR")).with(csrf()))
                .andExpect(status().is3xxRedirection());
        // Stale revision yields 409 Conflict.
        mvc.perform(post(postPath).param("revision", row.revision()).param("target", "country:" + id(armenia))
                        .with(user("editor").roles("EDITOR")).with(csrf()))
                .andExpect(status().isConflict());

        // Still unresolved for the broad tour until its countries are identified.
        mvc.perform(get(DESTINATIONS + "/reconciliation").param("lang", "en").with(user("editor").roles("EDITOR")))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Assign country")))
                .andExpect(content().string(containsString(assignmentPath(tour.id()))));

        String assignPath = assignmentPath(tour.id());
        mvc.perform(post(assignPath).param("revision", revision(assignPath))
                        .param("countryIds", Long.toString(id(armenia)))
                        .with(user("editor").roles("EDITOR")).with(csrf()))
                .andExpect(status().is3xxRedirection());
        var updatedRow = editor.reconciliation(TourLanguage.EN).rows().stream()
                .filter(candidate -> candidate.tagId() == legacyTag.id())
                .findFirst().orElseThrow();
        assertThat(updatedRow.ready()).isTrue();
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
        translations.save(CatalogFixtures.translation(tour, TourLanguage.EN, TranslationStatus.PUBLISHED, title));
        return tour.id();
    }
}
