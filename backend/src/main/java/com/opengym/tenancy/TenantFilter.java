package com.opengym.tenancy;

import java.io.IOException;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import com.opengym.security.JwtService;

import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Resuelve el tenant desde la ruta y lo valida contra los claims del access token.
 * Corre despues de la cadena de Spring Security, asi que solo ve requests autenticados.
 */
@Component
@Order(Ordered.LOWEST_PRECEDENCE)
public class TenantFilter extends OncePerRequestFilter {

    private static final Pattern GYM_PATH = Pattern.compile("^/api/v1/gyms/(\\d+)(/.*)?$");
    private static final Pattern OWNER_PATH = Pattern.compile("^/api/v1/owners/(\\d+)(/.*)?$");

    private final JwtService jwtService;
    private final JdbcTemplate jdbc;

    public TenantFilter(JwtService jwtService, JdbcTemplate jdbc) {
        this.jwtService = jwtService;
        this.jdbc = jdbc;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {

        String path = request.getRequestURI().substring(request.getContextPath().length());
        Matcher gymMatcher = GYM_PATH.matcher(path);
        Matcher ownerMatcher = OWNER_PATH.matcher(path);
        if (!gymMatcher.matches() && !ownerMatcher.matches()) {
            chain.doFilter(request, response);
            return;
        }

        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (!(authentication instanceof JwtAuthenticationToken jwtAuthentication)) {
            chain.doFilter(request, response);
            return;
        }

        Jwt jwt = jwtAuthentication.getToken();
        Long userId = jwtService.userId(jwt);
        try {
            if (gymMatcher.matches()) {
                long gymId = Long.parseLong(gymMatcher.group(1));
                Long ownerId = ownerIdOfGym(gymId);
                boolean owner = ownerId != null && isOwnerUser(userId, ownerId);
                String role = owner ? "OWNER" : roleForGym(userId, gymId);
                if (role == null) {
                    forbidden(response);
                    return;
                }
                TenantContext.set(new TenantContext.Tenant(userId, owner ? ownerId : null, gymId, role));
            } else {
                long ownerId = Long.parseLong(ownerMatcher.group(1));
                if (!isOwnerUser(userId, ownerId)) {
                    forbidden(response);
                    return;
                }
                TenantContext.set(new TenantContext.Tenant(userId, ownerId, null, "OWNER"));
            }
            chain.doFilter(request, response);
        } finally {
            TenantContext.clear();
        }
    }

    /** Rol efectivo revalidado contra gym_users en cada request (plan 6.2). */
    private String roleForGym(Long userId, long gymId) {
        if (userId == null) {
            return null;
        }
        List<String> roles = jdbc.queryForList(
                "select role from gym_users where gym_id = ? and user_id = ? and active = 1 order by id limit 1",
                String.class, gymId, userId);
        return roles.isEmpty() ? null : roles.get(0);
    }

    private boolean isOwnerUser(Long userId, long ownerId) {
        if (userId == null) {
            return false;
        }
        Integer count = jdbc.queryForObject(
                "select count(*) from owner_users where owner_id = ? and user_id = ?",
                Integer.class, ownerId, userId);
        return count != null && count > 0;
    }

    private Long ownerIdOfGym(long gymId) {
        List<Long> rows = jdbc.queryForList("select owner_id from gyms where id = ?", Long.class, gymId);
        return rows.isEmpty() ? null : rows.get(0);
    }

    private void forbidden(HttpServletResponse response) throws IOException {
        response.setStatus(HttpServletResponse.SC_FORBIDDEN);
        response.setContentType("application/json");
        response.getWriter().write("{\"error\":\"forbidden\",\"message\":\"Sin acceso a este tenant\"}");
    }
}
