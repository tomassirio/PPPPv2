package dev.pppp.security;

import dev.pppp.service.AllowlistService;
import dev.pppp.service.TerminalLogins;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpStatus;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.oauth2.core.OAuth2AuthenticationException;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.HttpStatusEntryPoint;
import org.springframework.security.web.authentication.www.BasicAuthenticationFilter;
import org.springframework.security.web.csrf.CookieCsrfTokenRepository;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.security.web.csrf.CsrfTokenRequestAttributeHandler;
import org.springframework.security.web.util.matcher.AntPathRequestMatcher;

@Configuration
public class SecurityConfig {

    @Bean
    SecurityFilterChain filterChain(HttpSecurity http, AllowlistOidcUserService allowlistOidcUserService,
                                    TerminalLogins terminalLogins, AllowlistService allowlist) throws Exception {
        return http
                .authorizeHttpRequests(a -> a
                        .requestMatchers("/", "/assets/**", "/actuator/health/**", "/actuator/prometheus", "/error").permitAll()
                        // Mapped only when pppp.dev-login=true (DevLoginController); otherwise a 404.
                        .requestMatchers("/dev/login", "/dev/nudge", "/dev/grade").permitAll()
                        // The sign-in page's teaser (player counts only).
                        .requestMatchers("/api/v1/public/**").permitAll()
                        .requestMatchers("/internal/worker").permitAll() // WorkerHub checks the shared secret
                        // "Who am I": 204 for a visitor who is not signed in (the sign-in page asks), not a 401.
                        .requestMatchers(org.springframework.http.HttpMethod.GET, "/api/v1/me").permitAll()
                        .requestMatchers("/api/v1/admin/**").hasRole("ADMIN")
                        .anyRequest().hasRole("PLAYER"))
                .oauth2Login(o -> o
                        .userInfoEndpoint(u -> u.oidcUserService(allowlistOidcUserService))
                        .defaultSuccessUrl("/play", true)
                        .failureHandler((req, res, e) -> res.sendRedirect(
                                e instanceof OAuth2AuthenticationException failure
                                        && AllowlistOidcUserService.ACCESS_REQUESTED.equals(failure.getError().getErrorCode())
                                        ? "/?error=requested" : "/?error=denied")))
                // API callers get 401, not a redirect to Google.
                .exceptionHandling(e -> e.defaultAuthenticationEntryPointFor(
                        new HttpStatusEntryPoint(HttpStatus.UNAUTHORIZED),
                        new AntPathRequestMatcher("/api/**")))
                .csrf(c -> c
                        // The terminal client: no cookies, so no cross-site forgery to guard against.
                        .ignoringRequestMatchers(BearerTokenFilter::hasBearer, new AntPathRequestMatcher("/api/v1/public/terminal/**"))
                        .csrfTokenRepository(CookieCsrfTokenRepository.withHttpOnlyFalse())
                        .csrfTokenRequestHandler(new CsrfTokenRequestAttributeHandler())
                        // A mail client's one-click unsubscribe POSTs without a token; the link's own signature guards it.
                        .ignoringRequestMatchers("/api/v1/public/unsubscribe"))
                // Tokens are deferred by default; load it on every request so the SPA always has an XSRF-TOKEN cookie.
                .addFilterAfter((req, res, chain) -> {
                    if (req.getAttribute(CsrfToken.class.getName()) instanceof CsrfToken token) token.getToken();
                    chain.doFilter(req, res);
                }, BasicAuthenticationFilter.class)
                .addFilterBefore(new BearerTokenFilter(terminalLogins, allowlist), BasicAuthenticationFilter.class)
                .logout(l -> l.logoutUrl("/api/v1/logout")
                        .logoutSuccessHandler((req, res, auth) -> res.setStatus(204)))
                .build();
    }
}
