package com.meterflow.shared.security;

import com.meterflow.shared.api.AuthenticatedActor;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.http.HttpHeaders;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.authentication.WebAuthenticationDetailsSource;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.List;

/**
 * Extracts and validates stateless Bearer JWT tokens via {@link AccessTokenAuthenticator}.
 */
@Component
public class JwtAuthenticationFilter extends OncePerRequestFilter {

    private static final String BEARER_PREFIX = "Bearer ";

    private final ObjectProvider<AccessTokenAuthenticator> authenticatorProvider;

    public JwtAuthenticationFilter(ObjectProvider<AccessTokenAuthenticator> authenticatorProvider) {
        this.authenticatorProvider = authenticatorProvider;
    }

    @Override
    protected void doFilterInternal(
            HttpServletRequest request,
            HttpServletResponse response,
            FilterChain filterChain
    ) throws ServletException, IOException {
        String header = request.getHeader(HttpHeaders.AUTHORIZATION);
        if (header != null && header.startsWith(BEARER_PREFIX)
                && SecurityContextHolder.getContext().getAuthentication() == null) {
            String token = header.substring(BEARER_PREFIX.length()).trim();
            AccessTokenAuthenticator authenticator = authenticatorProvider.getIfAvailable();
            if (authenticator != null && !token.isEmpty()) {
                authenticator.authenticateBearerToken(token).ifPresent(actor -> setAuthentication(actor, request));
            }
        }
        filterChain.doFilter(request, response);
    }

    private void setAuthentication(AuthenticatedActor actor, HttpServletRequest request) {
        var authority = new SimpleGrantedAuthority("ROLE_" + actor.platformRole().name());
        var authentication = new UsernamePasswordAuthenticationToken(actor, null, List.of(authority));
        authentication.setDetails(new WebAuthenticationDetailsSource().buildDetails(request));
        SecurityContextHolder.getContext().setAuthentication(authentication);
    }
}
