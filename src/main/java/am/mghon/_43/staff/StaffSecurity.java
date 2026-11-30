package am.mghon._43.staff;

import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.authorization.AuthorizationDecision;
import org.springframework.security.authorization.AuthorizationManager;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.security.crypto.factory.PasswordEncoderFactories;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.access.intercept.RequestAuthorizationContext;

import java.util.Locale;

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
            boolean allowed = accounts.find(principal.getName()).filter(StaffAccountRepository.Account::enabled)
                    .map(account -> {
                        for (StaffRole role : roles) {
                            if (account.roles().contains(role.databaseValue())) {
                                return true;
                            }
                        }
                        return false;
                    }).orElse(false);
            return new AuthorizationDecision(allowed);
        };
    }

    @Bean
    PasswordEncoder passwordEncoder() {
        return PasswordEncoderFactories.createDelegatingPasswordEncoder();
    }

    @Bean
    @ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
    UserDetailsService staffUsers(StaffAccountRepository accounts) {
        return login -> accounts.find(login)
                .map(account -> User.withUsername(login)
                        .password(account.passwordHash())
                        .disabled(!account.enabled() || account.roles().isEmpty())
                        .roles(account.roles().stream().map(role -> role.toUpperCase(Locale.ROOT))
                                .toArray(String[]::new))
                        .build())
                .orElseThrow(() -> new UsernameNotFoundException("Unknown staff login"));
    }

    @Bean
    @ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
    SecurityFilterChain staffSecurityFilterChain(HttpSecurity http, StaffAccountRepository accounts) {
        return http.authorizeHttpRequests(requests -> requests
                        .requestMatchers("/", "/assets/**", "/staff/login", "/error").permitAll()
                        .requestMatchers("/staff/editor/**").access(staffAccess(accounts, StaffRole.EDITOR))
                        .requestMatchers("/staff/agent/**").access(staffAccess(accounts, StaffRole.AGENT))
                        .requestMatchers("/staff", "/staff/").access(staffAccess(accounts, StaffRole.values()))
                        .anyRequest().denyAll())
                .formLogin(login -> login.loginPage("/staff/login").defaultSuccessUrl("/staff"))
                .logout(logout -> logout.logoutUrl("/staff/logout").logoutSuccessUrl("/"))
                .build();
    }
}
