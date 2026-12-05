package am.mghon._43.foundation;

import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.HandlerMapping;
import org.springframework.web.servlet.LocaleResolver;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;
import org.springframework.web.servlet.i18n.CookieLocaleResolver;
import org.springframework.web.servlet.i18n.LocaleChangeInterceptor;

import java.util.Locale;
import java.util.Set;

@Configuration(proxyBeanMethods = false)
class LocaleConfiguration implements WebMvcConfigurer {
    private static final Set<String> SUPPORTED = Set.of("hy", "en", "ru");

    @Bean
    LocaleResolver localeResolver() {
        var resolver = new CookieLocaleResolver("language") {
            @Override
            protected Locale parseLocaleValue(String localeValue) {
                return SUPPORTED.contains(localeValue) ? Locale.forLanguageTag(localeValue) : null;
            }
        };
        resolver.setDefaultLocale(Locale.forLanguageTag("hy"));
        return resolver;
    }

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        var interceptor = new LocaleChangeInterceptor() {
            @Override
            public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler)
                    throws ServletException {
                boolean serviceSubmission = "POST".equals(request.getMethod())
                        && "/callback".equals(request.getAttribute(HandlerMapping.BEST_MATCHING_PATTERN_ATTRIBUTE))
                        && request.getParameter("serviceId") != null;
                if (!"GET".equals(request.getMethod()) && !serviceSubmission) {
                    return true;
                }
                String requested = request.getParameter(getParamName());
                return requested == null || !SUPPORTED.contains(requested)
                        || super.preHandle(request, response, handler);
            }
        };
        interceptor.setParamName("lang");
        registry.addInterceptor(interceptor);
    }
}
