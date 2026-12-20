package am.mghon._43.media;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.jspecify.annotations.NullMarked;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.util.unit.DataSize;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.web.servlet.LocaleResolver;

import java.io.IOException;
import java.nio.charset.StandardCharsets;

@Component
@NullMarked
@Order(Ordered.HIGHEST_PRECEDENCE + 1)
class MultipartRequestLimit extends OncePerRequestFilter {
    private final long maxBytes;
    private final MediaUploadErrors errors;
    private final LocaleResolver locales;

    MultipartRequestLimit(@Value("${spring.servlet.multipart.max-request-size:30MB}") DataSize maxSize,
                          MediaUploadErrors errors, LocaleResolver locales) {
        this.maxBytes = maxSize.toBytes();
        this.errors = errors;
        this.locales = locales;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String contentType = request.getContentType();
        String multipartType = MediaType.MULTIPART_FORM_DATA_VALUE;
        if (maxBytes >= 0 && request.getContentLengthLong() > maxBytes && contentType != null
                && contentType.regionMatches(true, 0, multipartType, 0, multipartType.length())) {
            response.setStatus(413);
            response.setHeader(HttpHeaders.CACHE_CONTROL, "no-store");
            response.setContentType(MediaType.TEXT_PLAIN_VALUE);
            response.setCharacterEncoding(StandardCharsets.UTF_8.name());
            response.getWriter().write(errors.limitMessage(locales.resolveLocale(request)));
            return;
        }
        chain.doFilter(request, response);
    }
}
