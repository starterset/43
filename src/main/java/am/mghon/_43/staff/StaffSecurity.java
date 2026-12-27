package am.mghon._43.staff;

import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.authorization.AuthorizationDecision;
import org.springframework.security.authorization.AuthorizationManager;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.security.crypto.factory.PasswordEncoderFactories;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.access.AccessDeniedHandler;
import org.springframework.security.web.access.AccessDeniedHandlerImpl;
import org.springframework.security.web.authentication.LoginUrlAuthenticationEntryPoint;
import org.springframework.security.web.access.intercept.RequestAuthorizationContext;
import org.springframework.security.web.csrf.CsrfException;
import org.springframework.security.web.util.matcher.OrRequestMatcher;
import org.springframework.security.web.servlet.util.matcher.PathPatternRequestMatcher;
import org.springframework.util.StringUtils;

import java.util.Arrays;

@Configuration(proxyBeanMethods = false)
class StaffSecurity {
    // Read the current grants so an operator change also applies to sessions already signed in.
    private static AuthorizationManager<RequestAuthorizationContext> staffAccess(
            StaffAccountRepository accounts, StaffRole... roles) {
        return (authentication, request) -> {
            var principal = authentication.get();
            if (principal == null || principal instanceof AnonymousAuthenticationToken
                    || !principal.isAuthenticated()) {
                return new AuthorizationDecision(false);
            }
            boolean allowed = accounts.findByLogin(principal.getName()).filter(StaffAccount::enabled)
                    .map(account -> Arrays.stream(roles).anyMatch(account.roles()::contains))
                    .orElse(false);
            return new AuthorizationDecision(allowed);
        };
    }

    private static AccessDeniedHandler handleExpiredQuestionnaire() {
        var questionnaire = PathPatternRequestMatcher.withDefaults().matcher(HttpMethod.POST, "/questionnaire/**");
        var denied = new AccessDeniedHandlerImpl();
        return (request, response, exception) -> {
            // A stale form can arrive with no stored token or a replacement session's different token.
            if (exception instanceof CsrfException && questionnaire.matches(request)
                    && StringUtils.hasText(request.getParameter("_csrf"))) {
                String entry = request.getContextPath() + "/questionnaire";
                if (!"true".equals(request.getHeader("HX-Request"))) {
                    response.sendRedirect(entry);
                    return;
                }
                response.setHeader("HX-Redirect", entry);
            }
            denied.handle(request, response, exception);
        };
    }

    private static AuthenticationEntryPoint staffAuthenticationEntryPoint() {
        var login = new LoginUrlAuthenticationEntryPoint("/staff/login");
        return (request, response, exception) -> {
            boolean expired = request.getRequestedSessionId() != null && !request.isRequestedSessionIdValid();
            String target = request.getContextPath() + (expired ? "/staff/login?expired" : "/staff/login");
            if ("true".equals(request.getHeader("HX-Request"))) {
                response.setHeader("HX-Redirect", target);
                response.setStatus(HttpStatus.UNAUTHORIZED.value());
                return;
            }
            if (expired) {
                response.sendRedirect(target);
                return;
            }
            login.commence(request, response, exception);
        };
    }

    @Bean
    PasswordEncoder passwordEncoder() {
        return PasswordEncoderFactories.createDelegatingPasswordEncoder();
    }

    @Bean
    @ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
    UserDetailsService staffUsers(StaffAccountRepository accounts) {
        return login -> accounts.findByLogin(login)
                .map(account -> User.withUsername(login)
                        .password(account.passwordHash())
                        .disabled(!account.enabled() || account.roles().isEmpty())
                        .roles(account.roles().stream().map(StaffRole::name)
                                .toArray(String[]::new))
                        .build())
                .orElseThrow(() -> new UsernameNotFoundException("Unknown staff login"));
    }

    @Bean
    @Order(1)
    @ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
    SecurityFilterChain publicMediaSecurity(HttpSecurity http) {
        return http.securityMatcher("/media/**")
                .sessionManagement(sessions -> sessions.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(requests -> requests
                        .requestMatchers(HttpMethod.GET, "/media/**").permitAll()
                        .requestMatchers(HttpMethod.HEAD, "/media/**").permitAll()
                        .anyRequest().denyAll())
                .build();
    }

    @Bean
    @ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
    SecurityFilterChain staffSecurityFilterChain(HttpSecurity http, StaffAccountRepository accounts) {
        return http.authorizeHttpRequests(requests -> requests
                        .requestMatchers("/", "/assets/**", "/staff/login", "/error", "/callback",
                                "/callback/confirmation/*").permitAll()
                        .requestMatchers(HttpMethod.GET, "/services", "/services/{id}").permitAll()
                        .requestMatchers(HttpMethod.GET, "/blog", "/blog/{id}").permitAll()
                        .requestMatchers(HttpMethod.GET, "/about", "/contacts").permitAll()
                        .requestMatchers(HttpMethod.GET, "/tours", "/tours/all", "/tours/{id}", "/tours/{id}/price",
                                "/tours/regions/{regionId}", "/tours/regions/{regionId}/countries/{countryId}")
                        .permitAll()
                        .requestMatchers(HttpMethod.GET, "/tours/regions/{regionId}/cover",
                                "/tours/regions/{regionId}/countries/{countryId}/cover").permitAll()
                        .requestMatchers(HttpMethod.HEAD, "/tours/regions/{regionId}/cover",
                                "/tours/regions/{regionId}/countries/{countryId}/cover").permitAll()
                        .requestMatchers(HttpMethod.GET, "/questionnaire", "/questionnaire/steps/{n}",
                                "/questionnaire/results").permitAll()
                        .requestMatchers(HttpMethod.POST, "/questionnaire/steps/{n}", "/questionnaire/results").permitAll()
                        .requestMatchers("/staff/editor/**").access(staffAccess(accounts, StaffRole.EDITOR))
                        .requestMatchers("/staff/agent/**").access(staffAccess(accounts, StaffRole.AGENT))
                        .requestMatchers("/staff", "/staff/").access(staffAccess(accounts, StaffRole.values()))
                        .anyRequest().denyAll())
                .exceptionHandling(errors -> errors
                        .defaultAuthenticationEntryPointFor(staffAuthenticationEntryPoint(),
                                new OrRequestMatcher(
                                        PathPatternRequestMatcher.withDefaults().matcher("/staff"),
                                        PathPatternRequestMatcher.withDefaults().matcher("/staff/"),
                                        PathPatternRequestMatcher.withDefaults().matcher("/staff/**")))
                        .accessDeniedHandler(handleExpiredQuestionnaire()))
                .formLogin(login -> login.loginPage("/staff/login").defaultSuccessUrl("/staff"))
                .logout(logout -> logout.logoutUrl("/staff/logout").logoutSuccessUrl("/staff/login?logout")
                        .invalidateHttpSession(true)
                        .deleteCookies("JSESSIONID"))
                .build();
    }
}
