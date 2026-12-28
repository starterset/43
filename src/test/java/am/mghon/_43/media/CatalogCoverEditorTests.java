package am.mghon._43.media;

import am.mghon._43.PostgresIntegrationTest;
import am.mghon._43.catalog.*;
import am.mghon._43.inquiry.Inquiry;
import am.mghon._43.staff.StaffAccountFixtures;
import am.mghon._43.staff.StaffAccountRepository;
import jakarta.persistence.EntityManager;
import jakarta.servlet.http.Cookie;
import org.jsoup.Jsoup;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.BeanUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockMultipartHttpServletRequestBuilder;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.postgresql.PostgreSQLContainer;

import javax.imageio.ImageIO;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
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
class CatalogCoverEditorTests {
    @Container
    static final PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:17-alpine");

    @Autowired
    MockMvc mvc;
    @Autowired
    StaffAccountRepository accounts;
    @Autowired
    EntityManager em;
    @Autowired
    TransactionTemplate transactions;
    @Autowired
    MediaService media;

    @DynamicPropertySource
    static void databaseProperties(DynamicPropertyRegistry properties) {
        properties.add("spring.datasource.url", postgres::getJdbcUrl);
        properties.add("spring.datasource.username", postgres::getUsername);
        properties.add("spring.datasource.password", postgres::getPassword);
    }

    private static MockMultipartHttpServletRequestBuilder update(String shared, String revision, MockMultipartFile file, String tag) {
        var request = multipart(shared);
        if (file != null) {
            request.file(file);
        }
        if (!tag.isEmpty()) {
            request.param("tagIds", tag);
        }
        return request.with(user("editor")).with(csrf()).param("revision", revision).param("order", "10")
                .param("pace", "RELAXED").param("suitableMonths", "5");
    }

    private static MockMultipartHttpServletRequestBuilder review(String shared, String revision, MockMultipartFile file,
                                                                 String token, String tag) {
        return update(shared, revision, file, tag).param("coverAction", "confirm").param("coverConfirmation", token)
                .param("coverReview[EN].acknowledged", "true").param("coverReview[RU].acknowledged", "true")
                .param("coverReview[EN].altText", "Updated alt").param("coverReview[EN].caption", "New caption");
    }

    private long id(String shared) {
        String identifier = shared.substring(shared.lastIndexOf('/') + 1);
        if (shared.startsWith("/staff/editor/tours/")) {
            UUID publicId = UUID.fromString(identifier);
            return em.createQuery("select tour.id from TourTemplate tour where tour.publicId = :publicId", Long.class)
                    .setParameter("publicId", publicId).getSingleResult();
        }
        if (shared.startsWith("/staff/editor/services/")) {
            UUID publicId = UUID.fromString(identifier);
            return em.createQuery("select service.id from ServiceTemplate service where service.publicId = :publicId",
                            Long.class)
                    .setParameter("publicId", publicId).getSingleResult();
        }
        return Long.parseLong(identifier);
    }

    private static MockMultipartHttpServletRequestBuilder create(String path, String key, String formId,
                                                                 MockMultipartFile file) {
        return create(path, key, formId, file, "32");
    }

    private static MockMultipartHttpServletRequestBuilder create(String path, String key, String formId,
                                                                 MockMultipartFile file, String x) {
        var request = multipart(path).file(file);
        request.with(user("editor")).with(csrf()).param("serviceKey", key).param("order", "10")
                .param("pace", "RELAXED").param("suitableMonths", "5")
                .param("coverFormId", formId).param("crop.x", x).param("crop.y", "9").param("crop.width", "1280");
        return request;
    }

    private static MockMultipartFile cover(Color color) throws Exception {
        var image = new BufferedImage(4624, 3472, BufferedImage.TYPE_INT_RGB);
        var graphics = image.createGraphics();
        graphics.setColor(color);
        graphics.fillRect(0, 0, image.getWidth(), image.getHeight());
        graphics.setColor(Color.GREEN);
        graphics.fillRect(0, 0, 32, image.getHeight());
        graphics.dispose();
        var bytes = new ByteArrayOutputStream();
        ImageIO.write(image, "png", bytes);
        return new MockMultipartFile("cover", "cover.png", "image/png", bytes.toByteArray());
    }

    @BeforeEach
    void setUpEditor() {
        if (accounts.findByLogin("editor").isEmpty()) {
            accounts.save(StaffAccountFixtures.editor());
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"services", "tours"})
    void shouldCreateTheOwnerOnlyAfterApprovingItsCroppedCover(String section) throws Exception {
        String root = "/staff/editor/" + section;
        String create = section.equals("services") ? root : root + "/new";
        var formPage = Jsoup.parse(editorPage(root + "/new"));
        var coverControls = formPage.selectFirst("[data-cover-controls]");
        assertThat(coverControls).isNotNull();
        assertThat(coverControls.select("[data-cover-save]")).isEmpty();
        assertThat(formPage.select(".staff-form-footer [data-cover-save]")).hasSize(1);
        assertThat(formPage.select("form button[name=coverAction][value=preview]")).hasSize(1);
        assertThat(formPage.select("details[data-crop-coordinates]")).hasSize(1);
        assertThat(formPage.selectFirst("details[data-crop-coordinates]").hasAttr("open")).isFalse();
        assertThat(formPage.select("details[data-crop-coordinates] [data-crop-x], "
                + "details[data-crop-coordinates] [data-crop-y], details[data-crop-coordinates] [data-crop-width]"))
                .hasSize(3);
        assertThat(formPage.select("canvas[data-crop-frame][role=img][aria-live=polite]"
                + "[aria-describedby=cover-crop-readout]")).hasSize(1);
        assertThat(formPage.select("[data-crop-readout][aria-live=polite]")).hasSize(1);
        assertThat(formPage.select("form button:not([type=submit]):not([type=button])")).isEmpty();
        String formId = formPage.select("input[name=coverFormId]").val();
        assertThat(formId).isNotBlank();
        String key = "cover-" + UUID.randomUUID();
        MockMultipartFile file = cover(Color.RED);
        long ownerCount = ownerCount(section);
        var invalid = new MockMultipartFile("cover", "bad.gif", "image/gif", new byte[]{1});
        var invalidPage = Jsoup.parse(mvc.perform(create(create, key, formId, invalid)
                        .cookie(new Cookie("language", "ru")))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Выберите изображение в формате JPEG или PNG.")))
                .andReturn().getResponse().getContentAsString());
        var coverInput = invalidPage.selectFirst("#cover");
        assertThat(coverInput.attr("aria-invalid")).isEqualTo("true");
        assertThat(coverInput.attr("aria-describedby")).contains("cover-help", "cover-error");
        assertThat(coverInput.hasAttr("aria-errormessage")).isFalse();
        mvc.perform(create(create, key, formId, file, "9999").cookie(new Cookie("language", "en")))
                .andExpect(status().isOk()).andExpect(content().string(containsString("Choose a 16:9 crop")));
        assertThat(ownerCount(section)).isEqualTo(ownerCount);
        var preview = mvc.perform(create(create, key, formId, file, "0").param("coverAction", "preview"))
                .andExpect(status().isOk()).andReturn().getResponse();
        String firstToken = Jsoup.parse(preview.getContentAsString()).select("input[name=coverConfirmation]").val();
        assertThat(firstToken).matches("[0-9a-f]{64}");

        var changedCrop = mvc.perform(create(create, key, formId, file)
                        .param("coverAction", "confirm").param("coverConfirmation", firstToken))
                .andExpect(status().isOk()).andReturn().getResponse();
        var page = Jsoup.parse(changedCrop.getContentAsString());
        String token = page.select("input[name=coverConfirmation]").val();
        assertThat(token).matches("[0-9a-f]{64}").isNotEqualTo(firstToken);
        String previewUrl = page.select("[data-cover-preview] img").attr("src");
        assertThat(token).isNotBlank();
        var pending = mvc.perform(get(previewUrl).with(user("editor"))).andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "private, no-store")).andReturn().getResponse();
        var cropped = ImageIO.read(new ByteArrayInputStream(pending.getContentAsByteArray()));
        assertThat(cropped.getWidth()).isEqualTo(1280);
        assertThat(cropped.getHeight()).isEqualTo(720);
        var firstPixel = new Color(cropped.getRGB(4, 100));
        assertThat(firstPixel.getRed()).isGreaterThan(200);
        assertThat(firstPixel.getGreen()).isLessThan(30);

        assertThat(ownerCount(section)).isEqualTo(ownerCount);
        var created = mvc.perform(create(create, key, formId, file)
                        .param("coverAction", "confirm").param("coverConfirmation", token))
                .andExpect(status().is3xxRedirection()).andReturn().getResponse();
        String privateCover = Jsoup.parse(editorPage(created.getRedirectedUrl()))
                .select("img[src^=/staff/editor/media/]").attr("src");
        assertThat(privateCover).isNotBlank();
        var stored = mvc.perform(get(privateCover).with(user("editor"))).andExpect(status().isOk())
                .andReturn().getResponse();
        assertThat(stored.getContentAsByteArray()).isEqualTo(pending.getContentAsByteArray());
    }

    @ParameterizedTest
    @ValueSource(strings = {"services", "tours"})
    void shouldReplaceAPublishedCoverAfterReviewAndHideItAfterLastWithdrawal(String section) throws Exception {
        String shared = createCoveredOwner(section);
        long id = id(shared);
        String tag = section.equals("tours") ? interestTag(shared) : "";
        fixturePublishedTranslations(section, shared);
        var before = currentCover(shared);
        if (section.equals("tours")) {
            assertMissing(before.publicUrl());
            assignCountry(id);
        }
        mvc.perform(get(before.publicUrl())).andExpect(status().isOk());
        String delete = shared + "/delete";
        String deleteRevision = revision(delete);
        String revision = revision(shared);

        var replacement = cover(Color.BLUE);
        var proposed = mvc.perform(update(shared, revision, replacement, tag).param("coverAction", "preview"))
                .andExpect(status().isOk()).andReturn().getResponse();
        var preview = Jsoup.parse(proposed.getContentAsString());
        assertThat(preview.select("[data-cover-language]").eachAttr("data-cover-language"))
                .containsExactlyInAnyOrder("EN", "RU");
        String token = preview.select("input[name=coverConfirmation]").val();

        var unacknowledged = mvc.perform(update(shared, revision, replacement, tag).param("coverAction", "confirm")
                        .param("coverConfirmation", token).cookie(new Cookie("language", "en"))
                        .param("coverReview[EN].acknowledged", "true"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Acknowledge every published language")))
                .andReturn().getResponse();
        assertThat(currentCover(shared)).isEqualTo(before);

        String refreshed = Jsoup.parse(unacknowledged.getContentAsString())
                .select("input[name=coverConfirmation]").val();
        var revisedText = mvc.perform(review(shared, revision, replacement, refreshed, tag))
                .andExpect(status().isOk()).andReturn().getResponse();
        String reviewedToken = Jsoup.parse(revisedText.getContentAsString())
                .select("input[name=coverConfirmation]").val();
        mvc.perform(review(shared, revision, replacement, reviewedToken, tag)).andExpect(redirectedUrl(shared));
        var after = currentCover(shared);
        assertThat(after.imageId()).isEqualTo(before.imageId());
        assertThat(after.digest()).isNotEqualTo(before.digest());
        assertThat(media.altText(after.imageId(), TourLanguage.EN)).isEqualTo("Updated alt");
        var text = em.find(MediaTranslation.class, new MediaTranslation.Id(after.imageId(), TourLanguage.EN));
        assertThat(text.caption).isEqualTo("New caption");
        assertThat(em.find(MediaVariantPayload.class, before.payloadId())).isNull();
        assertMissing(before.publicUrl());

        var stale = mvc.perform(review(shared, revision, replacement, reviewedToken, tag)
                        .cookie(new Cookie("language", "en")))
                .andExpect(status().isConflict()).andReturn().getResponse();
        var staleForm = Jsoup.parse(stale.getContentAsString()).select("[data-cover-form]");
        assertThat(staleForm.select("#editor-domain-error").text()).contains("Reload the page");
        assertThat(staleForm.select("textarea[name='coverReview[EN].caption']").text()).isEqualTo("New caption");

        mvc.perform(post(delete).with(user("editor")).with(csrf()).param("revision", deleteRevision))
                .andExpect(status().isConflict());

        withdraw(shared, "EN");
        mvc.perform(get(after.publicUrl())).andExpect(status().isOk());
        withdraw(shared, "RU");
        mvc.perform(get(after.publicUrl()).header("If-None-Match", String.format("\"%s\"", after.digest())))
                .andExpect(status().isNotFound()).andExpect(header().string("Cache-Control", "no-store"));
        mvc.perform(get(after.previewUrl()).with(user("editor"))).andExpect(status().isOk());

        mvc.perform(update(shared + "/media/cover/remove", revision(shared), null, tag))
                .andExpect(redirectedUrl(shared));
        assertRemoved(after.imageId());
    }

    @ParameterizedTest
    @ValueSource(strings = {"services", "tours"})
    void shouldKeepMediaWhenInquiryBlocksDeletionAndCascadeWhenOwnerCanBeDeleted(String section) throws Exception {
        String shared = createCoveredOwner(section);
        var cover = currentCover(shared);
        String delete = shared + "/delete";
        Inquiry inquiry = transactions.execute(_ -> {
            em.persist(new MediaTranslation(em.getReference(MediaImage.class, cover.imageId()),
                    TourLanguage.EN, "Cover", null));
            var linked = BeanUtils.instantiateClass(Inquiry.class);
            ReflectionTestUtils.setField(linked, "publicId", UUID.randomUUID());
            ReflectionTestUtils.setField(linked, "submissionUuid", UUID.randomUUID());
            ReflectionTestUtils.setField(linked, "travelerName", "Traveler");
            ReflectionTestUtils.setField(linked, section.equals("services") ? "serviceId" : "tourTemplateId", id(shared));
            em.persist(linked);
            return linked;
        });
        mvc.perform(post(delete).with(user("editor")).with(csrf()).param("revision", revision(delete)))
                .andExpect(status().isConflict());
        mvc.perform(get(cover.previewUrl()).with(user("editor"))).andExpect(status().isOk());

        transactions.executeWithoutResult(_ -> em.remove(em.merge(inquiry)));
        mvc.perform(post(delete).with(user("editor")).with(csrf()).param("revision", revision(delete)))
                .andExpect(redirectedUrl(shared.substring(0, shared.lastIndexOf('/'))));
        assertRemoved(cover.imageId());
        mvc.perform(get(cover.previewUrl()).with(user("editor"))).andExpect(status().isNotFound());
    }

    private String createCoveredOwner(String section) throws Exception {
        String root = "/staff/editor/" + section;
        String create = section.equals("services") ? root : root + "/new";
        String key = "cover-" + UUID.randomUUID();
        String formId = UUID.randomUUID().toString();
        var file = cover(Color.RED);
        var preview = mvc.perform(create(create, key, formId, file))
                .andExpect(status().isOk()).andReturn().getResponse();
        var token = Jsoup.parse(preview.getContentAsString()).select("input[name=coverConfirmation]").val();
        return mvc.perform(create(create, key, formId, file)
                        .param("coverAction", "confirm").param("coverConfirmation", token))
                .andExpect(status().is3xxRedirection()).andReturn().getResponse().getRedirectedUrl();
    }

    private String revision(String path) throws Exception {
        return Jsoup.parse(editorPage(path)).select("input[name=revision]").val();
    }

    private MediaService.VariantMetadata currentCover(String shared) throws Exception {
        String url = Jsoup.parse(editorPage(shared)).select("img[src^=/staff/editor/media/]").attr("src");
        String[] segments = url.split("/");
        return media.preview(UUID.fromString(segments[segments.length - 2]), MediaVariantKind.DETAIL).orElseThrow();
    }

    private void assertMissing(String url) throws Exception {
        mvc.perform(get(url)).andExpect(status().isNotFound())
                .andExpect(header().string("Cache-Control", "no-store"));
    }

    private void assertRemoved(long id) {
        assertThat(em.find(MediaImage.class, id)).isNull();
        assertThat(em.find(MediaTranslation.class, new MediaTranslation.Id(id, TourLanguage.EN))).isNull();
        assertThat(em.find(MediaTranslation.class, new MediaTranslation.Id(id, TourLanguage.RU))).isNull();
        assertThat(em.createQuery("select count(v) from MediaVariant v where v.image.id = :id", Long.class)
                .setParameter("id", id).getSingleResult()).isZero();
        assertThat(em.createQuery("select count(p) from MediaVariantPayload p where p.imageId = :id", Long.class)
                .setParameter("id", id).getSingleResult()).isZero();
    }

    private long ownerCount(String section) {
        return section.equals("services")
                ? em.createQuery("select count(s) from ServiceTemplate s", Long.class).getSingleResult()
                : em.createQuery("select count(t) from TourTemplate t", Long.class).getSingleResult();
    }

    private void fixturePublishedTranslations(String section, String shared) throws Exception {
        if (section.equals("services")) {
            for (TourLanguage language : Set.of(TourLanguage.EN, TourLanguage.RU)) {
                String translation = shared + "/translations/" + language;
                mvc.perform(post(translation).with(user("editor")).with(csrf()).param("revision", revision(translation))
                                .param("title", "Title").param("summary", "Summary")
                                .param("description", "Description").param("callToAction", "CTA"))
                        .andExpect(redirectedUrl(translation));
                mvc.perform(post(translation + "/publish").with(user("editor")).with(csrf())
                                .param("revision", revision(translation)))
                        .andExpect(redirectedUrl(translation));
            }
            return;
        }
        // Simulate a published row without an assignment to exercise the independent public-media gate.
        transactions.executeWithoutResult(_ -> {
            var tour = em.getReference(TourTemplate.class, id(shared));
            for (TourLanguage language : Set.of(TourLanguage.EN, TourLanguage.RU)) {
                em.persist(new TourTranslation(tour, language, TranslationStatus.PUBLISHED,
                        "Title", "Summary", "Audience", "Experience", "Itinerary"));
            }
        });
    }

    private String interestTag(String shared) throws Exception {
        String tag = transactions.execute(_ -> {
            var interest = new Tag("interest-" + UUID.randomUUID());
            em.persist(interest);
            return interest.publicId().toString();
        });
        mvc.perform(update(shared, revision(shared), null, tag)).andExpect(redirectedUrl(shared));
        return tag;
    }

    private void assignCountry(long id) {
        transactions.executeWithoutResult(_ -> {
            var names = new DestinationNames("Name", "Name", "Name");
            var region = new Region("cover-" + UUID.randomUUID(), names, 0, null);
            em.persist(region);
            var country = new Country(region, "country", names, 0, null);
            em.persist(country);
            em.find(TourTemplate.class, id).assignCountries(Set.of(country));
        });
    }

    private void withdraw(String shared, String language) throws Exception {
        String translation = shared + "/translations/" + language;
        mvc.perform(post(translation + "/withdraw").with(user("editor")).with(csrf())
                        .param("revision", revision(translation)))
                .andExpect(redirectedUrl(translation));
    }

    private String editorPage(String path) throws Exception {
        return mvc.perform(get(path).with(user("editor"))).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
    }
}
