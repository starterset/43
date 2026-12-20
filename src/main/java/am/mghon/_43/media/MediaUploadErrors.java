package am.mghon._43.media;

import org.springframework.context.MessageSource;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.multipart.MaxUploadSizeExceededException;

import java.nio.charset.StandardCharsets;
import java.util.Locale;

@RestControllerAdvice
class MediaUploadErrors {
    private final MessageSource messages;

    MediaUploadErrors(MessageSource messages) {
        this.messages = messages;
    }

    @SuppressWarnings("unused")
    @ExceptionHandler(MaxUploadSizeExceededException.class)
    ResponseEntity<String> tooLarge(Locale locale) {
        return ResponseEntity.status(413).cacheControl(CacheControl.noStore())
                .contentType(new MediaType("text", "plain", StandardCharsets.UTF_8))
                .body(limitMessage(locale));
    }

    String limitMessage(Locale locale) {
        return messages.getMessage("editor.blog.cover.requestLimit", null, locale);
    }
}
