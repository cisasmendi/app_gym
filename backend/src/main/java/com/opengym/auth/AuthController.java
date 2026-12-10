package com.opengym.auth;

import java.time.Duration;
import java.util.List;
import java.util.Map;

import com.opengym.domain.User;
import com.opengym.repository.UserRepository;
import com.opengym.security.JwtService;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseCookie;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.CookieValue;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

/**
 * Auth para dos clientes:
 * - Backoffice (BFF): el refresh token viaja en cookie HttpOnly SameSite=Strict, nunca en el body.
 * - Móvil: header "X-Client: mobile"; el refresh token se devuelve en el body y se envía como Bearer.
 * CSRF queda deshabilitado a nivel global; la cookie de refresh se protege con SameSite=Strict,
 * Path=/api/v1/auth y HttpOnly. Si en el futuro el backoffice usa cookies para TODO, hay que
 * reactivar CSRF con patrón double-submit.
 */
@RestController
@RequestMapping("/api/v1/auth")
public class AuthController {

    private static final String REFRESH_COOKIE = "og_refresh";
    private static final String MOBILE_HEADER = "X-Client";

    public record LoginRequest(String email, String password, String device) {
    }

    public record RefreshRequest(String refreshToken) {
    }

    public record AuthResponse(
            long userId,
            String email,
            String firstName,
            String lastName,
            String accessToken,
            String refreshToken) {
    }

    public record MeResponse(long userId, String email, String firstName, String lastName,
            List<Long> owners, List<Map<String, Object>> gyms) {
    }

    private final AuthService authService;
    private final UserRepository userRepository;
    private final JwtService jwtService;
    private final Duration refreshTtl;

    public AuthController(
            AuthService authService,
            UserRepository userRepository,
            JwtService jwtService,
            @Value("${app.jwt.refresh-ttl}") Duration refreshTtl) {
        this.authService = authService;
        this.userRepository = userRepository;
        this.jwtService = jwtService;
        this.refreshTtl = refreshTtl;
    }

    @PostMapping("/login")
    public ResponseEntity<AuthResponse> login(@RequestBody LoginRequest request, HttpServletRequest httpRequest,
            HttpServletResponse response) {
        if (isBlank(request.email()) || isBlank(request.password())) {
            throw new AuthService.AuthException("invalid_request", HttpStatus.BAD_REQUEST,
                    "Email y contraseña son obligatorios");
        }
        AuthService.Session session = authService.login(request.email().trim(), request.password(),
                request.device());
        return buildResponse(session, isMobile(httpRequest), httpRequest.isSecure(), response);
    }

    @PostMapping("/refresh")
    public ResponseEntity<AuthResponse> refresh(
            @RequestBody(required = false) RefreshRequest body,
            @CookieValue(name = REFRESH_COOKIE, required = false) String cookieToken,
            HttpServletRequest httpRequest,
            HttpServletResponse response) {

        String token = body != null && !isBlank(body.refreshToken()) ? body.refreshToken() : cookieToken;
        if (isBlank(token)) {
            throw new AuthService.AuthException("missing_refresh", HttpStatus.UNAUTHORIZED,
                    "Falta el refresh token");
        }
        AuthService.Session session = authService.refresh(token, null);
        return buildResponse(session, body != null && !isBlank(body.refreshToken()), httpRequest.isSecure(),
                response);
    }

    @PostMapping("/logout")
    public ResponseEntity<Void> logout(
            @RequestHeader(name = "X-Refresh-Token", required = false) String headerToken,
            @CookieValue(name = REFRESH_COOKIE, required = false) String cookieToken,
            HttpServletRequest httpRequest,
            HttpServletResponse response) {

        authService.logout(headerToken != null && !isBlank(headerToken) ? headerToken : cookieToken);
        response.addHeader(HttpHeaders.SET_COOKIE, clearCookie(httpRequest.isSecure()).toString());
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/me")
    public ResponseEntity<MeResponse> me(@AuthenticationPrincipal Jwt jwt) {
        if (jwt == null) {
            throw new AuthService.AuthException("unauthenticated", HttpStatus.UNAUTHORIZED,
                    "Se requiere un access token válido");
        }
        Long userId = jwtService.userId(jwt);
        User user = userRepository.findById(userId)
                .orElseThrow(() -> new AuthService.AuthException("invalid_token", HttpStatus.UNAUTHORIZED,
                        "El usuario del token ya no existe"));

        return ResponseEntity.ok(new MeResponse(user.getId(), user.getEmail(), user.getFirstName(),
                user.getLastName(), ownerIds(jwt), jwtService.gyms(jwt)));
    }

    private static List<Long> ownerIds(Jwt jwt) {
        Object claim = jwt.getClaim("owners");
        if (!(claim instanceof List<?> values)) {
            return List.of();
        }
        return values.stream()
                .filter(Number.class::isInstance)
                .map(value -> ((Number) value).longValue())
                .toList();
    }

    @ExceptionHandler(AuthService.AuthException.class)
    public ResponseEntity<Map<String, String>> handleAuthError(AuthService.AuthException error) {
        return ResponseEntity.status(error.getStatus())
                .body(Map.of("error", error.getCode(), "message", error.getMessage()));
    }

    private ResponseEntity<AuthResponse> buildResponse(AuthService.Session session, boolean mobile,
            boolean secure, HttpServletResponse response) {

        response.addHeader(HttpHeaders.SET_COOKIE, refreshCookie(session.refreshToken(), secure).toString());
        AuthResponse body = new AuthResponse(session.userId(), session.email(), session.firstName(),
                session.lastName(), session.accessToken(), mobile ? session.refreshToken() : null);
        return ResponseEntity.ok(body);
    }

    private ResponseCookie refreshCookie(String token, boolean secure) {
        return ResponseCookie.from(REFRESH_COOKIE, token)
                .httpOnly(true)
                .secure(secure)
                .sameSite("Strict")
                .path("/api/v1/auth")
                .maxAge(refreshTtl)
                .build();
    }

    private ResponseCookie clearCookie(boolean secure) {
        return ResponseCookie.from(REFRESH_COOKIE, "")
                .httpOnly(true)
                .secure(secure)
                .sameSite("Strict")
                .path("/api/v1/auth")
                .maxAge(Duration.ZERO)
                .build();
    }

    private static boolean isMobile(HttpServletRequest request) {
        return "mobile".equalsIgnoreCase(request.getHeader(MOBILE_HEADER));
    }

    private static boolean isBlank(String value) {
        return value == null || value.isBlank();
    }
}
