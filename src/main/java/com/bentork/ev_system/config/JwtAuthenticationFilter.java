package com.bentork.ev_system.config;

//import com.bentork.ev_system.config.JwtUtil;
import com.bentork.ev_system.service.CustomUserDetailsService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.web.authentication.WebAuthenticationDetailsSource;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.List;

@Component
@RequiredArgsConstructor
public class JwtAuthenticationFilter extends OncePerRequestFilter {

    private final JwtUtil jwtUtil;
    private static final Logger log = LoggerFactory.getLogger(JwtAuthenticationFilter.class);

    private final CustomUserDetailsService userDetailsService;

    @Override
    protected void doFilterInternal(
            HttpServletRequest request,
            HttpServletResponse response,
            FilterChain filterChain) throws ServletException, IOException {

        String authHeader = request.getHeader("Authorization");

        String token = null;
        String username = null;

        // Extract JWT token from header
        if (authHeader != null && authHeader.startsWith("Bearer ")) {
            token = authHeader.substring(7);

            try {
                username = jwtUtil.extractUsername(token);
            } catch (Exception e) {
                // Token invalid or expired — optional: log or handle
                log.error("invalid token", e.getMessage());
            }
        }

        // Validate token and load user
        if (username != null && SecurityContextHolder.getContext().getAuthentication() == null) {
            try {
                UserDetails userDetails = loadUserDetailsForToken(token, username);
                if (jwtUtil.validateToken(token, userDetails)) {
                    UsernamePasswordAuthenticationToken authToken = new UsernamePasswordAuthenticationToken(
                            userDetails, null, userDetails.getAuthorities());
                    authToken.setDetails(new WebAuthenticationDetailsSource().buildDetails(request));

                    // Set user in SecurityContext
                    SecurityContextHolder.getContext().setAuthentication(authToken);
                }
            } catch (AuthenticationException ex) {
                log.warn("Authentication failed during JWT validation: {}", ex.getMessage());
                SecurityContextHolder.clearContext();
            }
        }

        filterChain.doFilter(request, response);
    }

    private UserDetails loadUserDetailsForToken(String token, String username) {
        try {
            Object rawAuthorities = jwtUtil.extractClaim(token, claims -> claims.get("authorities"));
            if (rawAuthorities instanceof List<?> authorities && !authorities.isEmpty()) {
                boolean isStandardUser = authorities.stream()
                        .anyMatch(a -> "ROLE_USER".equals(String.valueOf(a)));
                if (!isStandardUser) {
                    return userDetailsService.loadAdminByUsername(username);
                }
            }
        } catch (AuthenticationException ex) {
            throw ex;
        } catch (Exception ex) {
            log.debug("Falling back to default user lookup for token: {}", ex.getMessage());
        }
        return userDetailsService.loadUserByUsername(username);
    }
}
