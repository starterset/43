package am.mghon._43.foundation;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;

class RichTextTests {

    @Test
    void shouldPreserveAllowedElementsAndNormalizeBoldAndItalicAliases() {
        String input = """
                <h2>Heading 2</h2><h3>Heading 3</h3>\
                <p><b>Bold</b>, <strong>Strong</strong>, <i>Italic</i>, <em>Em</em>, <u>Underline</u><br>Next line</p>\
                <ul><li>Bullet item</li></ul>\
                <ol><li>Ordered item</li></ol>\
                <blockquote><p>Quoted text</p></blockquote>\
                <p><a href="https://example.com/tours?lang=hy&amp;page=2#top">Visit</a></p>""";

        String sanitized = RichText.sanitize(input);

        assertThat(sanitized).isEqualTo("""
                <h2>Heading 2</h2><h3>Heading 3</h3>\
                <p><strong>Bold</strong>, <strong>Strong</strong>, <em>Italic</em>, <em>Em</em>, <u>Underline</u><br>Next line</p>\
                <ul><li>Bullet item</li></ul>\
                <ol><li>Ordered item</li></ol>\
                <blockquote><p>Quoted text</p></blockquote>\
                <p><a href="https://example.com/tours?lang=hy&amp;page=2#top" rel="noopener noreferrer">Visit</a></p>""");
        assertThat(RichText.sanitize(sanitized)).isEqualTo(sanitized);
    }

    @Test
    void shouldStripUnsafeAttributesScriptsStylesAndEmbeddedContent() {
        String input = """
                <p class="lead" id="p1" style="color:red" onclick="alert(1)" data-x="1">Safe text</p>\
                <script>alert('xss')</script>\
                <style>body { display: none; }</style>\
                <iframe src="https://evil.example">Iframe fallback</iframe>\
                <object data="https://evil.example/a.swf">Object fallback</object>\
                <embed src="https://evil.example/a.swf">\
                <svg><script>alert(2)</script><text>Svg text</text></svg>\
                <img src="https://evil.example/x.png" onerror="alert(3)" alt="bad">\
                <video src="https://evil.example/v.mp4">Video fallback</video>\
                <audio src="https://evil.example/a.mp3">Audio fallback</audio>\
                <a href="http://example.com/path" target="_blank" rel="opener" title="tip" onclick="evil()">Link</a>""";

        String sanitized = RichText.sanitize(input);

        assertThat(sanitized).isEqualTo(
                "<p>Safe text</p><a href=\"http://example.com/path\" rel=\"noopener noreferrer\">Link</a>");
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "javascript:alert(1)",
            "JAVASCRIPT:alert(1)",
            "java\tscript:alert(1)",
            "data:text/html,<script>alert(1)</script>",
            "vbscript:msgbox(1)",
            "mailto:hello@example.com",
            "tel:+37412345678",
            "ftp://example.com/file",
            "/relative/path",
            "relative/path",
            "//example.com/protocol-relative",
            "#section",
            "https://",
            "https:///path",
            "http://:80/path",
            "https://user@",
            "https://example.com:99999/path",
            "https://example.com:0/path",
            "https://bad host.example",
            "",
            "   "
    })
    void shouldRejectInvalidLinksAndRetainTheirVisibleText(String href) {
        String input = "<p>Before <a href=\"" + href + "\" target=\"_blank\">Visible <b>link</b> text</a> after</p>";

        String sanitized = RichText.sanitize(input);

        assertThat(sanitized).isEqualTo("<p>Before Visible <strong>link</strong> text after</p>");
        assertThat(sanitized).doesNotContain("<a");
    }

    @Test
    void shouldRetainVisibleTextWhenAnchorHasNoHrefAttribute() {
        assertThat(RichText.sanitize("<p><a>Unlinked label</a></p>"))
                .isEqualTo("<p>Unlinked label</p>");
    }

    @Test
    void shouldKeepLiteralEscapedLegacyMarkupAsText() {
        String migrated = "<p>&lt;b&gt;Literal&lt;/b&gt; &amp; &lt;script&gt;nope&lt;/script&gt;<br>Line 2</p>";

        String sanitized = RichText.sanitize(migrated);

        assertThat(sanitized).isEqualTo(migrated);
        assertThat(RichText.isBlank(migrated)).isFalse();
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {
            " ",
            "\t\r\n",
            "<p></p>",
            "<p><br></p>",
            "<p><br><br></p>",
            "<p>&nbsp;</p>",
            "<p>&#160;</p>",
            "<p>\u00A0\u200B\uFEFF</p>",
            "<h2> </h2><p><strong>&nbsp;</strong><em><br></em></p><blockquote>   </blockquote>",
            "<ul><li> </li></ul><ol><li>&nbsp;</li></ol>",
            "<script>alert(1)</script>",
            "<img src=\"https://example.com/x.png\" alt=\"ignored\">",
            "<a href=\"https://example.com\">   </a>"
    })
    void shouldTreatEmptyMarkupBreaksNbspAndWhitespaceAsBlank(String blankHtml) {
        assertThat(RichText.isBlank(blankHtml)).isTrue();
        if (blankHtml == null) {
            assertThat(RichText.sanitize(null)).isNull();
        } else {
            assertThat(RichText.sanitize(blankHtml)).isEmpty();
        }
        assertThat(RichText.sanitizeForRender(blankHtml)).isEmpty();
    }

    @Test
    void shouldPreserveArmenianAndRussianUtf8TextWithoutNumericEntities() {
        String input = "<p>Բարև աշխարհ<br>Привет мир</p>";

        assertThat(RichText.sanitize(input)).isEqualTo(input);
        assertThat(RichText.isBlank(input)).isFalse();
    }
}
