package am.mghon._43.blog;

import am.mghon._43.media.InlineImageService;
import am.mghon._43.media.MediaService;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.server.ResponseStatusException;

import java.util.Locale;
import java.util.UUID;

@Controller
@RequestMapping("/blog")
class BlogController {
    private final BlogService blog;
    private final MediaService media;
    private final InlineImageService inlineImages;

    BlogController(BlogService blog, MediaService media, InlineImageService inlineImages) {
        this.blog = blog;
        this.media = media;
        this.inlineImages = inlineImages;
    }

    @GetMapping
    String list(Locale locale, Model model) {
        model.addAttribute("articles", blog.list(locale));
        return "blog";
    }

    private static UUID articleReference(String reference) {
        try {
            UUID publicId = UUID.fromString(reference);
            if (!publicId.toString().equalsIgnoreCase(reference)) {
                throw new IllegalArgumentException("Non-canonical UUID");
            }
            return publicId;
        } catch (IllegalArgumentException invalidReference) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        }
    }

    @GetMapping("/{reference}")
    String detail(@PathVariable String reference, Locale locale, Model model) {
        UUID publicId = articleReference(reference);
        var article = blog.detail(publicId, locale)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
        model.addAttribute("article", article);
        media.articleCover(article.internalId()).ifPresent(cover -> {
            model.addAttribute("cover", cover);
            model.addAttribute("coverAlt", media.altText(cover.imageId(), article.language()));
            model.addAttribute("coverCaption", media.coverCaption(cover.imageId(), article.language()));
        });
        model.addAttribute("bodyHtml",
                inlineImages.renderArticleBody(article.internalId(), article.language(), article.body()));
        return "blog-detail";
    }
}
