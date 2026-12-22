package am.mghon._43.media;

import am.mghon._43.catalog.TourLanguage;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import org.springframework.web.multipart.MultipartFile;

import java.util.LinkedHashMap;
import java.util.Map;

public record BodyReplacementForm(
        MultipartFile bodyReplacementFile,
        String bodyReplacementConfirmation,
        @NotBlank(message = "{editor.validation.required}")
        @Pattern(regexp = "preview|confirm|cancel", message = "{editor.validation.invalid}")
        String bodyReplacementAction,
        Map<TourLanguage, @Valid ReviewText> bodyReplacementReview) {
    public BodyReplacementForm {
        bodyReplacementReview = bodyReplacementReview == null ? Map.of()
                : new LinkedHashMap<>(bodyReplacementReview);
    }

    private static String plainText(String value) {
        return value == null ? "" : value.replace("\r\n", "\n").replace('\r', '\n');
    }

    public record ReviewText(
            @Size(max = 250, message = "{editor.blog.cover.altLength}") String altText,
            @Size(max = 500, message = "{editor.blog.cover.captionLength}") String caption,
            @Pattern(regexp = "true|false", message = "{editor.validation.invalid}")
            String acknowledged) {
        public ReviewText {
            altText = plainText(altText);
            caption = plainText(caption);
        }

        public boolean isAcknowledged() {
            return "true".equals(acknowledged);
        }
    }
}