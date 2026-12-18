package com.opengym.saas;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import com.opengym.tenancy.TenantContext;
import com.opengym.util.Dates;

import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

/** Suscripcion SaaS de la plataforma, separada de los cobros del gimnasio. */
@RestController
@RequestMapping("/api/v1")
public class SaasController {

    public record SubscriptionRequest(Long saasPlanId, String mpSubscriptionId) {
    }

    public record SaasWebhookRequest(String providerRef, String status, Long ownerId) {
    }

    private final JdbcTemplate jdbc;
    private final SaasBillingService billing;

    public SaasController(JdbcTemplate jdbc, SaasBillingService billing) {
        this.jdbc = jdbc;
        this.billing = billing;
    }

    /** Webhook publico del proveedor de cobro SaaS (idempotente por providerRef). */
    @org.springframework.web.bind.annotation.PostMapping("/webhooks/saas")
    public Map<String, Object> saasWebhook(@RequestBody SaasWebhookRequest request) {
        if (request == null || request.providerRef() == null || request.providerRef().isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "providerRef es obligatorio");
        }
        return billing.applyWebhook(request.providerRef(), request.status(), request.ownerId());
    }

    @GetMapping("/saas/plans")
    public Map<String, Object> plans() {
        return Map.of("items", jdbc.query(
                "select id, name, price_cents, interval, features, active from saas_plans where active = 1 order by price_cents",
                (rs, i) -> {
                    Map<String, Object> row = new LinkedHashMap<>();
                    row.put("id", rs.getLong("id"));
                    row.put("name", rs.getString("name"));
                    row.put("priceCents", rs.getLong("price_cents"));
                    row.put("interval", rs.getString("interval"));
                    row.put("features", rs.getString("features"));
                    return row;
                }));
    }

    @GetMapping("/owners/{ownerId}/subscription")
    public Map<String, Object> subscription() {
        long ownerId = ownerId();
        List<Map<String, Object>> rows = jdbc.query("""
                select s.id, s.saas_plan_id, p.name as plan_name, p.price_cents, s.status, s.mp_subscription_id,
                       s.next_billing_at, s.created_at, s.updated_at
                from owner_subscriptions s join saas_plans p on p.id = s.saas_plan_id
                where s.owner_id = ?""",
                (rs, i) -> {
                    Map<String, Object> row = new LinkedHashMap<>();
                    row.put("id", rs.getLong("id"));
                    row.put("saasPlanId", rs.getLong("saas_plan_id"));
                    row.put("planName", rs.getString("plan_name"));
                    row.put("priceCents", rs.getLong("price_cents"));
                    row.put("status", rs.getString("status"));
                    row.put("mpSubscriptionId", rs.getString("mp_subscription_id"));
                    row.put("nextBillingAt", rs.getString("next_billing_at"));
                    row.put("createdAt", rs.getString("created_at"));
                    row.put("updatedAt", rs.getString("updated_at"));
                    return row;
                }, ownerId);
        if (rows.isEmpty()) {
            return Map.of("subscribed", false);
        }
        Map<String, Object> body = new LinkedHashMap<>(rows.get(0));
        body.put("subscribed", true);
        return body;
    }

    @PutMapping("/owners/{ownerId}/subscription")
    public Map<String, Object> subscribe(@RequestBody SubscriptionRequest request) {
        long ownerId = ownerId();
        if (request == null || request.saasPlanId() == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "saasPlanId es obligatorio");
        }
        Integer exists = jdbc.queryForObject(
                "select count(*) from saas_plans where id = ?", Integer.class, request.saasPlanId());
        if (exists == null || exists == 0) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Plan SaaS inexistente");
        }
        String now = Dates.now();
        Integer current = jdbc.queryForObject(
                "select count(*) from owner_subscriptions where owner_id = ?", Integer.class, ownerId);
        if (current != null && current > 0) {
            jdbc.update("""
                    update owner_subscriptions set saas_plan_id = ?, status = 'active',
                      mp_subscription_id = coalesce(?, mp_subscription_id), updated_at = ? where owner_id = ?""",
                    request.saasPlanId(), request.mpSubscriptionId(), now, ownerId);
        } else {
            jdbc.update("""
                    insert into owner_subscriptions (owner_id, saas_plan_id, status, mp_subscription_id,
                       next_billing_at, created_at)
                    values (?, ?, 'active', ?, ?, ?)""",
                    ownerId, request.saasPlanId(), request.mpSubscriptionId(),
                    Dates.addMonths(Dates.today(), 1).toString(), now);
        }
        jdbc.update("update owners set saas_plan_id = ? where id = ?", request.saasPlanId(), ownerId);
        return subscription();
    }

    @GetMapping("/owners/{ownerId}/saas-payments")
    public Map<String, Object> payments() {
        long ownerId = ownerId();
        return Map.of("items", jdbc.query("""
                select id, amount_cents, status, provider_ref, created_at from saas_payments
                where owner_id = ? order by created_at desc limit 50""",
                (rs, i) -> {
                    Map<String, Object> row = new LinkedHashMap<>();
                    row.put("id", rs.getLong("id"));
                    row.put("amountCents", rs.getLong("amount_cents"));
                    row.put("status", rs.getString("status"));
                    row.put("providerRef", rs.getString("provider_ref"));
                    row.put("createdAt", rs.getString("created_at"));
                    return row;
                }, ownerId));
    }

    private long ownerId() {
        Long ownerId = TenantContext.require().ownerId();
        if (ownerId == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "La ruta debe ser de un owner");
        }
        return ownerId;
    }
}
