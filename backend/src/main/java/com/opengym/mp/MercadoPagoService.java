package com.opengym.mp;

import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Duration;
import java.time.Instant;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

import com.opengym.util.Crypto;
import com.opengym.util.Dates;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

/**
 * OAuth y webhooks de Mercado Pago por owner.
 *
 * - Los tokens se guardan cifrados (AES-GCM) y se refrescan solos antes de vencer.
 * - El webhook se valida con la firma `x-signature` (HMAC-SHA256) de MP.
 * - Sin `MP_WEBHOOK_SECRET` configurado el webhook se acepta pero queda marcado como
 *   no verificado (modo dev); en produccion el secreto es obligatorio.
 */
@Service
public class MercadoPagoService {

    private static final Logger log = LoggerFactory.getLogger(MercadoPagoService.class);
    private static final Duration TOKEN_REFRESH_MARGIN = Duration.ofMinutes(5);

    private final JdbcTemplate jdbc;
    private final Crypto crypto;
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();
    private final String apiBase;
    private final String oauthBase;
    private final String clientId;
    private final String clientSecret;
    private final String redirectUri;
    private final String webhookSecret;
    private final String stateKey;

    public MercadoPagoService(JdbcTemplate jdbc,
            @Value("${app.mp.enc-key}") String encKey,
            @Value("${app.mp.api-base:https://api.mercadopago.com}") String apiBase,
            @Value("${app.mp.oauth-base:https://auth.mercadopago.com.ar/authorization}") String oauthBase,
            @Value("${app.mp.client-id:}") String clientId,
            @Value("${app.mp.client-secret:}") String clientSecret,
            @Value("${app.mp.redirect-uri:}") String redirectUri,
            @Value("${app.mp.webhook-secret:}") String webhookSecret) {
        this.jdbc = jdbc;
        this.crypto = new Crypto(encKey);
        this.apiBase = apiBase;
        this.oauthBase = oauthBase;
        this.clientId = clientId == null ? "" : clientId.trim();
        this.clientSecret = clientSecret == null ? "" : clientSecret.trim();
        this.redirectUri = redirectUri == null ? "" : redirectUri.trim();
        this.webhookSecret = webhookSecret == null ? "" : webhookSecret.trim();
        this.stateKey = this.clientSecret.isEmpty() ? encKey : this.clientSecret;
    }

    public record OAuthTokens(String accessToken, String refreshToken, String mpUserId, boolean liveMode,
            String expiresAt) {
    }

    /** URL de autorizacion con un state firmado (owner + usuario + expiracion). */
    public Map<String, Object> authorizationUrl(long ownerId, long userId) {
        if (clientId.isEmpty() || redirectUri.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "Mercado Pago OAuth no configurado: faltan MP_CLIENT_ID o MP_REDIRECT_URI");
        }
        String state = signedState(ownerId, userId);
        String url = oauthBase
                + (oauthBase.contains("?") ? "&" : "?")
                + "client_id=" + encode(clientId)
                + "&response_type=code&platform_id=mp"
                + "&state=" + encode(state)
                + "&redirect_uri=" + encode(redirectUri);
        return Map.of("url", url, "state", state, "redirectUri", redirectUri);
    }

    /** Canjea el `code` del callback por tokens y los guarda cifrados. */
    public Map<String, Object> exchangeCode(long ownerId, String code, String state) {
        requireConfigured();
        verifyState(state, ownerId);
        if (code == null || code.isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Falta el code de Mercado Pago");
        }
        Map<String, String> form = new LinkedHashMap<>();
        form.put("grant_type", "authorization_code");
        form.put("client_id", clientId);
        form.put("client_secret", clientSecret);
        form.put("code", code.trim());
        form.put("redirect_uri", redirectUri);

        OAuthTokens tokens = requestTokens(form);
        saveTokens(ownerId, tokens);
        log.info("Mercado Pago conectado por OAuth: owner={} mpUser={} live={}",
                ownerId, tokens.mpUserId(), tokens.liveMode());
        return status(ownerId);
    }

    /** Access token vigente; refresca con el refresh token si esta por vencer. */
    public String accessToken(long ownerId) {
        List<Map<String, Object>> rows = jdbc.query(
                "select access_token_enc, refresh_token_enc, token_expires_at from mp_connections where owner_id = ?",
                (rs, i) -> {
                    Map<String, Object> row = new LinkedHashMap<>();
                    row.put("accessToken", rs.getString("access_token_enc"));
                    row.put("refreshToken", rs.getString("refresh_token_enc"));
                    row.put("expiresAt", rs.getString("token_expires_at"));
                    return row;
                }, ownerId);
        if (rows.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Mercado Pago no está conectado");
        }
        Map<String, Object> connection = rows.get(0);
        if (expiringSoon((String) connection.get("expiresAt")) && connection.get("refreshToken") != null) {
            refresh(ownerId);
            return crypto.decrypt(jdbc.queryForObject(
                    "select access_token_enc from mp_connections where owner_id = ?", String.class, ownerId));
        }
        return crypto.decrypt((String) connection.get("accessToken"));
    }

    /** Renueva el access token con el refresh token guardado. */
    public void refresh(long ownerId) {
        requireConfigured();
        List<String> stored = jdbc.queryForList(
                "select refresh_token_enc from mp_connections where owner_id = ? and refresh_token_enc is not null",
                String.class, ownerId);
        if (stored.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "Mercado Pago no tiene refresh token: volvé a conectar la cuenta");
        }
        Map<String, String> form = new LinkedHashMap<>();
        form.put("grant_type", "refresh_token");
        form.put("client_id", clientId);
        form.put("client_secret", clientSecret);
        form.put("refresh_token", crypto.decrypt(stored.get(0)));

        OAuthTokens tokens = requestTokens(form);
        saveTokens(ownerId, tokens);
        log.info("Mercado Pago refresh OK: owner={} expires={}", ownerId, tokens.expiresAt());
    }

    /**
     * Valida `x-signature` (ts + v1) contra el manifest de MP:
     * `id:<dataId>;request-id:<xRequestId>;ts:<ts>;` con HMAC-SHA256 del secreto.
     */
    public boolean verifyWebhookSignature(String xSignature, String xRequestId, String dataId) {
        if (webhookSecret.isEmpty()) {
            log.warn("MP_WEBHOOK_SECRET no configurado: webhook aceptado SIN verificar firma");
            return true;
        }
        if (xSignature == null || dataId == null) {
            return false;
        }
        String ts = null;
        String v1 = null;
        for (String part : xSignature.split(",")) {
            String[] pair = part.trim().split("=", 2);
            if (pair.length != 2) {
                continue;
            }
            if ("ts".equals(pair[0])) {
                ts = pair[1];
            } else if ("v1".equals(pair[0])) {
                v1 = pair[1];
            }
        }
        if (ts == null || v1 == null) {
            return false;
        }
        String manifest = "id:" + dataId + ";request-id:" + (xRequestId == null ? "" : xRequestId)
                + ";ts:" + ts + ";";
        String expected = hmacHex(webhookSecret, manifest);
        return MessageDigest.isEqual(expected.getBytes(StandardCharsets.UTF_8),
                v1.toLowerCase().getBytes(StandardCharsets.UTF_8));
    }

    public Map<String, Object> status(long ownerId) {
        List<Map<String, Object>> rows = jdbc.query("""
                select mp_user_id, live_mode, connected_at, updated_at, token_expires_at
                from mp_connections where owner_id = ?""",
                (rs, i) -> {
                    Map<String, Object> row = new LinkedHashMap<>();
                    row.put("mpUserId", rs.getString("mp_user_id"));
                    row.put("liveMode", rs.getInt("live_mode") == 1);
                    row.put("connectedAt", rs.getString("connected_at"));
                    row.put("updatedAt", rs.getString("updated_at"));
                    row.put("tokenExpiresAt", rs.getString("token_expires_at"));
                    return row;
                }, ownerId);
        if (rows.isEmpty()) {
            return Map.of("connected", false);
        }
        Map<String, Object> body = new LinkedHashMap<>(rows.get(0));
        body.put("connected", true);
        return body;
    }

    /** Guarda tokens ya obtenidos (OAuth o carga manual). */
    public void saveTokens(long ownerId, OAuthTokens tokens) {
        String now = Dates.now();
        Integer exists = jdbc.queryForObject(
                "select count(*) from mp_connections where owner_id = ?", Integer.class, ownerId);
        String accessEnc = crypto.encrypt(tokens.accessToken());
        String refreshEnc = tokens.refreshToken() == null ? null : crypto.encrypt(tokens.refreshToken());
        if (exists != null && exists > 0) {
            jdbc.update("""
                    update mp_connections set access_token_enc = ?, refresh_token_enc = coalesce(?, refresh_token_enc),
                      mp_user_id = coalesce(?, mp_user_id), live_mode = ?, token_expires_at = ?, updated_at = ?
                    where owner_id = ?""",
                    accessEnc, refreshEnc, tokens.mpUserId(), tokens.liveMode() ? 1 : 0,
                    tokens.expiresAt(), now, ownerId);
        } else {
            jdbc.update("""
                    insert into mp_connections (owner_id, mp_user_id, access_token_enc, refresh_token_enc,
                       live_mode, token_expires_at, connected_at)
                    values (?, ?, ?, ?, ?, ?, ?)""",
                    ownerId, tokens.mpUserId(), accessEnc, refreshEnc, tokens.liveMode() ? 1 : 0,
                    tokens.expiresAt(), now);
        }
    }

    private OAuthTokens requestTokens(Map<String, String> form) {
        String body = form.entrySet().stream()
                .map(entry -> encode(entry.getKey()) + "=" + encode(entry.getValue()))
                .reduce((a, b) -> a + "&" + b)
                .orElse("");
        try {
            HttpRequest request = HttpRequest.newBuilder(URI.create(apiBase + "/oauth/token"))
                    .header("Content-Type", "application/x-www-form-urlencoded")
                    .header("Accept", "application/json")
                    .timeout(Duration.ofSeconds(20))
                    .POST(HttpRequest.BodyPublishers.ofString(body))
                    .build();
            HttpResponse<String> response = http.send(request, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() >= 400) {
                throw new ResponseStatusException(HttpStatus.BAD_GATEWAY,
                        "Mercado Pago rechazó el token (" + response.statusCode() + ")");
            }
            Map<String, Object> json = new tools.jackson.databind.json.JsonMapper().readValue(
                    response.body(), new tools.jackson.core.type.TypeReference<Map<String, Object>>() { });
            String accessToken = string(json.get("access_token"));
            if (accessToken == null || accessToken.isBlank()) {
                throw new ResponseStatusException(HttpStatus.BAD_GATEWAY,
                        "Mercado Pago no devolvió access_token");
            }
            String expiresAt = null;
            Object expiresIn = json.get("expires_in");
            if (expiresIn instanceof Number seconds && seconds.longValue() > 0) {
                expiresAt = Instant.now().plusSeconds(seconds.longValue()).toString();
            }
            return new OAuthTokens(accessToken, string(json.get("refresh_token")),
                    string(json.get("user_id")), Boolean.TRUE.equals(json.get("live_mode")), expiresAt);
        } catch (ResponseStatusException e) {
            throw e;
        } catch (Exception e) {
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "Error llamando a Mercado Pago", e);
        }
    }

    private String signedState(long ownerId, long userId) {
        long exp = Instant.now().plusSeconds(600).getEpochSecond();
        String payload = ownerId + ":" + userId + ":" + exp;
        return payload + ":" + hmacHex(stateKey, payload);
    }

    private void verifyState(String state, long ownerId) {
        if (state == null || state.isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Falta el state de OAuth");
        }
        String[] parts = state.split(":");
        if (parts.length != 4) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "State inválido");
        }
        String payload = parts[0] + ":" + parts[1] + ":" + parts[2];
        String expected = hmacHex(stateKey, payload);
        if (!MessageDigest.isEqual(expected.getBytes(StandardCharsets.UTF_8),
                parts[3].toLowerCase().getBytes(StandardCharsets.UTF_8))) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "State inválido");
        }
        if (Long.parseLong(parts[0]) != ownerId) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "El state no corresponde a este owner");
        }
        if (Long.parseLong(parts[2]) < Instant.now().getEpochSecond()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "State expirado, reintentá la conexión");
        }
    }

    private void requireConfigured() {
        if (clientId.isEmpty() || clientSecret.isEmpty() || redirectUri.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "Mercado Pago OAuth no configurado: faltan MP_CLIENT_ID, MP_CLIENT_SECRET o MP_REDIRECT_URI");
        }
    }

    private static boolean expiringSoon(String expiresAt) {
        if (expiresAt == null) {
            return false;
        }
        try {
            return Instant.parse(expiresAt).isBefore(Instant.now().plus(TOKEN_REFRESH_MARGIN));
        } catch (RuntimeException e) {
            return false;
        }
    }

    private static String string(Object value) {
        return value == null ? null : String.valueOf(value);
    }

    private static String encode(String value) {
        return URLEncoder.encode(value == null ? "" : value, StandardCharsets.UTF_8);
    }

    private static String hmacHex(String secret, String payload) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            return HexFormat.of().formatHex(mac.doFinal(payload.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception e) {
            throw new IllegalStateException("No se pudo firmar el payload", e);
        }
    }
}
