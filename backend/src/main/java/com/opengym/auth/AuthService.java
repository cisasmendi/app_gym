package com.opengym.auth;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import com.opengym.domain.GymUser;
import com.opengym.domain.OwnerUser;
import com.opengym.domain.RefreshToken;
import com.opengym.domain.User;
import com.opengym.repository.GymUserRepository;
import com.opengym.repository.OwnerUserRepository;
import com.opengym.repository.RefreshTokenRepository;
import com.opengym.repository.UserRepository;
import com.opengym.security.JwtService;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Login con bloqueo por intentos, refresh rotativo y logout.
 * El refresh token es opaco (32 bytes aleatorios); solo se persiste su SHA-256.
 */
@Service
public class AuthService {

    public record Session(
            long userId,
            String email,
            String firstName,
            String lastName,
            String accessToken,
            String refreshToken) {
    }

    public static class AuthException extends RuntimeException {

        private final HttpStatus status;
        private final String code;

        public AuthException(String code, HttpStatus status, String message) {
            super(message);
            this.code = code;
            this.status = status;
        }

        public String getCode() {
            return code;
        }

        public HttpStatus getStatus() {
            return status;
        }
    }

    private static final SecureRandom RANDOM = new SecureRandom();

    private final UserRepository userRepository;
    private final GymUserRepository gymUserRepository;
    private final OwnerUserRepository ownerUserRepository;
    private final RefreshTokenRepository refreshTokenRepository;
    private final PasswordEncoder passwordEncoder;
    private final JwtService jwtService;

    private final int maxFailedAttempts;
    private final Duration lockDuration;
    private final Duration refreshTtl;

    public AuthService(
            UserRepository userRepository,
            GymUserRepository gymUserRepository,
            OwnerUserRepository ownerUserRepository,
            RefreshTokenRepository refreshTokenRepository,
            PasswordEncoder passwordEncoder,
            JwtService jwtService,
            @Value("${app.security.max-failed-attempts}") int maxFailedAttempts,
            @Value("${app.security.lock-duration}") Duration lockDuration,
            @Value("${app.jwt.refresh-ttl}") Duration refreshTtl) {
        this.userRepository = userRepository;
        this.gymUserRepository = gymUserRepository;
        this.ownerUserRepository = ownerUserRepository;
        this.refreshTokenRepository = refreshTokenRepository;
        this.passwordEncoder = passwordEncoder;
        this.jwtService = jwtService;
        this.maxFailedAttempts = maxFailedAttempts;
        this.lockDuration = lockDuration;
        this.refreshTtl = refreshTtl;
    }

    @Transactional(noRollbackFor = AuthException.class)
    public Session login(String identifier, String password, String device) {
        // Plan 6.1: puede ser email completo o el local-part (username sin dominio).
        String login = identifier == null ? "" : identifier.trim();
        User user = login.contains("@")
                ? userRepository.findByEmailIgnoreCase(login).orElse(null)
                : userRepository.findFirstByEmailStartingWithIgnoreCase(login + "@").orElse(null);
        if (user == null) {
            throw new AuthException("invalid_credentials", HttpStatus.UNAUTHORIZED,
                    "Email o contraseña incorrectos");
        }

        Instant now = Instant.now();
        if (user.getLockedUntil() != null && now.isBefore(Instant.parse(user.getLockedUntil()))) {
            throw new AuthException("locked", HttpStatus.TOO_MANY_REQUESTS,
                    "Cuenta bloqueada por intentos fallidos. Reintenta más tarde.");
        }

        if (!passwordEncoder.matches(password, user.getPasswordHash())) {
            registerFailedAttempt(user, now);
            throw new AuthException("invalid_credentials", HttpStatus.UNAUTHORIZED,
                    "Email o contraseña incorrectos");
        }

        if (!"active".equals(user.getStatus())) {
            throw new AuthException("inactive", HttpStatus.FORBIDDEN, "La cuenta no está activa");
        }

        user.setFailedAttempts(0);
        user.setLockedUntil(null);
        user.setLastLoginAt(now.toString());
        userRepository.save(user);

        return startSession(user, device, now);
    }

    @Transactional(noRollbackFor = AuthException.class)
    public Session refresh(String refreshToken, String device) {
        Instant now = Instant.now();
        RefreshToken stored = refreshTokenRepository.findByTokenHash(hash(refreshToken))
                .orElseThrow(() -> new AuthException("invalid_refresh", HttpStatus.UNAUTHORIZED,
                        "Refresh token inválido"));

        if (stored.isRevoked()) {
            refreshTokenRepository.revokeAllForUser(stored.getUserId(), now.toString());
            throw new AuthException("refresh_reuse", HttpStatus.UNAUTHORIZED,
                    "Refresh token reutilizado. Sesiones revocadas.");
        }
        if (now.isAfter(Instant.parse(stored.getExpiresAt()))) {
            throw new AuthException("refresh_expired", HttpStatus.UNAUTHORIZED, "Refresh token expirado");
        }

        User user = userRepository.findById(stored.getUserId())
                .orElseThrow(() -> new AuthException("invalid_refresh", HttpStatus.UNAUTHORIZED,
                        "Refresh token inválido"));
        if (!"active".equals(user.getStatus())) {
            throw new AuthException("inactive", HttpStatus.FORBIDDEN, "La cuenta no está activa");
        }

        stored.setRevokedAt(now.toString());
        refreshTokenRepository.save(stored);

        return startSession(user, device != null ? device : stored.getDevice(), now);
    }

    @Transactional
    public void logout(String refreshToken) {
        if (refreshToken == null || refreshToken.isBlank()) {
            return;
        }
        Optional<RefreshToken> stored = refreshTokenRepository.findByTokenHash(hash(refreshToken));
        stored.filter(token -> !token.isRevoked()).ifPresent(token -> {
            token.setRevokedAt(Instant.now().toString());
            refreshTokenRepository.save(token);
        });
    }

    @Transactional
    public void logoutAll(Long userId) {
        refreshTokenRepository.revokeAllForUser(userId, Instant.now().toString());
    }

    private void registerFailedAttempt(User user, Instant now) {
        int attempts = user.getFailedAttempts() == null ? 0 : user.getFailedAttempts();
        attempts++;
        user.setFailedAttempts(attempts);
        if (attempts >= maxFailedAttempts) {
            user.setLockedUntil(now.plus(lockDuration).toString());
        }
        userRepository.save(user);
    }

    private Session startSession(User user, String device, Instant now) {
        List<Long> ownerIds = ownerUserRepository.findByUserId(user.getId()).stream()
                .map(OwnerUser::getOwnerId)
                .toList();
        List<Map<String, Object>> gyms = gymUserRepository.findByUserIdAndActiveTrue(user.getId()).stream()
                .map(gym -> Map.<String, Object>of("gymId", gym.getGymId(), "role", roleName(gym)))
                .toList();

        String accessToken = jwtService.issueAccessToken(user.getId(), ownerIds, gyms);
        String refreshToken = generateRefreshToken();

        RefreshToken stored = new RefreshToken();
        stored.setUserId(user.getId());
        stored.setTokenHash(hash(refreshToken));
        stored.setExpiresAt(now.plus(refreshTtl).toString());
        stored.setDevice(device);
        stored.setCreatedAt(now.toString());
        refreshTokenRepository.save(stored);

        return new Session(user.getId(), user.getEmail(), user.getFirstName(), user.getLastName(),
                accessToken, refreshToken);
    }

    private static String roleName(GymUser gymUser) {
        return gymUser.getRole() == null ? null : gymUser.getRole().name();
    }

    private static String generateRefreshToken() {
        byte[] bytes = new byte[32];
        RANDOM.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    static String hash(String token) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(digest.digest(token.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 no disponible", e);
        }
    }
}
