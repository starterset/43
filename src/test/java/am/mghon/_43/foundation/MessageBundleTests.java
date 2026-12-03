package am.mghon._43.foundation;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.Properties;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

class MessageBundleTests {
    private static Set<String> keys(String bundle) throws IOException {
        var stream = MessageBundleTests.class.getResourceAsStream("/" + bundle);
        assertThat(stream).as("Message bundle %s", bundle).isNotNull();
        var properties = new Properties();
        try (var reader = new InputStreamReader(stream, StandardCharsets.UTF_8)) {
            properties.load(reader);
        }
        return properties.stringPropertyNames();
    }

    @ParameterizedTest
    @ValueSource(strings = {"messages.properties", "messages_ru.properties"})
    void shouldContainExactlyTheEnglishMessageKeys(String bundle) throws IOException {
        assertThat(keys(bundle))
                .as("Message keys in %s", bundle)
                .containsExactlyInAnyOrderElementsOf(keys("messages_en.properties"));
    }
}
