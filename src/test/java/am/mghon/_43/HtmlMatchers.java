package am.mghon._43;

import org.jsoup.Jsoup;
import org.springframework.test.web.servlet.ResultMatcher;

import static org.assertj.core.api.Assertions.assertThat;

public final class HtmlMatchers {
    private HtmlMatchers() {
    }

    public static ResultMatcher hasElement(String selector) {
        return result -> assertThat(Jsoup.parse(result.getResponse().getContentAsString()).select(selector))
                .as("rendered elements matching %s", selector).isNotEmpty();
    }
}
