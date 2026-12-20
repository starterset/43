package am.mghon._43.blog;

import am.mghon._43.catalog.TourLanguage;

import java.util.Optional;

import static org.mockito.Mockito.when;

public final class BlogEditorFixtures {
    private BlogEditorFixtures() {
    }

    public static void stubMissingTranslation(BlogEditorService editor, long articleId, TourLanguage language) {
        Optional<BlogEditorService.TranslationValues> missing = Optional.empty();
        when(editor.translationPreview(articleId, language)).thenReturn(new BlogEditorService.TranslationPreview(
                missing, BlogEditorService.translationRevision(missing)));
    }
}
