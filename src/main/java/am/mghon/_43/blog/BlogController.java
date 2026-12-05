package am.mghon._43.blog;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.server.ResponseStatusException;

import java.util.Locale;
import java.util.regex.Pattern;

@Controller
@RequestMapping("/blog")
class BlogController {
    private static final Pattern PARAGRAPH_BREAK = Pattern.compile("\\r?\\n(?:[ \\t]*\\r?\\n)+");

    private final BlogService blog;

    BlogController(BlogService blog) {
        this.blog = blog;
    }

    @GetMapping
    String list(Locale locale, Model model) {
        model.addAttribute("articles", blog.list(locale));
        return "blog";
    }

    @GetMapping("/{id}")
    String detail(@PathVariable long id, Locale locale, Model model) {
        var article = blog.detail(id, locale)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
        model.addAttribute("article", article);
        model.addAttribute("paragraphs", PARAGRAPH_BREAK.split(article.body().strip()));
        return "blog-detail";
    }
}
