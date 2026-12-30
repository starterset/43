package am.mghon._43.blog;

import am.mghon._43.catalog.TourLanguage;
import am.mghon._43.foundation.LanguageEditionSummary;

import java.time.LocalDate;
import java.util.Arrays;
import java.util.Optional;
import java.util.UUID;

import static org.mockito.Mockito.when;

public final class BlogEditorFixtures {
    private BlogEditorFixtures() {
    }

    public static UUID stubMissingTranslation(BlogEditorService editor, long articleId, TourLanguage language) {
        BlogArticle article = new BlogArticle(LocalDate.of(2030, 1, 1));
        when(editor.internalId(article.publicId())).thenReturn(articleId);
        when(editor.article(articleId)).thenReturn(article);
        Optional<BlogEditorService.LanguageEditionValues> missing = Optional.empty();
        var editions = Arrays.stream(TourLanguage.values())
                .map(editionLanguage -> new LanguageEditionSummary(editionLanguage, null, null)).toList();
        when(editor.languageEditionPreview(articleId, language)).thenReturn(new BlogEditorService.LanguageEditionPreview(
                missing, BlogEditorService.languageEditionRevision(missing), editions));
        return article.publicId();
    }
}
