package am.mghon._43.foundation;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Properties;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

class MessageBundleTests {
    private static final Pattern THYMELEAF_MESSAGE = Pattern.compile("#\\{([a-zA-Z0-9_.-]+)(?:\\([^}]*\\))?\\}");
    private static final Pattern VALIDATION_ANNOTATION_MESSAGE = Pattern.compile("message\\s*=\\s*\"\\{([a-zA-Z0-9_.-]+)\\}\"");
    private static final Pattern JAVA_MESSAGE_CALL = Pattern.compile(
            "(?:rejectValue\\s*\\(\\s*\"[^\"]+\"\\s*,\\s*|reject\\s*\\(\\s*|getMessage\\s*\\(\\s*)\"([a-zA-Z0-9_.-]+)\"(?!\\s*\\+)");
    private static final Pattern INVALID_IMAGE_REASON = Pattern.compile(
            "new (?:ImageUpload\\.)?InvalidImage\\(\"([a-zA-Z0-9_.-]+)\"\\)");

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
                "staff.nav.matcher", "editor.languageEditions", "editor.languageName.hy", "editor.languageName.en",
                "editor.languageName.ru", "editor.languageEdition.edit",
                "editor.languageEdition.create", "editor.blog.languageEditions",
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

    private static int collectMissingKeys(Path root, String extension, Pattern pattern,
                                          Set<String> bundleKeys, Set<String> missing) throws IOException {
        int count = 0;
        try (Stream<Path> files = Files.walk(root)) {
            for (Path file : files.filter(Files::isRegularFile)
                    .filter(path -> path.toString().endsWith(extension)).toList()) {
                for (String key : extractMatches(file, pattern)) {
                    count++;
                    if (!bundleKeys.contains(key)) {
                        missing.add(file + ": " + key);
                    }
                }
            }
        }
        return count;
    }

    private static Set<String> extractMatches(Path file, Pattern pattern) throws IOException {
        Set<String> matches = new TreeSet<>();
        var matcher = pattern.matcher(Files.readString(file, StandardCharsets.UTF_8));
        while (matcher.find()) {
            matches.add(matcher.group(1));
        }
        return matches;
    }

    @Test
    void shouldResolveEveryStaticMessageKeyReferencedInTemplatesAndJava() throws IOException {
        var englishKeys = loadBundle("messages_en.properties").stringPropertyNames();
        Set<String> missing = new TreeSet<>();
        int referenced = 0;

        referenced += collectMissingKeys(Path.of("src/main/resources/templates"), ".html",
                THYMELEAF_MESSAGE, englishKeys, missing);
        referenced += collectMissingKeys(Path.of("src/main/java"), ".java",
                VALIDATION_ANNOTATION_MESSAGE, englishKeys, missing);
        referenced += collectMissingKeys(Path.of("src/main/java"), ".java",
                JAVA_MESSAGE_CALL, englishKeys, missing);

        assertThat(referenced).isPositive();
        assertThat(missing).as("Missing message bundle keys").isEmpty();
    }

    @Test
    void shouldDefineCoverValidationKeysForAllImageUploadFailureReasons() throws IOException {
        var englishKeys = loadBundle("messages_en.properties").stringPropertyNames();
        var mediaDir = Path.of("src/main/java/am/mghon/_43/media");

        Set<String> sharedReasons = new TreeSet<>();
        sharedReasons.addAll(extractMatches(mediaDir.resolve("ImageUpload.java"), INVALID_IMAGE_REASON));
        sharedReasons.addAll(extractMatches(mediaDir.resolve("ImageOrientation.java"), INVALID_IMAGE_REASON));
        var mediaUploadReasons = extractMatches(mediaDir.resolve("MediaUpload.java"), INVALID_IMAGE_REASON);
        assertThat(mediaUploadReasons).contains("encoding");
        sharedReasons.add("encoding");

        Set<String> coverOnlyReasons = new TreeSet<>(mediaUploadReasons);
        coverOnlyReasons.addAll(extractMatches(mediaDir.resolve("CoverCrop.java"), INVALID_IMAGE_REASON));
        coverOnlyReasons.addAll(extractMatches(mediaDir.resolve("MediaPreviewConfirmation.java"), INVALID_IMAGE_REASON));

        assertThat(sharedReasons).isNotEmpty();
        assertThat(coverOnlyReasons).isNotEmpty();

        Set<String> missing = new TreeSet<>();
        for (String reason : sharedReasons) {
            for (String prefix : Set.of("editor.cover.", "editor.destination.cover.")) {
                if (!englishKeys.contains(prefix + reason)) {
                    missing.add(prefix + reason);
                }
            }
        }
        for (String reason : coverOnlyReasons) {
            if (!englishKeys.contains("editor.cover." + reason)) {
                missing.add("editor.cover." + reason);
            }
        }
        assertThat(missing).as("Missing cover validation keys").isEmpty();
    }
}
