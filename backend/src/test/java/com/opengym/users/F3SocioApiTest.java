package com.opengym.users;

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
 * F3: autoservicio del socio contra la API (perfil, historia clinica, fotos
 * face/profile, consentimiento, scoping de endpoints compartidos y aislamiento).
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class F3SocioApiTest {

    private static final String PASSWORD = "Demo1234!";
    private static final Path TEMP_DIR = createTempDir();

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        String db = TEMP_DIR.resolve("app.db").toAbsolutePath().toString().replace('\\', '/');
        registry.add("spring.datasource.url", () -> "jdbc:sqlite:" + db);
        registry.add("app.storage.root", () -> TEMP_DIR.resolve("media").toAbsolutePath().toString());
        registry.add("app.catalog.seed-on-start", () -> "false");
        registry.add("app.demo.seed", () -> "true");
    }

    @LocalServerPort
    private int port;

    @Autowired
    private JdbcTemplate jdbc;

    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();

    private String adminToken;
    private String socioToken;
    private String otherSocioToken;
    private long socioId;
    private long otherSocioId;

    record Res(int status, String body) {
    }

    @BeforeAll
    void setUp() {
        adminToken = login("admin@demo.gym");
        socioToken = login("socio@demo.gym");
        socioId = me(socioToken);

        Res created = post("/api/v1/gyms/1/users", adminToken, """
                {"email":"socio3@demo.gym","password":"Demo1234!","firstName":"Otro","lastName":"Socio",
                 "dni":"30999666","role":"SOCIO"}
                """);
        assertEquals(200, created.status(), created.body());
        otherSocioId = extractLong(created.body(), "userId");
        otherSocioToken = login("socio3@demo.gym");
    }

    @Test
    @Order(1)
    void socioLeeYActualizaSuPerfil() {
        Res me = get("/api/v1/gyms/1/me", socioToken);
        assertEquals(200, me.status(), me.body());
        assertTrue(me.body().contains("socio@demo.gym"), me.body());

        Res patch = patch("/api/v1/gyms/1/me", socioToken, """
                {"firstName":"SocioEditado","lastName":"Demo","phone":"1155550000","birthDate":"1990-05-04"}
                """);
        assertEquals(200, patch.status(), patch.body());
        assertTrue(patch.body().contains("SocioEditado"), patch.body());
        assertTrue(patch.body().contains("1155550000"), patch.body());
        assertEquals("SocioEditado",
                jdbc.queryForObject("select first_name from users where id = ?", String.class, socioId));
        assertTrue(auditCount("profile.update") > 0);
    }

    @Test
    @Order(2)
    void socioLeeYActualizaHistoriaClinica() {
        Res put = put("/api/v1/gyms/1/me/medical", socioToken, """
                {"medicalConditions":"  Asma leve  ","medications":"Salbutamol","allergies":"Polen",
                 "medicalNotes":"Usar inhalador antes de cardio"}
                """);
        assertEquals(200, put.status(), put.body());
        assertEquals("Asma leve", extractString(put.body(), "medicalConditions"));
        assertNotNull(extractString(put.body(), "medicalUpdatedAt"));

        Res get = get("/api/v1/gyms/1/me/medical", socioToken);
        assertEquals(200, get.status(), get.body());
        assertTrue(get.body().contains("Salbutamol"), get.body());
        assertEquals(1, auditCount("medical.update"));

        Res other = get("/api/v1/gyms/1/me/medical", otherSocioToken);
        assertEquals(200, other.status(), other.body());
        assertFalse(other.body().contains("Salbutamol"), other.body());
    }

    @Test
    @Order(3)
    void socioSubeFotoPerfilYFaceSinExponerlaAOtroSocio() {
        Res upload = upload("/api/v1/gyms/1/me/photos?kind=profile", socioToken, "image/jpeg",
                new byte[] { (byte) 0xFF, (byte) 0xD8, (byte) 0xFF, (byte) 0xD9 });
        assertEquals(200, upload.status(), upload.body());
        long profilePhotoId = extractLong(upload.body(), "id");

        Res profile = get("/api/v1/gyms/1/me", socioToken);
        assertTrue(profile.body().contains("\"photoAssetId\":" + profilePhotoId), profile.body());

        Res face = upload("/api/v1/gyms/1/me/photos?kind=face", socioToken, "image/png",
                new byte[] { (byte) 0x89, 'P', 'N', 'G' });
        assertEquals(200, face.status(), face.body());
        long faceId = extractLong(face.body(), "id");

        Res list = get("/api/v1/gyms/1/me/photos", socioToken);
        assertEquals(200, list.status(), list.body());
        assertTrue(list.body().contains("\"faceCount\":1"), list.body());
        assertTrue(list.body().contains("\"maxFacePhotos\":5"), list.body());

        Res ownStream = get("/api/v1/gyms/1/media/" + faceId, socioToken);
        assertEquals(200, ownStream.status(), ownStream.body());

        Res otherStream = get("/api/v1/gyms/1/media/" + faceId, otherSocioToken);
        assertEquals(403, otherStream.status(), otherStream.body());
        Res otherDelete = delete("/api/v1/gyms/1/me/photos/" + faceId, otherSocioToken);
        assertEquals(404, otherDelete.status(), otherDelete.body());

        Res reasons = get("/api/v1/gyms/1/me", socioToken);
        assertNotNull(extractString(reasons.body(), "consentAt"));
    }

    @Test
    @Order(4)
    void maximoCincoFotosFaciales() {
        for (int i = 0; i < 4; i++) {
            Res face = upload("/api/v1/gyms/1/me/photos?kind=face", socioToken, "image/jpeg",
                    new byte[] { (byte) 0xFF, (byte) 0xD8, (byte) 0xFF, (byte) 0xD9 });
            assertEquals(200, face.status(), face.body());
        }
        Res sixth = upload("/api/v1/gyms/1/me/photos?kind=face", socioToken, "image/jpeg",
                new byte[] { (byte) 0xFF, (byte) 0xD8, (byte) 0xFF, (byte) 0xD9 });
        assertEquals(400, sixth.status(), sixth.body());
    }

    @Test
    @Order(5)
    void retirarConsentimientoBorraFotosFaciales() {
        Res withdraw = post("/api/v1/gyms/1/me/consent/withdraw", socioToken, "{}");
        assertEquals(200, withdraw.status(), withdraw.body());
        assertEquals(0L, (long) jdbc.queryForObject(
                "select count(*) from media_assets where gym_id = 1 and created_by = ? and kind = 'face'",
                Long.class, socioId));
        assertTrue(auditCount("consent.withdraw") > 0);
        // El consentimiento queda nulo y el socio pasa a pending_photos; la foto de perfil sigue.
        Res me = get("/api/v1/gyms/1/me", socioToken);
        assertTrue(me.body().contains("\"consentAt\":null"), me.body());
        assertTrue(me.body().contains("\"status\":\"pending_photos\""), me.body());
        assertTrue(me.body().contains("\"photoAssetId\":"), me.body());
    }

    @Test
    @Order(6)
    void socioSoloVeSusPropiosDatosEnEndpointsCompartidos() {
        assertEquals(403, get("/api/v1/gyms/1/members/" + otherSocioId, socioToken).status());
        assertEquals(200, get("/api/v1/gyms/1/members/" + socioId, socioToken).status());
        assertEquals(403, get("/api/v1/gyms/1/attendance/members/" + otherSocioId, socioToken).status());
        assertEquals(200, get("/api/v1/gyms/1/attendance/members/" + socioId, socioToken).status());
        assertEquals(403, get("/api/v1/gyms/1/attendance/occupancy", socioToken).status());
        assertEquals(403, get("/api/v1/gyms/1/attendance/today", socioToken).status());
        assertEquals(403, get("/api/v1/gyms/1/access/attempts", socioToken).status());
        assertEquals(403, get("/api/v1/gyms/1/users", socioToken).status());
        assertEquals(403, get("/api/v1/gyms/1/members", socioToken).status());

        // Pagos: aunque pida otro userId, solo devuelve los propios.
        jdbc.update("insert into payments (gym_id, user_id, amount_cents, method, status, created_by, created_at)"
                + " values (1, 2, 5000, 'cash', 'approved', 2, '2026-12-18T10:00:00Z')");
        Res payments = get("/api/v1/gyms/1/payments?userId=2", socioToken);
        assertEquals(200, payments.status(), payments.body());
        assertFalse(payments.body().contains("\"userId\":2"), payments.body());
        assertTrue(payments.body().contains("\"items\":[]"), payments.body());

        // Asignaciones: solo las propias, ignorando trainerUserId.
        assertEquals(200, post("/api/v1/gyms/1/trainer-assignments", adminToken,
                "{\"trainerUserId\":4,\"socioUserId\":" + socioId + "}").status());
        assertEquals(200, post("/api/v1/gyms/1/trainer-assignments", adminToken,
                "{\"trainerUserId\":4,\"socioUserId\":" + otherSocioId + "}").status());
        Res assignments = get("/api/v1/gyms/1/trainer-assignments?trainerUserId=4", socioToken);
        assertEquals(200, assignments.status(), assignments.body());
        assertTrue(assignments.body().contains("\"socioUserId\":" + socioId), assignments.body());
        assertFalse(assignments.body().contains("\"socioUserId\":" + otherSocioId), assignments.body());
    }

    @Test
    @Order(7)
    void socioNoCierraNiRegistraSeriesDeSesionAjena() {
        Res session = post("/api/v1/gyms/1/workout-sessions", adminToken,
                "{\"socioUserId\":" + otherSocioId + "}");
        assertEquals(200, session.status(), session.body());
        long sessionId = extractLong(session.body(), "sessionId");

        Res finish = post("/api/v1/gyms/1/workout-sessions/" + sessionId + "/finish", socioToken, "{}");
        assertEquals(403, finish.status(), finish.body());

        Res set = post("/api/v1/gyms/1/workout-sessions/" + sessionId + "/sets", socioToken,
                "{\"setNumber\":1,\"reps\":10,\"weightKg\":20}");
        assertEquals(403, set.status(), set.body());

        assertEquals(403, get("/api/v1/gyms/1/socios/" + otherSocioId + "/progress", socioToken).status());

        // El dueño de la sesión si puede registrar y cerrar.
        Res ownSet = post("/api/v1/gyms/1/workout-sessions/" + sessionId + "/sets", otherSocioToken,
                "{\"setNumber\":1,\"reps\":10,\"weightKg\":20,\"rpe\":8,\"done\":true}");
        assertEquals(200, ownSet.status(), ownSet.body());
        Res ownFinish = post("/api/v1/gyms/1/workout-sessions/" + sessionId + "/finish", otherSocioToken,
                "{\"notes\":\"ok\"}");
        assertEquals(200, ownFinish.status(), ownFinish.body());
    }

    @Test
    @Order(8)
    void ginmasioAjenoSigueBloqueadoParaElSocio() {
        assertEquals(403, get("/api/v1/gyms/2/me", socioToken).status());
        assertEquals(403, get("/api/v1/gyms/2/me/photos", socioToken).status());
    }

    private long auditCount(String action) {
        Long count = jdbc.queryForObject(
                "select count(*) from audit_log where gym_id = 1 and action = ?", Long.class, action);
        return count == null ? 0 : count;
    }

    private String login(String email) {
        HttpRequest request = HttpRequest.newBuilder(uri("/api/v1/auth/login"))
                .timeout(Duration.ofSeconds(15))
                .header("Content-Type", "application/json")
                .header("X-Client", "mobile")
                .POST(HttpRequest.BodyPublishers.ofString(
                        "{\"email\":\"" + email + "\",\"password\":\"" + PASSWORD + "\",\"device\":\"test\"}"))
                .build();
        Res res = send(request);
        assertEquals(200, res.status(), "login " + email + ": " + res.body());
        return extractString(res.body(), "accessToken");
    }

    private long me(String token) {
        Res res = get("/api/v1/auth/me", token);
        assertEquals(200, res.status(), res.body());
        return extractLong(res.body(), "userId");
    }

    private Res get(String path, String token) {
        HttpRequest.Builder builder = HttpRequest.newBuilder(uri(path))
                .timeout(Duration.ofSeconds(15))
                .GET();
        return send(authorize(builder, token).build());
    }

    private Res delete(String path, String token) {
        HttpRequest.Builder builder = HttpRequest.newBuilder(uri(path))
                .timeout(Duration.ofSeconds(15))
                .DELETE();
        return send(authorize(builder, token).build());
    }

    private Res post(String path, String token, String json) {
        HttpRequest.Builder builder = HttpRequest.newBuilder(uri(path))
                .timeout(Duration.ofSeconds(15))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(json));
        return send(authorize(builder, token).build());
    }

    private Res patch(String path, String token, String json) {
        HttpRequest.Builder builder = HttpRequest.newBuilder(uri(path))
                .timeout(Duration.ofSeconds(15))
                .header("Content-Type", "application/json")
                .method("PATCH", HttpRequest.BodyPublishers.ofString(json));
        return send(authorize(builder, token).build());
    }

    private Res put(String path, String token, String json) {
        HttpRequest.Builder builder = HttpRequest.newBuilder(uri(path))
                .timeout(Duration.ofSeconds(15))
                .header("Content-Type", "application/json")
                .PUT(HttpRequest.BodyPublishers.ofString(json));
        return send(authorize(builder, token).build());
    }

    private Res upload(String path, String token, String mime, byte[] content) {
        String boundary = "----opengymTestBoundary";
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try {
            out.write(("--" + boundary + "\r\n").getBytes(StandardCharsets.UTF_8));
            out.write("Content-Disposition: form-data; name=\"file\"; filename=\"foto.bin\"\r\n"
                    .getBytes(StandardCharsets.UTF_8));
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
        Matcher matcher = Pattern.compile("\"" + field + "\"\\s*:\\s*(\\d+)").matcher(json);
        assertTrue(matcher.find(), "No se encontro '" + field + "' en " + json);
        return Long.parseLong(matcher.group(1));
    }

    private static Path createTempDir() {
        try {
            return Files.createTempDirectory("opengym-f3-test");
        } catch (IOException error) {
            throw new ExceptionInInitializerError(error);
        }
    }
}
