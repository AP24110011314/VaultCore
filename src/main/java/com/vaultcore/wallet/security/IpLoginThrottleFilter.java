package com.vaultcore.wallet.security;

import com.vaultcore.wallet.dto.response.ErrorResponseDto;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.web.filter.OncePerRequestFilter;
import tools.jackson.databind.ObjectMapper;

public class IpLoginThrottleFilter extends OncePerRequestFilter {

    private final AuthRateAndLockoutService rateService;
    private final ObjectMapper objectMapper;

    public IpLoginThrottleFilter(AuthRateAndLockoutService rateService, ObjectMapper objectMapper) {
        this.rateService = rateService;
        this.objectMapper = objectMapper;
    }

    @Override
    protected void doFilterInternal(
            HttpServletRequest request,
            HttpServletResponse response,
            FilterChain filterChain) throws ServletException, IOException {

        String uri = request.getRequestURI();
        boolean isLoginPost = "/login".equals(uri) && HttpMethod.POST.matches(request.getMethod());
        boolean isBasicApi = uri != null && uri.startsWith("/api/")
                && request.getHeader("Authorization") != null
                && request.getHeader("Authorization").startsWith("Basic ");

        if ((isLoginPost || isBasicApi) && rateService.isIpThrottled(request.getRemoteAddr())) {
            response.setStatus(HttpStatus.TOO_MANY_REQUESTS.value());
            if (isBasicApi) {
                response.setContentType(MediaType.APPLICATION_JSON_VALUE);
                response.getWriter().write(objectMapper.writeValueAsString(
                        new ErrorResponseDto("Too Many Requests", "Too many authentication attempts. Please try again later.")));
            } else {
                response.setContentType(MediaType.TEXT_HTML_VALUE);
                response.getWriter().write("<!DOCTYPE html><html lang=\"en\"><head><meta charset=\"UTF-8\"><title>Too Many Attempts</title></head>"
                        + "<body><p>Email or password is incorrect, or the account is temporarily locked.</p>"
                        + "<p><a href=\"/login\">Back to sign in</a></p></body></html>");
            }
            return;
        }

        filterChain.doFilter(request, response);
    }
}
