package am.mghon._43.blog;

import am.mghon._43.PostgresIntegrationTest;
import am.mghon._43.catalog.CatalogEditException;
import am.mghon._43.catalog.TourLanguage;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.postgresql.PostgreSQLContainer;

import java.time.LocalDate;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;

import static am.mghon._43.blog.BlogEditorService.*;
import static am.mghon._43.catalog.CatalogEditException.Code.REQUIRED_FOR_PUBLICATION;
import static am.mghon._43.catalog.CatalogEditException.Code.STALE_EDIT;
import static am.mghon._43.catalog.TourLanguage.*;
import static am.mghon._43.catalog.LanguageEditionStatus.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest(properties = {"inquiry.retention.cron=-", "inquiry.notifications.scheduled=false",
        "inquiry.submission-secret=test-only-key-with-at-least-32-bytes"})
@PostgresIntegrationTest
class BlogPersistenceTests {
    @Container
    static final PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:17-alpine");
    private static final LocalDate DATE = LocalDate.of(2040, 5, 1);
    private static final Copy COPY = new Copy("Title", "Summary", "<p>First<br>Second</p><p>Body</p>");
    private static final String MISSING = languageEditionRevision(Optional.empty());
    @Autowired
    BlogArticleRepository articles;
    @Autowired
    BlogLanguageEditionRepository translations;
    @Autowired
    BlogEditorService editor;
    @Autowired
    BlogService blog;

    @DynamicPropertySource
    static void databaseProperties(DynamicPropertyRegistry properties) {
        properties.add("spring.datasource.url", postgres::getJdbcUrl);
        properties.add("spring.datasource.username", postgres::getUsername);
        properties.add("spring.datasource.password", postgres::getPassword);
    }

    private static Stream<Arguments> invalidPublishedCopies() {
        return Stream.of(null, "", " \t\r\n").flatMap(blank -> Stream.of(
                Arguments.of("title", blank, "Summary", "<p>Body</p>"),
                Arguments.of("summary", "Title", blank, "<p>Body</p>"),
                Arguments.of("body", "Title", "Summary", blank)));
    }

    @Test
    void shouldRequireSharedArticleDate() {
        assertThatThrownBy(() -> articles.saveAndFlush(new BlogArticle(null)))
                .isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> editor.create(null)).hasMessage("INVALID_VALUE");
    }

    @Test
    void shouldPreservePublicIdAcrossReloadAndDateEdit() {
        var article = articles.saveAndFlush(new BlogArticle(DATE));
        var publicId = article.publicId();
        assertThat(publicId).isNotNull();
        assertThat(publicId.version()).isEqualTo(4);
        assertThat(articles.findByPublicId(publicId)).isPresent()
                .get().extracting(BlogArticle::id).isEqualTo(article.id());

        article.changeDate(DATE.plusDays(1));
        articles.saveAndFlush(article);
        var reloaded = articles.findByPublicId(publicId).orElseThrow();
        assertThat(reloaded.publicId()).isEqualTo(publicId);
        assertThat(reloaded.articleDate()).isEqualTo(DATE.plusDays(1));
        articles.delete(reloaded);
    }

    @Test
    void shouldAllowNullableAndEmptyDraftFieldsAndRejectDuplicateLanguage() {
        var article = articles.save(new BlogArticle(DATE));
        var draft = new Copy(null, "", " ");
        editor.saveLanguageEdition(article.id(), HY, MISSING, draft);
        assertThat(editor.languageEditionPreview(article.id(), HY).values())
                .contains(new LanguageEditionValues(DRAFT, new Copy(null, "", "")));
        assertThatThrownBy(() -> translations.saveAndFlush(new BlogLanguageEdition(article, HY, "new", null, null)))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @ParameterizedTest
    @MethodSource("invalidPublishedCopies")
    void shouldRejectBlankPublishedCopyAtDatabaseBoundary(String field, String title, String summary, String body) {
        var article = articles.save(new BlogArticle(DATE));
        var invalid = new BlogLanguageEdition(article, RU, title, summary, body);
        invalid.changeStatus(PUBLISHED);
        assertThatThrownBy(() -> translations.saveAndFlush(invalid))
                .as("database rejects blank published %s", field)
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasRootCauseInstanceOf(java.sql.SQLException.class);
    }

    private String revision(long id, TourLanguage language) {
        return editor.languageEditionPreview(id, language).revision();
    }

    private UUID publicId(long id) {
        return articles.findById(id).orElseThrow().publicId();
    }

    private long publish(LocalDate date) {
        long id = editor.create(date);
        editor.saveLanguageEdition(id, EN, MISSING, COPY);
        editor.transition(id, EN, revision(id, EN), PUBLISHED);
        return id;
    }

    @Test
    void shouldOrderPublishedCopyAndKeepItsIdentityAcrossWithdrawalAndDateCorrection() {
        long older = publish(DATE.minusDays(1));
        long first = publish(DATE);
        long id = publish(DATE);
        editor.saveLanguageEdition(id, HY, MISSING, new Copy(null, null, null));
        assertThat(blog.list(Locale.ENGLISH)).extracting(BlogService.ArticleCard::publicId)
                .containsSubsequence(publicId(id), publicId(first), publicId(older));
        for (String lang : List.of("hy", "ru")) {
            var locale = Locale.forLanguageTag(lang);
            assertThat(blog.detail(publicId(id), locale)).isEmpty();
            assertThat(blog.list(locale)).extracting(BlogService.ArticleCard::publicId).doesNotContain(publicId(id));
        }
        assertThat(blog.detail(new UUID(0, 0), Locale.ENGLISH)).isEmpty();
        String original = editor.sharedPreview(id).revision();
        assertThatThrownBy(() -> editor.updateShared(id, original, null)).hasMessage("INVALID_VALUE");
        editor.updateShared(id, original, DATE.plusDays(1));
        assertThatThrownBy(() -> editor.updateShared(id, original, DATE)).hasMessage("STALE_EDIT");
        editor.transition(id, EN, revision(id, EN), WITHDRAWN);
        assertThat(blog.detail(publicId(id), Locale.ENGLISH)).isEmpty();
        assertThat(blog.list(Locale.ENGLISH)).extracting(BlogService.ArticleCard::publicId).doesNotContain(publicId(id));
        editor.transition(id, EN, revision(id, EN), PUBLISHED);
        assertThat(blog.detail(publicId(id), Locale.ENGLISH)).contains(
                new BlogService.ArticleDetail(publicId(id), id, EN, COPY.title(), DATE.plusDays(1), COPY.body()));
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void shouldKeepOnlyWinningChangeFromSameOriginalRevision(boolean publishAgainstEdit) throws Exception {
        long id = editor.create(DATE);
        editor.saveLanguageEdition(id, EN, MISSING, COPY);
        String original = revision(id, EN);
        var firstCopy = new Copy("First", "Summary", "<p>Body</p>");
        var secondCopy = new Copy("Second", "Summary", "<p>Body</p>");
        var start = new CyclicBarrier(2);
        try (var executor = Executors.newFixedThreadPool(2)) {
            var first = executor.submit(() -> race(start, () -> editor.saveLanguageEdition(id, EN, original, firstCopy)));
            var second = executor.submit(() -> race(start, () -> {
                if (publishAgainstEdit) {
                    editor.transition(id, EN, original, PUBLISHED);
                } else {
                    editor.saveLanguageEdition(id, EN, original, secondCopy);
                }
            }));
            boolean firstWon = first.get(10, TimeUnit.SECONDS);
            assertThat(second.get(10, TimeUnit.SECONDS)).isNotEqualTo(firstWon);
            var expected = firstWon ? new LanguageEditionValues(DRAFT, firstCopy)
                    : publishAgainstEdit ? new LanguageEditionValues(PUBLISHED, COPY) : new LanguageEditionValues(DRAFT, secondCopy);
            assertThat(editor.languageEditionPreview(id, EN).values()).contains(expected);
        }
    }

    @Test
    void shouldRoundTripFormattedHtmlAndRejectVisuallyBlankPublishedHtml() {
        long id = editor.create(DATE);
        String dirty = """
                <h2>Heading</h2><h3>Subheading</h3>\
                <p><b>Bold</b> <i>Italic</i> <u>Under</u><br>Line 2</p>\
                <ul><li>Bullet</li></ul><ol><li>Number</li></ol>\
                <blockquote><p>Quote</p></blockquote>\
                <p><a href="https://example.com" target="_blank" onclick="x()">Safe</a> \
                <a href="javascript:alert(1)">Rejected</a></p>\
                <script>alert(1)</script>""";
        String expected = """
                <h2>Heading</h2><h3>Subheading</h3>\
                <p><strong>Bold</strong> <em>Italic</em> <u>Under</u><br>Line 2</p>\
                <ul><li>Bullet</li></ul><ol><li>Number</li></ol>\
                <blockquote><p>Quote</p></blockquote>\
                <p><a href="https://example.com" rel="noopener noreferrer">Safe</a> Rejected</p>""";

        editor.saveLanguageEdition(id, EN, MISSING, new Copy("Rich", "Summary", dirty));
        assertThat(editor.languageEditionPreview(id, EN).values().orElseThrow().copy().body()).isEqualTo(expected);

        editor.transition(id, EN, revision(id, EN), PUBLISHED);
        assertThat(blog.detail(publicId(id), Locale.ENGLISH).orElseThrow().body()).isEqualTo(expected);

        assertThatThrownBy(() -> editor.saveLanguageEdition(id, EN, revision(id, EN),
                new Copy("Rich", "Summary", "<p>&nbsp;</p><p><br></p>")))
                .isInstanceOfSatisfying(CatalogEditException.class, error -> {
                    assertThat(error.code()).isEqualTo(REQUIRED_FOR_PUBLICATION);
                    assertThat(error.fields()).containsExactly("body");
                });
        assertThat(blog.detail(publicId(id), Locale.ENGLISH).orElseThrow().body()).isEqualTo(expected);

        long blankDraftId = editor.create(DATE);
        editor.saveLanguageEdition(blankDraftId, HY, MISSING, new Copy("Draft", "Summary", "<p><br></p>"));
        assertThatThrownBy(() -> editor.transition(blankDraftId, HY, revision(blankDraftId, HY), PUBLISHED))
                .isInstanceOfSatisfying(CatalogEditException.class, error -> {
                    assertThat(error.code()).isEqualTo(REQUIRED_FOR_PUBLICATION);
                    assertThat(error.fields()).containsExactly("body");
                });
    }

    @Test
    void shouldRoundTripLocalizedHtmlAndPreserveIncompleteDrafts() {
        long id = editor.create(DATE);
        String body = "<p>&lt;literal&gt; &amp; text<br>Second line</p><p>New paragraph</p>";
        var english = new Copy("A & B", "English summary", body);
        var armenian = new Copy("Վերնագիր", null, null);
        var russian = new Copy("Заголовок", "", "");

        editor.saveLanguageEdition(id, EN, MISSING, english);
        editor.saveLanguageEdition(id, HY, MISSING, armenian);
        editor.saveLanguageEdition(id, RU, MISSING, russian);
        editor.transition(id, EN, revision(id, EN), PUBLISHED);

        assertThat(blog.detail(publicId(id), Locale.ENGLISH).orElseThrow().body()).isEqualTo(body);
        assertThat(editor.languageEditionPreview(id, EN).values()).contains(new LanguageEditionValues(PUBLISHED, english));
        assertThat(editor.languageEditionPreview(id, HY).values()).contains(new LanguageEditionValues(DRAFT, armenian));
        assertThat(editor.languageEditionPreview(id, RU).values()).contains(new LanguageEditionValues(DRAFT, russian));
    }

    private boolean race(CyclicBarrier start, Runnable action) throws Exception {
        start.await(5, TimeUnit.SECONDS);
        try {
            action.run();
            return true;
        } catch (CatalogEditException error) {
            assertThat(error.code()).isEqualTo(STALE_EDIT);
            return false;
        }
    }
}
