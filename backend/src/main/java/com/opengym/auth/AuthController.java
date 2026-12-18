package com.opengym.auth;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import com.opengym.domain.User;
import com.opengym.repository.UserRepository;
import com.opengym.security.JwtService;
import com.opengym.util.Dates;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseCookie;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.jdbc.support.KeyHolder;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.transaction.annotation.Transactional;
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

    public record RegisterRequest(Long gymId, String email, String password, String firstName,
            String lastName, String dni, String phone, String birthDate, Boolean consentAccepted) {
    }

    public record ForgotPasswordRequest(String email) {
    }

    public record ResetPasswordRequest(String token, String password) {
    }

    private static final Logger log = LoggerFactory.getLogger(AuthController.class);
    private static final SecureRandom RANDOM = new SecureRandom();

    private final AuthService authService;
    private final UserRepository userRepository;
    private final JwtService jwtService;
    private final Duration refreshTtl;
    private final JdbcTemplate jdbc;
    private final PasswordEncoder passwordEncoder;
    private final boolean exposeResetToken;

    public AuthController(
            AuthService authService,
            UserRepository userRepository,
            JwtService jwtService,
            @Value("${app.jwt.refresh-ttl}") Duration refreshTtl,
            JdbcTemplate jdbc,
            PasswordEncoder passwordEncoder,
            @Value("${app.auth.expose-reset-token:false}") boolean exposeResetToken) {
        this.authService = authService;
        this.userRepository = userRepository;
        this.jwtService = jwtService;
        this.refreshTtl = refreshTtl;
        this.jdbc = jdbc;
        this.passwordEncoder = passwordEncoder;
        this.exposeResetToken = exposeResetToken;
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

    /**
     * HU-01: sedes activas para el selector del registro publico (sin datos sensibles).
     */
    @GetMapping("/gyms")
    public Map<String, Object> publicGyms() {
        List<Map<String, Object>> items = jdbc.query("""
                select id, name, slug from gyms where active = 1 order by name""",
                (rs, i) -> {
                    Map<String, Object> row = new LinkedHashMap<>();
                    row.put("id", rs.getLong("id"));
                    row.put("name", rs.getString("name"));
                    row.put("slug", rs.getString("slug"));
                    return row;
                });
        return Map.of("items", items);
    }

    /**
     * HU-01: registro publico de socio. Crea la identidad global y el vinculo a la sede con
     * rol SOCIO en estado pending_photos. Email y DNI son unicos.
     */
    @PostMapping("/register")
    @Transactional
    public ResponseEntity<Map<String, Object>> register(@RequestBody RegisterRequest request) {
        if (request == null || request.gymId() == null) {
            throw new AuthService.AuthException("invalid_request", HttpStatus.BAD_REQUEST,
                    "La sede es obligatoria");
        }
        String email = request.email() == null ? "" : request.email().trim().toLowerCase();
        String firstName = request.firstName() == null ? "" : request.firstName().trim();
        String lastName = request.lastName() == null ? "" : request.lastName().trim();
        String dni = request.dni() == null ? "" : request.dni().trim();
        String phone = request.phone() == null ? "" : request.phone().trim();
        String birthDate = request.birthDate() == null ? "" : request.birthDate().trim();
        String password = request.password() == null ? "" : request.password();
        if (email.isEmpty() || !email.contains("@") || !email.matches("^\\S+@\\S+\\.\\S+$")) {
            throw new AuthService.AuthException("invalid_request", HttpStatus.BAD_REQUEST,
                    "Email invalido");
        }
        if (password.length() < 8) {
            throw new AuthService.AuthException("invalid_request", HttpStatus.BAD_REQUEST,
                    "La contrasena debe tener al menos 8 caracteres");
        }
        if (firstName.isEmpty() || lastName.isEmpty() || dni.isEmpty()) {
            throw new AuthService.AuthException("invalid_request", HttpStatus.BAD_REQUEST,
                    "Nombre, apellido y DNI son obligatorios");
        }
        if (!Boolean.TRUE.equals(request.consentAccepted())) {
            throw new AuthService.AuthException("consent_required", HttpStatus.BAD_REQUEST,
                    "Debes aceptar el consentimiento de tratamiento de datos");
        }
        Integer gymExists = jdbc.queryForObject(
                "select count(*) from gyms where id = ? and active = 1", Integer.class, request.gymId());
        if (gymExists == null || gymExists == 0) {
            throw new AuthService.AuthException("invalid_gym", HttpStatus.NOT_FOUND, "Sede inexistente");
        }
        Integer emailTaken = jdbc.queryForObject(
                "select count(*) from users where lower(email) = ?", Integer.class, email);
        if (emailTaken != null && emailTaken > 0) {
            throw new AuthService.AuthException("email_taken", HttpStatus.CONFLICT,
                    "Ese email ya esta registrado");
        }
        Integer dniTaken = jdbc.queryForObject(
                "select count(*) from gym_users where gym_id = ? and dni = ?",
                Integer.class, request.gymId(), dni);
        if (dniTaken != null && dniTaken > 0) {
            throw new AuthService.AuthException("dni_taken", HttpStatus.CONFLICT,
                    "Ese DNI ya esta registrado en la sede");
        }

        String now = Dates.now();
        String passwordHash = passwordEncoder.encode(password);
        KeyHolder userKeys = new GeneratedKeyHolder();
        jdbc.update(connection -> {
            var ps = connection.prepareStatement("""
                    insert into users (email, password_hash, first_name, last_name, phone, birth_date,
                      status, failed_attempts, created_at)
                    values (?, ?, ?, ?, ?, ?, 'active', 0, ?)""", new String[] { "id" });
            ps.setString(1, email);
            ps.setString(2, passwordHash);
            ps.setString(3, firstName);
            ps.setString(4, lastName);
            ps.setString(5, phone.isEmpty() ? null : phone);
            ps.setString(6, birthDate.isEmpty() ? null : birthDate);
            ps.setString(7, now);
            return ps;
        }, userKeys);
        long userId = userKeys.getKey() == null ? -1 : userKeys.getKey().longValue();
        String consentVersion = jdbc.queryForObject(
                "select consent_version from gyms where id = ?", String.class, request.gymId());
        jdbc.update("""
                insert into gym_users (gym_id, user_id, role, dni, status, active,
                  consent_at, consent_version, created_at, version)
                values (?, ?, 'SOCIO', ?, 'pending_photos', 1, ?, ?, ?, 0)""",
                request.gymId(), userId, dni, now, consentVersion == null ? "v1" : consentVersion, now);
        jdbc.update("insert into audit_log (gym_id, user_id, action, entity, entity_id, at) values (?, ?, ?, ?, ?, ?)",
                request.gymId(), userId, "user.register", "user", String.valueOf(userId), now);

        Map<String, Object> body = new LinkedHashMap<>();
        body.put("userId", userId);
        body.put("email", email);
        body.put("firstName", firstName);
        body.put("lastName", lastName);
        body.put("gymId", request.gymId());
        body.put("role", "SOCIO");
        body.put("status", "pending_photos");
        return ResponseEntity.status(HttpStatus.CREATED).body(body);
    }

    /** HU-04: solicita recuperacion de contrasena (respuesta generica, no filtra existencia). */
    @PostMapping("/forgot-password")
    @Transactional
    public Map<String, Object> forgotPassword(@RequestBody ForgotPasswordRequest request) {
        String email = request == null || request.email() == null ? "" : request.email().trim().toLowerCase();
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("ok", true);
        body.put("message", "Si el email existe, vas a recibir las instrucciones para recuperar tu cuenta.");
        if (email.isEmpty()) {
            return body;
        }
        User user = userRepository.findByEmailIgnoreCase(email).orElse(null);
        if (user == null || !"active".equals(user.getStatus())) {
            return body;
        }
        String rawToken = generateToken();
        Instant now = Instant.now();
        jdbc.update("""
                insert into password_reset_tokens (user_id, token_hash, expires_at, created_at)
                values (?, ?, ?, ?)""",
                user.getId(), hash(rawToken), now.plus(Duration.ofMinutes(30)).toString(), now.toString());
        jdbc.update("insert into audit_log (user_id, action, entity, entity_id, at) values (?, ?, ?, ?, ?)",
                user.getId(), "password.forgot", "user", String.valueOf(user.getId()), now.toString());
        log.info("Password reset token generado para usuario {} (expira en 30 min)", user.getId());
        if (exposeResetToken) {
            body.put("resetToken", rawToken);
        }
        return body;
    }

    /** HU-04: define nueva contrasena con token vigente de un solo uso. */
    @PostMapping("/reset-password")
    @Transactional
    public Map<String, Object> resetPassword(@RequestBody ResetPasswordRequest request) {
        String token = request == null || request.token() == null ? "" : request.token().trim();
        String password = request == null || request.password() == null ? "" : request.password();
        if (token.isEmpty()) {
            throw new AuthService.AuthException("invalid_request", HttpStatus.BAD_REQUEST,
                    "Token de recuperacion obligatorio");
        }
        if (password.length() < 8) {
            throw new AuthService.AuthException("invalid_request", HttpStatus.BAD_REQUEST,
                    "La contrasena debe tener al menos 8 caracteres");
        }
        List<Map<String, Object>> rows = jdbc.query("""
                select id, user_id, expires_at, used_at from password_reset_tokens
                where token_hash = ?""",
                (rs, i) -> Map.of("id", rs.getLong("id"), "userId", rs.getLong("user_id"),
                        "expiresAt", rs.getString("expires_at"),
                        "usedAt", rs.getString("used_at") == null ? "" : rs.getString("used_at")),
                hash(token));
        if (rows.isEmpty()) {
            throw new AuthService.AuthException("invalid_token", HttpStatus.BAD_REQUEST,
                    "Token de recuperacion invalido");
        }
        Map<String, Object> row = rows.get(0);
        if (!String.valueOf(row.get("usedAt")).isEmpty()) {
            throw new AuthService.AuthException("token_used", HttpStatus.BAD_REQUEST,
                    "El token de recuperacion ya fue utilizado");
        }
        Instant now = Instant.now();
        if (now.isAfter(Instant.parse(String.valueOf(row.get("expiresAt"))))) {
            throw new AuthService.AuthException("token_expired", HttpStatus.BAD_REQUEST,
                    "El token de recuperacion expiro");
        }
        long userId = ((Number) row.get("userId")).longValue();
        jdbc.update("update users set password_hash = ?, failed_attempts = 0, locked_until = null where id = ?",
                passwordEncoder.encode(password), userId);
        jdbc.update("update password_reset_tokens set used_at = ? where id = ?",
                now.toString(), ((Number) row.get("id")).longValue());
        jdbc.update("update refresh_tokens set revoked_at = ? where user_id = ? and revoked_at is null",
                now.toString(), userId);
        jdbc.update("insert into audit_log (user_id, action, entity, entity_id, at) values (?, ?, ?, ?, ?)",
                userId, "password.reset", "user", String.valueOf(userId), now.toString());
        return Map.of("ok", true);
    }

    private static String generateToken() {
        byte[] bytes = new byte[32];
        RANDOM.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    private static String hash(String value) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(digest.digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 no disponible", e);
        }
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
