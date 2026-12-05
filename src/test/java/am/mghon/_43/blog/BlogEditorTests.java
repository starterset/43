package am.mghon._43.blog;

import am.mghon._43.catalog.CatalogEditException;
import am.mghon._43.catalog.TranslationStatus;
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
import static am.mghon._43.catalog.TranslationStatus.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class BlogEditorTests {
    private final BlogArticleRepository articles = mock(BlogArticleRepository.class);
    private final BlogTranslationRepository translations = mock(BlogTranslationRepository.class);
    private final BlogEditorService editor = new BlogEditorService(articles, translations);
    private final BlogArticle article = new BlogArticle(LocalDate.of(2030, 1, 1));

    private String original(BlogTranslation translation) {
        when(articles.findForUpdateById(1L)).thenReturn(Optional.of(article));
        var current = Optional.ofNullable(translation);
        when(translations.findByArticleIdAndLanguage(1L, EN)).thenReturn(current);
        return translationRevision(current.map(TranslationValues::from));
    }

    @ParameterizedTest
    @CsvSource({"DRAFT,PUBLISHED,true", "WITHDRAWN,PUBLISHED,true", "PUBLISHED,WITHDRAWN,true",
            "DRAFT,DRAFT,false", "DRAFT,WITHDRAWN,false", "PUBLISHED,PUBLISHED,false",
            "PUBLISHED,DRAFT,false", "WITHDRAWN,WITHDRAWN,false", "WITHDRAWN,DRAFT,false",
            ",PUBLISHED,false", ",WITHDRAWN,false"})
    void shouldAllowOnlyPublicationWithdrawalAndRepublication(TranslationStatus from,
                                                              TranslationStatus to, boolean allowed) {
        BlogTranslation translation = null;
        if (from != null) {
            translation = new BlogTranslation(article, EN, "Title", "Summary", "Body");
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
    void shouldRejectPublishingWithoutASharedDate(TranslationStatus status) {
        var dateless = new BlogArticle(null);
        var translation = new BlogTranslation(dateless, EN, "Title", "Summary", "Body");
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
        var translation = new BlogTranslation(dateless, EN, "Title", "Summary", "Body");
        translation.changeStatus(PUBLISHED);
        String revision = original(translation);
        when(articles.findForUpdateById(1L)).thenReturn(Optional.of(dateless));

        assertThatThrownBy(() -> editor.saveTranslation(1, EN, revision, new Copy("Edited", "Summary", "Body")))
                .isInstanceOfSatisfying(CatalogEditException.class, error -> {
                    assertThat(error.code()).isEqualTo(CatalogEditException.Code.REQUIRED_FOR_PUBLICATION);
                    assertThat(error.fields()).containsExactly("articleDate");
                });
        assertThat(TranslationValues.from(translation).copy()).isEqualTo(new Copy("Title", "Summary", "Body"));
    }

    @Test
    void shouldDeclareTheSliceThatIntroducedEditorRevisionAsABlogDependency() throws IOException {
        assertThat(Files.readAllLines(Path.of("docs", "PLAN.md")))
                .anyMatch(line -> line.matches("## 8\\. Blog · depends on .*\\b7\\b.*"));
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {" ", "\t", "\r\n"})
    void shouldRejectEachBlankFieldOnPublishRepublishAndPublishedSave(String blank) {
        for (Copy invalid : List.of(new Copy(blank, "Summary", "Body"), new Copy("Title", blank, "Body"),
                new Copy("Title", "Summary", blank))) {
            var translation = new BlogTranslation(article, EN, invalid.title(), invalid.summary(), invalid.body());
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
            assertThatThrownBy(() -> editor.saveTranslation(1, EN, revision, invalid))
                    .hasMessage("REQUIRED_FOR_PUBLICATION");
            assertThat(TranslationValues.from(translation).copy()).isEqualTo(new Copy("Title", "Summary", "Body"));
        }
    }
}
