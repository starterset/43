package am.mghon._43.foundation;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.Properties;

import static org.assertj.core.api.Assertions.assertThat;

class MessageBundleTests {
    private static Properties loadBundle(String bundle) throws IOException {
        var stream = MessageBundleTests.class.getResourceAsStream("/" + bundle);
        assertThat(stream).as("Message bundle %s", bundle).isNotNull();
        var properties = new Properties();
        try (var reader = new InputStreamReader(stream, StandardCharsets.UTF_8)) {
            properties.load(reader);
        }
        return properties;
    }

    @ParameterizedTest
    @ValueSource(strings = {"messages.properties", "messages_ru.properties"})
    void shouldContainExactlyTheEnglishMessageKeys(String bundle) throws IOException {
        assertThat(loadBundle(bundle).stringPropertyNames())
                .as("Message keys in %s", bundle)
                .containsExactlyInAnyOrderElementsOf(loadBundle("messages_en.properties").stringPropertyNames());
    }

    @ParameterizedTest
    @ValueSource(strings = {"messages.properties", "messages_en.properties", "messages_ru.properties"})
    void shouldDefineFoundationNavigationAndErrorCopyInEveryLocale(String bundle) throws IOException {
        assertThat(loadBundle(bundle).stringPropertyNames()).contains(
                "nav.skipToContent", "home.title", "staff.title",
                "staff.brand", "staff.uiLanguage", "staff.viewSite", "staff.menu",
                "staff.sidebar", "staff.drawer", "staff.workspaceIntro", "staff.nav.operations",
                "staff.nav.matcher", "editor.languageEditions",
                "editor.tour.sharedGuidance", "editor.service.sharedGuidance", "editor.blog.sharedGuidance",
                "editor.rates.manage", "editor.options.manage",
                "editor.media.altLength", "editor.media.captionLength",
                "editor.destination.cover.bytes", "editor.destination.cover.type",
                "editor.destination.cover.corrupt", "editor.destination.cover.dimensions",
                "editor.destination.cover.orientation", "editor.destination.cover.encoding",
                "editor.destination.cover.busy",
                "pages.nav.header", "pages.nav.footer", "pages.nav.about", "pages.nav.contacts",
                "pages.nav.staffLogin", "pages.nav.comingSoon", "pages.nav.privacy",
                "pages.nav.cookiePolicy", "pages.nav.faq", "pages.nav.team",
                "language.label", "language.hy", "language.en", "language.ru",
                "error.title", "error.home", "error.403.title", "error.403.guidance",
                "error.404.title", "error.404.guidance");
    }

    @ParameterizedTest
    @ValueSource(strings = {"messages.properties", "messages_en.properties", "messages_ru.properties"})
    void shouldDefineLandingEditorialAndMatcherCopyInEveryLocale(String bundle) throws IOException {
        assertThat(loadBundle(bundle).stringPropertyNames()).contains(
                "home.questionnaire.pending", "home.sections.process", "home.sections.reviews",
                "home.process.preferences.title", "home.process.preferences.body",
                "home.process.review.title", "home.process.review.body",
                "home.process.quote.title", "home.process.quote.body");
    }

    @ParameterizedTest
    @ValueSource(strings = {"messages.properties", "messages_en.properties", "messages_ru.properties"})
    void shouldUseNeutralCoverImageCopyInEveryLocale(String bundle) throws IOException {
        var properties = loadBundle(bundle);
        var coverCopy = properties.stringPropertyNames().stream()
                .filter(key -> key.startsWith("editor.cover.") || key.startsWith("editor.destination.cover."))
                .map(properties::getProperty)
                .toList();

        assertThat(properties.stringPropertyNames())
                .noneMatch(key -> key.equals("editor.field.cover") || key.startsWith("editor.blog.cover."));
        assertThat(properties.getProperty("editor.cover.label")).isNotBlank();
        assertThat(coverCopy).isNotEmpty().allSatisfy(copy -> assertThat(copy)
                .doesNotContain("Article cover", "Հոդվածի շապիկ", "MiB", "МиБ", "ՄիԲ", "steps of 16"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"messages.properties", "messages_en.properties", "messages_ru.properties"})
    void shouldHaveTextForEveryMessageKey(String bundle) throws IOException {
        var properties = loadBundle(bundle);
        for (String key : properties.stringPropertyNames()) {
            assertThat(properties.getProperty(key)).as("%s in %s", key, bundle).isNotBlank();
        }
    }
}
