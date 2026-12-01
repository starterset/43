package am.mghon._43.inquiry;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.assertThat;

class TurnstileTests {
    private final JsonMapper json = JsonMapper.builder().build();

    @ParameterizedTest
    @CsvSource({
            "true, callback_request, localhost, true",
            "true, callback_request, 127.0.0.1, true",
            "true, callback_request, other.example, false",
            "true, other_action, localhost, false",
            "true, null, localhost, false",
            "true, callback_request, null, false",
            "false, callback_request, localhost, false",
            "\"true\", callback_request, localhost, false"
    })
    void shouldRequireBooleanSuccessAndMatchingActionAndHostname(
            String success, String action, String hostname, boolean expected) {
        var turnstile = new Turnstile("test-secret", "localhost, 127.0.0.1", json);
        var response = json.readTree("""
                {"success":%s,"action":"%s","hostname":"%s"}
                """.formatted(success, action, hostname));
        assertThat(turnstile.accepts(response)).isEqualTo(expected);
    }
}
