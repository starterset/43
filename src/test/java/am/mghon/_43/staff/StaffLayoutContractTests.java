package am.mghon._43.staff;

import org.jsoup.Jsoup;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

class StaffLayoutContractTests {
    private static final Path TEMPLATES_ROOT = Path.of("src/main/resources/templates");
    private static final List<String> SHELL_AND_FRAGMENTS = List.of(
            "staff/layout.html",
            "staff/auth-layout.html",
            "staff/fragments.html"
    );
    private static final List<String> S2_EDITOR_TEMPLATES = List.of(
            "editor/blog-article.html",
            "editor/cover.html",
            "editor/delete-confirmation.html",
            "editor/destination.html",
            "editor/options.html",
            "editor/page-contacts.html",
            "editor/rates.html",
            "editor/service.html",
            "editor/tag-type.html",
            "editor/tag.html",
            "editor/tour-countries.html",
            "editor/tour.html"
    );
    private static final List<String> S3_EDITOR_TEMPLATES = List.of("editor/language-edition.html");
    private static final List<String> MIGRATED_TEMPLATES = Stream.of(
                    SHELL_AND_FRAGMENTS, S2_EDITOR_TEMPLATES, S3_EDITOR_TEMPLATES)
            .flatMap(List::stream).toList();
    private static final Pattern INLINE_STYLE = Pattern.compile("\\bstyle\\s*=");
    private static final Pattern BUTTON_TAG = Pattern.compile(
            "<button\\b(?:[^<>\\\"']|\\\"[^\\\"]*\\\"|'[^']*')*>", Pattern.DOTALL);
    private static final Pattern BUTTON_TYPE = Pattern.compile("\\btype\\s*=");
    private static final Pattern REMOVE_BUTTON = Pattern.compile("<button[^>]*th:text=\"#\\{editor\\.remove\\}\"[^>]*>");

    @Test
    void shouldKeepMigratedStaffTemplatesFreeOfLegacyPatternsAndHygieneDefects() throws IOException {
        for (String relativePath : MIGRATED_TEMPLATES) {
            String html = Files.readString(TEMPLATES_ROOT.resolve(relativePath), StandardCharsets.UTF_8);
            assertThat(html).as("%s must not include legacy domainError fragment", relativePath)
                    .doesNotContain("editor/layout :: domainError");
            assertThat(html).as("%s must not override staff focus ring with focus-visible:outline", relativePath)
                    .doesNotContain("focus-visible:outline");
            assertThat(INLINE_STYLE.matcher(html).find())
                    .as("%s must not contain inline style attributes", relativePath).isFalse();
            assertThat(html).as("%s must use aria-describedby instead of aria-errormessage", relativePath)
                    .doesNotContain("aria-errormessage");
            var buttonMatcher = BUTTON_TAG.matcher(html);
            while (buttonMatcher.find()) {
                assertThat(BUTTON_TYPE.matcher(buttonMatcher.group()).find())
                        .as("%s must declare explicit type on every button; offending tag: %s", relativePath,
                                buttonMatcher.group()).isTrue();
            }
        }
    }

    @Test
    void shouldKeepS2EditorTemplatesFreeOfHtmxAndLegacyCardOverrides() throws IOException {
        for (String relativePath : S2_EDITOR_TEMPLATES) {
            String html = Files.readString(TEMPLATES_ROOT.resolve(relativePath), StandardCharsets.UTF_8);
            assertThat(html).as("%s must inherit shell hx-select", relativePath)
                    .doesNotContain("hx-select=");
            assertThat(html).as("%s must inherit shell #staff-main target", relativePath)
                    .doesNotContain("hx-target=\"closest main\"");
            assertThat(html).as("%s must use semantic staff cards instead of border-basalt/20", relativePath)
                    .doesNotContain("border-basalt/20");
        }
    }

    @Test
    void shouldUseDestructiveButtonGrammarAcrossDeleteAndRemoveControls() throws IOException {
        String deleteConfirmation = Files.readString(
                TEMPLATES_ROOT.resolve("editor/delete-confirmation.html"), StandardCharsets.UTF_8);
        assertThat(deleteConfirmation).contains("class=\"btn-danger\"").doesNotContain("btn-primary");

        for (String relativePath : List.of("editor/rates.html", "editor/options.html")) {
            String html = Files.readString(TEMPLATES_ROOT.resolve(relativePath), StandardCharsets.UTF_8);
            var matcher = REMOVE_BUTTON.matcher(html);
            int matches = 0;
            while (matcher.find()) {
                matches++;
                assertThat(matcher.group()).as("Remove button in %s", relativePath)
                        .contains("btn-danger-outline")
                        .doesNotContain("btn-secondary");
            }
            assertThat(matches).as("Remove buttons found in %s", relativePath).isPositive();
        }
    }

    @Test
    void shouldKeepStaffBreakpointAndWrappingRulesConsistentInSourceAndCompiledCss() throws IOException {
        String staffCss = Files.readString(Path.of("src/main/frontend/staff.css"), StandardCharsets.UTF_8);
        assertThat(staffCss)
                .doesNotContain("@media (max-width: 64rem)")
                .contains("@media (width < 64rem)")
                .contains("@media (width >= 64rem)")
                .contains("overflow-wrap: break-word");

        String compiledCss = Files.readString(
                Path.of("src/main/resources/static/assets/tailwind.css"), StandardCharsets.UTF_8);
        assertThat(compiledCss)
                .contains(".staff-shell")
                .contains("@media (min-width:64rem)");
    }

    @Test
    void shouldKeepRichTextControlsGroupedAndUseTheStaffFocusRing() throws IOException {
        String template = Files.readString(
                TEMPLATES_ROOT.resolve("editor/language-edition.html"), StandardCharsets.UTF_8);
        var toolbar = Jsoup.parse(template).selectFirst("[data-rich-text-toolbar]");
        assertThat(toolbar).isNotNull();
        assertThat(toolbar.select("[role=group]")).extracting(group -> group.select("[data-rt-cmd]").size())
                .containsExactly(3, 4, 3, 2);
        assertThat(toolbar.select("button[data-rt-cmd] svg[aria-hidden=true]")).hasSize(12);
        assertThat(template)
                .contains("data-rich-text-source-help", "data-itinerary-swap")
                .doesNotContain("rich-text-btn focus-ring", "aria-hidden=\"true\">URL",
                        "aria-hidden=\"true\">&times;");

        String editorCss = Files.readString(Path.of("src/main/frontend/tailwind.input.css"), StandardCharsets.UTF_8);
        assertThat(editorCss)
                .contains(".rich-text-tool-group", ".itinerary-swap-chip", ".itinerary-swap-chip[hidden]",
                        "min-block-size: 2.75rem")
                .doesNotContain(".rich-text-editor .ql-editor:focus-visible");
        String staffCss = Files.readString(Path.of("src/main/frontend/staff.css"), StandardCharsets.UTF_8);
        assertThat(staffCss)
                .contains(".staff-shell :is(a[href], button, summary, input, select, textarea, [tabindex], .ql-editor):focus-visible")
                .contains("outline: 3px solid var(--staff-focus)");
    }
}
