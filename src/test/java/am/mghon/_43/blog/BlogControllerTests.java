package am.mghon._43.blog;

import am.mghon._43.PostgresIntegrationTest;
import am.mghon._43.catalog.TourLanguage;
import am.mghon._43.foundation.LanguageEditionWorkbenchLabels;
import am.mghon._43.media.*;
import am.mghon._43.staff.StaffAccountFixtures;
import am.mghon._43.staff.StaffAccountRepository;
import jakarta.persistence.EntityManager;
import jakarta.servlet.RequestDispatcher;
import jakarta.servlet.http.Cookie;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Element;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.MessageSource;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.MockMultipartHttpServletRequestBuilder;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.postgresql.PostgreSQLContainer;

import javax.imageio.ImageIO;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.*;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.regex.Pattern;

import static am.mghon._43.catalog.LanguageEditionStatus.PUBLISHED;
import static am.mghon._43.catalog.LanguageEditionStatus.WITHDRAWN;
import static am.mghon._43.catalog.TourLanguage.*;
import static java.util.Objects.requireNonNull;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.*;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties = {
        "inquiry.retention.cron=-",
        "inquiry.submission-secret=test-only-key-with-at-least-32-bytes",
        "inquiry.notifications.scheduled=false"
})
@AutoConfigureMockMvc
@PostgresIntegrationTest
@Transactional
class BlogControllerTests {
    @Container
    static final PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:17-alpine");
    private static final LocalDate DATE = LocalDate.of(2030, 1, 1);
    private static final String EDITOR = "/staff/editor/blog";
    private static final Pattern REVISION = Pattern.compile("name=\"revision\" value=\"([a-f0-9]+)\"");
    @Autowired
    MockMvc mvc;
    @Autowired
    EntityManager entityManager;
    @Autowired
    BlogArticleRepository articles;
    @Autowired
    BlogLanguageEditionRepository translations;
    @Autowired
    StaffAccountRepository staffAccounts;
    @Autowired
    MessageSource messages;
    @Autowired
    MediaService media;
    @Autowired
    InlineImageService inlineImages;
    @Autowired
    InlineCaptionConflicts captionConflicts;
    @Autowired
    MediaRetryList retryLists;
    @MockitoBean
    Clock clock;
    @MockitoSpyBean
    MediaPreviewConfirmation previewConfirmations;
    @Autowired
    am.mghon._43.staff.StaffAccountService staffService;

    @DynamicPropertySource
    static void databaseProperties(DynamicPropertyRegistry properties) {
        properties.add("spring.datasource.url", postgres::getJdbcUrl);
        properties.add("spring.datasource.username", postgres::getUsername);
        properties.add("spring.datasource.password", postgres::getPassword);
    }

    private static MockHttpServletRequestBuilder submit(String path) {
        return post(path).with(user("editor")).with(csrf()).cookie(new Cookie("language", "en"));
    }

    private static MockMultipartFile coverFile(boolean transparent) throws Exception {
        var image = new BufferedImage(1280, 720,
                transparent ? BufferedImage.TYPE_INT_ARGB : BufferedImage.TYPE_INT_RGB);
        var bytes = new ByteArrayOutputStream();
        ImageIO.write(image, transparent ? "png" : "jpeg", bytes);
        return new MockMultipartFile("cover", transparent ? "cover.png" : "cover.jpg",
                transparent ? "image/png" : "image/jpeg", bytes.toByteArray());
    }

    private static MockMultipartFile inlineImageFile() throws Exception {
        var image = new BufferedImage(800, 600, BufferedImage.TYPE_INT_ARGB);
        var bytes = new ByteArrayOutputStream();
        ImageIO.write(image, "png", bytes);
        return new MockMultipartFile("inlineImage", "article.png", "image/png", bytes.toByteArray());
    }

    private static MockMultipartFile inlineImageFile(String filename, Color color) throws Exception {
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
        return new MockMultipartFile("inlineImage", filename, "image/png", bytes.toByteArray());
    }

    private static MockMultipartFile corruptInlineImageFile() throws Exception {
        var valid = inlineImageFile("corrupt.png", Color.GREEN);
        byte[] bytes = valid.getBytes();
        return new MockMultipartFile("inlineImage", "corrupt.png", "image/png",
                java.util.Arrays.copyOf(bytes, bytes.length - 12));
    }

    private static String sourceDigest(MockMultipartFile file) throws Exception {
        return java.util.HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256")
                .digest(file.getBytes()));
    }

    private MockMultipartHttpServletRequestBuilder inlineUploadRequest(String path, String revision,
                                                                       List<MockMultipartFile> files, String action,
                                                                       List<String> confirmations) {
        var request = multipart(path + "/inline-image").param("revision", revision)
                .param("title", "Article title").param("summary", "Article summary")
                .param("body", "<p>Unsaved draft text</p>").param("inlineImageAction", action);
        files.forEach(request::file);
        if (confirmations != null) {
            request.param("inlineImageConfirmation", confirmations.toArray(String[]::new));
        }
        return request.with(user("editor")).with(csrf()).locale(Locale.ENGLISH)
                .cookie(new Cookie("language", "en"));
    }

    private MockMultipartHttpServletRequestBuilder confirmInlineUpload(String path, String revision,
                                                                       List<MockMultipartFile> files,
                                                                       org.jsoup.nodes.Document preview) {
        var request = inlineUploadRequest(path, revision, files, "confirm",
                preview.select("input[name=inlineImageConfirmation]").eachAttr("value"));
        request.param("inlineImageConfirmationPosition",
                preview.select("input[name=inlineImageConfirmationPosition]").eachAttr("value").toArray(String[]::new));
        List<String> errors = preview.select("input[name=inlineImageErrors]").eachAttr("value");
        if (!errors.isEmpty()) {
            request.param("inlineImageErrors", errors.toArray(String[]::new));
        }
        return request;
    }

    private MockMultipartHttpServletRequestBuilder retryUploadRequest(String path, String revision,
                                                                      List<MockMultipartFile> files, String retryId,
                                                                      List<String> confirmations,
                                                                      List<String> priorConfirmations,
                                                                      List<String> priorFilenames,
                                                                      MockHttpSession session) {
        var request = multipart(path + "/inline-image").param("revision", revision)
                .param("title", "Article title").param("summary", "Article summary")
                .param("body", "<p>Unsaved draft text</p>").param("inlineImageAction", "retry")
                .param("inlineImageRetryId", retryId);
        files.forEach(request::file);
        if (confirmations != null) {
            request.param("inlineImageRetryConfirmation", confirmations.toArray(String[]::new));
        }
        if (priorConfirmations != null) {
            request.param("inlineImageConfirmation", priorConfirmations.toArray(String[]::new));
        }
        if (priorFilenames != null) {
            request.param("inlineImageFilenames", priorFilenames.toArray(String[]::new));
        }
        return request.session(session).with(user("editor")).with(csrf()).locale(Locale.ENGLISH)
                .cookie(new Cookie("language", "en"));
    }

    @Test
    void shouldRejectAnInvalidCoverWithoutCreatingTheArticle() throws Exception {
        long count = articles.count();
        var file = new MockMultipartFile(
                "cover", "bad.jpg", "image/jpeg", new byte[]{1, 2, 3});
        mvc.perform(multipart(EDITOR)
                        .file(file).param("articleDate", DATE.toString()).with(user("editor")).with(csrf())
                        .locale(Locale.ENGLISH).cookie(new Cookie("language", "en")))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("JPEG or PNG")));
        assertThat(articles.count()).isEqualTo(count);
    }

    @Test
    void shouldRejectOversizedMultipartRequestsBeforeProcessingTheFile() throws Exception {
        long id = articles.save(new BlogArticle(DATE)).id();
        String path = languageEditionPath(id, "EN");
        String original = revision(path);
        mvc.perform(post(path + "/inline-image").contentType("multipart/form-data;boundary=cover")
                        .content(new byte[30 * 1024 * 1024 + 1])
                        .with(user("editor")).with(csrf()).cookie(new Cookie("language", "ru")))
                .andExpect(status().is(413))
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(content().string("Размер загрузки превышает допустимый размер запроса."));
        assertThat(media.articleBodyImages(id, EN)).isEmpty();
        assertThat(revision(path)).isEqualTo(original);
    }

    private static String field(org.jsoup.nodes.Document document, String name) {
        return requireNonNull(document.selectFirst("input[name=" + name + "]")).val();
    }

    @Test
    void shouldKeepTheSubmittedDraftWhenRetryingEarlyWithoutJavaScript() throws Exception {
        long id = articles.save(new BlogArticle(DATE)).id();
        String path = languageEditionPath(id, "EN");
        var session = new MockHttpSession();
        var pending = retryLists.recordFailure(session, "editor", MediaService.CoverOwner.ARTICLE, id,
                List.of("remaining.png"), 60, java.time.Instant.now()).pending();

        var response = mvc.perform(retryUploadRequest(path, revision(path),
                        List.of(inlineImageFile("remaining.png", Color.BLUE)),
                        pending.retryId(), null, null, null, session))
                .andExpect(status().isServiceUnavailable())
                .andExpect(header().exists("Retry-After"))
                .andReturn();

        var document = Jsoup.parse(response.getResponse().getContentAsString(StandardCharsets.UTF_8));
        assertThat(field(document, "inlineImageRetryId")).isEqualTo(pending.retryId());
        assertThat(document.selectFirst("textarea[name=body]").val()).contains("Unsaved draft text");
        assertThat(document.selectFirst("button[value=retry]").hasAttr("disabled")).isFalse();
        assertThat(document.text()).doesNotContain("{0}");
    }

    @Test
    void shouldFinishRetryWhenOneOfTheRemainingFilesIsEmpty() throws Exception {
        long id = articles.save(new BlogArticle(DATE)).id();
        String path = languageEditionPath(id, "EN");
        var session = new MockHttpSession();
        var pending = retryLists.recordFailure(session, "editor", MediaService.CoverOwner.ARTICLE, id,
                List.of("empty.png", "remaining.png"), 0, java.time.Instant.now()).pending();
        var empty = new MockMultipartFile("inlineImage", "empty.png", "image/png", new byte[0]);

        var response = mvc.perform(retryUploadRequest(path, revision(path),
                        List.of(empty, inlineImageFile("remaining.png", Color.BLUE)),
                        pending.retryId(), null, null, null, session))
                .andExpect(status().isOk()).andReturn();

        var document = Jsoup.parse(response.getResponse().getContentAsString(StandardCharsets.UTF_8));
        assertThat(document.select("[data-inline-upload-result]").eachAttr("data-inline-upload-status"))
                .containsExactly("error", "preview");
        assertThat(document.select("input[name=inlineImageRetryId]")).isEmpty();
    }

    @Test
    void shouldShowOrderedFilenamesAfterReloadAndCancelOnlyTheCurrentRetry() throws Exception {
        long id = articles.save(new BlogArticle(DATE)).id();
        String path = languageEditionPath(id, "EN");
        var session = new MockHttpSession();
        var startedAt = java.time.Instant.now();
        var older = retryLists.recordFailure(session, "editor", MediaService.CoverOwner.ARTICLE, id,
                List.of("same.png", "last.png"), 15, startedAt).pending();
        var newer = retryLists.recordFailure(session, "editor", MediaService.CoverOwner.ARTICLE, id,
                List.of("same.png", "last.png"), 15, startedAt.plusMillis(1)).pending();

        var reloaded = mvc.perform(get(path).session(session).with(user("editor")))
                .andExpect(status().isOk()).andReturn();
        var page = Jsoup.parse(reloaded.getResponse().getContentAsString(StandardCharsets.UTF_8));
        assertThat(page.select("[data-inline-retry-list] li").eachText())
                .containsExactly("same.png", "last.png");
        assertThat(field(page, "inlineImageRetryId")).isEqualTo(newer.retryId());

        for (var pending : List.of(older, newer)) {
            var response = mvc.perform(post(path + "/inline-image").session(session).with(user("editor")).with(csrf())
                            .param("revision", field(page, "revision")).param("inlineImageAction", "cancel")
                            .param("inlineImageRetryId", pending.retryId())
                            .param("body", "<p>Unsaved draft text</p>"))
                    .andExpect(status().isOk()).andReturn();
            var result = Jsoup.parse(response.getResponse().getContentAsString(StandardCharsets.UTF_8));
            assertThat(result.selectFirst("textarea[name=body]").val()).contains("Unsaved draft text");
            if (pending == older) {
                assertThat(field(result, "inlineImageRetryId")).isEqualTo(newer.retryId());
            } else {
                assertThat(result.select("[data-inline-retry-list]")).isEmpty();
            }
        }
    }

    @Test
    void shouldSaveCompletedImagesAndRetryOnlyInterruptedFiles() throws Exception {
        long id = articles.save(new BlogArticle(DATE)).id();
        String path = languageEditionPath(id, "EN");
        String originalRevision = revision(path);
        var transparentFile = inlineImageFile();
        var files = List.of(inlineImageFile("one.png", Color.RED), inlineImageFile("two.png", Color.GREEN),
                inlineImageFile("three.png", Color.BLUE),
                new MockMultipartFile("inlineImage", "four.png", "image/png", transparentFile.getBytes()),
                inlineImageFile("five.png", Color.MAGENTA));
        var session = new MockHttpSession();

        var preview = mvc.perform(inlineUploadRequest(path, originalRevision, files, "preview", null)
                        .session(session))
                .andExpect(status().isOk()).andReturn();
        List<String> previewTokens = Jsoup.parse(preview.getResponse().getContentAsString(StandardCharsets.UTF_8))
                .select("input[name=inlineImageConfirmation]").eachAttr("value");
        assertThat(previewTokens).hasSize(5);

        var calls = new AtomicInteger();
        var processingBusy = org.mockito.Mockito.mock(MediaUpload.ProcessingBusy.class);
        org.mockito.Mockito.when(processingBusy.retrySeconds()).thenReturn(15);
        org.mockito.Mockito.doAnswer(invocation -> {
            if (calls.incrementAndGet() == 4) {
                throw processingBusy;
            }
            return invocation.callRealMethod();
        }).when(previewConfirmations).reviewInline(org.mockito.ArgumentMatchers.any(MultipartFile.class),
                org.mockito.ArgumentMatchers.nullable(String.class), org.mockito.ArgumentMatchers.eq("editor"),
                org.mockito.ArgumentMatchers.anyLong(), org.mockito.ArgumentMatchers.anyString(),
                org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.anyBoolean(),
                org.mockito.ArgumentMatchers.any());

        var now = new AtomicReference<>(Instant.parse("2026-12-22T00:00:00Z"));
        org.mockito.Mockito.when(clock.instant()).thenAnswer(invocation -> now.get());
        var interrupted = mvc.perform(inlineUploadRequest(path, originalRevision, files, "confirm", previewTokens)
                        .session(session).header("HX-Request", "true"))
                .andExpect(status().isServiceUnavailable())
                .andExpect(header().string("Retry-After", "15")).andReturn();
        var interruptedDocument = Jsoup.parse(interrupted.getResponse().getContentAsString(StandardCharsets.UTF_8));
        assertThat(interruptedDocument.select("[data-inline-upload-result]").eachAttr("data-inline-upload-status"))
                .containsExactly("saved", "saved", "saved", "unprocessed", "unprocessed");
        assertThat(media.articleBodyImages(id, EN)).hasSize(3);
        String retryId = field(interruptedDocument, "inlineImageRetryId");
        String revisionAfterPartialSave = field(interruptedDocument, "revision");
        List<String> retryConfirmations = interruptedDocument.select("input[name=inlineImageRetryConfirmation]")
                .eachAttr("value");
        assertThat(retryConfirmations).hasSize(2);

        mvc.perform(retryUploadRequest(path, revisionAfterPartialSave, files.subList(3, 5), retryId,
                        retryConfirmations, null, null, session))
                .andExpect(status().isServiceUnavailable()).andExpect(header().exists("Retry-After"));
        now.updateAndGet(time -> time.plusSeconds(15));

        var retried = mvc.perform(retryUploadRequest(path, revisionAfterPartialSave, files.subList(3, 5), retryId,
                        retryConfirmations, null, null, session))
                .andExpect(status().isOk()).andReturn();
        var retryDocument = Jsoup.parse(retried.getResponse().getContentAsString(StandardCharsets.UTF_8));
        assertThat(retryDocument.select("[data-inline-upload-result]").eachAttr("data-inline-upload-status"))
                .containsExactly("preview", "preview");
        assertThat(media.articleBodyImages(id, EN)).hasSize(3);

        int callsAfterRetry = calls.get();
        mvc.perform(retryUploadRequest(path, revisionAfterPartialSave, files.subList(3, 5), retryId,
                        retryConfirmations, null, null, session))
                .andExpect(status().isConflict());
        assertThat(calls.get()).isEqualTo(callsAfterRetry);

        List<String> refreshedConfirmations = retryDocument.select("input[name=inlineImageConfirmation]")
                .eachAttr("value");
        mvc.perform(inlineUploadRequest(path, revisionAfterPartialSave, files.subList(3, 5), "confirm",
                        refreshedConfirmations).session(session))
                .andExpect(status().isOk());
        assertThat(media.articleBodyImages(id, EN)).hasSize(5);
        var page = mvc.perform(get(path).session(session).with(user("editor")).locale(Locale.ENGLISH))
                .andExpect(status().isOk()).andReturn();
        assertThat(Jsoup.parse(page.getResponse().getContentAsString(StandardCharsets.UTF_8))
                .select("input[name=inlineImageRetryId]")).isEmpty();
    }

    @Test
    void shouldPreservePreviewedFilesWhenRetryingAnInterruptedPreview() throws Exception {
        long id = articles.save(new BlogArticle(DATE)).id();
        String path = languageEditionPath(id, "EN");
        String revision = revision(path);
        var files = List.of(inlineImageFile("one.png", Color.RED), inlineImageFile("two.png", Color.GREEN),
                inlineImageFile("three.png", Color.BLUE), inlineImageFile("four.png", Color.ORANGE),
                inlineImageFile("five.png", Color.MAGENTA));
        var session = new MockHttpSession();
        var calls = new AtomicInteger();
        var processingBusy = org.mockito.Mockito.mock(MediaUpload.ProcessingBusy.class);
        org.mockito.Mockito.when(processingBusy.retrySeconds()).thenReturn(1);
        org.mockito.Mockito.doAnswer(invocation -> {
            if (calls.incrementAndGet() == 4) {
                throw processingBusy;
            }
            return invocation.callRealMethod();
        }).when(previewConfirmations).reviewInline(org.mockito.ArgumentMatchers.any(MultipartFile.class),
                org.mockito.ArgumentMatchers.nullable(String.class), org.mockito.ArgumentMatchers.eq("editor"),
                org.mockito.ArgumentMatchers.anyLong(), org.mockito.ArgumentMatchers.anyString(),
                org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.anyBoolean(),
                org.mockito.ArgumentMatchers.any());

        var now = new AtomicReference<>(Instant.parse("2026-12-22T00:00:00Z"));
        org.mockito.Mockito.when(clock.instant()).thenAnswer(invocation -> now.get());
        var interrupted = mvc.perform(inlineUploadRequest(path, revision, files, "preview", null).session(session)
                        .header("HX-Request", "true"))
                .andExpect(status().isServiceUnavailable()).andExpect(header().exists("Retry-After")).andReturn();
        var interruptedDocument = Jsoup.parse(interrupted.getResponse().getContentAsString(StandardCharsets.UTF_8));
        assertThat(interruptedDocument.select("[data-inline-upload-result]").eachAttr("data-inline-upload-status"))
                .containsExactly("preview", "preview", "preview", "unprocessed", "unprocessed");
        List<String> previewTokens = interruptedDocument.select("input[name=inlineImageConfirmation]")
                .eachAttr("value");
        List<String> previewFilenames = interruptedDocument.select("input[name=inlineImageFilenames]")
                .eachAttr("value");
        String retryId = field(interruptedDocument, "inlineImageRetryId");

        mvc.perform(retryUploadRequest(path, revision, files.subList(3, 5), retryId, null, previewTokens,
                        previewFilenames, session).header("HX-Request", "true"))
                .andExpect(status().isServiceUnavailable()).andExpect(header().exists("Retry-After"));
        now.updateAndGet(time -> time.plusSeconds(1));

        var retried = mvc.perform(retryUploadRequest(path, revision, files.subList(3, 5), retryId, null,
                        previewTokens, previewFilenames, session).header("HX-Request", "true"))
                .andExpect(status().isOk()).andReturn();
        var retryDocument = Jsoup.parse(retried.getResponse().getContentAsString(StandardCharsets.UTF_8));
        assertThat(retryDocument.select("[data-inline-upload-result]").eachAttr("data-inline-upload-status"))
                .containsExactly("preview", "preview", "preview", "preview", "preview");
        List<String> refreshedTokens = retryDocument.select("input[name=inlineImageConfirmation]")
                .eachAttr("value");
        assertThat(refreshedTokens).hasSize(5);

        mvc.perform(inlineUploadRequest(path, revision, files, "confirm", refreshedTokens).session(session))
                .andExpect(status().isOk());
        assertThat(media.articleBodyImages(id, EN)).hasSize(5);
    }

    @Test
    void shouldDiscardRetryFilesWhenStaffLogsOut() throws Exception {
        var session = new MockHttpSession();
        retryLists.recordFailure(session, "editor", MediaService.CoverOwner.ARTICLE, 12,
                List.of("pending.png"), 15, java.time.Instant.now());

        mvc.perform(post("/staff/logout").session(session).with(user("editor")).with(csrf()))
                .andExpect(status().is3xxRedirection());

        assertThat(session.isInvalid()).isTrue();
    }

    @Test
    void shouldSaveAnExistingArticlesDateAndCoverTogether() throws Exception {
        long id = articles.save(new BlogArticle(DATE)).id();
        String shared = editorPath(id);
        String original = revision(shared);
        var invalid = new MockMultipartFile("cover", "bad.png", "image/png", new byte[]{1});
        mvc.perform(multipart(shared).file(invalid).param("articleDate", DATE.plusDays(1).toString())
                        .param("revision", original).with(user("editor")).with(csrf()))
                .andExpect(status().isOk());
        assertThat(articles.findById(id).orElseThrow().articleDate()).isEqualTo(DATE);
        assertThat(sharedDocument(shared).select("img[src^=/staff/editor/media/]")).isEmpty();

        var file = coverFile(false);
        var preview = coverPreview(shared, file, DATE.plusDays(1), original);
        assertThat(articles.findById(id).orElseThrow().articleDate()).isEqualTo(DATE);
        var saved = mvc.perform(multipart(shared).file(file).param("articleDate", DATE.plusDays(1).toString())
                        .param("revision", original).param("coverConfirmation", field(preview, "coverConfirmation"))
                        .with(user("editor")).with(csrf()))
                .andExpect(status().is3xxRedirection()).andReturn().getResponse();
        assertThat(saved.getRedirectedUrl()).isEqualTo(shared);
        assertThat(articles.findById(id).orElseThrow().articleDate()).isEqualTo(DATE.plusDays(1));
        assertThat(sharedDocument(shared).select("img[src^=/staff/editor/media/]")).hasSize(1);

        mvc.perform(multipart(shared).file(coverFile(false)).param("articleDate", DATE.plusDays(2).toString())
                        .param("revision", original).with(user("editor")).with(csrf()))
                .andExpect(status().isConflict());
        assertThat(articles.findById(id).orElseThrow().articleDate()).isEqualTo(DATE.plusDays(1));
    }

    private static String publicArticlePath(String shared) {
        return shared.substring("/staff/editor".length());
    }

    @Test
    void shouldRequireExplicitAcknowledgmentOfEveryPublishedLanguageBeforeReplacingACover() throws Exception {
        String shared = publishedArticleWithCover(EN, HY);
        String original = revision(shared);
        var replacement = coverFile(true);
        var preview = coverPreview(shared, replacement, DATE.plusDays(1), original);
        assertThat(preview.select("[data-cover-language]").eachAttr("data-cover-language"))
                .containsExactlyInAnyOrder("EN", "HY");

        mvc.perform(multipart(shared).file(replacement).param("articleDate", DATE.plusDays(1).toString())
                        .param("revision", original).param("coverConfirmation", field(preview, "coverConfirmation"))
                        .param("coverAction", "confirm").param("coverReview[EN].acknowledged", "true")
                        .with(user("editor")).with(csrf()))
                .andExpect(status().isOk());
        assertThat(revision(shared)).isEqualTo(original);
    }

    @Test
    void shouldReplaceLiveBytesAndReviewedTextTogetherAndKeepThePublicImageReference() throws Exception {
        String shared = publishedArticleWithCover(EN, HY);
        String original = revision(shared);
        String oldUrl = publicCoverUrl(shared);
        UUID publicImageId = UUID.fromString(oldUrl.split("/")[2]);
        long imageId = entityManager.createQuery("select image.id from MediaImage image where image.publicId = :id",
                        Long.class)
                .setParameter("id", publicImageId).getSingleResult();
        var replacement = coverFile(true);
        LocalDate newDate = DATE.plusDays(2);
        var preview = coverPreview(shared, replacement, newDate, original);
        String token = field(preview, "coverConfirmation");
        var corrected = mvc.perform(reviewedReplacement(shared, replacement, newDate, original, token))
                .andExpect(status().isOk()).andReturn().getResponse();
        var correctedPreview = Jsoup.parse(corrected.getContentAsString());
        String correctedToken = field(correctedPreview, "coverConfirmation");
        assertThat(correctedToken).isNotEqualTo(token);
        assertThat(requireNonNull(correctedPreview.selectFirst("#cover-caption-EN")).val()).isEqualTo("New caption");
        assertThat(publicCoverUrl(shared)).isEqualTo(oldUrl);

        mvc.perform(reviewedReplacement(shared, replacement, newDate, original, correctedToken))
                .andExpect(status().is3xxRedirection());
        String newUrl = publicCoverUrl(shared);
        assertThat(newUrl).startsWith("/media/" + publicImageId + "/").isNotEqualTo(oldUrl);
        mvc.perform(get(oldUrl)).andExpect(status().isNotFound())
                .andExpect(header().string("Cache-Control", "no-store"));
        mvc.perform(get(newUrl)).andExpect(status().isOk());
        mvc.perform(get(publicArticlePath(shared)).cookie(new Cookie("language", "en")))
                .andExpect(content().string(containsString("alt=\"White cover\"")))
                .andExpect(content().string(containsString("Cover story")));
        var nextReview = coverPreview(shared, coverFile(false), newDate, revision(shared));
        assertThat(requireNonNull(nextReview.selectFirst("#cover-caption-EN")).val()).isEqualTo("New caption");
        assertThat(requireNonNull(nextReview.selectFirst("#cover-alt-HY")).val()).isEmpty();
        assertThat(field(sharedDocument(shared), "articleDate")).isEqualTo(newDate.toString());
        mvc.perform(get(publicArticlePath(shared)).cookie(new Cookie("language", "hy")))
                .andExpect(status().isOk()).andExpect(content().string(not(containsString("White cover"))));

        var remainingPayloads = entityManager.createQuery("""
                select payload.id from MediaVariantPayload payload
                where payload.imageId = :id and not exists (
                    select 1 from MediaVariant variant where variant.payload.id = payload.id
                )
                """, Long.class).setParameter("id", imageId).getResultList();
        assertThat(remainingPayloads).isEmpty();

        mvc.perform(reviewedReplacement(shared, replacement, newDate, original, correctedToken))
                .andExpect(status().isConflict());
        assertThat(publicCoverUrl(shared)).isEqualTo(newUrl);

        String current = revision(shared);
        mvc.perform(reviewedReplacement(shared, coverFile(false), newDate, current,
                        field(nextReview, "coverConfirmation")))
                .andExpect(status().is3xxRedirection());
        var retain = coverPreview(shared, replacement, newDate, revision(shared));
        assertThat(requireNonNull(retain.selectFirst("#cover-caption-EN")).val()).isEqualTo("New caption");
    }

    @Test
    void shouldRemoveTheCoverAndItsMetadataWhileKeepingPublishedCopyAvailable() throws Exception {
        String shared = publishedArticleWithCover(EN);
        var replacement = coverFile(true);
        String original = revision(shared);
        var preview = coverPreview(shared, replacement, DATE, original);
        var corrected = mvc.perform(replacementRequest(shared, replacement, DATE, original,
                        field(preview, "coverConfirmation"), "Caption to clear"))
                .andExpect(status().isOk()).andReturn().getResponse();
        mvc.perform(replacementRequest(shared, replacement, DATE, original,
                        field(Jsoup.parse(corrected.getContentAsString()), "coverConfirmation"), "Caption to clear"))
                .andExpect(status().is3xxRedirection());

        String withCaption = revision(shared);
        var clear = coverPreview(shared, replacement, DATE, withCaption);
        assertThat(requireNonNull(clear.selectFirst("#cover-caption-EN")).val()).isEqualTo("Caption to clear");
        var cleared = mvc.perform(replacementRequest(shared, replacement, DATE, withCaption,
                        field(clear, "coverConfirmation"), ""))
                .andExpect(status().isOk()).andReturn().getResponse();
        mvc.perform(replacementRequest(shared, replacement, DATE, withCaption,
                        field(Jsoup.parse(cleared.getContentAsString()), "coverConfirmation"), ""))
                .andExpect(status().is3xxRedirection());
        String revision = revision(shared);
        String url = publicCoverUrl(shared);
        UUID publicImageId = UUID.fromString(url.split("/")[2]);
        long imageId = entityManager.createQuery("select image.id from MediaImage image where image.publicId = :id",
                        Long.class)
                .setParameter("id", publicImageId).getSingleResult();
        assertThat(entityManager.createQuery("""
                select text.altText from MediaLanguageEdition text where text.id.imageId = :id and text.caption is null
                """, String.class).setParameter("id", imageId).getResultList()).containsExactly("White cover");
        String remove = shared + "/media/cover/remove";
        mvc.perform(multipart(remove).file(coverFile(true)).param("articleDate", DATE.toString())
                        .param("revision", revision).with(user("editor")).with(csrf()))
                .andExpect(status().isOk());
        assertThat(publicCoverUrl(shared)).isEqualTo(url);
        assertThat(revision(shared)).isEqualTo(revision);
        mvc.perform(post(remove).with(user("editor"))).andExpect(status().isForbidden());
        mvc.perform(post(remove).with(user("agent")).with(csrf())).andExpect(status().isForbidden());

        mvc.perform(submit(remove).param("revision", revision).param("articleDate", DATE.toString()))
                .andExpect(status().is3xxRedirection());
        mvc.perform(get(url)).andExpect(status().isNotFound())
                .andExpect(header().string("Cache-Control", "no-store"));
        mvc.perform(get(publicArticlePath(shared)).cookie(new Cookie("language", "en")))
                .andExpect(status().isOk()).andExpect(content().string(containsString("Cover story")))
                .andExpect(content().string(not(containsString("/media/" + publicImageId + "/"))));
        assertThat(entityManager.createQuery("select payload.id from MediaVariantPayload payload where payload.imageId = :id", Long.class)
                .setParameter("id", imageId).getResultList()).isEmpty();
        assertThat(entityManager.createQuery("select variant.id from MediaVariant variant where variant.image.id = :id", Long.class)
                .setParameter("id", imageId).getResultList()).isEmpty();
        assertThat(entityManager.createQuery("select text.id.imageId from MediaLanguageEdition text where text.id.imageId = :id", Long.class)
                .setParameter("id", imageId).getResultList()).isEmpty();
    }

    @Test
    void shouldKeepTheLiveCoverAndSubmittedDateOnCancelAndRejectAStalePublicationReview() throws Exception {
        String shared = publishedArticleWithCover(EN, HY);
        String original = revision(shared);
        var replacement = coverFile(true);
        LocalDate newDate = DATE.plusDays(2);
        var preview = coverPreview(shared, replacement, newDate, original);
        var canceled = mvc.perform(submit(shared).param("articleDate", newDate.toString())
                        .param("revision", original).param("coverConfirmation", field(preview, "coverConfirmation"))
                        .param("coverAction", "cancel"))
                .andExpect(status().isOk()).andReturn().getResponse();
        assertThat(field(Jsoup.parse(canceled.getContentAsString()), "articleDate")).isEqualTo(newDate.toString());
        assertThat(revision(shared)).isEqualTo(original);

        var pending = coverPreview(shared, replacement, newDate, original);
        String hy = shared + "/article/HY";
        mvc.perform(confirmedWithdrawal(hy, revision(hy)))
                .andExpect(status().is3xxRedirection());
        var stale = mvc.perform(reviewedReplacement(shared, replacement, newDate, original,
                        field(pending, "coverConfirmation")))
                .andExpect(status().isConflict()).andReturn().getResponse();
        assertThat(field(Jsoup.parse(stale.getContentAsString()), "articleDate")).isEqualTo(newDate.toString());
        assertThat(field(sharedDocument(shared), "articleDate")).isEqualTo(DATE.toString());

        String latest = revision(shared);
        var finalPreview = coverPreview(shared, replacement, newDate, latest);
        String finalToken = field(finalPreview, "coverConfirmation");
        String previewPath = requireNonNull(finalPreview.selectFirst("[data-cover-preview] img")).attr("src");
        mvc.perform(submit(shared + "/delete").param("revision", revision(shared + "/delete")))
                .andExpect(status().is3xxRedirection());
        mvc.perform(reviewedReplacement(shared, replacement, newDate, latest, finalToken))
                .andExpect(status().isNotFound());
        mvc.perform(get(previewPath).with(user("editor"))).andExpect(status().isNotFound());
    }

    private MockMultipartHttpServletRequestBuilder reviewedReplacement(String shared, MockMultipartFile file, LocalDate date,
                                                                       String revision, String token) {
        return replacementRequest(shared, file, date, revision, token, "New caption")
                .param("coverReview[HY].acknowledged", "true");
    }

    private MockMultipartHttpServletRequestBuilder replacementRequest(String shared, MockMultipartFile file, LocalDate date,
                                                                      String revision, String token, String caption) {
        return multipart(shared).file(file).param("articleDate", date.toString())
                .param("revision", revision).param("coverConfirmation", token).param("coverAction", "confirm")
                .param("coverReview[EN].altText", "White cover").param("coverReview[EN].caption", caption)
                .param("coverReview[EN].acknowledged", "true").with(user("editor")).with(csrf());
    }

    private String publicCoverUrl(String shared) throws Exception {
        String html = mvc.perform(get(publicArticlePath(shared)).cookie(new Cookie("language", "en")))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        return requireNonNull(Jsoup.parse(html).selectFirst("img[src^=/media/]")).attr("src");
    }

    @Test
    void shouldExposeAnArticleCoverAsADirectHighQualityGalleryLink() throws Exception {
        String shared = publishedArticleWithCover(EN);
        var page = Jsoup.parse(mvc.perform(get(publicArticlePath(shared)).cookie(new Cookie("language", "en")))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        var coverLink = page.selectFirst("article a[data-gallery-image]");

        assertThat(coverLink).isNotNull();
        assertThat(requireNonNull(coverLink).attr("href")).isEqualTo(publicCoverUrl(shared));
        assertThat(requireNonNull(coverLink.selectFirst("img")).attr("alt")).isEmpty();
        assertThat(coverLink.attr("aria-label")).isEqualTo("Open image viewer");
        assertThat(page.select("dialog[data-gallery-dialog]")).hasSize(1);
    }

    private String publishedArticleWithCover(TourLanguage... languages) throws Exception {
        var file = coverFile(false);
        var preview = coverPreview(EDITOR, file, DATE, "");
        var response = mvc.perform(multipart(EDITOR).file(file).param("articleDate", DATE.toString())
                        .param("coverConfirmation", field(preview, "coverConfirmation"))
                        .param("coverFormId", field(preview, "coverFormId"))
                        .with(user("editor")).with(csrf()))
                .andExpect(status().is3xxRedirection()).andReturn().getResponse();
        String shared = requireNonNull(response.getRedirectedUrl());
        for (TourLanguage language : languages) {
            String translation = shared + "/article/" + language;
            mvc.perform(submit(translation).param("revision", revision(translation)).param("title", "Cover story")
                            .param("summary", "Summary").param("body", "<p>Body</p>"))
                    .andExpect(status().is3xxRedirection());
            mvc.perform(submit(translation + "/publish").param("revision", revision(translation)))
                    .andExpect(status().is3xxRedirection());
        }
        return shared;
    }

    @Test
    void shouldServeTheCoverOnlyWhileAtLeastOneTranslationIsPublished() throws Exception {
        var original = new BufferedImage(4624, 3472, BufferedImage.TYPE_INT_RGB);
        var graphics = original.createGraphics();
        try {
            graphics.setColor(java.awt.Color.BLUE);
            graphics.fillRect(3000, 2000, 1280, 720);
        } finally {
            graphics.dispose();
        }
        var originalBytes = new ByteArrayOutputStream();
        ImageIO.write(original, "jpeg", originalBytes);
        var file = new MockMultipartFile("cover", "camera.jpg", "image/jpeg", originalBytes.toByteArray());
        mvc.perform(multipart(EDITOR).file(file).param("articleDate", DATE.toString()).with(user("editor")))
                .andExpect(status().isForbidden());
        mvc.perform(multipart(EDITOR).file(file).param("articleDate", DATE.toString())
                        .with(user("agent")).with(csrf()))
                .andExpect(status().isForbidden());
        var pending = Jsoup.parse(mvc.perform(multipart(EDITOR).file(file).param("articleDate", DATE.toString())
                        .param("crop.x", "3000").param("crop.y", "2000").param("crop.width", "1280")
                        .with(user("editor")).with(csrf()))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        String proposedPreview = requireNonNull(pending.selectFirst("[data-cover-preview] img")).attr("src");
        byte[] proposedBytes = mvc.perform(get(proposedPreview).with(user("editor")))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsByteArray();
        var created = mvc.perform(multipart(EDITOR).file(file).param("articleDate", DATE.toString())
                        .param("crop.x", "3000").param("crop.y", "2000").param("crop.width", "1280")
                        .param("coverConfirmation", field(pending, "coverConfirmation"))
                        .param("coverFormId", field(pending, "coverFormId"))
                        .with(user("editor")).with(csrf()))
                .andExpect(status().is3xxRedirection()).andReturn().getResponse();
        String shared = requireNonNull(created.getRedirectedUrl());
        String preview = requireNonNull(sharedDocument(shared).selectFirst("img[src^=/staff/editor/media/]"))
                .attr("src");
        mvc.perform(get(preview).with(user("agent"))).andExpect(status().isForbidden());
        var previewResponse = mvc.perform(get(preview).with(user("editor")))
                .andExpect(status().isOk()).andExpect(header().string("Cache-Control", "private, no-store"))
                .andReturn().getResponse();
        byte[] bytes = previewResponse.getContentAsByteArray();
        assertThat(bytes).isEqualTo(proposedBytes);
        var image = ImageIO.read(new java.io.ByteArrayInputStream(bytes));
        assertThat(new java.awt.Color(image.getRGB(640, 360)).getBlue()).isGreaterThan(240);
        assertThat(image.getWidth()).isEqualTo(1280);
        assertThat(image.getHeight()).isEqualTo(720);
        String digest = java.util.HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256").digest(bytes));
        String url = preview.substring("/staff/editor".length()) + "/" + digest + ".jpg";
        String etag = "\"" + digest + "\"";
        mvc.perform(get(url).header("If-None-Match", etag)).andExpect(status().isNotFound())
                .andExpect(header().string("Cache-Control", "no-store"));

        String translation = shared + "/article/EN";
        mvc.perform(submit(translation).param("revision", revision(translation)).param("title", "Cover story")
                        .param("summary", "Summary").param("body", "<p>Body</p>"))
                .andExpect(status().is3xxRedirection());
        mvc.perform(submit(translation + "/publish").param("revision", revision(translation)))
                .andExpect(status().is3xxRedirection());

        String detail = shared.substring("/staff/editor".length());
        mvc.perform(get(detail).cookie(new Cookie("language", "en"))).andExpect(status().isOk())
                .andExpect(content().string(containsString(url)));
        mvc.perform(get(detail)).andExpect(status().isNotFound());
        var delivered = mvc.perform(get(url).param("lang", "ru")).andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "public, no-cache, must-revalidate, no-transform"))
                .andExpect(header().string("ETag", etag))
                .andExpect(header().string("X-Content-Type-Options", "nosniff"))
                .andExpect(header().doesNotExist("Set-Cookie"))
                .andExpect(content().bytes(bytes)).andReturn();
        assertThat(delivered.getRequest().getSession(false)).isNull();
        String modified = delivered.getResponse().getHeader("Last-Modified");
        assertThat(modified).isNotBlank();
        var headResult = mvc.perform(head(url)).andExpect(status().isOk())
                .andExpect(header().string("Content-Length", Integer.toString(bytes.length)))
                .andExpect(content().bytes(new byte[0])).andReturn();
        assertThat(headResult.getRequest().getSession(false)).isNull();
        mvc.perform(get(url).header("If-None-Match", "W/" + etag)).andExpect(status().isNotModified())
                .andExpect(header().string("ETag", etag)).andExpect(content().bytes(new byte[0]));
        mvc.perform(get(url).header("If-Modified-Since", modified)).andExpect(status().isNotModified())
                .andExpect(content().bytes(new byte[0]));
        mvc.perform(get(url).header("If-Modified-Since", modified).header("If-None-Match", "\"different\""))
                .andExpect(status().isOk()).andExpect(content().bytes(bytes));
        mvc.perform(get(url.replace(digest, "0".repeat(64)))).andExpect(status().isNotFound())
                .andExpect(header().string("Cache-Control", "no-store"));

        mvc.perform(confirmedWithdrawal(translation, revision(translation)))
                .andExpect(status().is3xxRedirection());
        mvc.perform(get(url).header("If-None-Match", etag)).andExpect(status().isNotFound())
                .andExpect(header().string("Cache-Control", "no-store")).andExpect(content().bytes(new byte[0]));
        mvc.perform(get(preview).with(user("editor"))).andExpect(status().isOk());
        mvc.perform(submit(translation + "/publish").param("revision", revision(translation)))
                .andExpect(status().is3xxRedirection());
        mvc.perform(get(url)).andExpect(status().isOk()).andExpect(content().bytes(bytes));
    }

    @Test
    void shouldSaveATransparentCoverOnlyAfterConfirmingThePreview() throws Exception {
        long before = articles.count();
        var file = coverFile(true);
        var response = mvc.perform(multipart(EDITOR).file(file).param("articleDate", DATE.toString())
                        .with(user("editor")).with(csrf()))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "private, no-store"))
                .andReturn().getResponse();
        var preview = Jsoup.parse(response.getContentAsString());
        String previewUrl = requireNonNull(preview.selectFirst("img[src^=/staff/editor/media/pending/]")).attr("src");
        mvc.perform(get(previewUrl).with(user("agent"))).andExpect(status().isForbidden());
        mvc.perform(get(previewUrl).with(user("editor"))).andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "private, no-store"));
        assertThat(articles.count()).isEqualTo(before);
        String token = field(preview, "coverConfirmation");
        String formId = field(preview, "coverFormId");

        var changed = mvc.perform(multipart(EDITOR).file(coverFile(false)).param("coverConfirmation", token)
                        .param("coverFormId", formId).param("articleDate", DATE.toString())
                        .with(user("editor")).with(csrf()))
                .andExpect(status().isOk()).andReturn().getResponse();
        assertThat(field(Jsoup.parse(changed.getContentAsString()), "coverConfirmation")).isNotEqualTo(token);
        mvc.perform(get(previewUrl).with(user("editor"))).andExpect(status().isNotFound());
        assertThat(articles.count()).isEqualTo(before);

        var refreshed = coverPreview(EDITOR, file, DATE, "");
        mvc.perform(multipart(EDITOR).file(file).param("coverConfirmation", field(refreshed, "coverConfirmation"))
                        .param("coverFormId", field(refreshed, "coverFormId"))
                        .param("articleDate", DATE.toString()).with(user("editor")).with(csrf()))
                .andExpect(status().is3xxRedirection());
        assertThat(articles.count()).isEqualTo(before + 1);
    }

    @Test
    void shouldCancelAnOpaqueCoverPreviewAndPreserveTheSubmittedDate() throws Exception {
        long before = articles.count();
        var result = mvc.perform(multipart(EDITOR).file(coverFile(false)).param("articleDate", DATE.toString())
                        .with(user("editor")).with(csrf()))
                .andExpect(status().isOk()).andReturn();
        var preview = Jsoup.parse(result.getResponse().getContentAsString());
        String url = requireNonNull(preview.selectFirst("img[src^=/staff/editor/media/pending/]")).attr("src");
        String token = requireNonNull(preview.selectFirst("input[name=coverConfirmation]")).val();
        var session = result.getRequest().getSession(false);
        if (session != null) {
            assertThat(java.util.Collections.list(session.getAttributeNames()))
                    .allSatisfy(name -> assertThat(session.getAttribute(name))
                            .isNotInstanceOfAny(byte[].class, org.springframework.web.multipart.MultipartFile.class));
        }
        assertThat(preview.select("input[type=file]")).allSatisfy(input -> assertThat(input.hasAttr("value")).isFalse());
        assertThat(preview.text()).contains(ResourceBundle.getBundle("messages", Locale.ROOT).getString("editor.cover.original"));

        var canceled = mvc.perform(multipart(EDITOR).param("articleDate", DATE.toString())
                        .param("coverConfirmation", token).param("coverAction", "cancel")
                        .with(user("editor")).with(csrf()))
                .andExpect(status().isOk()).andReturn();
        var form = Jsoup.parse(canceled.getResponse().getContentAsString());
        assertThat(requireNonNull(form.selectFirst("#articleDate")).val()).isEqualTo(DATE.toString());
        assertThat(form.select("input[name=coverConfirmation]")).isEmpty();
        mvc.perform(get(url).with(user("editor"))).andExpect(status().isNotFound());
        assertThat(articles.count()).isEqualTo(before);
    }

    @Test
    void shouldRejectInvalidNumericCropAndRedisplayTheDate() throws Exception {
        long before = articles.count();
        var response = mvc.perform(multipart(EDITOR).file(coverFile(false)).param("articleDate", DATE.toString())
                        .param("crop.x", "1").with(user("editor")).with(csrf())
                        .cookie(new Cookie("language", "en")))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("entirely inside the image")))
                .andReturn().getResponse();
        var form = Jsoup.parse(response.getContentAsString());
        assertThat(requireNonNull(form.selectFirst("#articleDate")).val()).isEqualTo(DATE.toString());
        assertThat(requireNonNull(form.selectFirst("#crop-x")).val()).isEqualTo("1");
        assertThat(form.select("[data-cover-preview]")).isEmpty();
        assertThat(articles.count()).isEqualTo(before);
    }

    @Test
    void shouldServeTheNormalizedCropGuideOnlyForAnEditorWithCsrf() throws Exception {
        String route = EDITOR + "/cover-source";
        var file = coverFile(true);
        mvc.perform(multipart(route).file(file).with(user("editor"))).andExpect(status().isForbidden());
        mvc.perform(multipart(route).file(file).with(user("agent")).with(csrf())).andExpect(status().isForbidden());
        var guide = mvc.perform(multipart(route).file(file).with(user("editor")).with(csrf()))
                .andExpect(status().isOk()).andExpect(content().contentType("image/jpeg"))
                .andExpect(header().string("Cache-Control", containsString("no-store")))
                .andExpect(header().string("Cover-Width", "1280")).andExpect(header().string("Cover-Height", "720"))
                .andReturn().getResponse();
        var image = ImageIO.read(new java.io.ByteArrayInputStream(guide.getContentAsByteArray()));
        assertThat(image.getWidth()).isEqualTo(640);
        assertThat(image.getRGB(0, 0)).isEqualTo(java.awt.Color.WHITE.getRGB());
    }

    @Test
    void shouldRequireAFreshPreviewWhenTheCropMovesEvenIfTheOutputPixelsMatch() throws Exception {
        long before = articles.count();
        var image = new BufferedImage(4624, 3472, BufferedImage.TYPE_INT_RGB);
        var bytes = new ByteArrayOutputStream();
        ImageIO.write(image, "jpeg", bytes);
        var file = new MockMultipartFile("cover", "wide.jpg", "image/jpeg", bytes.toByteArray());
        var preview = coverPreview(EDITOR, file, DATE, "");
        String centeredToken = field(preview, "coverConfirmation");
        String formId = field(preview, "coverFormId");

        var moved = mvc.perform(multipart(EDITOR).file(file).param("articleDate", DATE.toString())
                        .param("coverFormId", formId).param("coverConfirmation", centeredToken)
                        .param("crop.x", "0").param("crop.width", "1280").with(user("editor")).with(csrf()))
                .andExpect(status().isOk()).andReturn().getResponse();
        var newPreview = Jsoup.parse(moved.getContentAsString());
        assertThat(field(newPreview, "coverConfirmation")).isNotEqualTo(centeredToken);
        assertThat(requireNonNull(newPreview.selectFirst("#crop-x")).val()).isEqualTo("0");
        assertThat(articles.count()).isEqualTo(before);

        mvc.perform(multipart(EDITOR).file(file).param("articleDate", DATE.toString())
                        .param("coverFormId", formId).param("coverConfirmation", field(newPreview, "coverConfirmation"))
                        .param("crop.x", "0").param("crop.width", "1280").with(user("editor")).with(csrf()))
                .andExpect(status().is3xxRedirection());
        assertThat(articles.count()).isEqualTo(before + 1);
    }

    private org.jsoup.nodes.Document coverPreview(String path, MockMultipartFile file, LocalDate date, String revision)
            throws Exception {
        var response = mvc.perform(multipart(path).file(file).param("articleDate", date.toString())
                        .param("revision", revision).with(user("editor")).with(csrf()))
                .andExpect(status().isOk()).andReturn().getResponse();
        return Jsoup.parse(response.getContentAsString());
    }

    private org.jsoup.nodes.Document sharedDocument(String path) throws Exception {
        return Jsoup.parse(mvc.perform(get(path).with(user("editor"))).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString());
    }

    @Test
    void shouldRenderEmptyIndexesAndLinkToBlogFromHome() throws Exception {
        for (String lang : List.of("hy", "en", "ru")) {
            assertEmptyIndex(lang);
            var preview = blogPreview(lang);
            assertThat(preview.select("article")).isEmpty();
            assertThat(preview.select("a").eachAttr("href")).containsExactly("/blog?lang=" + lang);
            assertThat(preview.text()).contains(ResourceBundle
                    .getBundle("messages", lang.equals("hy") ? Locale.ROOT : Locale.forLanguageTag(lang))
                    .getString("blog.empty"));
        }
    }

    @Test
    void shouldListOnlyPublishedCopyInTheActiveLanguageByDateThenDescendingId() throws Exception {
        var newest = articles.save(new BlogArticle(DATE.plusDays(1)));
        var earlier = articles.save(new BlogArticle(DATE));
        var laterId = articles.save(new BlogArticle(DATE));
        publish(newest, HY, "Նոր հոդված");
        publish(newest, EN, "Newest");
        publish(earlier, EN, "Earlier ID");
        publish(laterId, EN, "Later ID");
        publish(laterId, RU, "Статья");
        translations.save(new BlogLanguageEdition(earlier, HY, "Draft", null, null));
        publish(laterId, HY, "Withdrawn").changeStatus(WITHDRAWN);

        mvc.perform(get("/blog")).andExpect(status().isOk())
                .andExpect(model().attribute("articles", List.of(card(newest, "Նոր հոդված"))))
                .andExpect(content().string(containsString("<html lang=\"hy\">")));
        mvc.perform(get("/blog").param("lang", "en")).andExpect(status().isOk())
                .andExpect(model().attribute("articles", List.of(card(newest, "Newest"),
                        card(laterId, "Later ID"), card(earlier, "Earlier ID"))))
                .andExpect(content().string(containsString("href=\"/blog/" + newest.publicId() + "?lang=en\"")))
                .andExpect(content().string(containsString("Newest summary")))
                .andExpect(content().string(containsString("<time class=\"text-small\" datetime=\"2030-01-02\">2030-01-02</time>")));
        mvc.perform(get("/blog").param("lang", "ru")).andExpect(status().isOk())
                .andExpect(model().attribute("articles", List.of(card(laterId, "Статья"))));
    }

    @Test
    void shouldUsePublicUuidForPublishedArticleLinksAndDetails() throws Exception {
        var article = articles.save(new BlogArticle(DATE));
        publish(article, EN, "Published article");

        mvc.perform(get("/blog").param("lang", "en")).andExpect(status().isOk())
                .andExpect(content().string(containsString("href=\"/blog/" + article.publicId() + "?lang=en\"")));
        mvc.perform(get("/blog/{reference}", article.publicId()).param("lang", "en"))
                .andExpect(status().isOk()).andExpect(content().string(containsString("Published article body")));
        mvc.perform(get("/blog/{reference}", article.id()).param("lang", "en"))
                .andExpect(status().isNotFound());
    }

    @Test
    void shouldLimitBlogPreviewAfterFilteringAndReplaceWithdrawnCopyInIndexOrder() throws Exception {
        var newest = articles.save(new BlogArticle(DATE.plusDays(1)));
        var earlierId = articles.save(new BlogArticle(DATE));
        var laterId = articles.save(new BlogArticle(DATE));
        var oldest = articles.save(new BlogArticle(DATE.minusDays(1)));
        var draft = articles.save(new BlogArticle(DATE.plusDays(2)));
        translations.save(new BlogLanguageEdition(draft, EN, "Draft article", null, null));
        publish(draft, RU, "Другая статья");
        var englishNewest = publish(newest, EN, "Newest article");
        publish(newest, RU, "Новая статья");
        publish(earlierId, EN, "Earlier ID");
        publish(laterId, EN, "Later ID");
        publish(oldest, EN, "Oldest article");

        var preview = blogPreview("en");
        assertThat(preview.select("article h3").eachText())
                .containsExactly("Newest article", "Later ID", "Earlier ID");
        assertThat(preview.select("article a").eachAttr("href")).containsExactly(
                "/blog/" + newest.publicId() + "?lang=en", "/blog/" + laterId.publicId() + "?lang=en",
                "/blog/" + earlierId.publicId() + "?lang=en");
        assertThat(preview.select("article time").eachAttr("datetime"))
                .containsExactly(DATE.plusDays(1).toString(), DATE.toString(), DATE.toString());
        assertThat(preview.select("article p").eachText())
                .containsExactly("Newest article summary", "Later ID summary", "Earlier ID summary");
        assertThat(preview.select("a[href='/blog?lang=en']")).hasSize(1);

        englishNewest.changeStatus(WITHDRAWN);
        assertThat(blogPreview("en").select("article h3").eachText())
                .containsExactly("Later ID", "Earlier ID", "Oldest article");
        assertThat(blogPreview("ru").select("article h3").eachText()).containsExactly("Другая статья", "Новая статья");
    }

    private Element blogPreview(String language) throws Exception {
        var response = mvc.perform(get("/").param("lang", language)).andExpect(status().isOk())
                .andReturn().getResponse();
        var sections = Jsoup.parse(response.getContentAsString(StandardCharsets.UTF_8)).select("#blog");
        assertThat(sections).hasSize(1);
        return sections.getFirst();
    }

    @Test
    void shouldReturnNotFoundForUnknownMissingDraftAndWithdrawnTranslations() throws Exception {
        var article = articles.save(new BlogArticle(DATE));
        publish(article, EN, "Published");
        translations.save(new BlogLanguageEdition(article, HY, null, null, null));

        assertUnavailable(Long.MAX_VALUE, "en");
        assertUnavailable(article.id(), "ru");
        assertUnavailable(article.id(), "hy");
        publish(article, RU, "Withdrawn").changeStatus(WITHDRAWN);
        assertUnavailable(article.id(), "ru");
        assertEmptyIndex("hy");
        assertEmptyIndex("ru");
        mvc.perform(get(publicPath(article.id())).param("lang", "en")).andExpect(status().isOk())
                .andExpect(content().string(containsString("Published body")));
    }

    @Test
    void shouldHideOnlyWithdrawnTranslationsAndRestoreTheOriginalIdAndDate() throws Exception {
        var article = articles.save(new BlogArticle(DATE));
        var hy = publish(article, HY, "Հայերեն");
        var en = publish(article, EN, "English");
        var ru = publish(article, RU, "Русский");
        long id = article.id();

        mvc.perform(get(publicPath(id))).andExpect(status().isOk())
                .andExpect(content().string(containsString("<title>Հայերեն</title>")));
        hy.changeStatus(WITHDRAWN);
        assertUnavailable(id, "hy");
        assertEmptyIndex("hy");
        mvc.perform(get(publicPath(id)).param("lang", "en")).andExpect(status().isOk())
                .andExpect(content().string(containsString("<title>English</title>")));
        mvc.perform(get(publicPath(id)).param("lang", "ru")).andExpect(status().isOk())
                .andExpect(content().string(containsString("<title>Русский</title>")));

        en.changeStatus(WITHDRAWN);
        ru.changeStatus(WITHDRAWN);
        for (String lang : List.of("hy", "en", "ru")) {
            assertUnavailable(id, lang);
            assertEmptyIndex(lang);
        }
        en.changeStatus(PUBLISHED);
        mvc.perform(get(publicPath(id)).param("lang", "en")).andExpect(status().isOk())
                .andExpect(content().string(containsString("<time datetime=\"2030-01-01\">2030-01-01</time>")));
    }

    @Test
    void shouldEscapeTitleAndSummarySanitizeBodyAndKeepTheArticleIdInLanguageLinks() throws Exception {
        long id = articles.save(new BlogArticle(DATE)).id();
        String path = languageEditionPath(id, "EN");
        String submittedBody = """
                <h2>Heading</h2><h3>Subheading</h3>\
                <p><b>First</b> <i>Italic</i> <u>Under</u><br>Line 2</p>\
                <ul><li>Bullet</li></ul><ol><li>Number</li></ol>\
                <blockquote><p>Quote</p></blockquote>\
                <p><a href="https://example.com/guide" target="_blank" onclick="evil()">Guide</a> \
                <a href="javascript:alert(1)">Bad link</a></p>\
                <script>Second</script><style>body{display:none}</style><iframe src="https://evil.example">Frame</iframe>""";
        mvc.perform(submit(path).param("revision", revision(path)).param("title", "<b>Title</b>")
                        .param("summary", "<i>Summary</i>")
                        .param("body", submittedBody))
                .andExpect(redirectedUrl(path));
        transition(path, "publish");

        mvc.perform(get("/blog").param("lang", "en")).andExpect(status().isOk())
                .andExpect(content().string(containsString("&lt;b&gt;Title&lt;/b&gt;</a>")))
                .andExpect(content().string(containsString("<p>&lt;i&gt;Summary&lt;/i&gt;</p>")));
        mvc.perform(get(publicPath(id)).param("lang", "en")).andExpect(status().isOk())
                .andExpect(content().string(containsString("<title>&lt;b&gt;Title&lt;/b&gt;</title>")))
                .andExpect(content().string(containsString("href=\"/blog/" + publicId(id) + "?lang=hy\"")))
                .andExpect(content().string(containsString("href=\"/blog/" + publicId(id) + "?lang=en\"")))
                .andExpect(content().string(containsString("href=\"/blog/" + publicId(id) + "?lang=ru\"")))
                .andExpect(content().string(containsString("<h2>Heading</h2><h3>Subheading</h3>")))
                .andExpect(content().string(containsString("<p><strong>First</strong> <em>Italic</em> <u>Under</u><br>Line 2</p>")))
                .andExpect(content().string(containsString("<ul><li>Bullet</li></ul><ol><li>Number</li></ol>")))
                .andExpect(content().string(containsString("<blockquote><p>Quote</p></blockquote>")))
                .andExpect(content().string(containsString("<a href=\"https://example.com/guide\" rel=\"noopener noreferrer\">Guide</a>")))
                .andExpect(content().string(containsString("Bad link")))
                .andExpect(content().string(not(containsString("javascript:"))))
                .andExpect(content().string(not(containsString("onclick"))))
                .andExpect(content().string(not(containsString("target="))))
                .andExpect(content().string(not(containsString("<script>Second"))))
                .andExpect(content().string(not(containsString("Second"))))
                .andExpect(content().string(not(containsString("<style"))))
                .andExpect(content().string(not(containsString("<iframe"))))
                .andExpect(content().string(not(matchesPattern("(?s).*<main\\b[^>]*>"
                        + "(?:(?!</main>).)*href=\"/callback.*"))));
    }

    @BeforeEach
    void createStaffAccounts() {
        var system = Clock.systemUTC();
        org.mockito.Mockito.when(clock.getZone()).thenReturn(system.getZone());
        org.mockito.Mockito.when(clock.instant()).thenAnswer(invocation -> system.instant());
        List.of(StaffAccountFixtures.editor(), StaffAccountFixtures.agent(),
                StaffAccountFixtures.editorAndAgent()).forEach(staffAccounts::save);
    }

    @Test
    void shouldRequireEditorRoleForEveryReadAndWriteAndCsrfForWrites() throws Exception {
        String shared = editorPath(articles.save(new BlogArticle(DATE)).id());
        String copy = shared + "/article/EN";
        for (String path : List.of(EDITOR, EDITOR + "/new", shared, copy)) {
            assertEditorAccess(get(path), get(path), get(path), get(path));
        }
        for (String path : List.of(EDITOR, shared, copy, copy + "/publish", copy + "/withdraw")) {
            assertEditorAccess(post(path).with(csrf()), post(path).with(csrf()),
                    post(path).with(csrf()), post(path).with(csrf()));
            for (String login : List.of("editor", "both")) {
                mvc.perform(post(path).with(user(login))).andExpect(status().isForbidden());
            }
        }
    }

    @Test
    void shouldRetireLegacyLanguageEditionRouteWithoutMutation() throws Exception {
        String legacy = editorPath(articles.save(new BlogArticle(DATE)).id()) + "/translations/EN";
        UUID imageId = UUID.randomUUID();
        List<String> retiredPaths = List.of(legacy, legacy + "/publish", legacy + "/withdraw",
                legacy + "/media/" + imageId + "/replace", legacy + "/gallery/" + imageId + "/DELETE",
                legacy + "/inline-image");
        long editionCount = translations.count();

        for (String path : retiredPaths) {
            mvc.perform(get(path).with(user("editor"))).andExpect(status().isNotFound());
            mvc.perform(submit(path).param("title", "Legacy title").param("summary", "Summary")
                            .param("body", "Body"))
                    .andExpect(status().isNotFound());
        }

        assertThat(translations.count()).isEqualTo(editionCount);
    }

    @Test
    void shouldUsePublicUuidForEditorLinksAndRejectNumericArticleUrls() throws Exception {
        var article = articles.save(new BlogArticle(DATE));
        String shared = editorPath(article.id());
        var listing = Jsoup.parse(mvc.perform(get(EDITOR).with(user("editor")))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        assertThat(listing.select("a[href^=/staff/editor/blog/]").eachAttr("href"))
                .containsExactly(EDITOR + "/new", shared);

        var editPage = Jsoup.parse(mvc.perform(get(shared).with(user("editor")))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        assertThat(requireNonNull(editPage.selectFirst("form[data-cover-form]")).attr("action")).isEqualTo(shared);
        assertThat(editPage.select("input[type=hidden]").eachAttr("value"))
                .doesNotContain(Long.toString(article.id()));
        assertThat(editPage.select(".staff-language-rail .staff-language-row a").eachAttr("href"))
                .containsExactly(shared + "/article/HY", shared + "/article/EN", shared + "/article/RU");
        assertThat(editPage.select(".staff-record-danger-card a.btn-danger-outline").eachAttr("href"))
                .containsExactly(shared + "/delete");
        var languageEditionPage = Jsoup.parse(mvc.perform(get(shared + "/article/EN").with(user("editor"))
                        .param("lang", "en"))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        assertThat(requireNonNull(languageEditionPage.selectFirst("form[method=post][action='" + shared
                + "/article/EN']")).attr("action"))
                .isEqualTo(shared + "/article/EN");
        assertThat(languageEditionPage.select("input[type=hidden]").eachAttr("value"))
                .doesNotContain(Long.toString(article.id()));
        assertThat(languageEditionPage.select("a[href]").eachAttr("href")).contains(shared);
        var deletePreview = Jsoup.parse(mvc.perform(get(shared + "/delete").with(user("editor")))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        assertThat(requireNonNull(deletePreview.selectFirst("form[method=post][action='" + shared
                + "/delete']")).attr("action"))
                .isEqualTo(shared + "/delete");
        assertThat(deletePreview.select("a[href]").eachAttr("href")).contains(shared);

        mvc.perform(get(EDITOR + "/" + article.id()).with(user("editor"))).andExpect(status().isNotFound());
        mvc.perform(get("/blog/" + article.id())).andExpect(status().isNotFound());
    }

    @Test
    void shouldRenderLocalizedArticleWorkbenchWithLivePublicationStates() throws Exception {
        String path = mvc.perform(post(EDITOR).with(user("editor")).with(csrf())
                        .cookie(new Cookie("language", "en")).param("articleDate", DATE.toString()))
                .andExpect(status().isFound()).andReturn().getResponse().getRedirectedUrl();
        var article = articles.findByPublicId(UUID.fromString(path.substring(EDITOR.length() + 1))).orElseThrow();
        var armenian = new BlogLanguageEdition(article, HY,
                "Հայաստանով ճանապարհորդություն․ պատմություն և մշակույթ բացահայտելու ամբողջական ուղեցույց",
                "Ամփոփում", "Բովանդակություն");
        armenian.changeStatus(PUBLISHED);
        var english = new BlogLanguageEdition(article, EN,
                "A Complete Guide to Armenia’s Historic Sites and Cultural Highlights", "Summary", "Body");
        var russian = new BlogLanguageEdition(article, RU,
                "Подробный путеводитель по истории, культуре и самым интересным местам Армении", "Кратко", "Текст");
        russian.changeStatus(WITHDRAWN);
        translations.saveAll(List.of(armenian, english, russian));
        var sharedPage = Jsoup.parse(mvc.perform(get(path).with(user("editor")).param("lang", "en"))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        assertThat(sharedPage.select(".staff-record-danger-card")).hasSize(1);
        assertThat(sharedPage.select(".staff-record-danger-card a.btn-danger-outline").attr("href"))
                .isEqualTo(path + "/delete");

        Map<String, String> headings = Map.of(
                "hy", "Հայաստանով ճանապարհորդություն․ պատմություն և մշակույթ բացահայտելու ամբողջական ուղեցույց",
                "en", "A Complete Guide to Armenia’s Historic Sites and Cultural Highlights",
                "ru", "Подробный путеводитель по истории, культуре и самым интересным местам Армении");
        for (String language : List.of("hy", "en", "ru")) {
            var bundle = ResourceBundle.getBundle("messages",
                    language.equals("hy") ? Locale.ROOT : Locale.forLanguageTag(language));
            String pageTitle = headings.get(language) + " — "
                    + bundle.getString("editor.languageName." + language);
            assertThat(LanguageEditionWorkbenchLabels.resolve(messages, headings.get(language),
                    "editor.languageEdition.untitledArticle", TourLanguage.valueOf(language.toUpperCase(Locale.ROOT)),
                    Locale.forLanguageTag(language)).pageTitle()).isEqualTo(pageTitle);
            var page = Jsoup.parse(mvc.perform(get(path + "/article/" + language.toUpperCase(Locale.ROOT))
                            .with(user("editor")).param("lang", language))
                    .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());

            assertThat(page.selectFirst("title").text()).isEqualTo(pageTitle);
            assertThat(page.selectFirst("h1").text()).isEqualTo(pageTitle);
            assertThat(page.selectFirst("h1").text()).doesNotContain(article.publicId().toString());
            assertThat(page.select(".staff-edition-tabs li").eachAttr("data-language"))
                    .containsExactly("HY", "EN", "RU");
            assertThat(page.select(".staff-edition-tab[aria-current=page]").attr("data-language"))
                    .isEqualTo(language.toUpperCase(Locale.ROOT));
            assertThat(page.select(".staff-edition-tab[data-language=HY] [data-status]").text())
                    .isEqualTo(bundle.getString("editor.status.PUBLISHED"));
            assertThat(page.select(".staff-edition-tab[data-language=EN] [data-status]").text())
                    .isEqualTo(bundle.getString("editor.status.DRAFT"));
            assertThat(page.select(".staff-edition-tab[data-language=RU] [data-status]").text())
                    .isEqualTo(bundle.getString("editor.status.WITHDRAWN"));
            assertThat(page.select("a[data-language-switch]").eachAttr("target")).containsOnly("_blank");
            assertThat(page.select("[data-language-switch-new-tab]").eachText())
                    .containsOnly(bundle.getString("editor.languageEdition.opensNewTab"));
            assertThat(page.select(".staff-language-switch-live-effect").isEmpty()).isEqualTo(!language.equals("hy"));
            assertThat(page.select("button:not([type=submit]):not([type=button])")).isEmpty();
        }

        var articleWithoutEditions = articles.save(new BlogArticle(DATE));
        var emptyEditionPage = Jsoup.parse(mvc.perform(get(editorPath(articleWithoutEditions.id()) + "/article/EN")
                        .with(user("editor")).param("lang", "en"))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        assertThat(emptyEditionPage.select(".staff-edition-tabs li")).hasSize(3);
        assertThat(emptyEditionPage.select(".staff-edition-tab [data-status]").eachText())
                .containsOnly(ResourceBundle.getBundle("messages", Locale.ENGLISH).getString("editor.status.NEW"));

        var newArticlePage = Jsoup.parse(mvc.perform(get(EDITOR + "/new").with(user("editor"))
                        .param("lang", "en"))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        assertThat(newArticlePage.select(".staff-workbench-rail")).isEmpty();
    }

    @Test
    void shouldSaveArticleAndSwitchToRequestedLanguage() throws Exception {
        var article = articles.save(new BlogArticle(DATE));
        String path = editorPath(article.id()) + "/article/EN";

        mvc.perform(submit(path).param("revision", revision(path)).param("title", "English title")
                        .param("summary", "English summary").param("body", "<p>English body</p>")
                        .param("switchToLanguage", "RU"))
                .andExpect(redirectedUrl(editorPath(article.id()) + "/article/RU"));
    }

    @Test
    void shouldRenderNeutralAccessibleCoverControlsOutsideTheParentSaveFooter() throws Exception {
        var page = Jsoup.parse(mvc.perform(get(EDITOR + "/new").with(user("editor")).param("lang", "en"))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        CoverControlAssertions.assertDecoupledAccessibleCoverControls(page, EDITOR);

        long id = articles.save(new BlogArticle(DATE)).id();
        String shared = editorPath(id);
        String original = revision(shared);
        var invalidCrop = Jsoup.parse(mvc.perform(multipart(shared)
                        .param("articleDate", DATE.toString())
                        .param("revision", original)
                        .param("crop.width", "100")
                        .with(user("editor")).with(csrf()))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        assertThat(invalidCrop.select("details[data-crop-coordinates][open]")).hasSize(1);

        var stale = Jsoup.parse(mvc.perform(multipart(shared)
                        .param("articleDate", DATE.plusDays(1).toString())
                        .param("revision", "stale")
                        .with(user("editor")).with(csrf()))
                .andExpect(status().isConflict()).andReturn().getResponse().getContentAsString());
        assertThat(stale.select(".staff-form-footer [data-cover-save]")).isEmpty();
        assertThat(stale.select(".staff-form-footer a.btn-secondary[href='" + EDITOR + "']")).hasSize(1);
    }

    private void assertEditorAccess(MockHttpServletRequestBuilder guest, MockHttpServletRequestBuilder agent,
                                    MockHttpServletRequestBuilder editor, MockHttpServletRequestBuilder both)
            throws Exception {
        mvc.perform(guest.with(anonymous())).andExpect(redirectedUrl("/staff/login"));
        mvc.perform(agent.with(user("agent"))).andExpect(status().isForbidden());
        mvc.perform(editor.with(user("editor"))).andExpect(status().isOk())
                .andExpect(handler().handlerType(BlogEditorController.class));
        mvc.perform(both.with(user("both"))).andExpect(status().isOk())
                .andExpect(handler().handlerType(BlogEditorController.class));
    }

    @Test
    void shouldRequireExplicitConfirmationBeforeWithdrawingAPublishedEdition() throws Exception {
        BlogArticle article = articles.save(new BlogArticle(DATE));
        BlogLanguageEdition edition = publish(article, EN, "Saved article");
        String path = languageEditionPath(article.id(), "EN");

        var response = mvc.perform(submit(path + "/withdraw").param("revision", revision(path)))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Confirm withdrawal"))).andReturn();
        assertThat(Jsoup.parse(response.getResponse().getContentAsString())
                .select("[data-withdrawal-confirmation] button[name=withdrawalChoice]").eachAttr("value"))
                .containsExactly("confirm", "cancel");

        assertThat(edition.status()).isEqualTo(PUBLISHED);
        assertThat(edition.title()).isEqualTo("Saved article");
    }

    @Test
    void shouldPreservePendingCopyAltTextAndCaptionsUntilWithdrawalIsConfirmed() throws Exception {
        BlogArticle article = articles.save(new BlogArticle(DATE));
        long imageId = addGalleryImage(article.id(), EN, 1, "Saved alt text", "Saved caption");
        UUID imagePublicId = media.imagePublicId(imageId).orElseThrow();
        BlogLanguageEdition edition = new BlogLanguageEdition(article, EN, "Saved article", "Saved summary",
                "<p>Saved body [image:" + imagePublicId + "]</p>");
        edition.changeStatus(PUBLISHED);
        translations.save(edition);
        String path = languageEditionPath(article.id(), "EN");
        String originalRevision = revision(path);

        var prompted = mvc.perform(pendingWithdrawal(path, originalRevision, imagePublicId, null))
                .andExpect(status().isOk()).andReturn();
        var promptedPage = Jsoup.parse(prompted.getResponse().getContentAsString());
        assertThat(promptedPage.text()).contains("Confirm withdrawal", "unsaved changes", "alt text", "captions");
        assertThat(promptedPage.select("[data-withdrawal-confirmation] button[name=withdrawalChoice]").eachAttr("value"))
                .containsExactly("keep", "discard", "cancel");
        var dialog = requireNonNull(promptedPage.selectFirst("[data-withdrawal-dialog]"));
        assertThat(dialog.attr("aria-labelledby")).isEqualTo("withdrawal-dialog-title");
        assertThat(dialog.attr("aria-describedby")).isEqualTo("withdrawal-dialog-description");
        assertThat(dialog.select("button[form=language-edition-form][name=withdrawalChoice]").eachAttr("value"))
                .containsExactly("confirm", "keep", "discard");
        assertThat(dialog.select("[data-withdrawal-cancel]")).hasSize(2);
        assertThat(promptedPage.select("#title").val()).isEqualTo("Pending article");
        assertThat(promptedPage.select("#body").text()).contains("Pending body");
        assertThat(promptedPage.select("input[name='inlineAltTexts[" + imagePublicId + "]']").val())
                .isEqualTo("Pending alt text");
        assertThat(promptedPage.select("input[name='inlineCaptions[" + imagePublicId + "]']").val())
                .isEqualTo("Pending caption");
        assertThat(edition.status()).isEqualTo(PUBLISHED);
        assertThat(edition.title()).isEqualTo("Saved article");
        assertThat(media.articleBodyImages(article.id(), EN).getFirst().altText()).isEqualTo("Saved alt text");
        assertThat(media.articleBodyImages(article.id(), EN).getFirst().caption()).isEqualTo("Saved caption");

        mvc.perform(pendingWithdrawal(path, originalRevision, imagePublicId, "cancel"))
                .andExpect(status().isOk()).andExpect(content().string(containsString("Pending article")));
        assertThat(edition.status()).isEqualTo(PUBLISHED);

        MockHttpSession session = new MockHttpSession();
        captionConflicts.recordReplacement(session, "editor", MediaService.CoverOwner.ARTICLE, article.id(), EN,
                originalRevision, inlineImages.bodyRevision(MediaService.CoverOwner.ARTICLE, article.id()),
                Map.of(imagePublicId, new InlineCaptionConflicts.CaptionChange("Saved caption", "Reviewed caption")),
                Map.of(imagePublicId, "Pending caption"), Map.of());
        var kept = mvc.perform(pendingWithdrawal(path, originalRevision, imagePublicId, "keep").session(session))
                .andExpect(status().isOk()).andExpect(content().string(containsString("Pending article")))
                .andExpect(content().string(containsString("Pending alt text")))
                .andExpect(content().string(containsString("Pending caption"))).andReturn();
        assertThat(edition.status()).isEqualTo(WITHDRAWN);
        assertThat(edition.title()).isEqualTo("Saved article");
        assertThat(media.articleBodyImages(article.id(), EN).getFirst().altText()).isEqualTo("Saved alt text");
        assertThat(media.articleBodyImages(article.id(), EN).getFirst().caption()).isEqualTo("Saved caption");
        assertThat(REVISION.matcher(kept.getResponse().getContentAsString()).find()).isTrue();
        var rebasedConflict = captionConflicts.current(session, "editor", MediaService.CoverOwner.ARTICLE,
                article.id(), EN);
        assertThat(rebasedConflict).isNotNull();
        assertThat(rebasedConflict.revision()).isEqualTo(revision(path));
        assertThat(rebasedConflict.bodyRevision())
                .isEqualTo(inlineImages.bodyRevision(MediaService.CoverOwner.ARTICLE, article.id()));
    }

    @Test
    void shouldDiscardPendingCopyAndImageTextOnlyAfterConfirmedWithdrawal() throws Exception {
        BlogArticle article = articles.save(new BlogArticle(DATE));
        long imageId = addGalleryImage(article.id(), EN, 1, "Saved alt text", "Saved caption");
        UUID imagePublicId = media.imagePublicId(imageId).orElseThrow();
        BlogLanguageEdition edition = new BlogLanguageEdition(article, EN, "Saved article", "Saved summary",
                "<p>Saved body [image:" + imagePublicId + "]</p>");
        edition.changeStatus(PUBLISHED);
        translations.save(edition);
        String path = languageEditionPath(article.id(), "EN");

        mvc.perform(pendingWithdrawal(path, revision(path), imagePublicId, "discard"))
                .andExpect(status().is3xxRedirection());

        var withdrawn = translations.findByArticleIdAndLanguage(article.id(), EN).orElseThrow();
        assertThat(withdrawn.status()).isEqualTo(WITHDRAWN);
        assertThat(withdrawn.title()).isEqualTo("Saved article");
        assertThat(withdrawn.body()).contains("Saved body").doesNotContain("Pending body");
        assertThat(media.articleBodyImages(article.id(), EN).getFirst().altText()).isEqualTo("Saved alt text");
        assertThat(media.articleBodyImages(article.id(), EN).getFirst().caption()).isEqualTo("Saved caption");
    }

    @ParameterizedTest
    @ValueSource(strings = {"keep", "discard"})
    void shouldAllowExplicitWithdrawalChoiceWhenPendingCopyIsInvalid(String choice) throws Exception {
        BlogArticle article = articles.save(new BlogArticle(DATE));
        BlogLanguageEdition edition = publish(article, EN, "Saved article");
        String path = languageEditionPath(article.id(), "EN");
        var request = submit(path + "/withdraw").param("revision", revision(path))
                .param("title", "").param("summary", "Pending summary").param("body", "Pending body")
                .param("withdrawalChoice", choice);

        if ("keep".equals(choice)) {
            var response = mvc.perform(request).andExpect(status().isOk()).andReturn();
            assertThat(Jsoup.parse(response.getResponse().getContentAsString()).select("#title").val()).isEmpty();
        } else {
            mvc.perform(request).andExpect(status().is3xxRedirection());
        }

        assertThat(edition.status()).isEqualTo(WITHDRAWN);
        assertThat(edition.title()).isEqualTo("Saved article");
    }

    @Test
    void shouldRejectStaleConfirmedWithdrawalAndRedisplayPendingInput() throws Exception {
        BlogArticle article = articles.save(new BlogArticle(DATE));
        publish(article, EN, "Saved article");
        String path = languageEditionPath(article.id(), "EN");
        String originalRevision = revision(path);
        saveCompleteCopy(path, originalRevision, "Winning article");

        mvc.perform(pendingWithdrawal(path, originalRevision, null, "discard"))
                .andExpect(status().isConflict())
                .andExpect(content().string(containsString("Pending article")))
                .andExpect(content().string(containsString("value=\"" + originalRevision + "\"")));

        var latest = translations.findByArticleIdAndLanguage(article.id(), EN).orElseThrow();
        assertThat(latest.status()).isEqualTo(PUBLISHED);
        assertThat(latest.title()).isEqualTo("Winning article");
    }

    @Test
    void shouldCreatePublishWithdrawAndRepublishAtTheSamePublicUuid() throws Exception {
        mvc.perform(submit(EDITOR)).andExpect(status().isOk())
                .andExpect(content().string(containsString("This field is required.")));
        mvc.perform(submit(EDITOR).param("articleDate", "invalid")).andExpect(status().isOk())
                .andExpect(content().string(containsString("Enter a valid article date.")));
        String shared = mvc.perform(submit(EDITOR).param("articleDate", DATE.toString()))
                .andExpect(status().isFound()).andReturn().getResponse().getRedirectedUrl();
        UUID publicId = UUID.fromString(shared.substring(EDITOR.length() + 1));
        assertThat(publicId.version()).isEqualTo(4);
        long id = articles.findByPublicId(publicId).orElseThrow().id();
        assertThat(shared).isEqualTo(editorPath(id));
        mvc.perform(get(EDITOR).with(user("editor"))).andExpect(status().isOk())
                .andExpect(content().string(containsString("href=\"" + shared + "\"")));
        assertVisibility(id);

        String hy = shared + "/article/HY";
        String en = shared + "/article/EN";
        String ru = shared + "/article/RU";
        mvc.perform(submit(hy).param("revision", revision(hy)).param("title", "Draft"))
                .andExpect(redirectedUrl(hy));
        saveCompleteCopy(en, revision(en), "English article");
        saveCompleteCopy(ru, revision(ru), "Russian article");
        assertVisibility(id);

        transition(en, "publish");
        assertVisibility(id, "en");
        mvc.perform(submit(shared).param("revision", revision(shared)).param("articleDate", ""))
                .andExpect(status().isOk()).andExpect(content().string(containsString("This field is required.")));
        assertVisibility(id, "en");
        transition(ru, "publish");
        assertVisibility(id, "en", "ru");
        transition(ru, "withdraw");
        assertVisibility(id, "en");
        transition(en, "withdraw");
        assertVisibility(id);
        transition(en, "publish");
        assertVisibility(id, "en");

        saveCompleteCopy(en, revision(en), "Revised English article");
        String updatedDate = DATE.plusDays(2).toString();
        mvc.perform(submit(shared).param("revision", revision(shared)).param("articleDate", updatedDate))
                .andExpect(redirectedUrl(shared));
        var updatedArticle = articles.findByPublicId(publicId).orElseThrow();
        assertThat(updatedArticle.publicId()).isEqualTo(publicId);
        assertThat(updatedArticle.articleDate()).isEqualTo(LocalDate.parse(updatedDate));
    }

    @ParameterizedTest
    @ValueSource(strings = {"title", "summary", "body"})
    void shouldRejectMissingAndWhitespaceOnlyPublicationFields(String missing) throws Exception {
        long id = articles.save(new BlogArticle(DATE)).id();
        String path = languageEditionPath(id, "EN");
        for (String blank : List.of("", " \t\r\n")) {
            var save = submit(path).param("revision", revision(path));
            for (String field : List.of("title", "summary", "body")) {
                if (!field.equals(missing)) {
                    save.param(field, "Valid " + field);
                } else if (!blank.isEmpty()) {
                    save.param(field, blank);
                }
            }
            mvc.perform(save).andExpect(redirectedUrl(path));
            mvc.perform(submit(path + "/publish").param("revision", revision(path)))
                    .andExpect(status().isOk())
                    .andExpect(content().string(containsString("Complete these fields")))
                    .andExpect(model().attribute("errorFields", List.of(missing)));
            assertVisibility(id);
        }
    }

    @Test
    void shouldKeepFirstSaveAndRedisplayTheStaleFormWithItsOriginalRevision() throws Exception {
        long id = articles.save(new BlogArticle(DATE)).id();
        String path = languageEditionPath(id, "EN");
        String original = revision(path);
        saveCompleteCopy(path, original, "Winning title");
        mvc.perform(submit(path).param("revision", original).param("title", "Losing title")
                        .param("summary", "Losing summary").param("body", "Losing body"))
                .andExpect(status().isConflict())
                .andExpect(content().string(containsString("Reload the page")))
                .andExpect(content().string(containsString("Reload editor")))
                .andExpect(content().string(containsString("value=\"Losing title\"")))
                .andExpect(content().string(containsString("Losing summary</textarea>")))
                .andExpect(content().string(containsString("Losing body</textarea>")))
                .andExpect(content().string(containsString("value=\"" + original + "\"")));
        mvc.perform(get(path).with(user("editor"))).andExpect(status().isOk())
                .andExpect(content().string(containsString("value=\"Winning title\"")));
    }

    @Test
    void shouldRejectPublishFromBeforeACopyEditAndKeepTheWinningDraft() throws Exception {
        long id = articles.save(new BlogArticle(DATE)).id();
        String path = languageEditionPath(id, "EN");
        saveCompleteCopy(path, revision(path), "Initial draft");
        String original = revision(path);
        saveCompleteCopy(path, original, "Edited draft");

        mvc.perform(submit(path + "/publish").param("revision", original))
                .andExpect(status().isConflict())
                .andExpect(content().string(containsString("Reload the page")))
                .andExpect(content().string(containsString("value=\"Edited draft\"")));
        assertVisibility(id);
    }

    @Test
    void shouldPublishTheSubmittedArticleCopyInOneSubmission() throws Exception {
        long id = articles.save(new BlogArticle(DATE)).id();
        String path = languageEditionPath(id, "EN");
        saveCompleteCopy(path, revision(path), "Saved draft");
        String original = revision(path);

        mvc.perform(submit(path + "/publish").param("revision", original)
                        .param("title", "Submitted title")
                        .param("summary", "Submitted summary")
                        .param("body", "Submitted body"))
                .andExpect(redirectedUrl(path));

        assertThat(translations.findByArticleIdAndLanguage(id, EN).orElseThrow())
                .extracting(BlogLanguageEdition::title, BlogLanguageEdition::summary, BlogLanguageEdition::body)
                .containsExactly("Submitted title", "Submitted summary", "Submitted body");
        mvc.perform(get(publicPath(id)).param("lang", "en"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Submitted body")));
    }

    @ParameterizedTest
    @ValueSource(strings = {"2030-01-03", "", "invalid"})
    void shouldPreserveTheSubmittedDateWhenASharedEditIsStale(String losingDate) throws Exception {
        long id = articles.save(new BlogArticle(DATE)).id();
        String path = editorPath(id);
        String original = revision(path);
        String winningDate = DATE.plusDays(1).toString();
        mvc.perform(submit(path).param("revision", original).param("articleDate", winningDate))
                .andExpect(redirectedUrl(path));
        mvc.perform(submit(path).param("revision", original).param("articleDate", losingDate))
                .andExpect(status().isConflict())
                .andExpect(content().string(containsString("Reload the page")))
                .andExpect(content().string(matchesPattern(
                        "(?s).*<input(?=[^>]* id=\"articleDate\")[^>]* value=\"" + losingDate + "\"[^>]*>.*")));
        mvc.perform(get(path).with(user("editor"))).andExpect(status().isOk())
                .andExpect(content().string(containsString("value=\"" + winningDate + "\"")));
    }

    @Test
    void shouldRecordCreatorPreserveAfterDisablementShowUnknownAndHardDeleteArticleWithTranslations() throws Exception {
        // Creator attribution + preservation after disablement.
        String creatorLogin = "blog-creator";
        staffAccounts.save(StaffAccountFixtures.editor(creatorLogin));
        String createdPath = mvc.perform(post(EDITOR).with(user(creatorLogin)).with(csrf())
                        .cookie(new Cookie("language", "en")).param("articleDate", DATE.toString()))
                .andExpect(status().isFound()).andReturn().getResponse().getRedirectedUrl();
        UUID publicId = UUID.fromString(createdPath.substring(EDITOR.length() + 1));
        assertThat(publicId.version()).isEqualTo(4);
        long createdId = articles.findByPublicId(publicId).orElseThrow().id();
        saveCompleteCopy(createdPath + "/article/EN", revision(createdPath + "/article/EN"), "Authored post");

        staffService.disable(creatorLogin);

        for (String path : List.of(createdPath, createdPath + "/delete")) {
            mvc.perform(get(path).param("lang", "en").with(user("editor")))
                    .andExpect(status().isOk())
                    .andExpect(content().string(containsString(creatorLogin)));
        }

        // Historical unknown creator fallback.
        long historicalId = articles.save(new BlogArticle(DATE)).id();
        for (String path : List.of(editorPath(historicalId), editorPath(historicalId) + "/delete")) {
            mvc.perform(get(path).param("lang", "en").with(user("editor")))
                    .andExpect(status().isOk())
                    .andExpect(content().string(containsString("Unknown creator (historical record)")));
        }

        // Roles, CSRF, and GET safety on /delete.
        String deletePath = createdPath + "/delete";
        mvc.perform(get(deletePath).with(anonymous())).andExpect(redirectedUrl("/staff/login"));
        mvc.perform(get(deletePath).with(user("agent"))).andExpect(status().isForbidden());
        mvc.perform(post(deletePath).with(user("agent")).with(csrf()).param("revision", "x"))
                .andExpect(status().isForbidden());
        mvc.perform(post(deletePath).with(user("editor")).param("revision", "x"))
                .andExpect(status().isForbidden());

        String staleDeleteRev = revision(deletePath);
        assertThat(articles.findById(createdId)).isPresent();

        // Intervening publish invalidates delete confirmation with 409.
        transition(createdPath + "/article/EN", "publish");
        mvc.perform(submit(deletePath).param("revision", staleDeleteRev))
                .andExpect(status().isConflict())
                .andExpect(content().string(containsString("Reload the confirmation page")));

        // Valid delete by dual-role removes article and translations; subsequent edit returns 404.
        String freshDeleteRev = revision(deletePath);
        String staleSharedRev = revision(createdPath);
        mvc.perform(post(deletePath).with(user("both")).with(csrf()).cookie(new Cookie("language", "en"))
                        .param("revision", freshDeleteRev))
                .andExpect(redirectedUrl(EDITOR));
        assertThat(articles.findById(createdId)).isEmpty();
        assertThat(translations.findByArticleIdOrderByLanguageAsc(createdId)).isEmpty();
        mvc.perform(submit(createdPath).param("revision", staleSharedRev).param("articleDate", DATE.plusDays(1).toString()))
                .andExpect(status().isNotFound());
    }

    @Test
    void shouldRenderMigratedLiteralLegacyMarkupAsTextAndSanitizeOnRender() throws Exception {
        var article = articles.save(new BlogArticle(DATE));
        var legacy = new BlogLanguageEdition(article, EN, "Legacy", "Summary",
                "<p>&lt;b&gt;Literal&lt;/b&gt; &amp; &lt;script&gt;x&lt;/script&gt;<br>Line 2</p><script>injected()</script>");
        legacy.changeStatus(PUBLISHED);
        translations.save(legacy);

        mvc.perform(get(publicPath(article.id())).param("lang", "en"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString(
                        "<p>&lt;b&gt;Literal&lt;/b&gt; &amp; &lt;script&gt;x&lt;/script&gt;<br>Line 2</p>")))
                .andExpect(content().string(not(containsString("injected()"))));

        mvc.perform(get(languageEditionPath(article.id(), "EN")).with(user("editor")).param("lang", "en"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString(
                        "&lt;p&gt;&amp;lt;b&amp;gt;Literal&amp;lt;/b&amp;gt; &amp;amp; &amp;lt;script&amp;gt;x&amp;lt;/script&amp;gt;&lt;br&gt;Line 2&lt;/p&gt;</textarea>")))
                .andExpect(content().string(not(containsString("injected()"))));
    }

    @Test
    void shouldRejectBlankHtmlPublicationAndUseSanitizedBodyOnStaleAndHtmxRedisplay() throws Exception {
        long id = articles.save(new BlogArticle(DATE)).id();
        String path = languageEditionPath(id, "EN");

        // Blank HTML cannot publish.
        mvc.perform(submit(path).param("revision", revision(path))
                        .param("title", "Title")
                        .param("summary", "Summary")
                        .param("body", "<p>&nbsp;</p><p><br></p>"))
                .andExpect(redirectedUrl(path));
        mvc.perform(submit(path + "/publish").param("revision", revision(path)))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Complete these fields")))
                .andExpect(model().attribute("errorFields", List.of("body")));
        assertVisibility(id);

        // Publish valid formatted HTML, then reject blank HTML update while preserving published copy.
        String validRev = revision(path);
        mvc.perform(submit(path).param("revision", validRev)
                        .param("title", "Published")
                        .param("summary", "Summary")
                        .param("body", "<p>Visible copy</p>"))
                .andExpect(redirectedUrl(path));
        transition(path, "publish");

        String publishedRev = revision(path);
        mvc.perform(submit(path).param("revision", publishedRev)
                        .param("title", "Published")
                        .param("summary", "Summary")
                        .param("body", "<p><br></p><script>bad()</script>"))
                .andExpect(status().isOk())
                .andExpect(model().attribute("errorFields", List.of("body")))
                .andExpect(content().string(not(containsString("bad()"))));
        mvc.perform(get(publicPath(id)).param("lang", "en"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("<p>Visible copy</p>")));

        // HTMX stale save returns 409 and redisplays sanitized submitted body with original revision.
        mvc.perform(submit(path).param("revision", publishedRev)
                        .param("title", "Published")
                        .param("summary", "Summary")
                        .param("body", "<p>Winning update</p>"))
                .andExpect(redirectedUrl(path));

        mvc.perform(submit(path).header("HX-Request", "true")
                        .param("revision", publishedRev)
                        .param("title", "Losing title")
                        .param("summary", "Losing summary")
                        .param("body", "<p><b>Losing</b></p><script>xss()</script>"))
                .andExpect(status().isConflict())
                .andExpect(content().string(containsString("Reload the page")))
                .andExpect(content().string(containsString("&lt;p&gt;&lt;strong&gt;Losing&lt;/strong&gt;&lt;/p&gt;</textarea>")))
                .andExpect(content().string(not(containsString("xss()"))))
                .andExpect(content().string(containsString("value=\"" + publishedRev + "\"")));
    }

    @Test
    void shouldPreviewAndSaveMixedInlineBatchInSelectionOrder() throws Exception {
        long id = articles.save(new BlogArticle(DATE)).id();
        String path = languageEditionPath(id, "EN");
        String original = revision(path);
        var first = inlineImageFile("first.png", Color.RED);
        var duplicate = new MockMultipartFile("inlineImage", "duplicate.png", "image/png", first.getBytes());
        var corrupt = corruptInlineImageFile();
        var last = inlineImageFile("last.png", Color.BLUE);

        String previewResponse = mvc.perform(inlineUploadRequest(path, original,
                        List.of(first, duplicate, corrupt, last), "preview", null))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        var previewPage = Jsoup.parse(previewResponse);
        var results = previewPage.select("[data-inline-upload-result]");
        assertThat(results).hasSize(4);
        assertThat(results.eachAttr("data-inline-upload-status"))
                .containsExactly("preview", "error", "error", "preview");
        assertThat(results.eachText()).anySatisfy(text -> assertThat(text).contains("first.png"))
                .anySatisfy(text -> assertThat(text).contains("duplicate.png"))
                .anySatisfy(text -> assertThat(text).contains("corrupt.png"))
                .anySatisfy(text -> assertThat(text).contains("last.png"));
        List<String> confirmations = previewPage.select("input[name=inlineImageConfirmation]").eachAttr("value");
        assertThat(confirmations).hasSize(2).allSatisfy(token -> assertThat(token).isNotBlank());
        assertThat(media.articleBodyImages(id, EN)).isEmpty();

        String confirmedResponse = mvc.perform(confirmInlineUpload(path, original, List.of(first, last), previewPage))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        var confirmedPage = Jsoup.parse(confirmedResponse);
        assertThat(confirmedPage.select("[data-inline-upload-result][data-inline-upload-status=saved]")).hasSize(2);
        assertThat(confirmedPage.select("[data-inline-upload-result][data-inline-upload-status=error]")).hasSize(2);
        assertThat(media.articleBodyImages(id, EN)).extracting(MediaService.BodyImage::sourceDigest)
                .containsExactly(sourceDigest(first), sourceDigest(last));
    }

    @Test
    void shouldSaveValidFileBesideAnOversizedFileWithinTheRequestLimit() throws Exception {
        long id = articles.save(new BlogArticle(DATE)).id();
        String path = languageEditionPath(id, "EN");
        String original = revision(path);
        var oversized = new MockMultipartFile("inlineImage", "large.png", "image/png",
                new byte[5 * 1024 * 1024 + 1]);
        var valid = inlineImageFile("valid.png", Color.ORANGE);

        String previewResponse = mvc.perform(inlineUploadRequest(path, original, List.of(oversized, valid),
                        "preview", null))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        var previewPage = Jsoup.parse(previewResponse);
        assertThat(previewPage.select("[data-inline-upload-result]").eachAttr("data-inline-upload-status"))
                .containsExactly("error", "preview");
        assertThat(previewPage.text()).contains("Choose an image no larger than 5 MiB.");

        var confirmedPage = Jsoup.parse(mvc.perform(confirmInlineUpload(path, original, List.of(valid), previewPage))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8));
        assertThat(confirmedPage.select("[data-inline-upload-result]").eachAttr("data-inline-upload-status"))
                .containsExactly("saved", "error");
        assertThat(media.articleBodyImages(id, EN)).extracting(MediaService.BodyImage::sourceDigest)
                .containsExactly(sourceDigest(valid));
    }

    @Test
    void shouldRejectBatchesLargerThanFiveWithoutProcessingOrSavingFiles() throws Exception {
        long id = articles.save(new BlogArticle(DATE)).id();
        String path = languageEditionPath(id, "EN");
        String original = revision(path);
        List<MockMultipartFile> files = List.of(
                inlineImageFile("one.png", Color.RED),
                inlineImageFile("two.png", Color.ORANGE),
                inlineImageFile("three.png", Color.YELLOW),
                inlineImageFile("four.png", Color.GREEN),
                inlineImageFile("five.png", Color.BLUE),
                inlineImageFile("six.png", Color.MAGENTA));

        String response = mvc.perform(inlineUploadRequest(path, original, files, "preview", null))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        var page = Jsoup.parse(response);
        assertThat(page.text()).contains("Select no more than five images at a time.");
        var upload = page.selectFirst("#inlineImages");
        assertThat(upload).isNotNull();
        assertThat(upload.attr("aria-invalid")).isEqualTo("true");
        assertThat(upload.attr("aria-describedby").split("\\s+"))
                .containsExactly("inline-image-help", "inline-batch-error");
        assertThat(page.select("#inline-image-help, #inline-batch-error")).hasSize(2);
        assertThat(page.select("[data-inline-upload-result]")).isEmpty();
        assertThat(media.articleBodyImages(id, EN)).isEmpty();
    }

    @Test
    void shouldKeepInvalidFilesFromConsumingTheRemainingBatchCapacity() throws Exception {
        long id = articles.save(new BlogArticle(DATE)).id();
        String path = languageEditionPath(id, "EN");
        var validFiles = new ArrayList<MockMultipartFile>();
        for (int index = 0; index < 11; index++) {
            validFiles.add(inlineImageFile("image-" + index + ".png",
                    new Color(index * 17, index * 11, 255 - index * 10)));
        }

        for (int offset = 0; offset < 10; offset += 5) {
            String original = revision(path);
            List<MockMultipartFile> batch = validFiles.subList(offset, offset + 5);
            var previewPage = Jsoup.parse(mvc.perform(inlineUploadRequest(path, original, batch, "preview", null))
                    .andExpect(status().isOk()).andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8));
            assertThat(previewPage.select("[data-inline-upload-result]").eachAttr("data-inline-upload-status"))
                    .containsOnly("preview").hasSize(batch.size());
            List<String> confirmations = previewPage.select("input[name=inlineImageConfirmation]").eachAttr("value");
            var confirmedPage = Jsoup.parse(mvc.perform(inlineUploadRequest(path, original, batch,
                            "confirm", confirmations))
                    .andExpect(status().isOk()).andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8));
            assertThat(confirmedPage.select("[data-inline-upload-result][data-inline-upload-status=saved]"))
                    .hasSize(batch.size());
        }

        String eleventhRevision = revision(path);
        List<MockMultipartFile> eleventhBatch = List.of(validFiles.get(10));
        var eleventhPreview = Jsoup.parse(mvc.perform(inlineUploadRequest(path, eleventhRevision, eleventhBatch,
                        "preview", null))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8));
        List<String> eleventhConfirmations = eleventhPreview.select("input[name=inlineImageConfirmation]")
                .eachAttr("value");
        mvc.perform(inlineUploadRequest(path, eleventhRevision, eleventhBatch, "confirm", eleventhConfirmations))
                .andExpect(status().isOk());

        String original = revision(path);
        List<MockMultipartFile> finalBatch = List.of(corruptInlineImageFile(),
                inlineImageFile("final-valid.png", Color.CYAN),
                inlineImageFile("over-capacity.png", Color.MAGENTA));
        var previewPage = Jsoup.parse(mvc.perform(inlineUploadRequest(path, original, finalBatch, "preview", null))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8));
        assertThat(previewPage.select("[data-inline-upload-result]").eachAttr("data-inline-upload-status"))
                .containsExactly("error", "preview", "error");
        assertThat(previewPage.select("[data-inline-upload-result]").eachText())
                .anySatisfy(text -> assertThat(text).contains("The gallery is full."));
        assertThat(media.articleBodyImages(id, EN)).hasSize(11);

        var confirmedPage = Jsoup.parse(mvc.perform(confirmInlineUpload(path, original, List.of(finalBatch.get(1)),
                        previewPage))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8));
        assertThat(confirmedPage.select("[data-inline-upload-result]").eachAttr("data-inline-upload-status"))
                .containsExactly("saved", "error", "error");
        assertThat(media.articleBodyImages(id, EN)).hasSize(12);
    }

    @Test
    void shouldRejectTheWholeBatchWhenItsRevisionChangesAfterPreview() throws Exception {
        long id = articles.save(new BlogArticle(DATE)).id();
        String path = languageEditionPath(id, "EN");
        String original = revision(path);
        List<MockMultipartFile> files = List.of(inlineImageFile("first.png", Color.RED),
                inlineImageFile("second.png", Color.BLUE));
        var previewPage = Jsoup.parse(mvc.perform(inlineUploadRequest(path, original, files, "preview", null))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8));
        List<String> confirmations = previewPage.select("input[name=inlineImageConfirmation]").eachAttr("value");

        mvc.perform(submit(path).param("revision", original).param("title", "Updated article")
                        .param("summary", "Article summary").param("body", "<p>Updated draft</p>"))
                .andExpect(redirectedUrl(path));
        mvc.perform(inlineUploadRequest(path, original, files, "confirm", confirmations))
                .andExpect(status().isConflict());
        assertThat(media.articleBodyImages(id, EN)).isEmpty();
    }

    @Test
    void shouldPreviewInlineUploadAndPublishOnlyTheReferencedImageWithLocalizedText() throws Exception {
        long id = articles.save(new BlogArticle(DATE)).id();
        String path = languageEditionPath(id, "EN");
        String original = revision(path);
        var previewResponse = mvc.perform(multipart(path + "/inline-image").file(inlineImageFile())
                        .param("revision", original).param("title", "Article title")
                        .param("summary", "Article summary").param("body", "<p>Unsaved draft text</p>")
                        .param("inlineImageAlt", "\u00a0").param("inlineImageCaption", "Mountain view")
                        .param("inlineImageAction", "preview").with(user("editor")).with(csrf()))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "private, no-store"))
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        var previewPage = Jsoup.parse(previewResponse);
        String confirmation = requireNonNull(previewPage.selectFirst("input[name=inlineImageConfirmation]")).val();
        assertThat(previewPage.selectFirst("img[src*=/pending/]")).isNotNull();
        assertThat(previewPage.selectFirst("input#inlineImages[multiple]")).isNotNull();
        assertThat(previewPage.selectFirst("[data-gallery-reselect]")).isNotNull();
        byte[] previewBytes = mvc.perform(get(requireNonNull(previewPage.selectFirst("img[src*=/pending/]"))
                        .attr("src")).with(user("editor")))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsByteArray();
        assertThat(ImageIO.read(new ByteArrayInputStream(previewBytes)).getRGB(0, 0) & 0x00ffffff)
                .isEqualTo(0x00ffffff);
        assertThat(requireNonNull(previewPage.selectFirst("input[name=title]")).val()).isEqualTo("Article title");
        assertThat(requireNonNull(previewPage.selectFirst("textarea[name=body]")).text())
                .isEqualTo("<p>Unsaved draft text</p>");
        assertThat(media.articleBodyImages(id, EN)).isEmpty();

        var confirmedResponse = mvc.perform(multipart(path + "/inline-image").file(inlineImageFile())
                        .param("revision", original).param("title", "Article title")
                        .param("summary", "Article summary").param("body", "<p>Unsaved draft text</p>")
                        .param("inlineImageAlt", "\u00a0").param("inlineImageCaption", "Mountain view")
                        .param("inlineImageConfirmation", confirmation).param("inlineImageAction", "confirm")
                        .with(user("editor")).with(csrf()))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        var editorPage = Jsoup.parse(confirmedResponse);
        String marker = requireNonNull(editorPage.selectFirst("code")).text();
        assertThat(marker).matches("\\[image:[0-9a-fA-F-]{36}]");
        UUID imagePublicId = UUID.fromString(marker.substring(7, marker.length() - 1));
        var bodyImage = media.articleBodyImages(id, EN).getFirst();
        assertThat(bodyImage.publicId()).isEqualTo(imagePublicId);
        assertThat(bodyImage.altText()).isEqualTo("\u00a0");
        assertThat(bodyImage.caption()).isEqualTo("Mountain view");
        var duplicate = Jsoup.parse(mvc.perform(multipart(path + "/inline-image").file(inlineImageFile())
                        .file(inlineImageFile())
                        .param("revision", revision(path)).param("inlineImageAction", "preview")
                        .param("title", "Pending duplicate").with(user("editor")).with(csrf())
                        .cookie(new Cookie("language", "en")))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        assertThat(duplicate.text()).contains("matches an image already in this gallery");
        assertThat(duplicate.select("code").eachText()).containsOnly(marker);
        assertThat(duplicate.select("[id^=gallery-duplicate-] img[src*=/staff/editor/media/]")).hasSize(2);
        List<String> ids = duplicate.select("[id]").eachAttr("id");
        assertThat(ids.stream().distinct().toList()).hasSize(ids.size());
        assertThat(media.articleBodyImages(id, EN)).hasSize(1);
        var publicVariant = bodyImage.variants().getFirst();
        mvc.perform(get(publicVariant.publicUrl())).andExpect(status().isNotFound())
                .andExpect(header().string("Cache-Control", "no-store"));
        mvc.perform(submit(path).param("revision", original).param("title", "Stale title")
                        .param("summary", "Stale summary").param("body", "Stale body"))
                .andExpect(status().isConflict()).andExpect(content().string(containsString("Stale title")));

        long otherId = articles.save(new BlogArticle(DATE)).id();
        String otherPath = languageEditionPath(otherId, "EN");
        String foreignBody = "<p>Other article text.</p><p>" + marker + "</p>";
        var foreignResponse = mvc.perform(submit(otherPath).param("revision", revision(otherPath))
                        .param("title", "Other title").param("summary", "Other summary").param("body", foreignBody))
                .andExpect(status().isOk()).andExpect(model().attribute("errorFields", List.of("body")))
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        assertThat(foreignResponse).contains("&lt;p&gt;Other article text.&lt;/p&gt;&lt;p&gt;" + marker
                + "&lt;/p&gt;");

        String body = "<p>Visible story text.</p><p>" + marker + "</p>";
        mvc.perform(submit(path).param("revision", revision(path)).param("title", "Article title")
                        .param("summary", "Article summary").param("body", body))
                .andExpect(redirectedUrl(path));
        mvc.perform(submit(path + "/publish").param("revision", revision(path)))
                .andExpect(status().isOk()).andExpect(model().attribute("errorFields", List.of("body")));

        mvc.perform(submit(path).param("revision", revision(path)).param("title", "Article title")
                        .param("summary", "Article summary").param("body", body)
                        .param("inlineAltTexts[" + imagePublicId + "]", "A mountain at sunrise")
                        .param("inlineCaptions[" + imagePublicId + "]", "Mountain view"))
                .andExpect(redirectedUrl(path));
        mvc.perform(submit(path + "/publish").param("revision", revision(path)))
                .andExpect(redirectedUrl(path));

        var articlePage = Jsoup.parse(mvc.perform(get(publicPath(id)).param("lang", "en"))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8));
        Element renderedImage = requireNonNull(articlePage.selectFirst(".rich-text-figure img"));
        assertThat(renderedImage.attr("alt")).isEqualTo("A mountain at sunrise");
        assertThat(renderedImage.attr("srcset")).contains("640w");
        assertThat(articlePage.selectFirst(".rich-text-figure figcaption").text()).isEqualTo("Mountain view");
        String imageUrl = renderedImage.attr("src");
        assertThat(imageUrl).contains("/" + imagePublicId + "/");
        var imageResponse = mvc.perform(get(imageUrl)).andExpect(status().isOk())
                .andExpect(content().contentType("image/jpeg"));
        String etag = imageResponse.andReturn().getResponse().getHeader("ETag");
        var notModified = mvc.perform(get(imageUrl).header("If-None-Match", etag))
                .andExpect(status().isNotModified()).andReturn().getResponse();
        assertThat(notModified.getContentAsByteArray()).isEmpty();
        mvc.perform(confirmedWithdrawal(path, revision(path)))
                .andExpect(redirectedUrl(path));
        mvc.perform(get(imageUrl).header("If-None-Match", etag)).andExpect(status().isNotFound())
                .andExpect(header().string("Cache-Control", "no-store"));
    }

    @Test
    void shouldRenderLocalizedSourceEditorWithBootstrapOutsideSwapTarget() throws Exception {
        long id = articles.save(new BlogArticle(DATE)).id();
        String path = languageEditionPath(id, "EN");
        long imageId = addGalleryImage(id, 1);

        for (String lang : List.of("hy", "en", "ru")) {
            var bundle = ResourceBundle.getBundle("messages",
                    lang.equals("hy") ? Locale.ROOT : Locale.forLanguageTag(lang));
            var page = Jsoup.parse(mvc.perform(get(path).with(user("editor")).param("lang", lang)
                            .header("HX-Request", "true"))
                    .andExpect(status().isOk())
                    .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8));

            assertThat(page.select("script[src$=/rich-text.js]")).hasSize(1);
            assertThat(page.select("head script[src$=/rich-text.js]")).hasSize(1);
            assertThat(page.select("script[src$=/quill.js], link[href$=/quill.snow.css]")).isEmpty();
            assertThat(page.select("label[for=body][id=editor-label-body]")).hasSize(1);
            var bodyField = page.selectFirst("textarea#body[name=body][data-rich-text-source]:not([hidden])");
            assertThat(bodyField).isNotNull();
            assertThat(bodyField.attr("aria-describedby").split("\\s+"))
                    .containsExactly("editor-source-help-body", "editor-inline-marker-help-body");
            List<String> ids = page.select("[id]").eachAttr("id");
            assertThat(ids.stream().distinct().toList()).hasSize(ids.size());
            assertThat(page.select("button:not([type])")).isEmpty();
            assertThat(page.select("[style]")).isEmpty();
            Element richTextField = requireNonNull(page.selectFirst("[data-rich-text-field]"));
            assertThat(richTextField.attr("data-inline-caption-label"))
                    .isEqualTo(bundle.getString("editor.blog.inline.captionLabel"));
            assertThat(richTextField.attr("data-inline-remove-label"))
                    .isEqualTo(bundle.getString("editor.gallery.removePlacement"));
            Element insertImage = requireNonNull(page.selectFirst("[data-inline-image-insert]"));
            assertThat(insertImage.attr("type")).isEqualTo("button");
            assertThat(insertImage.attr("data-image-id")).isEqualTo(media.imagePublicId(imageId).orElseThrow().toString());
            assertThat(insertImage.text()).isEqualTo(bundle.getString("editor.gallery.insertPlacement"));
            assertThat(page.select("[data-rich-text-shell][hidden]")).hasSize(1);
            Element toolbar = page.selectFirst("[role=toolbar]");
            assertThat(toolbar).isNotNull();
            assertThat(toolbar.attr("aria-label")).isEqualTo(bundle.getString("editor.richText.toolbar"));
            assertThat(toolbar.select("[data-rt-cmd=bold]").attr("aria-label"))
                    .isEqualTo(bundle.getString("editor.richText.bold"));
            assertThat(toolbar.select("button[type=button][data-rt-cmd=clean]").attr("aria-label"))
                    .isEqualTo(bundle.getString("editor.richText.clearFormatting"));
            var linkDialog = page.selectFirst("dialog[data-rich-text-link-dialog]:not([open])");
            assertThat(linkDialog).isNotNull();
            assertThat(linkDialog.attr("aria-label")).isEqualTo(bundle.getString("editor.richText.linkDialog"));
            assertThat(linkDialog.select("input#editor-link-url-body[autofocus]")).hasSize(1);
            assertThat(linkDialog.select("button[type=button][data-rich-text-link-apply]").text())
                    .isEqualTo(bundle.getString("editor.richText.linkApply"));
        }

        for (String asset : List.of(
                "/assets/quill.js",
                "/assets/quill.snow.css",
                "/assets/quill.LICENSE",
                "/assets/quill.js.LICENSE.txt",
                "/assets/rich-text.js")) {
            mvc.perform(get(asset)).andExpect(status().isOk());
        }

        mvc.perform(get("/staff/editor/pages/about/editions/EN").with(user("editor")).param("lang", "en"))
                .andExpect(status().isOk())
                .andExpect(content().string(not(containsString("data-rich-text-field"))))
                .andExpect(content().string(containsString("/assets/rich-text.js")))
                .andExpect(content().string(not(containsString("/assets/quill.js"))));
    }

    @Test
    void shouldReorderAFullGalleryWithoutSavingDraftCopyAndKeepTheNewRevisionUsable() throws Exception {
        long id = articles.save(new BlogArticle(DATE)).id();
        String path = languageEditionPath(id, "EN");
        saveCompleteCopy(path, revision(path), "Saved title");
        var gallery = new java.util.ArrayList<Long>();
        for (int index = 1; index <= 12; index++) {
            gallery.add(addGalleryImage(id, index));
        }
        long first = gallery.getFirst();
        UUID firstPublicId = media.articleBodyImages(id, EN).stream()
                .filter(image -> image.imageId() == first).findFirst().orElseThrow().publicId();
        UUID secondPublicId = media.articleBodyImages(id, EN).get(1).publicId();
        String original = revision(path);
        var fragment = Jsoup.parse(mvc.perform(submit(path + "/gallery/" + firstPublicId + "/DOWN")
                        .header("HX-Request", "true").param("revision", original)
                        .param("title", "").param("body", "<p>[IMAGE:broken]</p>")
                        .param("inlineCaptions[" + firstPublicId + "]", ""))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        assertThat(fragment.selectFirst("textarea[name=body]")).isNull();
        assertThat(fragment.select("code").eachText()).startsWith("[image:" + secondPublicId + "]",
                "[image:" + firstPublicId + "]");
        assertThat(requireNonNull(fragment.selectFirst("#inline-caption-" + firstPublicId)).val()).isEmpty();
        assertThat(media.articleBodyImages(id, EN).get(1).caption()).isEqualTo("Stored caption");
        assertThat(translations.findByArticleIdAndLanguage(id, EN).orElseThrow().title()).isEqualTo("Saved title");
        String updated = requireNonNull(fragment.selectFirst("input[name=revision]")).val();
        assertThat(updated).isNotEqualTo(original);
        saveCompleteCopy(path, updated, "Explicit save");
        mvc.perform(submit(path + "/gallery/" + firstPublicId + "/UP").param("revision", updated)
                        .param("title", "Unsaved stale title"))
                .andExpect(status().isConflict())
                .andExpect(content().string(containsString("Unsaved stale title")));
    }

    @Test
    void shouldRecheckReferencesOnDeleteAndKeepPendingCaptionsThroughCancellation() throws Exception {
        long id = articles.save(new BlogArticle(DATE)).id();
        String path = languageEditionPath(id, "EN");
        String sibling = languageEditionPath(id, "RU");
        long target = addGalleryImage(id, 1);
        long other = addGalleryImage(id, 2);
        UUID targetPublicId = media.imagePublicId(target).orElseThrow();
        UUID otherPublicId = media.imagePublicId(other).orElseThrow();
        String marker = "<p>[image:" + targetPublicId + "]</p>";
        String action = path + "/gallery/" + targetPublicId;
        String original = revision(path);
        mvc.perform(submit(action + "/DELETE").param("revision", original)
                        .param("body", marker + "<p>[IMAGE:unfinished]</p>"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("in the current form")))
                .andExpect(content().string(not(containsString("name=\"galleryConfirmation\""))));

        var confirmation = Jsoup.parse(mvc.perform(submit(action + "/DELETE").param("revision", original)
                        .param("title", "Pending title")
                        .param("inlineCaptions[" + otherPublicId + "]", "Other pending caption"))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        String initialToken = requireNonNull(confirmation.selectFirst("input[name=galleryConfirmation]")).val();
        assertThat(confirmation.text()).doesNotContain("discard its unsaved caption");
        var warned = Jsoup.parse(mvc.perform(submit(action + "/CONFIRM").param("revision", original)
                        .header("HX-Request", "true").param("galleryConfirmation", initialToken)
                        .param("inlineCaptions[" + targetPublicId + "]", ""))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        assertThat(warned.text()).contains("discard its unsaved caption");
        String token = requireNonNull(warned.selectFirst("input[name=galleryConfirmation]")).val();
        mvc.perform(submit(action + "/CANCEL").param("revision", original)
                        .param("title", "Pending title").param("inlineCaptions[" + otherPublicId + "]", "Other pending caption"))
                .andExpect(status().isOk()).andExpect(content().string(containsString("Pending title")))
                .andExpect(content().string(containsString("Other pending caption")));

        mvc.perform(post(action + "/CONFIRM").with(user("editor")).param("revision", original)
                        .param("galleryConfirmation", token))
                .andExpect(status().isForbidden());
        mvc.perform(submit(sibling).param("revision", revision(sibling)).param("body", marker))
                .andExpect(redirectedUrl(sibling));
        mvc.perform(submit(action + "/CONFIRM").param("revision", original).param("galleryConfirmation", token)
                        .param("inlineCaptions[" + targetPublicId + "]", ""))
                .andExpect(status().isConflict()).andExpect(content().string(containsString("Русский")));
        mvc.perform(submit(sibling).param("revision", revision(sibling)).param("body", ""))
                .andExpect(redirectedUrl(sibling));

        var deleted = Jsoup.parse(mvc.perform(submit(action + "/CONFIRM").param("revision", original)
                        .param("galleryConfirmation", token).param("inlineCaptions[" + targetPublicId + "]", "")
                        .param("inlineCaptions[" + otherPublicId + "]", "Other pending caption"))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        assertThat(deleted.selectFirst("#inline-caption-" + targetPublicId)).isNull();
        assertThat(requireNonNull(deleted.selectFirst("#inline-caption-" + otherPublicId)).val()).isEqualTo("Other pending caption");
        assertThat(deleted.text()).contains("11 of 12");
        assertThat(media.articleBodyImages(id, EN)).extracting(MediaService.BodyImage::imageId).containsExactly(other);
        mvc.perform(submit(action + "/CONFIRM").param("revision", original)
                        .param("galleryConfirmation", token).param("inlineCaptions[" + targetPublicId + "]", "Stale caption"))
                .andExpect(status().isConflict())
                .andExpect(content().string(containsString("Pending caption for removed image")))
                .andExpect(content().string(containsString("Stale caption")));
        addGalleryImage(id, 3);
        assertThat(media.articleBodyImages(id, EN)).extracting(MediaService.BodyImage::displayOrder)
                .containsExactly(0, 1);
    }

    @Test
    void shouldPrefillANewBlogEditionFromASavedSiblingAndExposeItsReadOnlyReference() throws Exception {
        BlogArticle article = articles.save(new BlogArticle(DATE));
        long armenianImageId = addGalleryImage(article.id(), HY, 1, "Armenian alt text", "Armenian caption");
        long englishImageId = addGalleryImage(article.id(), EN, 2, "English target alt", "English target caption");
        UUID armenianImage = media.articleBodyImages(article.id(), HY).stream()
                .filter(image -> image.imageId() == armenianImageId).findFirst().orElseThrow().publicId();
        UUID englishImage = media.articleBodyImages(article.id(), EN).stream()
                .filter(image -> image.imageId() == englishImageId).findFirst().orElseThrow().publicId();
        String body = "<p>Armenian body [image:" + armenianImage + "] [image:" + englishImage + "]</p>";
        translations.save(new BlogLanguageEdition(article, HY, "Armenian article", "Armenian summary", body));
        String english = languageEditionPath(article.id(), "EN");

        var page = Jsoup.parse(mvc.perform(get(english).with(user("editor")).param("lang", "en")
                        .param("copyFromLanguage", "HY"))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());

        assertThat(page.select("#title").val()).isEqualTo("Armenian article");
        assertThat(page.select("#summary").val()).isEqualTo("Armenian summary");
        assertThat(page.select("#body").text()).contains("Armenian body");
        assertThat(page.select("input[name='inlineAltTexts[" + armenianImage + "]']").val()).isEmpty();
        assertThat(page.select("input[name='inlineCaptions[" + armenianImage + "]']").val()).isEmpty();
        assertThat(page.select("input[name='inlineAltTexts[" + englishImage + "]']").val())
                .isEqualTo("English target alt");
        assertThat(page.select("input[name='inlineCaptions[" + englishImage + "]']").val())
                .isEqualTo("English target caption");
        assertThat(page.select("[data-edition-copy-form] option").eachText())
                .anySatisfy(text -> assertThat(text).contains("Armenian", "Draft"));
        assertThat(page.select("a.staff-edition-reference-open[data-edition-reference-link][href='"
                + english + "/reference/HY']")).hasSize(1);
        assertThat(page.select("nav.staff-edition-reference-mobile a[data-edition-reference-link]"))
                .hasSize(1);
        assertThat(translations.findByArticleIdAndLanguage(article.id(), EN)).isEmpty();

        var reference = Jsoup.parse(mvc.perform(get(english + "/reference/HY").with(user("editor")).param("lang", "en"))
                .andExpect(status().isOk()).andExpect(header().string("Cache-Control", "private, no-store"))
                .andReturn().getResponse().getContentAsString());
        assertThat(reference.select("h1").text()).isEqualTo("Armenian article — Armenian");
        assertThat(reference.select("title").text()).contains("Armenian article", "Armenian");
        assertThat(reference.select(".staff-breadcrumbs li[aria-current=page]").text()).isEqualTo("Armenian");
        assertThat(reference.text()).contains("Armenian body", "Armenian alt text", "Armenian caption");
        mvc.perform(get(english + "/reference/RU").with(user("editor")).param("lang", "en"))
                .andExpect(status().isNotFound());
    }

    private long addGalleryImage(long articleId, int source) {
        return addGalleryImage(articleId, EN, source, "Stored alt text", "Stored caption");
    }

    private long addGalleryImage(long articleId, TourLanguage language, int source, String altText, String caption) {
        byte[] bytes = {(byte) source};
        var prepared = new MediaUpload.PreparedImage(bytes.length, "%064x".formatted(source), false, List.of(
                new MediaUpload.Variant(MediaVariantKind.INLINE_SMALL, 640, 480, 80, bytes),
                new MediaUpload.Variant(MediaVariantKind.INLINE, 800, 600, 80, bytes)), null);
        return media.addArticleBodyImage(articleId, language, prepared, altText, caption);
    }

    private String revision(String path) throws Exception {
        String html = mvc.perform(get(path).with(user("editor")).param("lang", "en"))
                .andExpect(status().isOk()).andExpect(content().string(containsString("name=\"_csrf\"")))
                .andReturn().getResponse().getContentAsString();
        var match = REVISION.matcher(html);
        assertTrue(match.find(), "Missing form revision");
        return match.group(1);
    }

    private void saveCompleteCopy(String path, String revision, String title) throws Exception {
        mvc.perform(submit(path).param("revision", revision).param("title", title)
                        .param("summary", title + " summary").param("body", title + " body"))
                .andExpect(redirectedUrl(path));
    }

    private void transition(String path, String action) throws Exception {
        String revision = revision(path);
        if ("withdraw".equals(action)) {
            mvc.perform(confirmedWithdrawal(path, revision)).andExpect(redirectedUrl(path));
        } else {
            mvc.perform(submit(path + "/" + action).param("revision", revision)).andExpect(redirectedUrl(path));
        }
    }

    private MockHttpServletRequestBuilder confirmedWithdrawal(String path, String revision) {
        int languageMarker = path.indexOf("/article/");
        UUID publicId = UUID.fromString(path.substring(EDITOR.length() + 1, languageMarker));
        TourLanguage language = TourLanguage.valueOf(path.substring(languageMarker + "/article/".length()));
        BlogArticle article = articles.findByPublicId(publicId).orElseThrow();
        BlogLanguageEdition edition = translations.findByArticleIdAndLanguage(article.id(), language).orElseThrow();
        return submit(path + "/withdraw").param("revision", revision).param("withdrawalChoice", "confirm")
                .param("title", edition.title()).param("summary", edition.summary()).param("body", edition.body());
    }

    private MockHttpServletRequestBuilder pendingWithdrawal(String path, String revision, UUID imagePublicId,
                                                            String choice) {
        String body = imagePublicId == null ? "Pending body" : "<p>Pending body [image:" + imagePublicId + "]</p>";
        var request = submit(path + "/withdraw").param("revision", revision).param("title", "Pending article")
                .param("summary", "Pending summary").param("body", body);
        if (imagePublicId != null) {
            request.param("inlineAltTexts[" + imagePublicId + "]", "Pending alt text")
                    .param("inlineCaptions[" + imagePublicId + "]", "Pending caption");
        }
        if (choice != null) {
            request.param("withdrawalChoice", choice);
        }
        return request;
    }

    private UUID publicId(long id) {
        return articles.findById(id).orElseThrow().publicId();
    }

    private String editorPath(long id) {
        return EDITOR + "/" + publicId(id);
    }

    private String languageEditionPath(long id, String language) {
        return editorPath(id) + "/article/" + language;
    }

    private String publicPath(long id) {
        return "/blog/" + publicId(id);
    }

    private void assertVisibility(long id, String... visible) throws Exception {
        BlogArticle article = articles.findById(id).orElseThrow();
        for (String lang : List.of("hy", "en", "ru")) {
            if (List.of(visible).contains(lang)) {
                String title = lang.equals("en") ? "English article" : "Russian article";
                mvc.perform(get("/blog").param("lang", lang)).andExpect(status().isOk())
                        .andExpect(model().attribute("articles",
                                List.of(new BlogService.ArticleCard(article.publicId(), article.id(), title,
                                        title + " summary", article.articleDate(), null))));
                mvc.perform(get(publicPath(id)).param("lang", lang)).andExpect(status().isOk())
                        .andExpect(content().string(containsString(title + " body")))
                        .andExpect(content().string(containsString("datetime=\"" + DATE + "\"")));
            } else {
                assertUnavailable(id, lang);
                assertEmptyIndex(lang);
            }
        }
    }

    private BlogLanguageEdition publish(BlogArticle article, TourLanguage language, String title) {
        var translation = new BlogLanguageEdition(article, language, title, title + " summary", title + " body");
        translation.changeStatus(PUBLISHED);
        return translations.save(translation);
    }

    private BlogService.ArticleCard card(BlogArticle article, String title) {
        return new BlogService.ArticleCard(article.publicId(), article.id(), title, title + " summary",
                article.articleDate(), null);
    }

    private void assertUnavailable(long id, String lang) throws Exception {
        UUID publicId = articles.findById(id).map(BlogArticle::publicId).orElse(new UUID(0, 0));
        assertUnavailable(publicId, lang);
    }

    private void assertUnavailable(UUID publicId, String lang) throws Exception {
        var response = mvc.perform(get("/blog/{publicId}", publicId).param("lang", lang))
                .andExpect(status().isNotFound())
                .andExpect(cookie().value("language", lang))
                .andReturn().getResponse();
        var error = mvc.perform(get("/error").requestAttr(RequestDispatcher.ERROR_STATUS_CODE, 404)
                        .cookie(response.getCookie("language")).accept("text/html"))
                .andExpect(status().isNotFound()).andReturn().getResponse();
        String title = ResourceBundle.getBundle("messages", lang.equals("hy") ? Locale.ROOT : Locale.forLanguageTag(lang))
                .getString("error.404.title");
        assertThat(error.getContentAsString(StandardCharsets.UTF_8))
                .contains("<html lang=\"" + lang + "\">", "<title>" + title + "</title>");
    }

    private void assertEmptyIndex(String lang) throws Exception {
        mvc.perform(get("/blog").param("lang", lang)).andExpect(status().isOk())
                .andExpect(model().attribute("articles", List.of()))
                .andExpect(content().string(containsString(ResourceBundle
                        .getBundle("messages", lang.equals("hy") ? Locale.ROOT : Locale.forLanguageTag(lang))
                        .getString("blog.empty"))));
    }
}
