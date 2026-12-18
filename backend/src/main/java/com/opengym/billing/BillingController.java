package com.opengym.billing;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import com.opengym.tenancy.TenantContext;
import com.opengym.util.Dates;

import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

/**
 * Planes, membresias, pagos y anulaciones de una sede.
 * Reglas: renovar antes del vencimiento apila mes nuevo sobre days restantes; anular un pago
 * devuelve la membresia a su estado previo (o la voida si el pago la habia creado).
 */
@RestController
@RequestMapping("/api/v1/gyms/{gymId}")
public class BillingController {

    public record PlanRequest(String name, String description, Long priceCents, Boolean active) {
    }

    public record ApplyPlanRequest(Long userId, Long planId, Long amountCents, String method, String status,
            Long shiftId) {
    }

    public record VoidRequest(String reason) {
    }

    private final JdbcTemplate jdbc;

    public BillingController(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    // ---------------------------------------------------------------- planes

    @GetMapping("/plans")
    public Map<String, Object> plans(@RequestParam(name = "includeInactive", defaultValue = "false") boolean includeInactive) {
        long gymId = TenantContext.requireGymId();
        String sql = "select id, name, description, price_cents, active, created_at, version from plans where gym_id = ?"
                + (includeInactive ? "" : " and active = 1") + " order by price_cents, name";
        return Map.of("items", jdbc.query(sql, (rs, i) -> {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("id", rs.getLong("id"));
            row.put("name", rs.getString("name"));
            row.put("description", rs.getString("description"));
            row.put("priceCents", rs.getLong("price_cents"));
            row.put("active", rs.getInt("active") == 1);
            row.put("createdAt", rs.getString("created_at"));
            return row;
        }, gymId));
    }

    @PostMapping("/plans")
    public Map<String, Object> createPlan(@RequestBody PlanRequest request) {
        TenantContext.requireRole("ADMIN", "MANAGER");
        long gymId = TenantContext.requireGymId();
        String name = requireName(request.name());
        if (request.priceCents() == null || request.priceCents() < 0) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Precio inválido");
        }
        String now = Dates.now();
        var keys = new org.springframework.jdbc.support.GeneratedKeyHolder();
        jdbc.update(connection -> {
            var ps = connection.prepareStatement("""
                    insert into plans (gym_id, name, description, price_cents, active, created_at)
                    values (?, ?, ?, ?, 1, ?)""", new String[] { "id" });
            ps.setLong(1, gymId);
            ps.setString(2, name);
            ps.setString(3, request.description());
            ps.setLong(4, request.priceCents());
            ps.setString(5, now);
            return ps;
        }, keys);
        long id = keys.getKey() == null ? -1 : keys.getKey().longValue();
        return planById(gymId, id);
    }

    @PatchMapping("/plans/{id}")
    public Map<String, Object> updatePlan(@PathVariable("id") long id, @RequestBody PlanRequest request) {
        TenantContext.requireRole("ADMIN", "MANAGER");
        long gymId = TenantContext.requireGymId();
        planById(gymId, id);
        jdbc.update("""
                update plans set name = coalesce(?, name), description = coalesce(?, description),
                  price_cents = coalesce(?, price_cents), active = coalesce(?, active), version = version + 1
                where gym_id = ? and id = ?""",
                request.name() == null ? null : requireName(request.name()),
                request.description(),
                request.priceCents(),
                request.active() == null ? null : (request.active() ? 1 : 0),
                gymId, id);
        return planById(gymId, id);
    }

    // ------------------------------------------------------------ membresias

    @GetMapping("/members")
    public Map<String, Object> members(@RequestParam(name = "q", required = false) String q) {
        TenantContext.requireRole("ADMIN", "MANAGER", "TRAINER");
        long gymId = TenantContext.requireGymId();
        int grace = graceDays(gymId);
        String today = Dates.today();
        StringBuilder sql = new StringBuilder("""
                select gu.user_id, u.first_name, u.last_name, u.email, gu.dni, gu.status,
                       m.id as membership_id, m.ends_on, p.name as plan_name,
                       (select count(*) from attendance a
                         where a.gym_id = gu.gym_id and a.user_id = gu.user_id
                           and a.check_out_at is null) as inside
                from gym_users gu
                join users u on u.id = gu.user_id
                left join memberships m on m.id = (
                    select m2.id from memberships m2
                     where m2.gym_id = gu.gym_id and m2.user_id = gu.user_id and m2.status = 'active'
                     order by m2.ends_on desc limit 1)
                left join plans p on p.id = m.plan_id
                where gu.gym_id = ? and gu.role = 'SOCIO'""");
        List<Object> args = new ArrayList<>(List.of(gymId));
        if (q != null && !q.isBlank()) {
            sql.append(" and (lower(u.first_name) like ? or lower(u.last_name) like ? or lower(u.email) like ?")
                    .append(" or gu.dni like ?)");
            String like = "%" + q.trim().toLowerCase() + "%";
            args.add(like);
            args.add(like);
            args.add(like);
            args.add(like);
        }
        sql.append(" order by u.last_name, u.first_name");

        List<Map<String, Object>> items = jdbc.query(sql.toString(), (rs, i) -> {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("userId", rs.getLong("user_id"));
            row.put("firstName", rs.getString("first_name"));
            row.put("lastName", rs.getString("last_name"));
            row.put("email", rs.getString("email"));
            row.put("dni", rs.getString("dni"));
            row.put("status", rs.getString("status"));
            row.put("planName", rs.getString("plan_name"));
            row.put("endsOn", rs.getString("ends_on"));
            row.put("inside", rs.getInt("inside") > 0);
            row.putAll(state(rs.getString("ends_on"), grace, today));
            return row;
        }, args.toArray());

        return Map.of("total", items.size(), "items", items);
    }

    @GetMapping("/members/{userId}")
    public Map<String, Object> member(@PathVariable("userId") Long userId) {
        long gymId = TenantContext.requireGymId();
        if ("SOCIO".equals(TenantContext.role())
                && !TenantContext.requireUserId().equals(userId)) {
            throw new TenantContext.ForbiddenException("Un socio solo puede ver su propia membresia");
        }
        Integer exists = jdbc.queryForObject(
                "select count(*) from gym_users where gym_id = ? and user_id = ?", Integer.class, gymId, userId);
        if (exists == null || exists == 0) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "El usuario no pertenece a esta sede");
        }
        Map<String, Object> membership = currentMembership(gymId, userId);
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("membership", membership);
        body.putAll(state(membership == null ? null : (String) membership.get("endsOn"),
                graceDays(gymId), Dates.today()));
        body.put("history", jdbc.query("""
                select m.id, m.plan_id, p.name as plan_name, m.starts_on, m.ends_on, m.status, m.created_at
                from memberships m join plans p on p.id = m.plan_id
                where m.gym_id = ? and m.user_id = ? order by m.created_at desc limit 24""",
                (rs, i) -> {
                    Map<String, Object> row = new LinkedHashMap<>();
                    row.put("id", rs.getLong("id"));
                    row.put("planId", rs.getLong("plan_id"));
                    row.put("planName", rs.getString("plan_name"));
                    row.put("startsOn", rs.getString("starts_on"));
                    row.put("endsOn", rs.getString("ends_on"));
                    row.put("status", rs.getString("status"));
                    row.put("createdAt", rs.getString("created_at"));
                    return row;
                }, gymId, userId));
        return body;
    }

    @PostMapping("/memberships")
    @Transactional
    public Map<String, Object> applyPlan(@RequestBody ApplyPlanRequest request) {
        long gymId = TenantContext.requireGymId();
        String role = TenantContext.role();
        Long actor = TenantContext.requireUserId();
        if (request == null || request.userId() == null || request.planId() == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "userId y planId son obligatorios");
        }
        if ("SOCIO".equals(role)) {
            // HU-09: el socio solo puede iniciar su propio pago pendiente por Mercado Pago.
            if (!actor.equals(request.userId())) {
                throw new TenantContext.ForbiddenException("Un socio solo puede pagar sus propios cobros");
            }
            if (!"mercadopago".equals(request.method()) || !"pending".equals(request.status())) {
                throw new TenantContext.ForbiddenException(
                        "Un socio solo puede iniciar pagos pendientes con Mercado Pago");
            }
        } else {
            TenantContext.requireRole("ADMIN", "MANAGER");
        }
        Map<String, Object> plan = planById(gymId, request.planId());
        if (!Boolean.TRUE.equals(plan.get("active"))) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "El plan está inactivo");
        }
        Integer socio = jdbc.queryForObject(
                "select count(*) from gym_users where gym_id = ? and user_id = ? and role = 'SOCIO'",
                Integer.class, gymId, request.userId());
        if (socio == null || socio == 0) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "El usuario no es socio de esta sede");
        }

        String today = Dates.today();
        String createdAt = Dates.now();
        Map<String, Object> current = currentMembership(gymId, request.userId());
        boolean renewing = current != null && ((String) current.get("endsOn")).compareTo(today) >= 0;
        String startsOn = renewing ? (String) current.get("startsOn") : today;
        String endsOn = Dates.addMonths(renewing ? (String) current.get("endsOn") : today, 1);
        long amount = request.amountCents() != null ? request.amountCents() : ((Number) plan.get("priceCents")).longValue();
        String method = request.method() == null ? "cash" : request.method();
        if (!List.of("cash", "card", "transfer", "other", "mercadopago").contains(method)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Método de pago inválido");
        }
        String status = request.status() == null ? "approved" : request.status();
        if (!List.of("approved", "pending").contains(status)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Estado de pago inválido");
        }
        String prevEnds = renewing ? (String) current.get("endsOn") : null;

        if ("pending".equals(status)) {
            var pendingKeys = new org.springframework.jdbc.support.GeneratedKeyHolder();
            jdbc.update(connection -> {
                var ps = connection.prepareStatement("""
                        insert into payments (gym_id, user_id, membership_id, plan_id, amount_cents, method, status,
                           provider, shift_id, created_by, created_at, membership_prev_ends, membership_was_created)
                        values (?, ?, null, ?, ?, ?, 'pending', 'mercadopago', ?, ?, ?, null, 0)""",
                        new String[] { "id" });
                ps.setLong(1, gymId);
                ps.setLong(2, request.userId());
                ps.setLong(3, request.planId());
                ps.setLong(4, amount);
                ps.setString(5, method);
                setNullableLong(ps, 6, request.shiftId());
                ps.setLong(7, actor);
                ps.setString(8, createdAt);
                return ps;
            }, pendingKeys);
            long pendingId = pendingKeys.getKey() == null ? -1 : pendingKeys.getKey().longValue();
            Map<String, Object> pendingResult = new LinkedHashMap<>();
            pendingResult.put("paymentId", pendingId);
            pendingResult.put("pending", true);
            return pendingResult;
        }
        long membershipId;
        int wasCreated = 0;
        if (current != null) {
            membershipId = ((Number) current.get("id")).longValue();
            jdbc.update("update memberships set plan_id = ?, ends_on = ?, status = 'active', version = version + 1"
                    + " where gym_id = ? and id = ?", request.planId(), endsOn, gymId, membershipId);
        } else {
            var keys = new org.springframework.jdbc.support.GeneratedKeyHolder();
            jdbc.update(connection -> {
                var ps = connection.prepareStatement("""
                        insert into memberships (gym_id, user_id, plan_id, starts_on, ends_on, status, created_at)
                        values (?, ?, ?, ?, ?, 'active', ?)""", new String[] { "id" });
                ps.setLong(1, gymId);
                ps.setLong(2, request.userId());
                ps.setLong(3, request.planId());
                ps.setString(4, startsOn);
                ps.setString(5, endsOn);
                ps.setString(6, createdAt);
                return ps;
            }, keys);
            membershipId = keys.getKey() == null ? -1 : keys.getKey().longValue();
            wasCreated = 1;
        }

        var paymentKeys = new org.springframework.jdbc.support.GeneratedKeyHolder();
        final long membershipFinal = membershipId;
        final int wasCreatedFinal = wasCreated;
        jdbc.update(connection -> {
            var ps = connection.prepareStatement("""
                    insert into payments (gym_id, user_id, membership_id, plan_id, amount_cents, method, status,
                       provider, shift_id, created_by, created_at, membership_prev_ends, membership_was_created)
                    values (?, ?, ?, ?, ?, ?, ?, null, ?, ?, ?, ?, ?)""", new String[] { "id" });
            ps.setLong(1, gymId);
            ps.setLong(2, request.userId());
            ps.setLong(3, membershipFinal);
            ps.setLong(4, request.planId());
            ps.setLong(5, amount);
            ps.setString(6, method);
            ps.setString(7, status);
            setNullableLong(ps, 8, request.shiftId());
            ps.setLong(9, actor);
            ps.setString(10, createdAt);
            ps.setString(11, prevEnds);
            ps.setInt(12, wasCreatedFinal);
            return ps;
        }, paymentKeys);
        long paymentId = paymentKeys.getKey() == null ? -1 : paymentKeys.getKey().longValue();

        audit(gymId, actor, "payment.approve", "payment", String.valueOf(paymentId));

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("membershipId", membershipId);
        result.put("paymentId", paymentId);
        result.put("startsOn", startsOn);
        result.put("endsOn", endsOn);
        result.put("wasCreated", wasCreated == 1);
        return result;
    }

    @GetMapping("/payments")
    public Map<String, Object> payments(
            @RequestParam(name = "userId", required = false) Long userId,
            @RequestParam(name = "shiftId", required = false) Long shiftId,
            @RequestParam(name = "from", required = false) String from,
            @RequestParam(name = "to", required = false) String to,
            @RequestParam(name = "limit", defaultValue = "100") int limit) {

        long gymId = TenantContext.requireGymId();
        if ("SOCIO".equals(TenantContext.role())) {
            userId = TenantContext.requireUserId();
        }
        StringBuilder sql = new StringBuilder("""
                select p.id, p.user_id, u.first_name, u.last_name, gu.dni, p.amount_cents, p.method, p.status,
                       p.provider, p.provider_ref, p.membership_id, p.plan_id, pl.name as plan_name,
                       p.created_at, p.voided_at, p.void_reason, p.shift_id,
                       p.created_by, m.first_name as manager_first, m.last_name as manager_last
                from payments p
                join users u on u.id = p.user_id
                left join gym_users gu on gu.gym_id = p.gym_id and gu.user_id = p.user_id
                left join plans pl on pl.id = p.plan_id
                left join users m on m.id = p.created_by
                where p.gym_id = ?""");
        List<Object> args = new ArrayList<>(List.of(gymId));
        if (userId != null) {
            sql.append(" and p.user_id = ?");
            args.add(userId);
        }
        if (shiftId != null) {
            sql.append(" and p.shift_id = ?");
            args.add(shiftId);
        }
        if (from != null && !from.isBlank()) {
            sql.append(" and p.created_at >= ?");
            args.add(from);
        }
        if (to != null && !to.isBlank()) {
            sql.append(" and p.created_at <= ?");
            args.add(to + "T23:59:59.999Z");
        }
        sql.append(" order by p.created_at desc limit ?");
        args.add(Math.min(Math.max(limit, 1), 500));

        List<Map<String, Object>> items = jdbc.query(sql.toString(), (rs, i) -> {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("id", rs.getLong("id"));
            row.put("userId", rs.getLong("user_id"));
            row.put("firstName", rs.getString("first_name"));
            row.put("lastName", rs.getString("last_name"));
            row.put("dni", rs.getString("dni"));
            row.put("amountCents", rs.getLong("amount_cents"));
            row.put("createdBy", rs.getObject("created_by"));
            row.put("managerFirst", rs.getString("manager_first"));
            row.put("managerLast", rs.getString("manager_last"));
            row.put("method", rs.getString("method"));
            row.put("status", rs.getString("status"));
            row.put("provider", rs.getString("provider"));
            row.put("providerRef", rs.getString("provider_ref"));
            row.put("membershipId", rs.getObject("membership_id"));
            row.put("planId", rs.getObject("plan_id"));
            row.put("planName", rs.getString("plan_name"));
            row.put("shiftId", rs.getObject("shift_id"));
            row.put("createdAt", rs.getString("created_at"));
            row.put("voidedAt", rs.getString("voided_at"));
            row.put("voidReason", rs.getString("void_reason"));
            return row;
        }, args.toArray());

        long approved = items.stream()
                .filter(row -> "approved".equals(row.get("status")))
                .mapToLong(row -> ((Number) row.get("amountCents")).longValue())
                .sum();
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("total", items.size());
        body.put("approvedCents", approved);
        body.put("items", items);
        return body;
    }

    @PostMapping("/payments/{id}/void")
    @Transactional
    public Map<String, Object> voidPayment(@PathVariable("id") long id, @RequestBody VoidRequest request) {
        TenantContext.requireRole("ADMIN", "MANAGER");
        long gymId = TenantContext.requireGymId();
        Long actor = TenantContext.requireUserId();
        String reason = request == null || request.reason() == null ? "" : request.reason().trim();
        if (reason.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "El motivo de anulación es obligatorio");
        }
        List<Map<String, Object>> rows = jdbc.query(
                "select id, status, membership_id, membership_prev_ends, membership_was_created, shift_id"
                        + " from payments where gym_id = ? and id = ?",
                (rs, i) -> {
                    Map<String, Object> row = new LinkedHashMap<>();
                    row.put("status", rs.getString("status"));
                    row.put("membershipId", rs.getObject("membership_id"));
                    row.put("prevEnds", rs.getString("membership_prev_ends"));
                    row.put("wasCreated", rs.getInt("membership_was_created") == 1);
                    row.put("shiftId", rs.getObject("shift_id"));
                    return row;
                }, gymId, id);
        if (rows.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Pago inexistente");
        }
        Map<String, Object> payment = rows.get(0);
        if (!"approved".equals(payment.get("status"))) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Solo se pueden anular pagos aprobados");
        }
        // HU-15: el manager solo anula dentro de su propio turno abierto; despues, solo ADMIN.
        if (!"ADMIN".equals(TenantContext.role())) {
            Object shiftId = payment.get("shiftId");
            boolean allowed = false;
            if (shiftId instanceof Number number) {
                Integer count = jdbc.queryForObject("""
                        select count(*) from cash_shifts
                        where gym_id = ? and id = ? and status = 'open' and manager_id = ?""",
                        Integer.class, gymId, number.longValue(), actor);
                allowed = count != null && count > 0;
            }
            if (!allowed) {
                throw new TenantContext.ForbiddenException(
                        "Solo el administrador puede anular pagos de un turno cerrado o de otro manager");
            }
        }
        jdbc.update("update payments set status = 'voided', voided_at = ?, voided_by = ?, void_reason = ?,"
                + " version = version + 1 where gym_id = ? and id = ?", Dates.now(), actor, reason, gymId, id);

        Object membershipId = payment.get("membershipId");
        if (membershipId instanceof Number number) {
            if (Boolean.TRUE.equals(payment.get("wasCreated"))) {
                jdbc.update("update memberships set status = 'voided', version = version + 1 where gym_id = ? and id = ?",
                        gymId, number.longValue());
            } else if (payment.get("prevEnds") != null) {
                jdbc.update("update memberships set ends_on = ?, status = 'active', version = version + 1"
                        + " where gym_id = ? and id = ?", payment.get("prevEnds"), gymId, number.longValue());
            }
        }
        audit(gymId, actor, "payment.void", "payment", String.valueOf(id));
        return Map.of("ok", true, "paymentId", id);
    }

    // ---------------------------------------------------------------- helpers

    private Map<String, Object> planById(long gymId, long planId) {
        List<Map<String, Object>> rows = jdbc.query(
                "select id, name, description, price_cents, active, created_at from plans where gym_id = ? and id = ?",
                (rs, i) -> {
                    Map<String, Object> row = new LinkedHashMap<>();
                    row.put("id", rs.getLong("id"));
                    row.put("name", rs.getString("name"));
                    row.put("description", rs.getString("description"));
                    row.put("priceCents", rs.getLong("price_cents"));
                    row.put("active", rs.getInt("active") == 1);
                    row.put("createdAt", rs.getString("created_at"));
                    return row;
                }, gymId, planId);
        if (rows.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Plan inexistente");
        }
        return rows.get(0);
    }

    private Map<String, Object> currentMembership(long gymId, Long userId) {
        List<Map<String, Object>> rows = jdbc.query("""
                select m.id, m.plan_id, p.name as plan_name, m.starts_on, m.ends_on, m.status
                from memberships m join plans p on p.id = m.plan_id
                where m.gym_id = ? and m.user_id = ? and m.status = 'active'
                order by m.ends_on desc limit 1""",
                (rs, i) -> {
                    Map<String, Object> row = new LinkedHashMap<>();
                    row.put("id", rs.getLong("id"));
                    row.put("planId", rs.getLong("plan_id"));
                    row.put("planName", rs.getString("plan_name"));
                    row.put("startsOn", rs.getString("starts_on"));
                    row.put("endsOn", rs.getString("ends_on"));
                    row.put("status", rs.getString("status"));
                    return row;
                }, gymId, userId);
        return rows.isEmpty() ? null : rows.get(0);
    }

    private static Map<String, Object> state(String endsOn, int grace, String today) {
        Map<String, Object> state = new LinkedHashMap<>();
        if (endsOn == null) {
            state.put("state", "none");
            state.put("canEnter", false);
            state.put("daysLeft", 0);
            return state;
        }
        long daysLeft = Dates.daysBetween(today, endsOn);
        if (daysLeft < 0 && daysLeft + grace >= 0) {
            state.put("state", "grace");
            state.put("canEnter", true);
        } else if (daysLeft < 0) {
            state.put("state", "expired");
            state.put("canEnter", false);
        } else if (daysLeft <= 7) {
            state.put("state", "expiring");
            state.put("canEnter", true);
        } else {
            state.put("state", "active");
            state.put("canEnter", true);
        }
        state.put("daysLeft", daysLeft);
        return state;
    }

    private int graceDays(long gymId) {
        Integer grace = jdbc.queryForObject("select grace_days from gyms where id = ?", Integer.class, gymId);
        return grace == null ? 0 : grace;
    }

    private void audit(long gymId, Long userId, String action, String entity, String entityId) {
        jdbc.update("insert into audit_log (gym_id, user_id, action, entity, entity_id, at) values (?, ?, ?, ?, ?, ?)",
                gymId, userId, action, entity, entityId, Dates.now());
    }

    private static void setNullableLong(java.sql.PreparedStatement ps, int index, Long value) {
        try {
            if (value == null) {
                ps.setNull(index, java.sql.Types.INTEGER);
            } else {
                ps.setLong(index, value);
            }
        } catch (java.sql.SQLException e) {
            throw new IllegalStateException(e);
        }
    }

    private static String requireName(String name) {
        if (name == null || name.isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "El nombre es obligatorio");
        }
        return name.trim();
    }
}
