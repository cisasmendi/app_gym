package com.opengym.mp;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import com.opengym.tenancy.TenantContext;
import com.opengym.util.Dates;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

/**
 * Mercado Pago por owner (cuenta del gimnasio). Tokens cifrados y refresco automatico
 * (ver {@link MercadoPagoService}). Flujo OAuth: connect-url -> callback con code/state.
 * Webhook con verificacion de firma x-signature. La carga manual (PUT) queda como fallback.
 */
@RestController
@RequestMapping("/api/v1")
public class MercadoPagoController {

    public record ConnectionRequest(String accessToken, String refreshToken, String mpUserId, Boolean liveMode) {
    }

    public record WebhookRequest(String type, String externalReference, String status, String paymentId) {
    }

    public record OAuthCallbackRequest(String code, String state) {
    }

    private final JdbcTemplate jdbc;
    private final MercadoPagoService mp;
    private final String apiBase;
    private final String backofficeUrl;
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();

    public MercadoPagoController(JdbcTemplate jdbc, MercadoPagoService mp,
            @Value("${app.mp.api-base:https://api.mercadopago.com}") String apiBase,
            @Value("${app.web.backoffice-url:http://localhost:5173}") String backofficeUrl) {
        this.jdbc = jdbc;
        this.mp = mp;
        this.apiBase = apiBase;
        this.backofficeUrl = backofficeUrl;
    }

    @GetMapping("/owners/{ownerId}/mercadopago")
    public Map<String, Object> status() {
        return mp.status(TenantContext.require().ownerId());
    }

    /** Inicia OAuth: devuelve la URL de autorizacion de Mercado Pago con state firmado. */
    @GetMapping("/owners/{ownerId}/mercadopago/connect-url")
    public Map<String, Object> connectUrl() {
        TenantContext.Tenant tenant = TenantContext.require();
        return mp.authorizationUrl(tenant.ownerId(), tenant.userId());
    }

    /** Callback OAuth: canjea code por tokens (access + refresh cifrados). */
    @PostMapping("/owners/{ownerId}/mercadopago/oauth/callback")
    public Map<String, Object> oauthCallback(@RequestBody OAuthCallbackRequest request) {
        long ownerId = TenantContext.require().ownerId();
        if (request == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Faltan code y state");
        }
        return mp.exchangeCode(ownerId, request.code(), request.state());
    }

    /** Conexion manual (fallback si no hay credenciales OAuth de app). */
    @PutMapping("/owners/{ownerId}/mercadopago")
    public Map<String, Object> connect(@RequestBody ConnectionRequest request) {
        long ownerId = TenantContext.require().ownerId();
        if (request == null || request.accessToken() == null || request.accessToken().isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "accessToken es obligatorio");
        }
        mp.saveTokens(ownerId, new MercadoPagoService.OAuthTokens(
                request.accessToken().trim(), request.refreshToken(), request.mpUserId(),
                request.liveMode() != null && request.liveMode(), null));
        return Map.of("connected", true);
    }

    @DeleteMapping("/owners/{ownerId}/mercadopago")
    public Map<String, Object> disconnect() {
        long ownerId = TenantContext.require().ownerId();
        jdbc.update("delete from mp_connections where owner_id = ?", ownerId);
        return Map.of("connected", false);
    }

    @PostMapping("/owners/{ownerId}/payments/{paymentId}/mercadopago/preference")
    public Map<String, Object> preference(@PathVariable("ownerId") long ownerId,
            @PathVariable("paymentId") long paymentId) {

        TenantContext.require().ownerId();
        Map<String, Object> payment = findPayment(ownerId, paymentId);
        return createPreference(ownerId, paymentId, payment);
    }

    /** HU-09: el socio o el staff genera la preferencia de un pago pendiente de su sede. */
    @PostMapping("/gyms/{gymId}/payments/{paymentId}/mercadopago/preference")
    public Map<String, Object> preferenceForGym(@PathVariable("gymId") long gymId,
            @PathVariable("paymentId") long paymentId) {
        long tenantGymId = TenantContext.requireGymId();
        Long actor = TenantContext.requireUserId();
        List<Map<String, Object>> rows = jdbc.query("""
                select p.id, p.user_id, p.amount_cents, p.method, p.status, pl.name as plan_name,
                       g.owner_id
                from payments p
                join gyms g on g.id = p.gym_id
                left join plans pl on pl.id = p.plan_id
                where p.id = ? and p.gym_id = ?""",
                (rs, i) -> {
                    Map<String, Object> row = new LinkedHashMap<>();
                    row.put("id", rs.getLong("id"));
                    row.put("userId", rs.getLong("user_id"));
                    row.put("amount_cents", rs.getLong("amount_cents"));
                    row.put("method", rs.getString("method"));
                    row.put("status", rs.getString("status"));
                    row.put("plan_name", rs.getString("plan_name"));
                    row.put("ownerId", rs.getLong("owner_id"));
                    return row;
                }, paymentId, tenantGymId);
        if (rows.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Pago inexistente");
        }
        Map<String, Object> payment = rows.get(0);
        if ("SOCIO".equals(TenantContext.role())
                && ((Number) payment.get("userId")).longValue() != actor) {
            throw new TenantContext.ForbiddenException("Un socio solo puede pagar sus propios cobros");
        }
        long ownerId = ((Number) payment.get("ownerId")).longValue();
        return createPreference(ownerId, paymentId, payment);
    }

    private Map<String, Object> createPreference(long ownerId, long paymentId, Map<String, Object> payment) {
        if (!"pending".equals(payment.get("status")) || !"mercadopago".equals(payment.get("method"))) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "El pago no está pendiente de Mercado Pago");
        }
        String token = mp.accessToken(ownerId);
        String planName = (String) payment.get("plan_name");
        long amount = ((Number) payment.get("amount_cents")).longValue();

        Map<String, Object> item = new LinkedHashMap<>();
        item.put("title", planName == null ? "Cuota gimnasio" : planName);
        item.put("quantity", 1);
        item.put("unit_price", amount / 100.0);
        item.put("currency_id", "ARS");
        Map<String, Object> preference = new LinkedHashMap<>();
        preference.put("items", List.of(item));
        preference.put("external_reference", String.valueOf(paymentId));
        preference.put("back_urls", Map.of("success", backofficeUrl + "/pagos?estado=ok",
                "failure", backofficeUrl + "/pagos?estado=error",
                "pending", backofficeUrl + "/pagos?estado=pendiente"));
        preference.put("auto_return", "approved");

        Map<String, Object> response = postJson("/checkout/preferences", token, preference);
        Object initPoint = response.get("init_point");
        if (initPoint != null) {
            jdbc.update("update payments set provider = 'mercadopago', provider_ref = ? where id = ?",
                    String.valueOf(response.get("id")), paymentId);
        }
        return Map.of("preferenceId", String.valueOf(response.getOrDefault("id", "")),
                "initPoint", initPoint == null ? "" : initPoint.toString());
    }

    @PostMapping("/webhooks/mercadopago")
    public Map<String, Object> webhook(@RequestBody WebhookRequest request,
            @RequestHeader(name = "x-signature", required = false) String signature,
            @RequestHeader(name = "x-request-id", required = false) String requestId) {
        if (request == null || request.externalReference() == null) {
            return Map.of("ok", true, "ignored", true);
        }
        if (!mp.verifyWebhookSignature(signature, requestId, request.externalReference())) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Firma de webhook inválida");
        }
        long paymentId;
        try {
            paymentId = Long.parseLong(request.externalReference());
        } catch (NumberFormatException e) {
            return Map.of("ok", true, "ignored", true);
        }
        List<Map<String, Object>> rows = jdbc.query(
                "select id, status, provider_ref from payments where id = ? and method = 'mercadopago'",
                (rs, i) -> Map.of("id", rs.getLong("id"), "status", rs.getString("status"),
                        "providerRef", String.valueOf(rs.getObject("provider_ref"))),
                paymentId);
        if (rows.isEmpty()) {
            return Map.of("ok", true, "ignored", true);
        }
        String status = request.status() == null ? "approved" : request.status();
        if ("approved".equals(status)) {
            jdbc.update("""
                    update payments set status = 'approved', provider_ref = coalesce(?, provider_ref),
                      provider = 'mercadopago' where id = ? and status = 'pending'""",
                    request.paymentId(), paymentId);
            activateMembership(paymentId);
        } else if ("rejected".equals(status) || "cancelled".equals(status)) {
            jdbc.update("update payments set status = 'rejected' where id = ? and status = 'pending'", paymentId);
        }
        return Map.of("ok", true, "paymentId", paymentId, "status", status);
    }

    /** Un pago aprobado por MP se convierte en membresia vigente (misma regla de apilado). */
    private void activateMembership(long paymentId) {
        List<Map<String, Object>> rows = jdbc.query("""
                select gym_id, user_id, plan_id, membership_id, created_at from payments
                where id = ? and membership_id is null""",
                (rs, i) -> {
                    Map<String, Object> row = new LinkedHashMap<>();
                    row.put("gymId", rs.getLong("gym_id"));
                    row.put("userId", rs.getLong("user_id"));
                    row.put("planId", rs.getObject("plan_id"));
                    row.put("createdAt", rs.getString("created_at"));
                    return row;
                }, paymentId);
        if (rows.isEmpty()) {
            return;
        }
        Map<String, Object> payment = rows.get(0);
        long gymId = ((Number) payment.get("gymId")).longValue();
        long userId = ((Number) payment.get("userId")).longValue();
        Object planId = payment.get("planId");
        if (planId == null) {
            return;
        }

        List<Map<String, Object>> current = jdbc.query("""
                select id, starts_on, ends_on from memberships
                where gym_id = ? and user_id = ? and status = 'active' order by ends_on desc limit 1""",
                (rs, i) -> Map.of("id", rs.getLong("id"), "startsOn", rs.getString("starts_on"),
                        "endsOn", rs.getString("ends_on")),
                gymId, userId);
        String today = Dates.today();
        boolean renewing = !current.isEmpty()
                && ((String) current.get(0).get("endsOn")).compareTo(today) >= 0;
        String startsOn = renewing ? (String) current.get(0).get("startsOn") : today;
        String endsOn = Dates.addMonths(renewing ? (String) current.get(0).get("endsOn") : today, 1);
        String prevEnds = renewing ? (String) current.get(0).get("endsOn") : null;

        long membershipId;
        int wasCreated = 0;
        if (!current.isEmpty()) {
            membershipId = ((Number) current.get(0).get("id")).longValue();
            jdbc.update("update memberships set plan_id = ?, ends_on = ?, version = version + 1 where id = ?",
                    ((Number) planId).longValue(), endsOn, membershipId);
        } else {
            var keys = new org.springframework.jdbc.support.GeneratedKeyHolder();
            jdbc.update(connection -> {
                var ps = connection.prepareStatement("""
                        insert into memberships (gym_id, user_id, plan_id, starts_on, ends_on, status, created_at)
                        values (?, ?, ?, ?, ?, 'active', ?)""", new String[] { "id" });
                ps.setLong(1, gymId);
                ps.setLong(2, userId);
                ps.setLong(3, ((Number) planId).longValue());
                ps.setString(4, startsOn);
                ps.setString(5, endsOn);
                ps.setString(6, Dates.now());
                return ps;
            }, keys);
            membershipId = keys.getKey() == null ? -1 : keys.getKey().longValue();
            wasCreated = 1;
        }
        jdbc.update("""
                update payments set membership_id = ?, membership_prev_ends = ?, membership_was_created = ?
                where id = ?""", membershipId, prevEnds, wasCreated, paymentId);
    }

    private Map<String, Object> findPayment(long ownerId, long paymentId) {
        List<Map<String, Object>> rows = jdbc.query("""
                select p.id, p.amount_cents, p.method, p.status, pl.name as plan_name
                from payments p
                join gyms g on g.id = p.gym_id
                left join plans pl on pl.id = p.plan_id
                where p.id = ? and g.owner_id = ?""",
                (rs, i) -> {
                    Map<String, Object> row = new LinkedHashMap<>();
                    row.put("id", rs.getLong("id"));
                    row.put("amount_cents", rs.getLong("amount_cents"));
                    row.put("method", rs.getString("method"));
                    row.put("status", rs.getString("status"));
                    row.put("plan_name", rs.getString("plan_name"));
                    return row;
                }, paymentId, ownerId);
        if (rows.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Pago inexistente para este owner");
        }
        return rows.get(0);
    }

    private Map<String, Object> postJson(String path, String token, Map<String, Object> body) {
        try {
            String json = new tools.jackson.databind.json.JsonMapper().writeValueAsString(body);
            HttpRequest request = HttpRequest.newBuilder(URI.create(apiBase + path))
                    .header("Authorization", "Bearer " + token)
                    .header("Content-Type", "application/json")
                    .timeout(Duration.ofSeconds(20))
                    .POST(HttpRequest.BodyPublishers.ofString(json))
                    .build();
            HttpResponse<String> response = http.send(request, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() >= 400) {
                throw new ResponseStatusException(HttpStatus.BAD_GATEWAY,
                        "Mercado Pago respondió " + response.statusCode() + ": " + response.body());
            }
            return new tools.jackson.databind.json.JsonMapper().readValue(response.body(),
                    new tools.jackson.core.type.TypeReference<Map<String, Object>>() { });
        } catch (ResponseStatusException e) {
            throw e;
        } catch (Exception e) {
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "Error llamando a Mercado Pago", e);
        }
    }
}
