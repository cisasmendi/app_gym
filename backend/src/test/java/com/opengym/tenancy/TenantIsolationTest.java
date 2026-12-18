package com.opengym.tenancy;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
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
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/**
 * Test de aislamiento multi-tenant (criterio de aceptacion F0, plan-saas 5.3):
 * un usuario de la sede A no puede leer ni escribir nada de la sede B,
 * ni por ruta ni por parametro.
 *
 * Arranca el backend completo contra una base SQLite temporal con los datos demo
 * (seed apagado de catalogo para no demorar el arranque).
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class TenantIsolationTest {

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

    @Autowired
    private PasswordEncoder passwordEncoder;

    private final HttpClient http = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(10))
            .build();

    private String ownerToken;
    private String adminToken;
    private String managerToken;
    private String trainerToken;
    private String socioToken;
    private String manager2Token;
    private String otherOwnerToken;
    private long gym2Id;
    private long socio2Id;
    private long managerGym1Id;
    private long socioGym1Id;

    record Res(int status, String body) {
    }

    @BeforeAll
    void seedTwoTenants() {
        ownerToken = login("owner@demo.gym");
        adminToken = login("admin@demo.gym");
        managerToken = login("manager@demo.gym");
        trainerToken = login("trainer@demo.gym");
        socioToken = login("socio@demo.gym");

        managerGym1Id = me(managerToken);
        socioGym1Id = me(socioToken);

        // Owner 1 crea la segunda sede de su owner
        Res gym = post("/api/v1/owners/1/gyms", ownerToken, """
                {"name":"Sede Norte","slug":"norte","timezone":"America/Argentina/Buenos_Aires"}
                """);
        assertEquals(200, gym.status(), gym.body());
        gym2Id = extractLong(gym.body(), "id");

        // Usuarios propios de la sede 2
        Res manager2 = post("/api/v1/gyms/" + gym2Id + "/users", ownerToken, """
                {"email":"manager2@demo.gym","password":"Demo1234!","firstName":"Marta","lastName":"Norte",
                 "dni":"30999888","role":"MANAGER"}
                """);
        assertEquals(200, manager2.status(), manager2.body());
        manager2Token = login("manager2@demo.gym");

        Res socio2 = post("/api/v1/gyms/" + gym2Id + "/users", ownerToken, """
                {"email":"socio2@demo.gym","password":"Demo1234!","firstName":"Sonia","lastName":"Norte",
                 "dni":"30999777","role":"SOCIO"}
                """);
        assertEquals(200, socio2.status(), socio2.body());
        socio2Id = extractLong(socio2.body(), "userId");

        // Segundo owner con su propia sede (insertado directo: no hay endpoint de alta de owners)
        String now = Instant.now().toString();
        jdbc.update("insert into owners (name, slug, status, created_at) values (?, ?, 'active', ?)",
                "Otro Gimnasio", "otro", now);
        long owner2Id = jdbc.queryForObject("select id from owners where slug = ?", Long.class, "otro");
        jdbc.update("insert into users (email, password_hash, first_name, last_name, status, failed_attempts, created_at)"
                + " values (?, ?, ?, ?, 'active', 0, ?)",
                "owner2@other.gym", passwordEncoder.encode(PASSWORD), "Otro", "Owner", now);
        long owner2UserId = jdbc.queryForObject("select id from users where email = ?", Long.class,
                "owner2@other.gym");
        jdbc.update("insert into owner_users (owner_id, user_id, role, created_at) values (?, ?, 'OWNER', ?)",
                owner2Id, owner2UserId, now);
        jdbc.update("insert into gyms (owner_id, name, slug, created_at) values (?, ?, ?, ?)",
                owner2Id, "Sede Ajena", "ajena", now);
        otherOwnerToken = login("owner2@other.gym");
    }

    @Test
    @Order(1)
    void sinTokenDevuelve401() {
        assertEquals(401, get("/api/v1/gyms/1/users", null).status());
    }

    @Test
    @Order(2)
    void adminDeGym1AccedeASuPropiaSede() {
        assertEquals(200, get("/api/v1/gyms/1/users", adminToken).status());
        assertEquals(200, get("/api/v1/gyms/1/reports/dashboard", adminToken).status());
        assertEquals(200, get("/api/v1/gyms/1/payments", adminToken).status());
    }

    @Test
    @Order(3)
    void adminDeGym1NoPuedeLeerNadaDeGym2() {
        for (String path : tenantReadPaths()) {
            Res res = get("/api/v1/gyms/" + gym2Id + path, adminToken);
            assertEquals(403, res.status(), "GET " + path + " -> " + res.body());
        }
    }

    @Test
    @Order(4)
    void managerDeGym2NoPuedeLeerNadaDeGym1() {
        for (String path : tenantReadPaths()) {
            Res res = get("/api/v1/gyms/1" + path, manager2Token);
            assertEquals(403, res.status(), "GET " + path + " -> " + res.body());
        }
    }

    @Test
    @Order(5)
    void managerDeGym2NoPuedeEscribirEnGym1() {
        Res plan = post("/api/v1/gyms/1/plans", manager2Token,
                "{\"name\":\"Plan intruso\",\"priceCents\":100}");
        assertEquals(403, plan.status(), plan.body());

        Res user = post("/api/v1/gyms/1/users", manager2Token, """
                {"email":"intruso@demo.gym","password":"Demo1234!","role":"SOCIO"}
                """);
        assertEquals(403, user.status(), user.body());

        Res category = post("/api/v1/gyms/1/expense-categories", manager2Token,
                "{\"name\":\"Categoria intrusa\"}");
        assertEquals(403, category.status(), category.body());

        // Nada de lo intentado quedo persistido en gym 1
        Integer plans = jdbc.queryForObject(
                "select count(*) from plans where gym_id = 1 and name = 'Plan intruso'", Integer.class);
        assertEquals(0, plans);
        Integer usuarios = jdbc.queryForObject(
                "select count(*) from users where email = 'intruso@demo.gym'", Integer.class);
        assertEquals(0, usuarios);
    }

    @Test
    @Order(6)
    void ownerAccedeATodasSusSedes() {
        Res users = get("/api/v1/gyms/" + gym2Id + "/users", ownerToken);
        assertEquals(200, users.status(), users.body());

        Res gyms = get("/api/v1/owners/1/gyms", ownerToken);
        assertEquals(200, gyms.status(), gyms.body());
        assertTrue(gyms.body().contains("\"slug\":\"norte\""), gyms.body());
    }

    @Test
    @Order(7)
    void datosDeSocioDeGym2NoVisiblesDesdeGym1() {
        // Por parametro: el socio de gym 2 no existe para gym 1
        Res member = get("/api/v1/gyms/1/members/" + socio2Id, adminToken);
        assertEquals(404, member.status(), member.body());

        Res list = get("/api/v1/gyms/1/members", adminToken);
        assertEquals(200, list.status(), list.body());
        assertFalse(list.body().contains("socio2@demo.gym"), list.body());

        // El socio de gym 2 no puede leer gimnasio ajeno
        assertEquals(403, get("/api/v1/gyms/1/members/" + socioGym1Id, login("socio2@demo.gym")).status());
    }

    @Test
    @Order(8)
    void otroOwnerNoPuedeAccederASedesAjenas() {
        assertEquals(403, get("/api/v1/owners/1/gyms", otherOwnerToken).status());
        assertEquals(403, get("/api/v1/gyms/1/users", otherOwnerToken).status());
        assertEquals(403, get("/api/v1/gyms/" + gym2Id + "/users", otherOwnerToken).status());
        // Su propia sede si
        assertEquals(200, get("/api/v1/owners/2/gyms", otherOwnerToken).status());
        assertEquals(403, get("/api/v1/owners/2/gyms", ownerToken).status());
    }

    @Test
    @Order(9)
    void rolInsuficienteDentroDeLaPropiaSede() {
        Res plan = post("/api/v1/gyms/1/plans", socioToken,
                "{\"name\":\"Plan socio\",\"priceCents\":100}");
        assertEquals(403, plan.status(), plan.body());

        Res category = post("/api/v1/gyms/1/expense-categories", trainerToken,
                "{\"name\":\"Categoria trainer\"}");
        assertEquals(403, category.status(), category.body());
    }

    @Test
    @Order(10)
    void usuarioDesactivadoPierdeAccesoAlInstante() {
        try {
            Res off = post("/api/v1/gyms/1/users/" + managerGym1Id + "/deactivate", adminToken, "{}");
            assertEquals(200, off.status(), off.body());

            // El access token sigue vigente, pero el filtro revalida contra gym_users
            Res blocked = get("/api/v1/gyms/1/users", managerToken);
            assertEquals(403, blocked.status(), blocked.body());
        } finally {
            Res on = post("/api/v1/gyms/1/users/" + managerGym1Id + "/activate", adminToken, "{}");
            assertEquals(200, on.status(), on.body());
        }
        assertEquals(200, get("/api/v1/gyms/1/users", managerToken).status());
    }

    private String[] tenantReadPaths() {
        return new String[] {
                "/users",
                "/plans",
                "/members",
                "/payments",
                "/reports/dashboard",
                "/expenses",
                "/attendance/today",
                "/exercises",
                "/routines",
                "/trainers"
        };
    }

    // --- helpers ---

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

    private Res post(String path, String token, String json) {
        HttpRequest.Builder builder = HttpRequest.newBuilder(uri(path))
                .timeout(Duration.ofSeconds(15))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(json));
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
        Matcher matcher = Pattern.compile("\"" + field + "\"\\s*:\\s*\"([^\"]+)\"").matcher(json);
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
            return Files.createTempDirectory("opengym-tenant-test");
        } catch (IOException error) {
            throw new ExceptionInInitializerError(error);
        }
    }
}
