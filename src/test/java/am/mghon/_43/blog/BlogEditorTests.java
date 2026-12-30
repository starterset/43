package am.mghon._43.blog;

import am.mghon._43.catalog.CatalogEditException;
import am.mghon._43.catalog.LanguageEditionStatus;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

import static am.mghon._43.blog.BlogEditorService.*;
import static am.mghon._43.catalog.TourLanguage.EN;
import static am.mghon._43.catalog.LanguageEditionStatus.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class BlogEditorTests {
    private final BlogArticleRepository articles = mock(BlogArticleRepository.class);
    private final BlogLanguageEditionRepository translations = mock(BlogLanguageEditionRepository.class);
    private final BlogEditorService editor = new BlogEditorService(articles, translations);
    private final BlogArticle article = new BlogArticle(LocalDate.of(2030, 1, 1));

    private String original(BlogLanguageEdition translation) {
        when(articles.findForUpdateById(1L)).thenReturn(Optional.of(article));
        var current = Optional.ofNullable(translation);
        when(translations.findByArticleIdAndLanguage(1L, EN)).thenReturn(current);
        return languageEditionRevision(current.map(LanguageEditionValues::from));
    }

    @ParameterizedTest
    @CsvSource({"DRAFT,PUBLISHED,true", "WITHDRAWN,PUBLISHED,true", "PUBLISHED,WITHDRAWN,true",
            "DRAFT,DRAFT,false", "DRAFT,WITHDRAWN,false", "PUBLISHED,PUBLISHED,false",
            "PUBLISHED,DRAFT,false", "WITHDRAWN,WITHDRAWN,false", "WITHDRAWN,DRAFT,false",
            ",PUBLISHED,false", ",WITHDRAWN,false"})
    void shouldAllowOnlyPublicationWithdrawalAndRepublication(LanguageEditionStatus from,
                                                              LanguageEditionStatus to, boolean allowed) {
        BlogLanguageEdition translation = null;
        if (from != null) {
            translation = new BlogLanguageEdition(article, EN, "Title", "Summary", "Body");
            translation.changeStatus(from);
        }
        String revision = original(translation);
        if (allowed) {
            editor.transition(1, EN, revision, to);
            assertThat(translation.status()).isEqualTo(to);
        } else {
            assertThatThrownBy(() -> editor.transition(1, EN, revision, to))
                    .isInstanceOf(CatalogEditException.class).hasMessage("INVALID_TRANSITION");
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"DRAFT", "WITHDRAWN"})
    void shouldRejectPublishingWithoutASharedDate(LanguageEditionStatus status) {
        var dateless = new BlogArticle(null);
        var translation = new BlogLanguageEdition(dateless, EN, "Title", "Summary", "Body");
        translation.changeStatus(status);
        String revision = original(translation);
        when(articles.findForUpdateById(1L)).thenReturn(Optional.of(dateless));

        assertThatThrownBy(() -> editor.transition(1, EN, revision, PUBLISHED))
                .isInstanceOfSatisfying(CatalogEditException.class, error -> {
                    assertThat(error.code()).isEqualTo(CatalogEditException.Code.REQUIRED_FOR_PUBLICATION);
                    assertThat(error.fields()).containsExactly("articleDate");
                });
        assertThat(translation.status()).isEqualTo(status);
    }

    @Test
    void shouldRejectSavingPublishedCopyWithoutASharedDate() {
        var dateless = new BlogArticle(null);
        var translation = new BlogLanguageEdition(dateless, EN, "Title", "Summary", "Body");
        translation.changeStatus(PUBLISHED);
        String revision = original(translation);
        when(articles.findForUpdateById(1L)).thenReturn(Optional.of(dateless));

        assertThatThrownBy(() -> editor.saveLanguageEdition(1, EN, revision, new Copy("Edited", "Summary", "Body")))
                .isInstanceOfSatisfying(CatalogEditException.class, error -> {
                    assertThat(error.code()).isEqualTo(CatalogEditException.Code.REQUIRED_FOR_PUBLICATION);
                    assertThat(error.fields()).containsExactly("articleDate");
                });
        assertThat(LanguageEditionValues.from(translation).copy()).isEqualTo(new Copy("Title", "Summary", "Body"));
    }

    @Test
    void shouldRecordTheBlogSliceAsMergedInTheDeliveryPlan() throws IOException {
        assertThat(Files.readAllLines(Path.of("docs", "PLAN.md")))
                .anyMatch(line -> line.matches("\\|\\s*8\\. Blog\\s*\\|\\s*Merged\\s*\\|"));
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {" ", "\t", "\r\n"})
    void shouldRejectEachBlankFieldOnPublishRepublishAndPublishedSave(String blank) {
        for (Copy invalid : List.of(new Copy(blank, "Summary", "Body"), new Copy("Title", blank, "Body"),
                new Copy("Title", "Summary", blank))) {
            var translation = new BlogLanguageEdition(article, EN, invalid.title(), invalid.summary(), invalid.body());
            for (var status : List.of(DRAFT, WITHDRAWN)) {
                translation.changeStatus(status);
                String revision = original(translation);
                assertThatThrownBy(() -> editor.transition(1, EN, revision, PUBLISHED))
                        .hasMessage("REQUIRED_FOR_PUBLICATION");
                assertThat(translation.status()).isEqualTo(status);
            }
            translation.changeCopy("Title", "Summary", "Body");
            translation.changeStatus(PUBLISHED);
            String revision = original(translation);
            assertThatThrownBy(() -> editor.saveLanguageEdition(1, EN, revision, invalid))
                    .hasMessage("REQUIRED_FOR_PUBLICATION");
            assertThat(LanguageEditionValues.from(translation).copy()).isEqualTo(new Copy("Title", "Summary", "Body"));
        }
    }

    @Test
    void shouldComputeWholeObjectDeleteRevisionRejectStaleRevisionAndLockBeforeDeleting() {
        var creator = am.mghon._43.staff.StaffAccountFixtures.editor();
        org.springframework.test.util.ReflectionTestUtils.setField(creator, "id", 10L);
        var authored = new BlogArticle(LocalDate.of(2030, 2, 1), creator);
        org.springframework.test.util.ReflectionTestUtils.setField(authored, "id", 5L);
        var translation = new BlogLanguageEdition(authored, EN, "Title", "Summary", "Body");

        when(articles.findById(5L)).thenReturn(Optional.of(authored));
        when(articles.findForUpdateById(5L)).thenReturn(Optional.of(authored));
        when(translations.findByArticleIdOrderByLanguageAsc(5L)).thenReturn(List.of(translation));
        when(articles.deleteByIdReturningCount(5L)).thenReturn(1);

        var draftPreview = editor.deletePreview(5L, EN);
        assertThat(draftPreview.creatorLogin()).isEqualTo("editor");
        assertThat(draftPreview.title()).isEqualTo("Title");

        translation.changeStatus(PUBLISHED);
        var publishedPreview = editor.deletePreview(5L, EN);
        assertThat(publishedPreview.revision()).isNotEqualTo(draftPreview.revision());

        assertThatThrownBy(() -> editor.delete(5L, draftPreview.revision()))
                .isInstanceOfSatisfying(CatalogEditException.class,
                        error -> assertThat(error.code()).isEqualTo(CatalogEditException.Code.STALE_EDIT));
        org.mockito.Mockito.verify(articles, org.mockito.Mockito.never()).deleteByIdReturningCount(5L);

        editor.delete(5L, publishedPreview.revision());
        org.mockito.Mockito.verify(articles, org.mockito.Mockito.times(2)).findForUpdateById(5L);
        org.mockito.Mockito.verify(articles).deleteByIdReturningCount(5L);
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "<p></p>",
            "<p><br></p>",
            "<p>&nbsp;</p>",
            "<p>&#160;</p>",
            "<p><strong> </strong><em><br></em></p>",
            "<p>[image:6c81e592-51ba-4c54-9eb3-88e784f3e758]</p>",
            "<script>alert(1)</script>"
    })
    void shouldRejectVisuallyBlankRichTextBodyOnPublishRepublishAndPublishedSave(String blankHtml) {
        var translation = new BlogLanguageEdition(article, EN, "Title", "Summary", blankHtml);
        for (var status : List.of(DRAFT, WITHDRAWN)) {
            translation.changeStatus(status);
            String revision = original(translation);
            assertThatThrownBy(() -> editor.transition(1, EN, revision, PUBLISHED))
                    .isInstanceOfSatisfying(CatalogEditException.class, error -> {
                        assertThat(error.code()).isEqualTo(CatalogEditException.Code.REQUIRED_FOR_PUBLICATION);
                        assertThat(error.fields()).containsExactly("body");
                    });
            assertThat(translation.status()).isEqualTo(status);
        }

        translation.changeCopy("Title", "Summary", "<p>Published body</p>");
        translation.changeStatus(PUBLISHED);
        String revision = original(translation);
        assertThatThrownBy(() -> editor.saveLanguageEdition(1, EN, revision, new Copy("Title", "Summary", blankHtml)))
                .isInstanceOfSatisfying(CatalogEditException.class, error -> {
                    assertThat(error.code()).isEqualTo(CatalogEditException.Code.REQUIRED_FOR_PUBLICATION);
                    assertThat(error.fields()).containsExactly("body");
                });
        assertThat(translation.body()).isEqualTo("<p>Published body</p>");
    }

    @Test
    void shouldSanitizeBodyOnSaveAndCompareRevisionAgainstCanonicalStoredValue() {
        var translation = new BlogLanguageEdition(article, EN, "Title", "Summary",
                "<p><b>Stored</b></p><script>bad()</script>");
        String canonicalRevision = original(translation);

        assertThatThrownBy(() -> editor.saveLanguageEdition(1, EN, "stale-revision",
                new Copy("Title", "Summary", "<p>Updated</p>")))
                .isInstanceOfSatisfying(CatalogEditException.class,
                        error -> assertThat(error.code()).isEqualTo(CatalogEditException.Code.STALE_EDIT));

        editor.saveLanguageEdition(1, EN, canonicalRevision, new Copy(
                "Title",
                "Summary",
                "<p><b>Bold</b> and <i>Italic</i> <a href=\"javascript:alert(1)\">Bad</a> "
                        + "<a href=\"https://example.com\" target=\"_blank\" onclick=\"x()\">Good</a></p><script>x()</script>"));

        assertThat(translation.body()).isEqualTo(
                "<p><strong>Bold</strong> and <em>Italic</em> Bad "
                        + "<a href=\"https://example.com\" rel=\"noopener noreferrer\">Good</a></p>");
    }
}


