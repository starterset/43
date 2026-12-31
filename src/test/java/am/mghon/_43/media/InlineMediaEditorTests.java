package am.mghon._43.media;

import am.mghon._43.PostgresIntegrationTest;
import am.mghon._43.catalog.TourLanguage;
import am.mghon._43.staff.StaffAccountFixtures;
import am.mghon._43.staff.StaffAccountRepository;
import jakarta.persistence.EntityManager;
import jakarta.servlet.http.Cookie;
import org.jsoup.Jsoup;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.MockMultipartHttpServletRequestBuilder;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.postgresql.PostgreSQLContainer;

import javax.imageio.ImageIO;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.time.LocalDate;
import java.util.*;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = {
        "inquiry.retention.cron=-",
        "inquiry.submission-secret=test-only-key-with-at-least-32-bytes",
        "inquiry.notifications.scheduled=false"
})
@AutoConfigureMockMvc
@PostgresIntegrationTest
class InlineMediaEditorTests {
    @Container
    static final PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:17-alpine");
    private static final String BLOG = "/staff/editor/blog";
    private static final String EDITOR = "editor";
    private static final LocalDate DATE = LocalDate.of(2030, 1, 1);

    @Autowired
    MockMvc mvc;
    @Autowired
    EntityManager entityManager;
    @Autowired
    StaffAccountRepository staffAccounts;
    @Autowired
    MediaService media;
    @Autowired
    InlineCaptionConflicts captionConflicts;
    MockHttpSession session;

    @DynamicPropertySource
    static void databaseProperties(DynamicPropertyRegistry properties) {
        properties.add("spring.datasource.url", postgres::getJdbcUrl);
        properties.add("spring.datasource.username", postgres::getUsername);
        properties.add("spring.datasource.password", postgres::getPassword);
    }

    private static Map<Long, String> pendingCaptions(List<Long> imageIds) {
        var captions = new LinkedHashMap<Long, String>();
        for (int index = 0; index < imageIds.size(); index++) {
            captions.put(imageIds.get(index), "Pending caption " + (index + 1));
        }
        return captions;
    }

    private static MockMultipartFile replacementFile(String filename, Color color) throws Exception {
        return replacementFile(filename, color, "bodyReplacementFile");
    }

    private static MockMultipartFile replacementFile(String filename, Color color, String field) throws Exception {
        var image = new BufferedImage(800, 600, BufferedImage.TYPE_INT_RGB);
        var graphics = image.createGraphics();
        try {
            graphics.setColor(color);
            graphics.fillRect(0, 0, image.getWidth(), image.getHeight());
        } finally {
            graphics.dispose();
        }
        var bytes = new ByteArrayOutputStream();
        ImageIO.write(image, "png", bytes);
        return new MockMultipartFile(field, filename, "image/png", bytes.toByteArray());
    }

    private String languageEditionPath(long articleId, TourLanguage language) {
        return BLOG + "/" + publicId(articleId) + "/article/" + language.name();
    }

    private UUID publicId(long articleId) {
        return entityManager.createQuery("select article.publicId from BlogArticle article where article.id = :id",
                        UUID.class)
                .setParameter("id", articleId).getSingleResult();
    }

    private UUID imagePublicId(long imageId) {
        return entityManager.createQuery("select image.publicId from MediaImage image where image.id = :id", UUID.class)
                .setParameter("id", imageId).getSingleResult();
    }

    @BeforeEach
    void setUpEditor() {
        session = new MockHttpSession();
        if (staffAccounts.findByLogin(EDITOR).isEmpty()) {
            staffAccounts.save(StaffAccountFixtures.editor());
        }
    }

    @Test
    void shouldShowUuidMarkerSyntaxInEverySupportedLanguage() throws Exception {
        long articleId = createArticle();
        var locales = Map.of(TourLanguage.HY, Locale.forLanguageTag("hy"), TourLanguage.EN, Locale.ENGLISH,
                TourLanguage.RU, Locale.forLanguageTag("ru"));

        for (var entry : locales.entrySet()) {
            String html = mvc.perform(get(languageEditionPath(articleId, entry.getKey())).with(user(EDITOR))
                            .locale(entry.getValue()).session(session))
                    .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();

            assertThat(Jsoup.parse(html).text()).contains("[image:6c81e592-51ba-4c54-9eb3-88e784f3e758]")
                    .doesNotContain("[image:184]");
        }
    }

    @Test
    void shouldRetainUuidKeyedFieldsOnceAfterAStaleGalleryAction() throws Exception {
        Fixture fixture = createPublishedFixture();
        Map<Long, String> captions = pendingCaptions(fixture.imageIds());
        String body = "<p>Article body</p>" + fixture.imageIds().stream()
                .map(imageId -> "<p>[image:" + imagePublicId(imageId) + "]</p>")
                .collect(java.util.stream.Collectors.joining());
        UUID selectedImage = imagePublicId(fixture.imageIds().getFirst());
        var request = post(fixture.english() + "/gallery/" + selectedImage + "/UP")
                .with(user(EDITOR)).with(csrf()).locale(Locale.ENGLISH).cookie(new Cookie("language", "en"))
                .session(session).param("revision", "stale-revision").param("title", "English story")
                .param("summary", "English story summary").param("body", body);
        for (int index = 0; index < fixture.imageIds().size(); index++) {
            long imageId = fixture.imageIds().get(index);
            UUID publicId = imagePublicId(imageId);
            request.param("inlineAltTexts[" + publicId + "]", "English alt " + (index + 1))
                    .param("inlineCaptions[" + publicId + "]", captions.get(imageId));
        }

        var result = mvc.perform(request).andExpect(status().isConflict()).andReturn();
        var page = Jsoup.parse(result.getResponse().getContentAsString());

        for (long imageId : fixture.imageIds()) {
            UUID publicId = imagePublicId(imageId);
            assertThat(page.select("input[name='inlineAltTexts[" + publicId + "]']")).hasSize(1);
            var caption = page.select("input[name='inlineCaptions[" + publicId + "]']");
            assertThat(caption).hasSize(1);
            assertThat(caption.first().val()).isEqualTo(captions.get(imageId));
        }
        assertThat(page.selectFirst("textarea[name=body]").text()).contains("[image:" + selectedImage + "]");
    }

    @Test
    void shouldRenderEachReplacementInputInsideItsGalleryCard() throws Exception {
        Fixture fixture = createPublishedFixture();
        var page = Jsoup.parse(mvc.perform(get(fixture.english()).with(user(EDITOR)).locale(Locale.ENGLISH)
                        .cookie(new Cookie("language", "en")).session(session))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());

        var gallery = page.selectFirst("#inline-gallery");
        assertThat(gallery).isNotNull();
        var uploadPanel = gallery.selectFirst("[data-inline-upload-panel]");
        var firstCard = gallery.selectFirst(".gallery-item-card");
        assertThat(uploadPanel).isNotNull();
        assertThat(firstCard).isNotNull();
        assertThat(gallery.children().indexOf(uploadPanel)).isLessThan(gallery.children().indexOf(firstCard));
        assertThat(page.select("#bodyReplacementFile")).isEmpty();

        for (long imageId : fixture.imageIds()) {
            String publicId = imagePublicId(imageId).toString();
            var card = page.selectFirst(".gallery-item-card[data-image-id='" + publicId + "']");
            assertThat(card).isNotNull();
            assertThat(card.select("input[type=file][name='bodyReplacementFiles[" + publicId + "]']"))
                    .hasSize(1);
        }
        assertThat(page.select("button:not([type])")).isEmpty();
        List<String> ids = page.select("[id]").eachAttr("id");
        assertThat(new HashSet<>(ids)).hasSize(ids.size());
    }

    @Test
    void shouldReplaceTheImageSelectedByItsCardInAMultiImageGallery() throws Exception {
        Fixture fixture = createPublishedFixture();
        long firstImageId = fixture.imageIds().getFirst();
        long targetImageId = fixture.imageIds().getLast();
        String firstDigest = media.articleBodyImages(fixture.articleId(), TourLanguage.EN).getFirst().sourceDigest();
        String targetDigest = media.articleBodyImages(fixture.articleId(), TourLanguage.EN).getLast().sourceDigest();

        var previewRequest = replacementRequest(fixture, targetImageId, revision(fixture.english()), Color.BLUE,
                "preview", null, pendingCaptions(fixture.imageIds()), Map.of(), session);
        previewRequest.file(replacementFile("untargeted.png", Color.MAGENTA,
                "bodyReplacementFiles[" + imagePublicId(firstImageId) + "]"));
        var preview = mvc.perform(previewRequest)
                .andExpect(status().isOk()).andReturn();
        var previewPage = Jsoup.parse(preview.getResponse().getContentAsString());
        String confirmation = previewPage.select("input[name=bodyReplacementConfirmation]").val();
        Map<TourLanguage, ReviewInput> review = Map.of(
                TourLanguage.EN, new ReviewInput(
                        previewPage.select("input[name='bodyReplacementReview[EN].altText']").val(),
                        previewPage.select("input[name='bodyReplacementReview[EN].caption']").val(), true),
                TourLanguage.HY, new ReviewInput(
                        previewPage.select("input[name='bodyReplacementReview[HY].altText']").val(),
                        previewPage.select("input[name='bodyReplacementReview[HY].caption']").val(), true));

        mvc.perform(replacementRequest(fixture, targetImageId, revision(fixture.english()), Color.BLUE,
                        "confirm", confirmation, pendingCaptions(fixture.imageIds()), review, session))
                .andExpect(status().isOk());

        var images = media.articleBodyImages(fixture.articleId(), TourLanguage.EN);
        assertThat(images.getFirst().imageId()).isEqualTo(firstImageId);
        assertThat(images.getFirst().sourceDigest()).isEqualTo(firstDigest);
        assertThat(images.getLast().imageId()).isEqualTo(targetImageId);
        assertThat(images.getLast().sourceDigest()).isNotEqualTo(targetDigest);
    }

    @Test
    void shouldConfirmReplacementAfterAcknowledgingDisplayedReview() throws Exception {
        Fixture fixture = createPublishedFixture();
        long imageId = fixture.imageIds().getFirst();
        var originalImage = media.articleBodyImages(fixture.articleId(), TourLanguage.EN).getFirst();
        UUID publicImageId = originalImage.publicId();
        String oldDigest = originalImage.sourceDigest();
        Map<Long, String> pendingCaptions = pendingCaptions(fixture.imageIds());

        var preview = mvc.perform(replacementRequest(fixture, imageId, revision(fixture.english()), Color.BLUE,
                        "preview", null, pendingCaptions, Map.of(), session))
                .andExpect(status().isOk()).andReturn();
        var previewPage = Jsoup.parse(preview.getResponse().getContentAsString());
        String confirmation = previewPage.select("input[name=bodyReplacementConfirmation]").val();
        Map<TourLanguage, ReviewInput> review = Map.of(
                TourLanguage.EN, new ReviewInput(
                        previewPage.select("input[name='bodyReplacementReview[EN].altText']").val(),
                        previewPage.select("input[name='bodyReplacementReview[EN].caption']").val(), true),
                TourLanguage.HY, new ReviewInput(
                        previewPage.select("input[name='bodyReplacementReview[HY].altText']").val(),
                        previewPage.select("input[name='bodyReplacementReview[HY].caption']").val(), true));

        var confirmed = mvc.perform(replacementRequest(fixture, imageId, revision(fixture.english()), Color.BLUE,
                        "confirm", confirmation, pendingCaptions, review, session))
                .andExpect(status().isOk()).andReturn();
        assertThat(Jsoup.parse(confirmed.getResponse().getContentAsString()).text())
                .contains("The photograph was replaced");

        var replacedImage = media.articleBodyImages(fixture.articleId(), TourLanguage.EN).getFirst();
        assertThat(replacedImage.imageId()).isEqualTo(imageId);
        assertThat(replacedImage.publicId()).isEqualTo(publicImageId);
        assertThat(replacedImage.sourceDigest()).isNotEqualTo(oldDigest);
        assertThat(replacedImage.altText()).isEqualTo(review.get(TourLanguage.EN).altText());
        assertThat(replacedImage.caption()).isEqualTo(review.get(TourLanguage.EN).caption());
    }

    @Test
    void shouldReviewAndConfirmReplacementWithoutChangingImageIdentityOrPendingCaptions() throws Exception {
        Fixture fixture = createPublishedFixture();
        long imageId = fixture.imageIds().getFirst();
        long duplicateId = fixture.imageIds().getLast();
        var originalImage = media.articleBodyImages(fixture.articleId(), TourLanguage.EN).getFirst();
        UUID publicImageId = originalImage.publicId();
        String oldDigest = originalImage.sourceDigest();
        String oldDeliveryUrl = originalImage.variants().stream()
                .filter(variant -> variant.kind() == MediaVariantKind.INLINE_SMALL)
                .findFirst().orElseThrow().publicUrl();
        Map<Long, String> pendingCaptions = pendingCaptions(fixture.imageIds());

        var duplicate = mvc.perform(replacementRequest(fixture, imageId, revision(fixture.english()), Color.GREEN,
                        "preview", null, pendingCaptions, Map.of(), session))
                .andExpect(status().isOk()).andReturn();
        assertThat(Jsoup.parse(duplicate.getResponse().getContentAsString()).text())
                .contains("This file matches an image already in this gallery");
        assertThat(Jsoup.parse(duplicate.getResponse().getContentAsString())
                .select("[data-body-replacement-language]")).hasSize(2);

        var firstPreview = mvc.perform(replacementRequest(fixture, imageId, revision(fixture.english()), Color.BLUE,
                        "preview", null, pendingCaptions, Map.of(), session))
                .andExpect(status().isOk()).andReturn();
        var firstPage = Jsoup.parse(firstPreview.getResponse().getContentAsString());
        assertThat(firstPage.select("[data-body-replacement-language]")
                .eachAttr("data-body-replacement-language")).containsExactly("EN", "HY");
        assertThat(firstPage.select("input[name='bodyReplacementReview[EN].altText']").val())
                .isEqualTo("English alt 1");
        assertThat(firstPage.select("input[name='bodyReplacementReview[HY].altText']").val())
                .isEqualTo("Armenian alt 1");
        String firstToken = firstPage.select("input[name=bodyReplacementConfirmation]").val();

        Map<TourLanguage, ReviewInput> review = Map.of(
                TourLanguage.EN, new ReviewInput("Updated English alt", "Reviewed English caption", true),
                TourLanguage.HY, new ReviewInput("Updated Armenian alt", "Reviewed Armenian caption", true));
        var refreshedPreview = mvc.perform(replacementRequest(fixture, imageId, revision(fixture.english()),
                        Color.BLUE, "preview", firstToken, pendingCaptions, review, session))
                .andExpect(status().isOk()).andReturn();
        var refreshedPage = Jsoup.parse(refreshedPreview.getResponse().getContentAsString());
        assertThat(refreshedPage.select("input[name='bodyReplacementReview[EN].caption']").val())
                .isEqualTo("Reviewed English caption");
        String confirmation = refreshedPage.select("input[name=bodyReplacementConfirmation]").val();

        var confirmed = mvc.perform(replacementRequest(fixture, imageId, revision(fixture.english()), Color.BLUE,
                        "confirm", confirmation, pendingCaptions, review, session))
                .andExpect(status().isOk()).andReturn();
        var confirmedPage = Jsoup.parse(confirmed.getResponse().getContentAsString());
        assertThat(confirmedPage.text()).contains("The photograph was replaced");
        assertThat(confirmedPage.select("input[name='inlineCaptions[" + imagePublicId(imageId) + "]']").val())
                .isEqualTo(pendingCaptions.get(imageId));
        assertThat(confirmedPage.select("[data-caption-conflict]")).hasSize(1);
        assertThat(confirmedPage.select("[data-caption-conflict] img[width=48][height=48]"))
                .hasSize(1);

        var englishImages = media.articleBodyImages(fixture.articleId(), TourLanguage.EN);
        var armenianImages = media.articleBodyImages(fixture.articleId(), TourLanguage.HY);
        assertThat(englishImages).extracting(MediaService.BodyImage::imageId).contains(imageId, duplicateId);
        assertThat(englishImages.getFirst().imageId()).isEqualTo(imageId);
        assertThat(englishImages.getFirst().publicId()).isEqualTo(publicImageId);
        assertThat(englishImages.getFirst().sourceDigest()).isNotEqualTo(oldDigest);
        assertThat(englishImages.getFirst().altText()).isEqualTo("Updated English alt");
        assertThat(englishImages.getFirst().caption()).isEqualTo("Reviewed English caption");
        assertThat(armenianImages.getFirst().imageId()).isEqualTo(imageId);
        assertThat(armenianImages.getFirst().altText()).isEqualTo("Updated Armenian alt");
        assertThat(armenianImages.getFirst().caption()).isEqualTo("Reviewed Armenian caption");
        String newDeliveryUrl = englishImages.getFirst().variants().stream()
                .filter(variant -> variant.kind() == MediaVariantKind.INLINE_SMALL)
                .findFirst().orElseThrow().publicUrl();
        assertThat(newDeliveryUrl).contains("/" + publicImageId + "/").isNotEqualTo(oldDeliveryUrl);
        mvc.perform(get(oldDeliveryUrl)).andExpect(status().isNotFound());
        mvc.perform(get(newDeliveryUrl)).andExpect(status().isOk());
        String savedBody = mvc.perform(get(fixture.english()).with(user(EDITOR)).session(session)
                        .locale(Locale.ENGLISH))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        assertThat(savedBody).contains("[image:" + imagePublicId(imageId) + "]",
                "[image:" + imagePublicId(duplicateId) + "]");

        String revision = Jsoup.parse(confirmed.getResponse().getContentAsString())
                .selectFirst("input[name=revision]").val();
        var state = captionConflicts.current(session, EDITOR, MediaService.CoverOwner.ARTICLE,
                fixture.articleId(), TourLanguage.EN);
        assertThat(state).isNotNull();
        assertThat(state.revision()).isEqualTo(revision);
        assertThat(state.bodyRevision()).isEqualTo(media.bodyRevision(MediaService.CoverOwner.ARTICLE,
                fixture.articleId()));
        mvc.perform(translationSave(fixture, revision, "Must not persist", pendingCaptions, Map.of(), session))
                .andExpect(status().isOk());
        assertThat(Jsoup.parse(mvc.perform(get("/blog/" + publicId(fixture.articleId())).locale(Locale.ENGLISH)
                        .cookie(new Cookie("language", "en")))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString()).text())
                .contains("English story").doesNotContain("Must not persist");

        var saved = mvc.perform(translationSave(fixture, revision, "English story", pendingCaptions,
                Map.of(imageId, "KEEP_MY_EDIT"), session)).andReturn();
        assertThat(saved.getResponse().getStatus())
                .as(Jsoup.parse(saved.getResponse().getContentAsString()).select("#editor-domain-error").text())
                .isBetween(300, 399);
        assertThat(media.articleBodyImages(fixture.articleId(), TourLanguage.EN).getFirst().caption())
                .isEqualTo(pendingCaptions.get(imageId));
    }

    @Test
    void shouldReturn409AndReopenOnlyTheCaptionChangedConcurrently() throws Exception {
        Fixture fixture = createPublishedFixture();
        long firstImage = fixture.imageIds().getFirst();
        long secondImage = fixture.imageIds().getLast();
        Map<Long, String> pending = pendingCaptions(fixture.imageIds());

        replaceAndReview(fixture, firstImage, Color.BLUE, "Reviewed first", pending);
        replaceAndReview(fixture, secondImage, Color.MAGENTA, "Reviewed second", pending);
        String baselineRevision = revision(fixture.english());

        var partial = mvc.perform(translationSave(fixture, baselineRevision, "Must not persist", pending,
                        Map.of(firstImage, "KEEP_MY_EDIT"), session))
                .andExpect(status().isOk()).andReturn();
        var partialPage = Jsoup.parse(partial.getResponse().getContentAsString());
        assertThat(partialPage.select("#editor-domain-error").text()).isNotBlank();
        assertThat(partialPage.select("[data-caption-conflict]")).hasSize(2);

        MockHttpSession otherSession = new MockHttpSession();
        String otherRevision = revision(fixture.english(), otherSession);
        mvc.perform(translationSave(fixture, otherRevision, "English story", Map.of(firstImage, "Concurrent caption"),
                        Map.of(), Map.of(firstImage, "Updated Reviewed first alt EN",
                                secondImage, "Updated Reviewed second alt EN"), otherSession))
                .andExpect(status().is3xxRedirection());

        var stale = mvc.perform(translationSave(fixture, baselineRevision, "English story", pending,
                        Map.of(firstImage, "KEEP_MY_EDIT", secondImage, "USE_REVIEWED"), session))
                .andExpect(status().isConflict()).andReturn();
        var refreshedState = captionConflicts.current(session, EDITOR, MediaService.CoverOwner.ARTICLE,
                fixture.articleId(), TourLanguage.EN);
        assertThat(refreshedState.conflicts().get(imagePublicId(secondImage)).choice()).as("second caption resolution")
                .isEqualTo("USE_REVIEWED");
        var stalePage = Jsoup.parse(stale.getResponse().getContentAsString());
        assertThat(stalePage.select("[data-caption-conflict]")).hasSize(2);
        assertThat(stalePage.select("select[name='captionConflictChoices[" + imagePublicId(firstImage) + "]']").val())
                .isEmpty();
        var reviewedChoice = stalePage.selectFirst("select[name='captionConflictChoices[" + imagePublicId(secondImage) + "]'] "
                + "option[value=USE_REVIEWED]");
        assertThat(reviewedChoice).isNotNull();
        assertThat(reviewedChoice.hasAttr("selected")).isTrue();
        assertThat(stalePage.select("input[name='inlineCaptions[" + imagePublicId(firstImage) + "]']").val())
                .isEqualTo(pending.get(firstImage));

        String refreshedRevision = stalePage.selectFirst("input[name=revision]").val();
        var saved = mvc.perform(translationSave(fixture, refreshedRevision, "English story", pending,
                Map.of(firstImage, "KEEP_MY_EDIT", secondImage, "USE_REVIEWED"), session)).andReturn();
        assertThat(saved.getResponse().getStatus())
                .as(Jsoup.parse(saved.getResponse().getContentAsString()).select("#editor-domain-error").text())
                .isBetween(300, 399);
        var resolved = media.articleBodyImages(fixture.articleId(), TourLanguage.EN);
        assertThat(resolved.getFirst().caption()).isEqualTo(pending.get(firstImage));
        assertThat(resolved.getLast().caption()).isEqualTo("Reviewed second EN");
    }

    private long createArticle() throws Exception {
        String target = mvc.perform(post(BLOG).param("articleDate", DATE.toString()).with(user(EDITOR)).with(csrf())
                        .locale(Locale.ENGLISH).cookie(new Cookie("language", "en")).session(session))
                .andExpect(status().is3xxRedirection()).andReturn().getResponse().getRedirectedUrl();
        UUID publicId = UUID.fromString(Objects.requireNonNull(target).substring(target.lastIndexOf('/') + 1));
        return entityManager.createQuery("select article.id from BlogArticle article where article.publicId = :publicId",
                        Long.class)
                .setParameter("publicId", publicId).getSingleResult();
    }

    private Fixture createPublishedFixture() throws Exception {
        long articleId = createArticle();
        String english = languageEditionPath(articleId, TourLanguage.EN);
        String armenian = languageEditionPath(articleId, TourLanguage.HY);
        createAndPublishTranslation(english, "English story");
        createAndPublishTranslation(armenian, "Armenian story");
        var imageIds = new java.util.ArrayList<Long>();
        imageIds.add(uploadBodyImage(articleId, english, "first.png", Color.RED, "English alt 1", "English caption 1"));
        imageIds.add(uploadBodyImage(articleId, english, "second.png", Color.GREEN, "English alt 2", "English caption 2"));
        saveImageReferences(english, imageIds, "English story", TourLanguage.EN);
        saveImageReferences(armenian, imageIds, "Armenian story", TourLanguage.HY);
        return new Fixture(articleId, english, armenian, List.copyOf(imageIds));
    }

    private void createAndPublishTranslation(String path, String title) throws Exception {
        mvc.perform(submit(path).param("revision", revision(path)).param("title", title)
                        .param("summary", title + " summary").param("body", "<p>Article body</p>"))
                .andExpect(status().is3xxRedirection());
        mvc.perform(submit(path + "/publish").param("revision", revision(path)))
                .andExpect(status().is3xxRedirection());
    }

    private long uploadBodyImage(long articleId, String path, String filename, Color color, String alt, String caption)
            throws Exception {
        String original = revision(path);
        MockMultipartFile image = replacementFile(filename, color, "inlineImage");
        var preview = mvc.perform(inlineUpload(path, original, image, "preview", null, alt, caption))
                .andExpect(status().isOk()).andReturn();
        String token = Jsoup.parse(preview.getResponse().getContentAsString())
                .selectFirst("input[name=inlineImageConfirmation]").val();
        mvc.perform(inlineUpload(path, original, image, "confirm", token, alt, caption))
                .andExpect(status().isOk());
        return media.articleBodyImages(articleId, TourLanguage.EN).getLast().imageId();
    }

    private void saveImageReferences(String path, List<Long> imageIds, String title, TourLanguage language)
            throws Exception {
        String body = "<p>Article body</p>" + imageIds.stream()
                .map(imageId -> "<p>[image:" + imagePublicId(imageId) + "]</p>")
                .collect(java.util.stream.Collectors.joining());
        var request = submit(path).param("revision", revision(path)).param("title", title)
                .param("summary", title + " summary").param("body", body);
        for (int index = 0; index < imageIds.size(); index++) {
            long imageId = imageIds.get(index);
            UUID publicId = imagePublicId(imageId);
            String languageLabel = language == TourLanguage.EN ? "English" : "Armenian";
            request.param("inlineAltTexts[" + publicId + "]", languageLabel + " alt " + (index + 1))
                    .param("inlineCaptions[" + publicId + "]", languageLabel + " caption " + (index + 1));
        }
        mvc.perform(request).andExpect(status().is3xxRedirection());
    }

    private MockMultipartHttpServletRequestBuilder inlineUpload(String path, String revision,
                                                                MockMultipartFile image, String action,
                                                                String token, String alt, String caption) {
        var request = multipart(path + "/inline-image").file(image).param("revision", revision)
                .param("title", "English story").param("summary", "English story summary")
                .param("body", "<p>Article body</p>").param("inlineImageAction", action)
                .param("inlineImageAlt", alt).param("inlineImageCaption", caption)
                .with(user(EDITOR)).with(csrf()).locale(Locale.ENGLISH).cookie(new Cookie("language", "en"))
                .session(session);
        if (token != null) {
            request.param("inlineImageConfirmation", token);
        }
        return request;
    }

    private MockMultipartHttpServletRequestBuilder replacementRequest(Fixture fixture, long imageId, String revision,
                                                                      Color color, String action, String token,
                                                                      Map<Long, String> pendingCaptions,
                                                                      Map<TourLanguage, ReviewInput> review,
                                                                      MockHttpSession requestSession) throws Exception {
        String body = "<p>Article body</p>" + fixture.imageIds().stream()
                .map(id -> "<p>[image:" + imagePublicId(id) + "]</p>")
                .collect(java.util.stream.Collectors.joining());
        var request = multipart(fixture.english() + "/media/" + imagePublicId(imageId) + "/replace")
                .file(replacementFile("replacement.png", color,
                        "bodyReplacementFiles[" + imagePublicId(imageId) + "]")).param("revision", revision)
                .param("title", "English story").param("summary", "English story summary")
                .param("body", body).param("bodyReplacementAction", action)
                .with(user(EDITOR)).with(csrf()).locale(Locale.ENGLISH).cookie(new Cookie("language", "en"))
                .session(requestSession);
        for (int index = 0; index < fixture.imageIds().size(); index++) {
            long id = fixture.imageIds().get(index);
            UUID publicId = imagePublicId(id);
            request.param("inlineAltTexts[" + publicId + "]", "English alt " + (index + 1));
            if (pendingCaptions.containsKey(id)) {
                request.param("inlineCaptions[" + publicId + "]", pendingCaptions.get(id));
            }
        }
        if (token != null) {
            request.param("bodyReplacementConfirmation", token);
        }
        if (review != null) {
            for (TourLanguage language : List.of(TourLanguage.EN, TourLanguage.HY)) {
                ReviewInput input = review.get(language);
                if (input != null) {
                    String prefix = "bodyReplacementReview[" + language.name() + "]";
                    request.param(prefix + ".altText", input.altText()).param(prefix + ".caption", input.caption());
                    if (input.acknowledged()) {
                        request.param(prefix + ".acknowledged", "true");
                    }
                }
            }
        }
        return request;
    }

    private MockHttpServletRequestBuilder translationSave(Fixture fixture, String revision, String title,
                                                          Map<Long, String> captions, Map<Long, String> choices,
                                                          MockHttpSession requestSession) {
        return translationSave(fixture, revision, title, captions, choices, null, requestSession);
    }

    private MockHttpServletRequestBuilder translationSave(Fixture fixture, String revision, String title,
                                                          Map<Long, String> captions, Map<Long, String> choices,
                                                          Map<Long, String> altTexts, MockHttpSession requestSession) {
        String body = "<p>Article body</p>" + fixture.imageIds().stream()
                .map(id -> "<p>[image:" + imagePublicId(id) + "]</p>")
                .collect(java.util.stream.Collectors.joining());
        var request = submit(fixture.english(), requestSession).param("revision", revision).param("title", title)
                .param("summary", title + " summary").param("body", body);
        for (int index = 0; index < fixture.imageIds().size(); index++) {
            long imageId = fixture.imageIds().get(index);
            UUID publicId = imagePublicId(imageId);
            request.param("inlineAltTexts[" + publicId + "]", altTexts != null && altTexts.containsKey(imageId)
                    ? altTexts.get(imageId) : "English alt " + (index + 1));
            if (captions.containsKey(imageId)) {
                request.param("inlineCaptions[" + publicId + "]", captions.get(imageId));
            }
            if (choices.containsKey(imageId)) {
                request.param("captionConflictChoices[" + publicId + "]", choices.get(imageId));
            }
        }
        return request;
    }

    private void replaceAndReview(Fixture fixture, long imageId, Color color, String captionPrefix,
                                  Map<Long, String> pendingCaptions) throws Exception {
        var firstPreview = mvc.perform(replacementRequest(fixture, imageId, revision(fixture.english()), color,
                        "preview", null, pendingCaptions, Map.of(), session))
                .andExpect(status().isOk()).andReturn();
        String firstToken = Jsoup.parse(firstPreview.getResponse().getContentAsString())
                .select("input[name=bodyReplacementConfirmation]").val();
        Map<TourLanguage, ReviewInput> review = Map.of(
                TourLanguage.EN, new ReviewInput("Updated " + captionPrefix + " alt EN",
                        captionPrefix + " EN", true),
                TourLanguage.HY, new ReviewInput("Updated " + captionPrefix + " alt HY",
                        captionPrefix + " HY", true));
        var updatedPreview = mvc.perform(replacementRequest(fixture, imageId, revision(fixture.english()), color,
                        "preview", firstToken, pendingCaptions, review, session))
                .andExpect(status().isOk()).andReturn();
        String token = Jsoup.parse(updatedPreview.getResponse().getContentAsString())
                .select("input[name=bodyReplacementConfirmation]").val();
        mvc.perform(replacementRequest(fixture, imageId, revision(fixture.english()), color, "confirm", token,
                pendingCaptions, review, session)).andExpect(status().isOk());
    }

    private String revision(String path) throws Exception {
        return revision(path, session);
    }

    private String revision(String path, MockHttpSession requestSession) throws Exception {
        String html = mvc.perform(get(path).with(user(EDITOR)).locale(Locale.ENGLISH).session(requestSession))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        return Objects.requireNonNull(Jsoup.parse(html).selectFirst("input[name=revision]")).val();
    }

    private MockHttpServletRequestBuilder submit(String path) {
        return submit(path, session);
    }

    private MockHttpServletRequestBuilder submit(String path, MockHttpSession requestSession) {
        return post(path).with(user(EDITOR)).with(csrf()).locale(Locale.ENGLISH)
                .cookie(new Cookie("language", "en")).session(requestSession);
    }

    private record Fixture(long articleId, String english, String armenian, List<Long> imageIds) {
    }

    private record ReviewInput(String altText, String caption, boolean acknowledged) {
    }
}