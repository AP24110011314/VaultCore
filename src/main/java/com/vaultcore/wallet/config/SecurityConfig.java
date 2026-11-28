package com.vaultcore.wallet.config;

import com.vaultcore.wallet.dto.response.ErrorResponseDto;
import com.vaultcore.wallet.security.AuthRateAndLockoutService;
import com.vaultcore.wallet.security.IpLoginThrottleFilter;
import com.vaultcore.wallet.security.SafeRedirectAuthenticationSuccessHandler;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.config.annotation.web.configurers.HeadersConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.provisioning.InMemoryUserDetailsManager;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.LoginUrlAuthenticationEntryPoint;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.security.web.header.writers.ReferrerPolicyHeaderWriter.ReferrerPolicy;
import org.springframework.security.web.savedrequest.HttpSessionRequestCache;
import org.springframework.security.web.savedrequest.RequestCache;
import org.springframework.security.web.util.matcher.NegatedRequestMatcher;
import org.springframework.security.web.util.matcher.OrRequestMatcher;
import org.springframework.security.web.util.matcher.RequestMatcher;
import org.springframework.web.filter.OncePerRequestFilter;
import tools.jackson.databind.ObjectMapper;

@Configuration
@EnableMethodSecurity
public class SecurityConfig {

        @Bean
        public PasswordEncoder passwordEncoder() {
                return new BCryptPasswordEncoder();
                return new BCryptPasswordEncoder(12);
        }

    @Bean
    public UserDetailsService userDetailsService(
            @Value("${vaultcore.security.enabled:false}") boolean securityEnabled,
            @Value("${vaultcore.security.admin-username:admin}") String adminUsername,
            @Value("${vaultcore.security.admin-password:}") String adminPassword,
            PasswordEncoder passwordEncoder) {
        if (!securityEnabled) {
            return new InMemoryUserDetailsManager();
        }
        if (adminPassword == null || adminPassword.isBlank()) {
            throw new IllegalStateException(
                    "VAULTCORE_ADMIN_PASSWORD must be set when vaultcore.security.enabled=true");
        }
        UserDetails admin = User.builder()
                .username(adminUsername)
                .password(passwordEncoder.encode(adminPassword))
                .roles("ADMIN", "CLIENT")
                .build();
        return new InMemoryUserDetailsManager(admin);

        public RequestCache securityRequestCache() {
                HttpSessionRequestCache cache = new HttpSessionRequestCache();
                RequestMatcher ignored = new OrRequestMatcher(
                                request -> request.getRequestURI() != null
                                                && request.getRequestURI().startsWith("/api/"),
                                request -> request.getRequestURI() != null
                                                && request.getRequestURI().startsWith("/actuator/"),
                                request -> "/favicon.svg".equals(request.getRequestURI()),
                                request -> request.getRequestURI() != null
                                                && request.getRequestURI().startsWith("/css/"),
                                request -> request.getRequestURI() != null
                                                && request.getRequestURI().startsWith("/js/"),
                                request -> request.getRequestURI() != null
                                                && request.getRequestURI().startsWith("/img/"));
                cache.setRequestMatcher(new NegatedRequestMatcher(ignored));
                return cache;
        }

    @Bean
    public SecurityFilterChain securityFilterChain(
            HttpSecurity http,
            @Value("${vaultcore.security.enabled:false}") boolean securityEnabled,
            @Value("${vaultcore.security.client-api-key:}") String clientApiKey,
            PasswordEncoder passwordEncoder,
            AuthRateAndLockoutService rateService,
            RequestCache securityRequestCache,
            ObjectMapper objectMapper) throws Exception {

        if (!securityEnabled) {
            return http
                    .csrf(csrf -> csrf.disable())
                    .authorizeHttpRequests(auth -> auth.anyRequest().permitAll())
                    .build();
        }
        IpLoginThrottleFilter throttleFilter = new IpLoginThrottleFilter(rateService, objectMapper);
        OncePerRequestFilter invalidSessionFilter = new OncePerRequestFilter() {
            @Override
            protected void doFilterInternal(
                    HttpServletRequest request,
                    HttpServletResponse response,
                    FilterChain filterChain) throws ServletException, IOException {
                if (request.getRequestedSessionId() != null && !request.isRequestedSessionIdValid()) {
                    Cookie clear = new Cookie("JSESSIONID", "");
                    clear.setPath("/");
                    clear.setMaxAge(0);
                    clear.setHttpOnly(true);
                    response.addCookie(clear);
                    String uri = request.getRequestURI();
                    boolean isPublicAuthPage = "/login".equals(uri) || "/register".equals(uri);
                    if (!isPublicAuthPage) {
                        if (isApiOrJsonRequest(request)) {
                            writeErrorJson(response, objectMapper, HttpStatus.UNAUTHORIZED,
                                    "Unauthorized", "Authentication required");
                            return;
                        } else if (uri != null && !uri.startsWith("/css/") && !uri.startsWith("/js/") && !uri.startsWith("/img/")) {
                            response.sendRedirect("/login?expired");
                            return;
                        }
                    }
                }
                filterChain.doFilter(request, response);
            }
        };
        SafeRedirectAuthenticationSuccessHandler successHandler =
                new SafeRedirectAuthenticationSuccessHandler(securityRequestCache);

        if (clientApiKey == null || clientApiKey.isBlank()) {
            throw new IllegalStateException(
                    "VAULTCORE_CLIENT_API_KEY must be set when vaultcore.security.enabled=true");
        }
        String clientApiKeyHash = passwordEncoder.encode(clientApiKey);
        ApiKeyAuthFilter apiKeyAuthFilter = new ApiKeyAuthFilter(clientApiKeyHash, passwordEncoder);

        return http
                .addFilterBefore(apiKeyAuthFilter, UsernamePasswordAuthenticationFilter.class)
                .addFilterBefore(invalidSessionFilter, UsernamePasswordAuthenticationFilter.class)
                .addFilterBefore(throttleFilter, UsernamePasswordAuthenticationFilter.class)
                .requestCache(cache -> cache.requestCache(securityRequestCache))
                .csrf(csrf -> csrf.ignoringRequestMatchers(request -> {
                    String uri = request.getRequestURI();
                    String apiKey = request.getHeader(ApiKeyAuthFilter.API_KEY_HEADER);
                    return uri != null && uri.startsWith("/api/") && apiKey != null && !apiKey.isBlank();
                    String authHeader = request.getHeader("Authorization");
                    boolean isBasic = authHeader != null && authHeader.startsWith("Basic ");
                    boolean hasSession = request.getRequestedSessionId() != null;
                    return uri != null && uri.startsWith("/api/") && isBasic && !hasSession;
                }))
                .authorizeHttpRequests(auth -> auth
                        .requestMatchers("/actuator/health", "/actuator/health/**").permitAll()
                        .requestMatchers("/css/**", "/js/**", "/img/**", "/favicon.svg", "/login", "/error", "/error/**").permitAll()
                        .requestMatchers("/css/**", "/js/**", "/img/**", "/favicon.svg",
                                "/login", "/register", "/error", "/error/**").permitAll()
                        .requestMatchers("/swagger-ui.html", "/swagger-ui/**", "/v3/api-docs", "/v3/api-docs/**").permitAll()
                        .requestMatchers("/api/v1/users/lookup").hasAnyRole("USER", "ADMIN")
                        .requestMatchers("/admin", "/ui-kit", "/api/v1/admin/**", "/audit", "/api/v1/audit/**",
                                "/api/v1/transactions/*/reverse", "/actuator/metrics", "/actuator/metrics/**", "/actuator/info")
                                "/api/v1/users", "/api/v1/transactions/*/reverse",
                                "/actuator/metrics", "/actuator/metrics/**", "/actuator/info")
                                .hasRole("ADMIN")
                        .requestMatchers("/api/**").hasAnyRole("CLIENT", "ADMIN")
                        .anyRequest().hasAnyRole("CLIENT", "ADMIN")
                        .requestMatchers("/api/**").hasAnyRole("USER", "ADMIN")
                        .anyRequest().hasAnyRole("USER", "ADMIN")
                )
                .formLogin(form -> form
                        .loginPage("/login")
                        .defaultSuccessUrl("/", false)
                        .passwordParameter("password")
                        .successHandler(successHandler)
                        .failureUrl("/login?error")
                        .permitAll()
                )
                .logout(logout -> logout
                        .logoutUrl("/logout")
                        .invalidateHttpSession(true)
                        .deleteCookies("JSESSIONID")
                        .clearAuthentication(true)
                        .logoutSuccessUrl("/login?logout")
                        .permitAll()
                )
                .sessionManagement(session -> session
                        .sessionCreationPolicy(SessionCreationPolicy.IF_REQUIRED)
                        .sessionFixation(sf -> sf.changeSessionId())
                )
                .httpBasic(basic -> basic.authenticationEntryPoint((request, response, authException) -> {
                    if (isApiOrJsonRequest(request)) {
                        writeErrorJson(response, objectMapper, HttpStatus.UNAUTHORIZED,
                                "Unauthorized", "Authentication required");
                    } else {
                        new LoginUrlAuthenticationEntryPoint("/login").commence(request, response, authException);
                    }
                }))
                .headers(headers -> headers
                        .contentTypeOptions(ct -> {})
                        .frameOptions(HeadersConfigurer.FrameOptionsConfig::deny)
                        .referrerPolicy(rp -> rp.policy(ReferrerPolicy.SAME_ORIGIN))
                        .cacheControl(cc -> {})
                        .contentSecurityPolicy(csp -> csp.policyDirectives(
                                "default-src 'self'; script-src 'self'; style-src 'self' 'unsafe-inline'; "
                                        + "img-src 'self' data:; font-src 'self'; connect-src 'self'; "
                                        + "frame-ancestors 'none'; base-uri 'self'; form-action 'self'"))
                )
                .exceptionHandling(ex -> ex
                        .defaultAuthenticationEntryPointFor(
                                (request, response, authException) ->
                                        writeErrorJson(response, objectMapper, HttpStatus.UNAUTHORIZED,
                                                "Unauthorized", "Authentication required"),
                                request -> isApiOrJsonRequest(request)
                                SecurityConfig::isApiOrJsonRequest
                        )
                        .defaultAuthenticationEntryPointFor(
                                new LoginUrlAuthenticationEntryPoint("/login"),
                                request -> !isApiOrJsonRequest(request)
                        )
                        .accessDeniedHandler((request, response, accessDeniedException) -> {
                            if (isApiOrJsonRequest(request)) {
                                writeErrorJson(response, objectMapper, HttpStatus.FORBIDDEN,
                                        "Forbidden", "Insufficient permissions for this resource");
                            } else {
                                response.sendError(HttpStatus.FORBIDDEN.value(), "Access Denied");
                                response.setStatus(HttpStatus.FORBIDDEN.value());
                                request.getRequestDispatcher("/error/403").forward(request, response);
                            }
                        })
                )
                .build();
    }

        private static boolean isApiOrJsonRequest(HttpServletRequest request) {
                String uri = request.getRequestURI();
                String accept = request.getHeader("Accept");
                return (uri != null && (uri.startsWith("/api/") || uri.startsWith("/actuator/")))
                                || (accept != null && accept.contains(MediaType.APPLICATION_JSON_VALUE)
                                                && !accept.contains(MediaType.TEXT_HTML_VALUE));
        }

        private static void writeErrorJson(
                        HttpServletResponse response,
                        ObjectMapper objectMapper,
                        HttpStatus status,
                        String error,
                        String message) throws IOException {
                response.setStatus(status.value());
                response.setContentType(MediaType.APPLICATION_JSON_VALUE);
                ErrorResponseDto dto = new ErrorResponseDto(error, message);
                response.getWriter().write(objectMapper.writeValueAsString(dto));
        }
}
