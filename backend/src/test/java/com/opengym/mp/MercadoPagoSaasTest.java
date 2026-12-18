package com.opengym.mp;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.HexFormat;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

import com.opengym.saas.SaasBillingService;
import com.opengym.util.Crypto;
import com.opengym.util.Dates;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.api.TestMethodOrder;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/**
 * F6: OAuth de Mercado Pago (code -> token + refresh), firma de webhook,
 * facturacion SaaS (job idempotente) y webhook SaaS.
 * Usa un stub HTTP local que imita la API de Mercado Pago.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class MercadoPagoSaasTest {

    private static final String PASSWORD = "Demo1234!";
    private static final String CLIENT_ID = "test-client";
    private static final String CLIENT_SECRET = "test-secret";
    private static final String WEBHOOK_SECRET = "webhook-test-secret";
    private static final String ENC_KEY = "test-enc-key";
    private static final Path TEMP_DIR = createTempDir();
    private static final HttpServer STUB = startStub();

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        String db = TEMP_DIR.resolve("app.db").toAbsolutePath().toString().replace('\\', '/');
        String stubBase = "http://localhost:" + STUB.getAddress().getPort();
        registry.add("spring.datasource.url", () -> "jdbc:sqlite:" + db);
        registry.add("app.storage.root", () -> TEMP_DIR.resolve("media").toAbsolutePath().toString());
        registry.add("app.catalog.seed-on-start", () -> "false");
        registry.add("app.demo.seed", () -> "true");
        registry.add("app.mp.enc-key", () -> ENC_KEY);
        registry.add("app.mp.api-base", () -> stubBase);
        registry.add("app.mp.oauth-base", () -> stubBase + "/authorization");
        registry.add("app.mp.client-id", () -> CLIENT_ID);
        registry.add("app.mp.client-secret", () -> CLIENT_SECRET);
        registry.add("app.mp.redirect-uri", () -> "http://localhost:5173/owner/mp/callback");
        registry.add("app.mp.webhook-secret", () -> WEBHOOK_SECRET);
        registry.add("app.saas.billing-cron", () -> "-");
        registry.add("app.saas.grace-days", () -> "5");
    }

    @LocalServerPort
    private int port;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private SaasBillingService billing;

    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();

    private static volatile String lastPreferenceAuthorization;
    private static volatile int oauthTokenCalls;

    private String ownerToken;
    private String adminToken;
    private long socioId;
    private long planId;
    private long paymentId;
    private long mpPaymentId;

    record Res(int status, String body) {
    }

    @BeforeAll
    void setUp() {
        ownerToken = login("owner@demo.gym");
        adminToken = login("admin@demo.gym");
        socioId = me(login("socio@demo.gym"));
    }

    @AfterAll
    static void tearDown() {
        STUB.stop(0);
    }

    @Test
    @Order(1)
    void oauthDevuelveUrlYCanjeaCode() {
        Res url = get("/api/v1/owners/1/mercadopago/connect-url", ownerToken);
        assertEquals(200, url.status(), url.body());
        String authUrl = extractString(url.body(), "url");
        String state = extractString(url.body(), "state");
        assertTrue(authUrl.contains("/authorization?"), authUrl);
        assertTrue(authUrl.contains("client_id=" + CLIENT_ID), authUrl);
        assertTrue(authUrl.contains("response_type=code"), authUrl);

        // state de otro owner o invalido -> rechazado
        assertEquals(400, post("/api/v1/owners/1/mercadopago/oauth/callback", ownerToken,
                "{\"code\":\"abc\",\"state\":\"1:1:9999999999:deadbeef\"}").status());
        assertEquals(400, post("/api/v1/owners/1/mercadopago/oauth/callback", ownerToken,
                "{\"code\":\"abc\",\"state\":\"\"}").status());

        Res callback = post("/api/v1/owners/1/mercadopago/oauth/callback", ownerToken,
                "{\"code\":\"auth-code-1\",\"state\":\"" + state + "\"}");
        assertEquals(200, callback.status(), callback.body());
        assertTrue(callback.body().contains("\"connected\":true"), callback.body());
        assertTrue(callback.body().contains("\"mpUserId\":\"998877\""), callback.body());

        // Tokens guardados cifrados y expiracion registrada
        String accessEnc = jdbc.queryForObject(
                "select access_token_enc from mp_connections where owner_id = 1", String.class);
        String refreshEnc = jdbc.queryForObject(
                "select refresh_token_enc from mp_connections where owner_id = 1", String.class);
        assertFalse(accessEnc.contains("APP_USR-access-1"));
        assertEquals("APP_USR-access-1", new Crypto(ENC_KEY).decrypt(accessEnc));
        assertEquals("TG-refresh-1", new Crypto(ENC_KEY).decrypt(refreshEnc));
        assertNotNull(jdbc.queryForObject(
                "select token_expires_at from mp_connections where owner_id = 1", String.class));

        // El state no se puede reusar en otro owner (path owner 2 no existe para usuario 1 -> 403)
        assertEquals(403, post("/api/v1/owners/2/mercadopago/oauth/callback", ownerToken,
                "{\"code\":\"x\",\"state\":\"" + state + "\"}").status());
    }

    @Test
    @Order(2)
    void preferenciaUsaTokenYLoRefrescaAlVencer() {
        Res plan = post("/api/v1/gyms/1/plans", adminToken,
                "{\"name\":\"Mensual MP\",\"priceCents\":1200000}");
        assertEquals(200, plan.status(), plan.body());
        planId = extractLong(plan.body(), "id");

        Res pending = post("/api/v1/gyms/1/memberships", adminToken,
                "{\"userId\":" + socioId + ",\"planId\":" + planId
                        + ",\"method\":\"mercadopago\",\"status\":\"pending\",\"amountCents\":1200000}");
        assertEquals(200, pending.status(), pending.body());
        paymentId = extractLong(pending.body(), "paymentId");
        assertTrue(pending.body().contains("\"pending\":true"), pending.body());

        Res pref = post("/api/v1/owners/1/payments/" + paymentId + "/mercadopago/preference",
                ownerToken, "{}");
        assertEquals(200, pref.status(), pref.body());
        assertEquals("https://mp.example/pref-1", extractString(pref.body(), "initPoint"));
        assertEquals("Bearer APP_USR-access-1", lastPreferenceAuthorization);

        // Token vencido: la siguiente llamada refresca con el refresh token
        jdbc.update("update mp_connections set token_expires_at = ? where owner_id = 1",
                Instant.now().minusSeconds(60).toString());
        int before = oauthTokenCalls;
        Res pref2 = post("/api/v1/owners/1/payments/" + paymentId + "/mercadopago/preference",
                ownerToken, "{}");
        assertEquals(200, pref2.status(), pref2.body());
        assertEquals(before + 1, oauthTokenCalls, "Debio llamar a /oauth/token para refrescar");
        assertEquals("Bearer APP_USR-access-2", lastPreferenceAuthorization);
        String accessEnc = jdbc.queryForObject(
                "select access_token_enc from mp_connections where owner_id = 1", String.class);
        assertEquals("APP_USR-access-2", new Crypto(ENC_KEY).decrypt(accessEnc));
    }

    @Test
    @Order(3)
    void webhookExigeFirmaYActivaMembresia() {
        // Firma invalida o ausente -> 401 y el pago sigue pending
        Res forged = postWithHeaders("/api/v1/webhooks/mercadopago", null,
                "{\"type\":\"payment\",\"externalReference\":\"" + paymentId
                        + "\",\"status\":\"approved\",\"paymentId\":\"" + mpPaymentId + "\"}",
                "ts=1700000000,v1=deadbeef", "req-forged");
        assertEquals(401, forged.status(), forged.body());
        assertEquals("pending", jdbc.queryForObject(
                "select status from payments where id = ?", String.class, paymentId));

        // Firma valida: HMAC-SHA256 sobre id:<ref>;request-id:<id>;ts:<ts>;
        String requestId = "req-1";
        String ts = String.valueOf(Instant.now().getEpochSecond());
        String signature = "ts=" + ts + ",v1=" + hmacHex(WEBHOOK_SECRET,
                "id:" + paymentId + ";request-id:" + requestId + ";ts:" + ts + ";");
        Res ok = postWithHeaders("/api/v1/webhooks/mercadopago", null,
                "{\"type\":\"payment\",\"externalReference\":\"" + paymentId
                        + "\",\"status\":\"approved\",\"paymentId\":\"998877\"}",
                signature, requestId);
        assertEquals(200, ok.status(), ok.body());

        assertEquals("approved", jdbc.queryForObject(
                "select status from payments where id = ?", String.class, paymentId));
        assertEquals(1, jdbc.queryForObject(
                "select count(*) from memberships where gym_id = 1 and user_id = ? and status = 'active'",
                Integer.class, socioId));

        // Reenvio del mismo webhook: idempotente, no duplica membresias
        Res again = postWithHeaders("/api/v1/webhooks/mercadopago", null,
                "{\"type\":\"payment\",\"externalReference\":\"" + paymentId
                        + "\",\"status\":\"approved\",\"paymentId\":\"998877\"}",
                signature, requestId);
        assertEquals(200, again.status(), again.body());
        assertEquals(1, jdbc.queryForObject(
                "select count(*) from memberships where gym_id = 1 and user_id = ? and status = 'active'",
                Integer.class, socioId));
    }

    @Test
    @Order(4)
    void jobSaasFacturaUnaVezPorPeriodoYMarcaMora() {
        Res sub = put("/api/v1/owners/1/subscription", ownerToken, "{\"saasPlanId\":1}");
        assertEquals(200, sub.status(), sub.body());
        assertTrue(sub.body().contains("\"subscribed\":true"), sub.body());

        // Vencida ayer: factura y avanza un mes
        jdbc.update("update owner_subscriptions set next_billing_at = ?, status = 'active' where owner_id = 1",
                Dates.addDays(Dates.today(), -1));
        var first = billing.runBilling();
        assertEquals(1, ((Number) first.get("billed")).intValue(), first.toString());
        assertEquals(1, jdbc.queryForObject(
                "select count(*) from saas_payments where owner_id = 1 and status = 'pending'", Integer.class));
        assertEquals(2900000L, jdbc.queryForObject(
                "select amount_cents from saas_payments where owner_id = 1 order by id limit 1", Long.class));
        String next = jdbc.queryForObject(
                "select next_billing_at from owner_subscriptions where owner_id = 1", String.class);
        assertTrue(next.compareTo(Dates.today()) > 0, next);

        // Segunda corrida el mismo dia: no duplica
        var second = billing.runBilling();
        assertEquals(0, ((Number) second.get("billed")).intValue(), second.toString());
        assertEquals(1, jdbc.queryForObject(
                "select count(*) from saas_payments where owner_id = 1", Integer.class));

        // Mora mayor a la gracia (5 dias): pasa a past_due
        jdbc.update("update owner_subscriptions set next_billing_at = ?, status = 'active' where owner_id = 1",
                Dates.addDays(Dates.today(), -10));
        billing.runBilling();
        assertEquals("past_due", jdbc.queryForObject(
                "select status from owner_subscriptions where owner_id = 1", String.class));
    }

    @Test
    @Order(5)
    void webhookSaasApruebaPagoYReactiva() {
        long pendingId = jdbc.queryForObject(
                "select id from saas_payments where owner_id = 1 and status = 'pending' order by id desc limit 1",
                Long.class);
        jdbc.update("update saas_payments set provider_ref = 'saas-ref-1' where id = ?", pendingId);
        String before = jdbc.queryForObject(
                "select status from owner_subscriptions where owner_id = 1", String.class);
        assertEquals("past_due", before);

        Res res = post("/api/v1/webhooks/saas", null,
                "{\"providerRef\":\"saas-ref-1\",\"status\":\"approved\",\"ownerId\":1}");
        assertEquals(200, res.status(), res.body());
        assertTrue(res.body().contains("\"updated\":true"), res.body());
        assertEquals("approved", jdbc.queryForObject(
                "select status from saas_payments where id = ?", String.class, pendingId));
        assertEquals("active", jdbc.queryForObject(
                "select status from owner_subscriptions where owner_id = 1", String.class));

        // Repeticion: idempotente, no hay doble actualizacion
        Res again = post("/api/v1/webhooks/saas", null,
                "{\"providerRef\":\"saas-ref-1\",\"status\":\"approved\",\"ownerId\":1}");
        assertTrue(again.body().contains("\"updated\":false"), again.body());

        // Referencia desconocida: ignorada
        Res unknown = post("/api/v1/webhooks/saas", null,
                "{\"providerRef\":\"no-existe\",\"status\":\"approved\"}");
        assertTrue(unknown.body().contains("\"ignored\":true"), unknown.body());
    }

    // --- stub HTTP de Mercado Pago ---

    private static HttpServer startStub() {
        try {
            HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
            server.createContext("/oauth/token", exchange -> {
                oauthTokenCalls++;
                String body = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
                String json;
                if (body.contains("grant_type=refresh_token")) {
                    json = "{\"access_token\":\"APP_USR-access-2\",\"refresh_token\":\"TG-refresh-2\","
                            + "\"user_id\":998877,\"expires_in\":3600,\"live_mode\":false}";
                } else if (body.contains("grant_type=authorization_code")
                        && body.contains("code=auth-code-1")) {
                    json = "{\"access_token\":\"APP_USR-access-1\",\"refresh_token\":\"TG-refresh-1\","
                            + "\"user_id\":998877,\"expires_in\":3600,\"live_mode\":false}";
                } else {
                    respond(exchange, 400, "{\"error\":\"invalid_grant\"}");
                    return;
                }
                respond(exchange, 200, json);
            });
            server.createContext("/checkout/preferences", exchange -> {
                exchange.getRequestBody().readAllBytes();
                lastPreferenceAuthorization = exchange.getRequestHeaders().getFirst("Authorization");
                respond(exchange, 200, "{\"id\":\"pref-1\",\"init_point\":\"https://mp.example/pref-1\"}");
            });
            server.start();
            return server;
        } catch (IOException e) {
            throw new ExceptionInInitializerError(e);
        }
    }

    private static void respond(HttpExchange exchange, int status, String body) throws IOException {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().add("Content-Type", "application/json");
        exchange.sendResponseHeaders(status, bytes.length);
        try (OutputStream out = exchange.getResponseBody()) {
            out.write(bytes);
        }
    }

    // --- helpers HTTP ---

    private String login(String email) {
        Res res = postRaw("/api/v1/auth/login", null, true,
                "{\"email\":\"" + email + "\",\"password\":\"" + PASSWORD + "\",\"device\":\"test\"}");
        assertEquals(200, res.status(), "login " + email + ": " + res.body());
        return extractString(res.body(), "accessToken");
    }

    private long me(String token) {
        Res res = get("/api/v1/auth/me", token);
        assertEquals(200, res.status(), res.body());
        return extractLong(res.body(), "userId");
    }

    private Res get(String path, String token) {
        HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
                .timeout(Duration.ofSeconds(20)).GET();
        return send(authorize(builder, token).build());
    }

    private Res post(String path, String token, String json) {
        return postRaw(path, token, false, json);
    }

    private Res put(String path, String token, String json) {
        HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
                .timeout(Duration.ofSeconds(20)).header("Content-Type", "application/json")
                .PUT(HttpRequest.BodyPublishers.ofString(json));
        return send(authorize(builder, token).build());
    }

    private Res postRaw(String path, String token, boolean mobile, String json) {
        HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
                .timeout(Duration.ofSeconds(20)).header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(json));
        if (mobile) {
            builder.header("X-Client", "mobile");
        }
        return send(authorize(builder, token).build());
    }

    private Res postWithHeaders(String path, String token, String json, String signature, String requestId) {
        HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
                .timeout(Duration.ofSeconds(20)).header("Content-Type", "application/json")
                .header("x-signature", signature)
                .header("x-request-id", requestId)
                .POST(HttpRequest.BodyPublishers.ofString(json));
        return send(authorize(builder, token).build());
    }

    private HttpRequest.Builder authorize(HttpRequest.Builder builder, String token) {
        if (token != null) {
            builder.header("Authorization", "Bearer " + token);
        }
        return builder;
    }

    private Res send(HttpRequest request) {
        try {
            HttpResponse<String> response = http.send(request, HttpResponse.BodyHandlers.ofString());
            return new Res(response.statusCode(), response.body());
        } catch (IOException | InterruptedException error) {
            Thread.currentThread().interrupt();
            throw new RuntimeException("HTTP request failed: " + request.uri(), error);
        }
    }

    private static String extractString(String json, String field) {
        Matcher matcher = Pattern.compile("\"" + field + "\"\\s*:\\s*\"([^\"]+)\"").matcher(json);
        assertTrue(matcher.find(), "No se encontro '" + field + "' en " + json);
        return matcher.group(1);
    }

    private static long extractLong(String json, String field) {
        Matcher matcher = Pattern.compile("\"" + field + "\"\\s*:\\s*(\\d+)").matcher(json);
        assertTrue(matcher.find(), "No se encontro '" + field + "' en " + json);
        return Long.parseLong(matcher.group(1));
    }

    private static String hmacHex(String secret, String payload) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            return HexFormat.of().formatHex(mac.doFinal(payload.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private static Path createTempDir() {
        try {
            return Files.createTempDirectory("opengym-mp-test");
        } catch (IOException error) {
            throw new ExceptionInInitializerError(error);
        }
    }
}
