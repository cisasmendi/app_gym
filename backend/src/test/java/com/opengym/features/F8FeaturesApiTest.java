package com.opengym.features;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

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
 * F8: HU-01 registro publico, HU-04 recuperacion de contrasena, HU-09/15/14 caja y MP,
 * HU-24/25 facturas y recurrentes, HU-23 exportables, HU-27 cifrado/log, HU-28 baja de cuenta.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class F8FeaturesApiTest {

    private static final Path TEMP_DIR = createTempDir();

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        String db = TEMP_DIR.resolve("app.db").toAbsolutePath().toString().replace('\\', '/');
        registry.add("spring.datasource.url", () -> "jdbc:sqlite:" + db);
        registry.add("app.storage.root", () -> TEMP_DIR.resolve("media").toAbsolutePath().toString());
        registry.add("app.catalog.seed-on-start", () -> "false");
        registry.add("app.demo.seed", () -> "true");
        registry.add("app.auth.expose-reset-token", () -> "true");
    }

    @LocalServerPort
    private int port;

    @Autowired
    private JdbcTemplate jdbc;

    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();

    private String adminToken;
    private String managerToken;
    private long nuevoUserId;
    private long planId;
    private long closedShiftId;
    private long closedExpectedCents;

    record Res(int status, String body) {
    }

    @BeforeAll
    void setUp() {
        adminToken = login("admin@demo.gym");
        managerToken = login("manager@demo.gym");
    }

    @Test
    @Order(1)
    void registroPublicoDeSocio() {
        Res gyms = get("/api/v1/auth/gyms", null);
        assertEquals(200, gyms.status(), gyms.body());
        assertTrue(gyms.body().contains("items"), gyms.body());

        Res created = post("/api/v1/auth/register", null, """
                {"gymId":1,"email":"nuevo@demo.gym","password":"Inicial123!","firstName":"Nuevo",
                 "lastName":"Socio","dni":"39111222","phone":"1155550000","birthDate":"1990-01-01",
                 "consentAccepted":true}
                """);
        assertEquals(201, created.status(), created.body());
        nuevoUserId = extractLong(created.body(), "userId");
        assertEquals("pending_photos", extractString(created.body(), "status"));
        assertEquals("pending_photos", jdbc.queryForObject(
                "select status from gym_users where gym_id = 1 and user_id = ?", String.class, nuevoUserId));

        Res dupEmail = post("/api/v1/auth/register", null, """
                {"gymId":1,"email":"nuevo@demo.gym","password":"Inicial123!","firstName":"Otro",
                 "lastName":"Socio","dni":"39999999","consentAccepted":true}
                """);
        assertEquals(409, dupEmail.status(), dupEmail.body());

        Res dupDni = post("/api/v1/auth/register", null, """
                {"gymId":1,"email":"otro@demo.gym","password":"Inicial123!","firstName":"Otro",
                 "lastName":"Socio","dni":"39111222","consentAccepted":true}
                """);
        assertEquals(409, dupDni.status(), dupDni.body());

        Res noConsent = post("/api/v1/auth/register", null, """
                {"gymId":1,"email":"sinconsent@demo.gym","password":"Inicial123!","firstName":"Sin",
                 "lastName":"Consent","dni":"38888777"}
                """);
        assertEquals(400, noConsent.status(), noConsent.body());

        String token = login("nuevo@demo.gym", "Inicial123!");
        assertNotNull(token);
        Res me = get("/api/v1/gyms/1/me", token);
        assertEquals(200, me.status(), me.body());
        assertTrue(me.body().contains("pending_photos"), me.body());
        assertTrue(me.body().contains("consentAt"), me.body());
    }

    @Test
    @Order(2)
    void recuperacionDePassword() {
        Res forgot = post("/api/v1/auth/forgot-password", null, """
                {"email":"nuevo@demo.gym"}
                """);
        assertEquals(200, forgot.status(), forgot.body());
        String resetToken = extractString(forgot.body(), "resetToken");

        Res reset = post("/api/v1/auth/reset-password", null, """
                {"token":"%s","password":"Nueva1234!"}
                """.formatted(resetToken));
        assertEquals(200, reset.status(), reset.body());

        Res oldLogin = post("/api/v1/auth/login", null, """
                {"email":"nuevo@demo.gym","password":"Inicial123!"}
                """);
        assertEquals(401, oldLogin.status(), oldLogin.body());

        assertNotNull(login("nuevo@demo.gym", "Nueva1234!"));

        Res reuse = post("/api/v1/auth/reset-password", null, """
                {"token":"%s","password":"Otra12345!"}
                """.formatted(resetToken));
        assertEquals(400, reuse.status(), reuse.body());

        Res unknown = post("/api/v1/auth/forgot-password", null, """
                {"email":"noexiste@demo.gym"}
                """);
        assertEquals(200, unknown.status(), unknown.body());
        assertFalse(unknown.body().contains("resetToken"), unknown.body());
    }

    @Test
    @Order(3)
    void checkoutSocioYReglasDeAnulacionPorTurno() {
        String socioToken = login("socio@demo.gym");
        long socioId = jdbc.queryForObject(
                "select id from users where email = 'socio@demo.gym'", Long.class);

        Res plan = post("/api/v1/gyms/1/plans", adminToken, """
                {"name":"Plan F8","description":"Test","priceCents":120000,"active":true}
                """);
        assertEquals(200, plan.status(), plan.body());
        planId = extractLong(plan.body(), "id");

        Res pending = post("/api/v1/gyms/1/memberships", socioToken, """
                {"userId":%d,"planId":%d,"method":"mercadopago","status":"pending"}
                """.formatted(socioId, planId));
        assertEquals(200, pending.status(), pending.body());
        long pendingPaymentId = extractLong(pending.body(), "paymentId");
        assertEquals("pending", jdbc.queryForObject(
                "select status from payments where id = ?", String.class, pendingPaymentId));
        assertEquals("mercadopago", jdbc.queryForObject(
                "select method from payments where id = ?", String.class, pendingPaymentId));

        Res foreign = post("/api/v1/gyms/1/memberships", socioToken, """
                {"userId":%d,"planId":%d,"method":"mercadopago","status":"pending"}
                """.formatted(nuevoUserId, planId));
        assertEquals(403, foreign.status(), foreign.body());

        Res socioApproved = post("/api/v1/gyms/1/memberships", socioToken, """
                {"userId":%d,"planId":%d,"method":"cash","status":"approved"}
                """.formatted(socioId, planId));
        assertEquals(403, socioApproved.status(), socioApproved.body());

        // Manager 1 abre su turno y cobra un pago en efectivo.
        Res open = post("/api/v1/gyms/1/cash-shifts/open", managerToken, """
                {"openingCents":10000}
                """);
        assertEquals(200, open.status(), open.body());
        long shiftId = extractLong(open.body(), "id");

        Res paid1 = post("/api/v1/gyms/1/memberships", managerToken, """
                {"userId":%d,"planId":%d,"method":"cash","status":"approved","shiftId":%d}
                """.formatted(socioId, planId, shiftId));
        assertEquals(200, paid1.status(), paid1.body());
        long payment1 = extractLong(paid1.body(), "paymentId");

        Res voidOwn = post("/api/v1/gyms/1/payments/" + payment1 + "/void", managerToken, """
                {"reason":"Error de cobro"}
                """);
        assertEquals(200, voidOwn.status(), voidOwn.body());

        // Segundo pago en el mismo turno; otro manager no puede anularlo.
        Res paid2 = post("/api/v1/gyms/1/memberships", managerToken, """
                {"userId":%d,"planId":%d,"method":"cash","status":"approved","shiftId":%d}
                """.formatted(socioId, planId, shiftId));
        assertEquals(200, paid2.status(), paid2.body());
        long payment2 = extractLong(paid2.body(), "paymentId");

        Res createManager2 = post("/api/v1/gyms/1/users", adminToken, """
                {"email":"managerf8@demo.gym","password":"Demo1234!","firstName":"Marta","lastName":"F8",
                 "dni":"37777111","role":"MANAGER"}
                """);
        assertEquals(200, createManager2.status(), createManager2.body());
        String manager2Token = login("managerf8@demo.gym");
        Res otherVoid = post("/api/v1/gyms/1/payments/" + payment2 + "/void", manager2Token, """
                {"reason":"No es mi turno"}
                """);
        assertEquals(403, otherVoid.status(), otherVoid.body());

        // Cerrar turno: manager ya no puede anular; admin sí.
        Res closed = post("/api/v1/gyms/1/cash-shifts/" + shiftId + "/close", managerToken, """
                {"countedCents":130000}
                """);
        assertEquals(200, closed.status(), closed.body());
        closedShiftId = shiftId;
        closedExpectedCents = extractLong(closed.body(), "expectedCents");

        Res managerVoidClosed = post("/api/v1/gyms/1/payments/" + payment2 + "/void", managerToken, """
                {"reason":"Tarde"}
                """);
        assertEquals(403, managerVoidClosed.status(), managerVoidClosed.body());

        Res adminVoid = post("/api/v1/gyms/1/payments/" + payment2 + "/void", adminToken, """
                {"reason":"Anulación admin"}
                """);
        assertEquals(200, adminVoid.status(), adminVoid.body());
    }

    @Test
    @Order(4)
    void correccionDeTurnoCerradoSoloAdminConMotivo() {
        Res manager = post("/api/v1/gyms/1/cash-shifts/" + closedShiftId + "/correct", managerToken, """
                {"countedCents":1000,"reason":"Intento manager"}
                """);
        assertEquals(403, manager.status(), manager.body());

        Res noReason = post("/api/v1/gyms/1/cash-shifts/" + closedShiftId + "/correct", adminToken, """
                {"countedCents":1000}
                """);
        assertEquals(400, noReason.status(), noReason.body());

        long corrected = closedExpectedCents - 500;
        Res ok = post("/api/v1/gyms/1/cash-shifts/" + closedShiftId + "/correct", adminToken, """
                {"countedCents":%d,"reason":"Faltante contado"}
                """.formatted(corrected));
        assertEquals(200, ok.status(), ok.body());
        assertEquals(-500L, extractLong(ok.body(), "differenceCents"));
        String notes = jdbc.queryForObject(
                "select notes from cash_shifts where id = ?", String.class, closedShiftId);
        assertTrue(notes != null && notes.contains("Faltante contado"), notes);
        String audit = jdbc.queryForObject(
                "select action from audit_log where action = 'cash.correct' order by id desc limit 1", String.class);
        assertEquals("cash.correct", audit);
    }

    @Test
    @Order(5)
    void facturaCifradaRecurrentesYExportables() throws IOException {
        byte[] pdf = "%PDF-1.4\ncontenido de factura F8\n%%EOF".getBytes(StandardCharsets.US_ASCII);
        Res uploaded = upload("/api/v1/gyms/1/media?kind=invoice", adminToken, "file", "factura.pdf",
                "application/pdf", pdf);
        assertEquals(200, uploaded.status(), uploaded.body());
        long assetId = extractLong(uploaded.body(), "id");

        String key = jdbc.queryForObject(
                "select storage_key from media_assets where id = ?", String.class, assetId);
        Path storedPath = TEMP_DIR.resolve("media").resolve(key);
        byte[] storedBytes = Files.readAllBytes(storedPath);
        String storedMarker = new String(storedBytes, StandardCharsets.ISO_8859_1);
        assertTrue(storedMarker.startsWith("OGENC1"), "El archivo en disco debe estar cifrado");
        assertFalse(storedMarker.contains("%PDF-"), "El archivo cifrado no debe exponer texto plano");

        Res streamed = get("/api/v1/gyms/1/media/" + assetId, adminToken);
        assertEquals(200, streamed.status(), streamed.body());
        assertTrue(streamed.body().contains("%PDF-1.4"), streamed.body());
        Integer accessAudit = jdbc.queryForObject("""
                select count(*) from audit_log where action = 'media.access' and entity_id = ?
                """, Integer.class, String.valueOf(assetId));
        assertTrue(accessAudit != null && accessAudit >= 1);

        Res expense = post("/api/v1/gyms/1/expenses", adminToken, """
                {"description":"Servicio F8","amountCents":45000,"supplier":"Proveedor",
                 "method":"transfer","expenseDate":"2026-12-18","invoiceAssetId":%d}
                """.formatted(assetId));
        assertEquals(200, expense.status(), expense.body());
        Res list = get("/api/v1/gyms/1/expenses?from=2026-12-01&to=2026-12-31", adminToken);
        assertEquals(200, list.status(), list.body());
        assertTrue(list.body().contains("\"invoiceAssetId\":" + assetId), list.body());

        Res recurring = post("/api/v1/gyms/1/expenses/recurring", adminToken, """
                {"description":"Alquiler F8","amountCents":55500,"dayOfMonth":1}
                """);
        assertEquals(200, recurring.status(), recurring.body());

        Res pendingBefore = get("/api/v1/gyms/1/expenses/recurring/pending", adminToken);
        assertEquals(200, pendingBefore.status(), pendingBefore.body());
        assertTrue(pendingBefore.body().contains("Alquiler F8"), pendingBefore.body());

        Res generated = post("/api/v1/gyms/1/expenses/recurring/generate", adminToken, "{}");
        assertEquals(200, generated.status(), generated.body());
        Res pendingAfter = get("/api/v1/gyms/1/expenses/recurring/pending", adminToken);
        assertEquals(200, pendingAfter.status(), pendingAfter.body());
        assertFalse(pendingAfter.body().contains("Alquiler F8"), pendingAfter.body());

        Res csv = get("/api/v1/gyms/1/reports/export?report=income&format=csv&from=2020-01-01&to=2030-01-01",
                adminToken);
        assertEquals(200, csv.status(), csv.body());
        assertTrue(csv.body().contains("Monto"), csv.body());
        assertTrue(csv.body().contains("Plan F8"), csv.body());

        Res pdfExport = get("/api/v1/gyms/1/reports/export?report=expenses&format=pdf&from=2020-01-01&to=2030-01-01",
                adminToken);
        assertEquals(200, pdfExport.status(), pdfExport.body());
        assertTrue(pdfExport.body().startsWith("%PDF-1.4"), pdfExport.body());
        assertTrue(pdfExport.body().contains("Alquiler F8"), pdfExport.body());

        Res attendanceCsv = get(
                "/api/v1/gyms/1/reports/export?report=attendance&format=csv&from=2020-01-01&to=2030-01-01",
                adminToken);
        assertEquals(200, attendanceCsv.status(), attendanceCsv.body());

        Res invalid = get("/api/v1/gyms/1/reports/export?report=unknown&format=csv", adminToken);
        assertEquals(400, invalid.status(), invalid.body());
    }

    @Test
    @Order(6)
    void bajaDeCuentaDeSocio() {
        Res created = post("/api/v1/auth/register", null, """
                {"gymId":1,"email":"borrar@demo.gym","password":"Borrar123!","firstName":"Para",
                 "lastName":"Borrar","dni":"36555444","consentAccepted":true}
                """);
        assertEquals(201, created.status(), created.body());
        long userId = extractLong(created.body(), "userId");
        String token = login("borrar@demo.gym", "Borrar123!");

        Res photo = upload("/api/v1/gyms/1/me/photos?kind=face", token, "file", "rostro.jpg",
                "image/jpeg", new byte[] { 1, 2, 3, 4 });
        assertEquals(200, photo.status(), photo.body());
        long mediaId = extractLong(photo.body(), "id");

        Res adminDelete = delete("/api/v1/gyms/1/me", adminToken);
        assertEquals(403, adminDelete.status(), adminDelete.body());

        Res deleted = delete("/api/v1/gyms/1/me", token);
        assertEquals(200, deleted.status(), deleted.body());
        assertEquals(1L, extractLong(deleted.body(), "removedMedia"));

        assertEquals(0, jdbc.queryForObject(
                "select count(*) from media_assets where id = ?", Integer.class, mediaId));
        String email = jdbc.queryForObject("select email from users where id = ?", String.class, userId);
        assertTrue(email.startsWith("deleted-"), email);
        String userStatus = jdbc.queryForObject("select status from users where id = ?", String.class, userId);
        assertEquals("deleted", userStatus);
        assertEquals(0, jdbc.queryForObject(
                "select active from gym_users where gym_id = 1 and user_id = ?", Integer.class, userId));
        assertEquals(0, jdbc.queryForObject(
                "select count(*) from refresh_tokens where user_id = ? and revoked_at is null",
                Integer.class, userId));

        Res oldLogin = post("/api/v1/auth/login", null, """
                {"email":"borrar@demo.gym","password":"Borrar123!"}
                """);
        assertEquals(401, oldLogin.status(), oldLogin.body());
        assertNotNull(jdbc.queryForObject(
                "select at from audit_log where action = 'account.delete' and user_id = ?", String.class, userId));
    }

    @Test
    @Order(7)
    void auditoriaLegibleSoloAdmin() {
        Res admin = get("/api/v1/gyms/1/audit?limit=10", adminToken);
        assertEquals(200, admin.status(), admin.body());
        assertTrue(admin.body().contains("items"), admin.body());
        Res mediaAudit = get("/api/v1/gyms/1/audit?action=media.access&limit=10", adminToken);
        assertTrue(mediaAudit.body().contains("media.access"), mediaAudit.body());

        String socioToken = login("socio@demo.gym");
        Res socio = get("/api/v1/gyms/1/audit", socioToken);
        assertEquals(403, socio.status(), socio.body());

        Res filtered = get("/api/v1/gyms/1/audit?action=cash.correct", adminToken);
        assertEquals(200, filtered.status(), filtered.body());
        assertTrue(filtered.body().contains("cash.correct"), filtered.body());
    }

    // ---------------------------------------------------------------- helpers

    private String login(String email) {
        return login(email, "Demo1234!");
    }

    private String login(String email, String password) {
        Res res = post("/api/v1/auth/login", null, """
                {"email":"%s","password":"%s"}
                """.formatted(email, password));
        assertEquals(200, res.status(), res.body());
        return extractString(res.body(), "accessToken");
    }

    private Res get(String path, String token) {
        HttpRequest.Builder builder = HttpRequest.newBuilder(uri(path))
                .timeout(Duration.ofSeconds(15))
                .GET();
        return send(authorize(builder, token).build());
    }

    private Res post(String path, String token, String json) {
        HttpRequest.Builder builder = HttpRequest.newBuilder(uri(path))
                .timeout(Duration.ofSeconds(15))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(json));
        return send(authorize(builder, token).build());
    }

    private Res delete(String path, String token) {
        HttpRequest.Builder builder = HttpRequest.newBuilder(uri(path))
                .timeout(Duration.ofSeconds(15))
                .DELETE();
        return send(authorize(builder, token).build());
    }

    private Res upload(String path, String token, String fieldName, String filename, String mime, byte[] content) {
        String boundary = "----opengymF8Boundary";
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try {
            out.write(("--" + boundary + "\r\n").getBytes(StandardCharsets.UTF_8));
            out.write(("Content-Disposition: form-data; name=\"" + fieldName + "\"; filename=\"" + filename
                    + "\"\r\n").getBytes(StandardCharsets.UTF_8));
            out.write(("Content-Type: " + mime + "\r\n\r\n").getBytes(StandardCharsets.UTF_8));
            out.write(content);
            out.write(("\r\n--" + boundary + "--\r\n").getBytes(StandardCharsets.UTF_8));
        } catch (IOException error) {
            throw new RuntimeException(error);
        }
        HttpRequest.Builder builder = HttpRequest.newBuilder(uri(path))
                .timeout(Duration.ofSeconds(15))
                .header("Content-Type", "multipart/form-data; boundary=" + boundary)
                .POST(HttpRequest.BodyPublishers.ofByteArray(out.toByteArray()));
        return send(authorize(builder, token).build());
    }

    private HttpRequest.Builder authorize(HttpRequest.Builder builder, String token) {
        if (token != null) {
            builder.header("Authorization", "Bearer " + token);
        }
        return builder;
    }

    private URI uri(String path) {
        return URI.create("http://localhost:" + port + path);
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
        Matcher matcher = Pattern.compile("\"" + field + "\"\\s*:\\s*\"((?:[^\"\\\\]|\\\\.)*)\"").matcher(json);
        assertTrue(matcher.find(), "No se encontro '" + field + "' en " + json);
        return matcher.group(1);
    }

    private static long extractLong(String json, String field) {
        Matcher matcher = Pattern.compile("\"" + field + "\"\\s*:\\s*(-?\\d+)").matcher(json);
        assertTrue(matcher.find(), "No se encontro '" + field + "' en " + json);
        return Long.parseLong(matcher.group(1));
    }

    private static Path createTempDir() {
        try {
            return Files.createTempDirectory("opengym-f8-test");
        } catch (IOException error) {
            throw new ExceptionInInitializerError(error);
        }
    }
}
