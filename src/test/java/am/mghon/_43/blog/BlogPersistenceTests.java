package am.mghon._43.blog;

import am.mghon._43.catalog.CatalogEditException;
import am.mghon._43.catalog.TourLanguage;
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

import java.time.LocalDate;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;

import static am.mghon._43.blog.BlogEditorService.*;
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
    private static final Copy COPY = new Copy("Title", "Summary", "<script>literal</script>\r\n\r\nBody");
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
                Arguments.of("title", blank, "Summary", "Body"),
                Arguments.of("summary", "Title", blank, "Body"),
                Arguments.of("body", "Title", "Summary", blank)));
    }

    @Test
    void shouldApplyMigrationAndRequireSharedDate() {
        flyway.validate();
        assertThat(flyway.info().applied()).anyMatch(m -> m.getVersion().getVersion().equals("13"));
        assertThatThrownBy(() -> articles.saveAndFlush(new BlogArticle(null)))
                .isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> editor.create(null)).hasMessage("INVALID_VALUE");
    }

    @Test
    void shouldAllowNullableAndEmptyDraftFieldsAndRejectDuplicateLanguage() {
        var article = articles.save(new BlogArticle(DATE));
        var draft = new Copy(null, "", " ");
        editor.saveTranslation(article.id(), HY, MISSING, draft);
        assertThat(editor.translation(article.id(), HY)).contains(new TranslationValues(DRAFT, draft));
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
        var firstCopy = new Copy("First", "Summary", "Body");
        var secondCopy = new Copy("Second", "Summary", "Body");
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
