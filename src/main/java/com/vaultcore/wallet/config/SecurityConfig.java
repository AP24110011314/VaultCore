package com.vaultcore.wallet.config;

import com.vaultcore.wallet.dto.response.ErrorResponseDto;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.provisioning.InMemoryUserDetailsManager;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.LoginUrlAuthenticationEntryPoint;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import tools.jackson.databind.ObjectMapper;

@Configuration
public class SecurityConfig {

    @Bean
    public PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder();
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
    }

    @Bean
    public SecurityFilterChain securityFilterChain(
            HttpSecurity http,
            @Value("${vaultcore.security.enabled:false}") boolean securityEnabled,
            @Value("${vaultcore.security.client-api-key:}") String clientApiKey,
            PasswordEncoder passwordEncoder,
            ObjectMapper objectMapper) throws Exception {

        if (!securityEnabled) {
            return http
                    .csrf(csrf -> csrf.disable())
                    .authorizeHttpRequests(auth -> auth.anyRequest().permitAll())
                    .build();
        }

        if (clientApiKey == null || clientApiKey.isBlank()) {
            throw new IllegalStateException(
                    "VAULTCORE_CLIENT_API_KEY must be set when vaultcore.security.enabled=true");
        }
        String clientApiKeyHash = passwordEncoder.encode(clientApiKey);
        ApiKeyAuthFilter apiKeyAuthFilter = new ApiKeyAuthFilter(clientApiKeyHash, passwordEncoder);

        return http
                .addFilterBefore(apiKeyAuthFilter, UsernamePasswordAuthenticationFilter.class)
                .csrf(csrf -> csrf.ignoringRequestMatchers(request -> {
                    String uri = request.getRequestURI();
                    String apiKey = request.getHeader(ApiKeyAuthFilter.API_KEY_HEADER);
                    return uri != null && uri.startsWith("/api/") && apiKey != null && !apiKey.isBlank();
                }))
                .authorizeHttpRequests(auth -> auth
                        .requestMatchers("/actuator/health", "/actuator/health/**").permitAll()
                        .requestMatchers("/css/**", "/js/**", "/img/**", "/favicon.svg", "/login", "/error", "/error/**").permitAll()
                        .requestMatchers("/swagger-ui.html", "/swagger-ui/**", "/v3/api-docs", "/v3/api-docs/**").permitAll()
                        .requestMatchers("/admin", "/ui-kit", "/api/v1/admin/**", "/audit", "/api/v1/audit/**",
                                "/api/v1/transactions/*/reverse", "/actuator/metrics", "/actuator/metrics/**", "/actuator/info")
                                .hasRole("ADMIN")
                        .requestMatchers("/api/**").hasAnyRole("CLIENT", "ADMIN")
                        .anyRequest().hasAnyRole("CLIENT", "ADMIN")
                )
                .formLogin(form -> form
                        .loginPage("/login")
                        .defaultSuccessUrl("/", false)
                        .permitAll()
                )
                .logout(logout -> logout
                        .logoutUrl("/logout")
                        .logoutSuccessUrl("/login?logout")
                        .permitAll()
                )
                .httpBasic(basic -> basic.authenticationEntryPoint((request, response, authException) -> {
                    if (isApiOrJsonRequest(request)) {
                        writeErrorJson(response, objectMapper, HttpStatus.UNAUTHORIZED,
                                "Unauthorized", "Authentication required");
                    } else {
                        new LoginUrlAuthenticationEntryPoint("/login").commence(request, response, authException);
                    }
                }))
                .exceptionHandling(ex -> ex
                        .defaultAuthenticationEntryPointFor(
                                (request, response, authException) ->
                                        writeErrorJson(response, objectMapper, HttpStatus.UNAUTHORIZED,
                                                "Unauthorized", "Authentication required"),
                                request -> isApiOrJsonRequest(request)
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
