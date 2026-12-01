package am.mghon._43.inquiry;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Arrays;
import java.util.Set;
import java.util.stream.Collectors;

@Component
class Turnstile {
    static final String ACTION = "callback_request";

    private static final URI SITEVERIFY = URI.create("https://challenges.cloudflare.com/turnstile/v0/siteverify");
    private final HttpClient client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(3)).build();
    private final String secret;
    private final Set<String> expectedHostnames;
    private final JsonMapper json;

    Turnstile(@Value("${inquiry.turnstile.secret-key}") String secret,
              @Value("${inquiry.turnstile.hostnames}") String hostnames, JsonMapper json) {
        this.secret = secret;
        this.expectedHostnames = Arrays.stream(hostnames.split(","))
                .map(String::strip)
                .filter(hostname -> !hostname.isEmpty())
                .collect(Collectors.toUnmodifiableSet());
        this.json = json;
    }

    boolean verify(String token) {
        if (secret.isBlank() || expectedHostnames.isEmpty() || token == null || token.isBlank() || token.length() > 2048) {
            return false;
        }
        String body = "secret=" + URLEncoder.encode(secret, StandardCharsets.UTF_8)
                + "&response=" + URLEncoder.encode(token, StandardCharsets.UTF_8);
        var request = HttpRequest.newBuilder(SITEVERIFY).timeout(Duration.ofSeconds(5))
                .header("Content-Type", "application/x-www-form-urlencoded")
                .POST(HttpRequest.BodyPublishers.ofString(body)).build();
        try {
            var response = client.send(request, HttpResponse.BodyHandlers.ofString());
            return response.statusCode() == 200 && accepts(json.readTree(response.body()));
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            return false;
        } catch (IOException | JacksonException unavailable) {
            return false;
        }
    }

    boolean accepts(JsonNode result) {
        return result.path("success").booleanValue(false)
                && ACTION.equals(result.path("action").stringValue(""))
                && expectedHostnames.contains(result.path("hostname").stringValue(""));
    }
}
