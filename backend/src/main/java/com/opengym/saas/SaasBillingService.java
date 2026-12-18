package com.opengym.saas;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import com.opengym.util.Dates;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

/**
 * Facturacion SaaS de la plataforma (separada de los cobros de cada gimnasio).
 *
 * - Job diario: por cada suscripcion activa con `next_billing_at <= hoy`, genera un
 *   `saas_payments` pending por el precio del plan y avanza `next_billing_at` un mes
 *   (idempotente: una segunda corrida el mismo dia no duplica).
 * - Si la mora supera `app.saas.grace-days`, la suscripcion pasa a `past_due`.
 * - El webhook `/api/v1/webhooks/saas` confirma/rechaza el pago por `providerRef` y
 *   reactiva la suscripcion al aprobarse.
 */
@Service
public class SaasBillingService {

    private static final Logger log = LoggerFactory.getLogger(SaasBillingService.class);

    private final JdbcTemplate jdbc;
    private final int graceDays;

    public SaasBillingService(JdbcTemplate jdbc,
            @Value("${app.saas.grace-days:5}") int graceDays) {
        this.jdbc = jdbc;
        this.graceDays = graceDays;
    }

    @Scheduled(cron = "${app.saas.billing-cron:0 0 6 * * *}")
    public void scheduledBilling() {
        try {
            Map<String, Object> result = runBilling();
            if (((Number) result.get("billed")).intValue() > 0) {
                log.info("Facturacion SaaS: {}", result);
            }
        } catch (RuntimeException e) {
            log.error("Fallo la facturacion SaaS", e);
        }
    }

    @Transactional
    public Map<String, Object> runBilling() {
        String today = Dates.today();
        String now = Dates.now();
        List<Map<String, Object>> due = jdbc.query("""
                select s.id, s.owner_id, s.status, s.saas_plan_id, s.next_billing_at, p.price_cents
                from owner_subscriptions s join saas_plans p on p.id = s.saas_plan_id
                where s.status in ('active', 'past_due') and s.next_billing_at is not null
                  and s.next_billing_at <= ? order by s.owner_id""",
                (rs, i) -> {
                    Map<String, Object> row = new LinkedHashMap<>();
                    row.put("id", rs.getLong("id"));
                    row.put("ownerId", rs.getLong("owner_id"));
                    row.put("status", rs.getString("status"));
                    row.put("planId", rs.getLong("saas_plan_id"));
                    row.put("nextBillingAt", rs.getString("next_billing_at"));
                    row.put("priceCents", rs.getLong("price_cents"));
                    return row;
                }, today);

        int billed = 0;
        int pastDue = 0;
        for (Map<String, Object> sub : due) {
            long subscriptionId = ((Number) sub.get("id")).longValue();
            long ownerId = ((Number) sub.get("ownerId")).longValue();
            long priceCents = ((Number) sub.get("priceCents")).longValue();
            String dueDate = (String) sub.get("nextBillingAt");

            // Idempotencia por periodo: si ya existe un pago del periodo, no se duplica
            Integer already = jdbc.queryForObject("""
                    select count(*) from saas_payments
                    where owner_id = ? and status in ('pending', 'approved') and created_at >= ?""",
                    Integer.class, ownerId, dueDate + "T00:00:00Z");
            if (already == null || already == 0) {
                jdbc.update("""
                        insert into saas_payments (owner_id, amount_cents, status, provider_ref, created_at)
                        values (?, ?, 'pending', null, ?)""", ownerId, priceCents, now);
                billed++;
            }

            long daysLate = Dates.daysBetween(dueDate, today);
            String nextStatus = daysLate > graceDays ? "past_due" : "active";
            jdbc.update("""
                    update owner_subscriptions set next_billing_at = ?, status = ?, updated_at = ?
                    where id = ?""", Dates.addMonths(dueDate, 1), nextStatus, now, subscriptionId);
            if ("past_due".equals(nextStatus)) {
                pastDue++;
            }
        }
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("checked", due.size());
        result.put("billed", billed);
        result.put("pastDue", pastDue);
        return result;
    }

    /** Webhook del proveedor de cobro SaaS: aprueba o rechaza el pago por providerRef. */
    @Transactional
    public Map<String, Object> applyWebhook(String providerRef, String status, Long ownerId) {
        if (providerRef == null || providerRef.isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "providerRef es obligatorio");
        }
        String normalized = "rejected".equalsIgnoreCase(status) || "cancelled".equalsIgnoreCase(status)
                ? "rejected" : "approved";
        List<Long> rows = ownerId != null
                ? jdbc.queryForList(
                        "select id from saas_payments where provider_ref = ? and owner_id = ? order by id limit 1",
                        Long.class, providerRef.trim(), ownerId)
                : jdbc.queryForList(
                        "select id from saas_payments where provider_ref = ? order by id limit 1",
                        Long.class, providerRef.trim());
        if (rows.isEmpty()) {
            return Map.of("ok", true, "ignored", true);
        }
        long paymentId = rows.get(0);
        long paymentOwner = jdbc.queryForObject(
                "select owner_id from saas_payments where id = ?", Long.class, paymentId);
        int updated = jdbc.update(
                "update saas_payments set status = ? where id = ? and status = 'pending'",
                normalized, paymentId);
        if (updated > 0 && "approved".equals(normalized)) {
            jdbc.update("""
                    update owner_subscriptions set status = 'active', updated_at = ?
                    where owner_id = ? and status = 'past_due'""", Dates.now(), paymentOwner);
        }
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("ok", true);
        result.put("paymentId", paymentId);
        result.put("status", normalized);
        result.put("updated", updated > 0);
        return result;
    }
}
