package com.investary.common.config;

import java.io.IOException;

import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

/**
 * Adds baseline security response headers to every {@code /api/**} response. Defence in depth: the backend binds to
 * loopback and has no authentication, so these headers matter mainly if someone sets {@code INVESTARY_SERVER_ADDRESS}
 * to a non-loopback address.
 * <p>
 * API responses are JSON or file downloads and are never meant to be framed, so framing is denied. The one exception is
 * the sanitized email HTML preview ({@code /emails/{id}/html}), which the app shows in a sandboxed iframe and which sets
 * its own {@code Content-Security-Policy} with {@code frame-ancestors 'self'}; this filter must not deny framing for it.
 * Headers already set by a handler are left untouched.
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 20)
public class SecurityHeadersFilter extends OncePerRequestFilter {

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        String path = request.getRequestURI().substring(request.getContextPath().length());
        return !path.startsWith("/api/");
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        setIfAbsent(response, "X-Content-Type-Options", "nosniff");
        setIfAbsent(response, "Referrer-Policy", "no-referrer");
        // The HTML preview frames itself with frame-ancestors 'self'; denying frames would break its sandboxed iframe.
        if (!isHtmlPreview(request)) {
            setIfAbsent(response, "X-Frame-Options", "DENY");
            setIfAbsent(response, "Content-Security-Policy", "frame-ancestors 'none'");
        }
        chain.doFilter(request, response);
    }

    private static boolean isHtmlPreview(HttpServletRequest request) {
        String path = request.getRequestURI().substring(request.getContextPath().length());
        return path.startsWith("/api/v1/emails/") && path.endsWith("/html");
    }

    private static void setIfAbsent(HttpServletResponse response, String name, String value) {
        if (!response.containsHeader(name)) {
            response.setHeader(name, value);
        }
    }
}
