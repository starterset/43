package am.mghon._43.blog;

import am.mghon._43.catalog.TourLanguage;

import java.time.LocalDate;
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
        when(editor.languageEditionPreview(articleId, language)).thenReturn(new BlogEditorService.LanguageEditionPreview(
                missing, BlogEditorService.languageEditionRevision(missing)));
        return article.publicId();
    }
}
