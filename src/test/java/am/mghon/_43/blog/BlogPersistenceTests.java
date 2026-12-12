package am.mghon._43.blog;

import am.mghon._43.catalog.CatalogEditException;
import am.mghon._43.catalog.TourLanguage;
import am.mghon._43.foundation.RichText;
import org.flywaydb.core.Flyway;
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
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import java.sql.DriverManager;
import java.time.LocalDate;
import java.util.*;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;

import static am.mghon._43.blog.BlogEditorService.*;
import static am.mghon._43.catalog.CatalogEditException.Code.REQUIRED_FOR_PUBLICATION;
import static am.mghon._43.catalog.CatalogEditException.Code.STALE_EDIT;
import static am.mghon._43.catalog.TourLanguage.*;
import static am.mghon._43.catalog.TranslationStatus.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest(properties = {"inquiry.retention.cron=-", "inquiry.notifications.scheduled=false",
        "inquiry.submission-secret=test-only-key-with-at-least-32-bytes"})
@Testcontainers
class BlogPersistenceTests {
    @Container
    static final PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:17-alpine");
    private static final LocalDate DATE = LocalDate.of(2040, 5, 1);
    private static final Copy COPY = new Copy("Title", "Summary", "<p>First<br>Second</p><p>Body</p>");
    private static final String MISSING = translationRevision(Optional.empty());
    @Autowired
    Flyway flyway;
    @Autowired
    BlogArticleRepository articles;
    @Autowired
    BlogTranslationRepository translations;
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
    void shouldApplyMigrationAndRequireSharedDate() {
        flyway.validate();
        assertThat(flyway.info().applied()).anyMatch(m -> m.getVersion().getVersion().equals("13"));
        assertThat(flyway.info().applied()).anyMatch(m -> m.getVersion().getVersion().equals("22"));
        assertThatThrownBy(() -> articles.saveAndFlush(new BlogArticle(null)))
                .isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> editor.create(null)).hasMessage("INVALID_VALUE");
    }

    @Test
    void shouldAllowNullableAndEmptyDraftFieldsAndRejectDuplicateLanguage() {
        var article = articles.save(new BlogArticle(DATE));
        var draft = new Copy(null, "", " ");
        editor.saveTranslation(article.id(), HY, MISSING, draft);
        assertThat(editor.translation(article.id(), HY))
                .contains(new TranslationValues(DRAFT, new Copy(null, "", "")));
        assertThatThrownBy(() -> translations.saveAndFlush(new BlogTranslation(article, HY, "new", null, null)))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @ParameterizedTest
    @MethodSource("invalidPublishedCopies")
    void shouldRejectBlankPublishedCopyAtDatabaseBoundary(String field, String title, String summary, String body) {
        var article = articles.save(new BlogArticle(DATE));
        var invalid = new BlogTranslation(article, RU, title, summary, body);
        invalid.changeStatus(PUBLISHED);
        assertThatThrownBy(() -> translations.saveAndFlush(invalid))
                .as("database rejects blank published %s", field)
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasRootCauseInstanceOf(java.sql.SQLException.class);
    }

    private String revision(long id, TourLanguage language) {
        return translationRevision(editor.translation(id, language));
    }

    private long publish(LocalDate date) {
        long id = editor.create(date);
        editor.saveTranslation(id, EN, MISSING, COPY);
        editor.transition(id, EN, revision(id, EN), PUBLISHED);
        return id;
    }

    @Test
    void shouldOrderPublishedCopyAndKeepItsIdentityAcrossWithdrawalAndDateCorrection() {
        long older = publish(DATE.minusDays(1));
        long first = publish(DATE);
        long id = publish(DATE);
        editor.saveTranslation(id, HY, MISSING, new Copy(null, null, null));
        assertThat(blog.list(Locale.ENGLISH)).extracting(BlogService.ArticleCard::id)
                .containsSubsequence(id, first, older);
        for (String lang : List.of("hy", "ru")) {
            var locale = Locale.forLanguageTag(lang);
            assertThat(blog.detail(id, locale)).isEmpty();
            assertThat(blog.list(locale)).extracting(BlogService.ArticleCard::id).doesNotContain(id);
        }
        assertThat(blog.detail(-1, Locale.ENGLISH)).isEmpty();
        String original = sharedRevision(editor.article(id));
        assertThatThrownBy(() -> editor.updateShared(id, original, null)).hasMessage("INVALID_VALUE");
        editor.updateShared(id, original, DATE.plusDays(1));
        assertThatThrownBy(() -> editor.updateShared(id, original, DATE)).hasMessage("STALE_EDIT");
        editor.transition(id, EN, revision(id, EN), WITHDRAWN);
        assertThat(blog.detail(id, Locale.ENGLISH)).isEmpty();
        assertThat(blog.list(Locale.ENGLISH)).extracting(BlogService.ArticleCard::id).doesNotContain(id);
        editor.transition(id, EN, revision(id, EN), PUBLISHED);
        assertThat(blog.detail(id, Locale.ENGLISH)).contains(
                new BlogService.ArticleDetail(id, EN, COPY.title(), DATE.plusDays(1), COPY.body()));
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void shouldKeepOnlyWinningChangeFromSameOriginalRevision(boolean publishAgainstEdit) throws Exception {
        long id = editor.create(DATE);
        editor.saveTranslation(id, EN, MISSING, COPY);
        String original = revision(id, EN);
        var firstCopy = new Copy("First", "Summary", "<p>Body</p>");
        var secondCopy = new Copy("Second", "Summary", "<p>Body</p>");
        var start = new CyclicBarrier(2);
        try (var executor = Executors.newFixedThreadPool(2)) {
            var first = executor.submit(() -> race(start, () -> editor.saveTranslation(id, EN, original, firstCopy)));
            var second = executor.submit(() -> race(start, () -> {
                if (publishAgainstEdit) {
                    editor.transition(id, EN, original, PUBLISHED);
                } else {
                    editor.saveTranslation(id, EN, original, secondCopy);
                }
            }));
            boolean firstWon = first.get(10, TimeUnit.SECONDS);
            assertThat(second.get(10, TimeUnit.SECONDS)).isNotEqualTo(firstWon);
            var expected = firstWon ? new TranslationValues(DRAFT, firstCopy)
                    : publishAgainstEdit ? new TranslationValues(PUBLISHED, COPY) : new TranslationValues(DRAFT, secondCopy);
            assertThat(editor.translation(id, EN)).contains(expected);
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

        editor.saveTranslation(id, EN, MISSING, new Copy("Rich", "Summary", dirty));
        assertThat(editor.translation(id, EN).orElseThrow().copy().body()).isEqualTo(expected);

        editor.transition(id, EN, revision(id, EN), PUBLISHED);
        assertThat(blog.detail(id, Locale.ENGLISH).orElseThrow().body()).isEqualTo(expected);

        assertThatThrownBy(() -> editor.saveTranslation(id, EN, revision(id, EN),
                new Copy("Rich", "Summary", "<p>&nbsp;</p><p><br></p>")))
                .isInstanceOfSatisfying(CatalogEditException.class, error -> {
                    assertThat(error.code()).isEqualTo(REQUIRED_FOR_PUBLICATION);
                    assertThat(error.fields()).containsExactly("body");
                });
        assertThat(blog.detail(id, Locale.ENGLISH).orElseThrow().body()).isEqualTo(expected);

        long blankDraftId = editor.create(DATE);
        editor.saveTranslation(blankDraftId, HY, MISSING, new Copy("Draft", "Summary", "<p><br></p>"));
        assertThatThrownBy(() -> editor.transition(blankDraftId, HY, revision(blankDraftId, HY), PUBLISHED))
                .isInstanceOfSatisfying(CatalogEditException.class, error -> {
                    assertThat(error.code()).isEqualTo(REQUIRED_FOR_PUBLICATION);
                    assertThat(error.fields()).containsExactly("body");
                });
    }

    @Test
    void shouldUpgradeLegacyPlainTextBlogBodiesToEscapedSafeHtmlInV22() throws Exception {
        String schema = "v22_blog_upgrade_test";
        Flyway.configure()
                .dataSource(postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword())
                .schemas(schema)
                .createSchemas(true)
                .target("21")
                .load()
                .migrate();

        try (var connection = DriverManager.getConnection(
                postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword());
             var statement = connection.createStatement()) {
            statement.execute("SET search_path TO " + schema);
            statement.execute("INSERT INTO blog_article (id, article_date) VALUES (1, DATE '2030-05-01'), (2, DATE '2030-05-02')");
            try (var insert = connection.prepareStatement(
                    "INSERT INTO blog_translation (blog_article_id, language, status, title, summary, body) VALUES (?, ?, ?, ?, ?, ?)")) {
                insert.setLong(1, 1L);
                insert.setString(2, "EN");
                insert.setString(3, "PUBLISHED");
                insert.setString(4, "<b>Title</b>");
                insert.setString(5, "<i>Summary</i>");
                insert.setString(6, "<b>Bold</b> & <script>alert(1)</script>\r\nLine 2\r\n \t\r\n\r\nLine 3\rLine 4\r\rFinal");
                insert.executeUpdate();

                insert.setLong(1, 1L);
                insert.setString(2, "HY");
                insert.setString(3, "DRAFT");
                insert.setString(4, "Draft");
                insert.setString(5, null);
                insert.setObject(6, null);
                insert.executeUpdate();

                insert.setLong(1, 1L);
                insert.setString(2, "RU");
                insert.setString(3, "DRAFT");
                insert.setString(4, "Blank");
                insert.setString(5, "");
                insert.setString(6, " \t\r\n ");
                insert.executeUpdate();

                insert.setLong(1, 2L);
                insert.setString(2, "EN");
                insert.setString(3, "PUBLISHED");
                insert.setString(4, "Entities");
                insert.setString(5, "Summary");
                insert.setString(6, "  &lt;literal&gt;  \n\n  Second  ");
                insert.executeUpdate();
            }
        }

        Flyway.configure()
                .dataSource(postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword())
                .schemas(schema)
                .load()
                .migrate();

        Map<String, String> migratedBodies = new HashMap<>();
        try (var connection = DriverManager.getConnection(
                postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword());
             var statement = connection.createStatement();
             var rs = statement.executeQuery(
                     "SELECT blog_article_id, language, body FROM " + schema + ".blog_translation")) {
            while (rs.next()) {
                migratedBodies.put(rs.getLong(1) + ":" + rs.getString(2), rs.getString(3));
            }
        }

        String expectedMain = "<p>&lt;b&gt;Bold&lt;/b&gt; &amp; &lt;script&gt;alert(1)&lt;/script&gt;<br>Line 2</p>"
                + "<p>Line 3<br>Line 4</p>"
                + "<p>Final</p>";
        assertThat(migratedBodies.get("1:EN")).isEqualTo(expectedMain);
        assertThat(RichText.sanitizeForRender(migratedBodies.get("1:EN"))).isEqualTo(expectedMain);
        assertThat(migratedBodies.get("1:HY")).isNull();
        assertThat(migratedBodies.get("1:RU")).isEmpty();
        assertThat(migratedBodies.get("2:EN")).isEqualTo("<p>&amp;lt;literal&amp;gt;  </p><p>  Second</p>");
        assertThat(RichText.sanitizeForRender(migratedBodies.get("2:EN")))
                .isEqualTo("<p>&amp;lt;literal&amp;gt;  </p><p>  Second</p>");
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
