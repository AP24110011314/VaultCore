package com.vaultcore.wallet.security;

import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import org.springframework.security.core.Authentication;
import org.springframework.security.web.authentication.SavedRequestAwareAuthenticationSuccessHandler;
import org.springframework.security.web.savedrequest.HttpSessionRequestCache;
import org.springframework.security.web.savedrequest.RequestCache;
import org.springframework.security.web.savedrequest.SavedRequest;

public class SafeRedirectAuthenticationSuccessHandler extends SavedRequestAwareAuthenticationSuccessHandler {

    private final RequestCache requestCache;

    public SafeRedirectAuthenticationSuccessHandler(RequestCache requestCache) {
        this.requestCache = requestCache != null ? requestCache : new HttpSessionRequestCache();
        setRequestCache(this.requestCache);
        setDefaultTargetUrl("/");
        setAlwaysUseDefaultTargetUrl(false);
    }

    @Override
    public void onAuthenticationSuccess(
            HttpServletRequest request,
            HttpServletResponse response,
            Authentication authentication) throws ServletException, IOException {

        String nextParam = request.getParameter("next");
        if (isSafeRelativeUrl(nextParam)) {
            requestCache.removeRequest(request, response);
            getRedirectStrategy().sendRedirect(request, response, nextParam);
            return;
        }

        SavedRequest saved = requestCache.getRequest(request, response);
        if (saved != null) {
            String target = saved.getRedirectUrl();
            String relative = extractSameOriginPath(request, target);
            if (!isSafeRelativeUrl(relative)) {
                requestCache.removeRequest(request, response);
                getRedirectStrategy().sendRedirect(request, response, "/");
                return;
            }
        }

        super.onAuthenticationSuccess(request, response, authentication);
    }

    public static boolean isSafeRelativeUrl(String url) {
        if (url == null || url.isBlank()) {
            return false;
        }
        String trimmed = url.trim();
        if (!trimmed.startsWith("/")) {
            return false;
        }
        if (trimmed.startsWith("//") || trimmed.startsWith("/\\")) {
            return false;
        }
        if (trimmed.contains("\r") || trimmed.contains("\n") || trimmed.contains("\\")) {
            return false;
        }
        String lower = trimmed.toLowerCase();
        return !lower.contains("http:") && !lower.contains("https:") && !lower.contains("javascript:");
    }

    private static String extractSameOriginPath(HttpServletRequest request, String fullUrl) {
        if (fullUrl == null) {
            return null;
        }
        if (fullUrl.startsWith("/")) {
            return fullUrl;
        }
        try {
            var uri = java.net.URI.create(fullUrl);
            if (uri.getHost() != null && uri.getHost().equalsIgnoreCase(request.getServerName())) {
                String path = uri.getRawPath();
                if (path == null || path.isEmpty()) {
                    path = "/";
                }
                return uri.getRawQuery() != null ? path + "?" + uri.getRawQuery() : path;
            }
        } catch (IllegalArgumentException ignored) {
            return null;
        }
        return null;
    }
}
