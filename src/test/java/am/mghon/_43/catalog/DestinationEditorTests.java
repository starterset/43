package am.mghon._43.catalog;

import am.mghon._43.staff.StaffAccount;
import am.mghon._43.staff.StaffAccountFixtures;
import am.mghon._43.staff.StaffAccountRepository;
import am.mghon._43.staff.StaffAccountService;
import jakarta.servlet.http.Cookie;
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
import org.testcontainers.junit.jupiter.Testcontainers;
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
    RegionRepository regions;
    @Autowired
    LegacyRegionMappingRepository legacyMappings;
    @Autowired
    DestinationEditorService editor;
    @Autowired
    StaffAccountRepository accounts;
    @Autowired
    StaffAccountService staffService;
    @Autowired
    JdbcClient jdbc;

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
        for (String path : List.of(DESTINATIONS + "/" + historical.id(),
                DESTINATIONS + "/" + historical.id() + "/delete")) {
            mvc.perform(get(path).param("lang", "en").with(user("editor").roles("EDITOR")))
                    .andExpect(status().isOk())
                    .andExpect(content().string(containsString("Unknown creator (historical record)")));
        }
    }

    @Test
    void shouldEnforceRolesCsrfGetSafetyAndDeleteUnreferencedDestinationsWithCovers() throws Exception {
        String region = mvc.perform(destination(DESTINATIONS + "/new", "Cover Region")
                        .file(upload(image("png", 100, 100)))
                        .with(user("editor").roles("EDITOR")).with(csrf()))
                .andExpect(status().is3xxRedirection()).andReturn().getResponse().getRedirectedUrl();
        String country = mvc.perform(destination(region + "/countries/new", "Cover Country")
                        .file(upload(image("png", 100, 100)))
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

        String publicRegionCover = "/tours/regions/" + id(region) + "/cover";
        String publicCountryCover = "/tours/regions/" + id(region) + "/countries/" + id(country) + "/cover";
        mvc.perform(get(publicRegionCover)).andExpect(status().isOk());
        mvc.perform(get(publicCountryCover)).andExpect(status().isOk());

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
                        .param("countryIds", Long.toString(id(country)))
                        .param("subregionIds", Long.toString(id(subregion)))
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
        long questionId = jdbc.sql("SELECT id FROM questionnaire_question WHERE question_key = 'traveler-region'")
                .query(Long.class).single();
        jdbc.sql("""
                        INSERT INTO questionnaire_option
                            (question_id, option_key, display_order, label_hy, label_en, label_ru, target_region_id)
                        VALUES (:qId, :optKey, 99, 'Հ', 'Q Target', 'Ц', :regionId)
                        """).param("qId", questionId).param("optKey", "q-target-" + UUID.randomUUID())
                .param("regionId", id(qRegion)).update();
        mvc.perform(post(qRegion + "/delete")
                        .param("revision", editor.regionDeletePreview(id(qRegion), TourLanguage.EN).revision())
                        .cookie(new Cookie("language", "en"))
                        .with(user("editor").roles("EDITOR")).with(csrf()))
                .andExpect(status().isConflict())
                .andExpect(content().string(containsString("Questionnaire option mappings targeting this destination")));

        // Legacy region reconciliation record blocks target destination deletion.
        String recRegion = create(DESTINATIONS, "Reconciliation Region");
        var legacyTag = tags.save(new Tag("rec-block-" + UUID.randomUUID().toString().substring(0, 8),
                TagCategory.REGION, "Հ", "Rec Block", "Блок"));
        legacyMappings.save(new LegacyRegionMapping(legacyTag));
        var row = editor.reconciliation(TourLanguage.EN).rows().stream()
                .filter(candidate -> candidate.tagId() == legacyTag.id())
                .findFirst().orElseThrow();
        mvc.perform(post(DESTINATIONS + "/reconciliation/" + legacyTag.id())
                        .param("revision", row.revision())
                        .param("target", "region:" + id(recRegion))
                        .with(user("editor").roles("EDITOR")).with(csrf()))
                .andExpect(status().is3xxRedirection());
        mvc.perform(post(recRegion + "/delete")
                        .param("revision", editor.regionDeletePreview(id(recRegion), TourLanguage.EN).revision())
                        .cookie(new Cookie("language", "en"))
                        .with(user("editor").roles("EDITOR")).with(csrf()))
                .andExpect(status().isConflict())
                .andExpect(content().string(containsString("Legacy region reconciliation records targeting this destination")));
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
                assertThat(regions.findById(id(editableRegion))).isEmpty();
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
                assertThat(regions.findById(id(parentRegion))).isPresent();
            } else {
                assertThat(deleteStatus).isEqualTo(302);
                assertThat(childStatus).isEqualTo(404);
                assertThat(regions.findById(id(parentRegion))).isEmpty();
            }
        }
    }

    @Test
    void shouldRenderHistoricalAgentInquiryDetailAfterUnreferencedDestinationIsDeleted() throws Exception {
        String region = create(DESTINATIONS, "Past Region");
        String country = create(region + "/countries", "Past Country");
        long countryId = id(country);

        long inquiryId = jdbc.sql("""
                INSERT INTO inquiry (submission_uuid, traveler_name)
                VALUES (:uuid, 'Historical Traveler') RETURNING id
                """).param("uuid", UUID.randomUUID()).query(Long.class).single();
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

        mvc.perform(get("/staff/agent/inquiries/" + inquiryId).param("lang", "en").with(user("agent").roles("AGENT")))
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
        translations.save(CatalogFixtures.translation(tour, TourLanguage.EN, TranslationStatus.PUBLISHED, title));
        return tour.id();
    }
}
