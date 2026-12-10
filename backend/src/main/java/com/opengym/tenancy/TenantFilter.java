package com.opengym.tenancy;

import java.io.IOException;
import java.util.List;
import java.util.Map;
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
                String role = roleForGym(jwt, gymId);
                if (role == null && ownsGym(jwt, gymId)) {
                    role = "OWNER";
                }
                if (role == null) {
                    forbidden(response);
                    return;
                }
                TenantContext.set(new TenantContext.Tenant(userId, ownerOfGym(jwt, gymId), gymId, role));
            } else {
                long ownerId = Long.parseLong(ownerMatcher.group(1));
                if (!ownsOwner(jwt, ownerId)) {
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

    private String roleForGym(Jwt jwt, long gymId) {
        for (Map<String, Object> entry : jwtService.gyms(jwt)) {
            Object id = entry.get("gymId");
            if (id instanceof Number number && number.longValue() == gymId) {
                Object role = entry.get("role");
                return role == null ? null : role.toString();
            }
        }
        return null;
    }

    private boolean ownsOwner(Jwt jwt, long ownerId) {
        List<Long> owners = jwt.getClaim("owners");
        if (owners == null) {
            return false;
        }
        for (Long owner : owners) {
            if (owner != null && owner == ownerId) {
                return true;
            }
        }
        return false;
    }

    private Long ownerIdOfGym(long gymId) {
        List<Long> rows = jdbc.queryForList("select owner_id from gyms where id = ?", Long.class, gymId);
        return rows.isEmpty() ? null : rows.get(0);
    }

    private boolean ownsGym(Jwt jwt, long gymId) {
        Long ownerId = ownerIdOfGym(gymId);
        return ownerId != null && ownsOwner(jwt, ownerId);
    }

    private Long ownerOfGym(Jwt jwt, long gymId) {
        Long ownerId = ownerIdOfGym(gymId);
        return ownerId != null && ownsOwner(jwt, ownerId) ? ownerId : null;
    }

    private void forbidden(HttpServletResponse response) throws IOException {
        response.setStatus(HttpServletResponse.SC_FORBIDDEN);
        response.setContentType("application/json");
        response.getWriter().write("{\"error\":\"forbidden\",\"message\":\"Sin acceso a este tenant\"}");
    }
}
