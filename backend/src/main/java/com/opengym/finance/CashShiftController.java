package com.opengym.finance;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import com.opengym.tenancy.TenantContext;
import com.opengym.util.Dates;

import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

/** Caja de la sede: una caja abierta a la vez; cierra contra lo contado. */
@RestController
@RequestMapping("/api/v1/gyms/{gymId}/cash-shifts")
public class CashShiftController {

    public record OpenRequest(Long openingCents) {
    }

    public record CloseRequest(Long countedCents, String notes) {
    }

    private final JdbcTemplate jdbc;

    public CashShiftController(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /** HU-14: lista turnos (cerrados incluidos) para que el admin corrija con motivo. */
    @GetMapping
    public Map<String, Object> list(@RequestParam(name = "status", required = false) String status,
            @RequestParam(name = "limit", defaultValue = "50") int limit) {
        TenantContext.requireRole("ADMIN", "MANAGER");
        long gymId = TenantContext.requireGymId();
        String filter = "open".equals(status) || "closed".equals(status) ? status : null;
        int safeLimit = Math.min(Math.max(limit, 1), 200);
        List<Map<String, Object>> items = jdbc.query("""
                select s.id, s.manager_id, u.first_name, u.last_name, s.opened_at, s.closed_at,
                       s.opening_cents, s.counted_cents, s.expected_cents, s.difference_cents,
                       s.status, s.notes
                from cash_shifts s join users u on u.id = s.manager_id
                where s.gym_id = ?""" + (filter == null ? "" : " and s.status = ?")
                + " order by s.opened_at desc limit ?",
                (rs, i) -> {
                    Map<String, Object> row = new LinkedHashMap<>();
                    row.put("id", rs.getLong("id"));
                    row.put("managerId", rs.getLong("manager_id"));
                    row.put("managerName", (rs.getString("first_name") + " " + rs.getString("last_name")).trim());
                    row.put("openedAt", rs.getString("opened_at"));
                    row.put("closedAt", rs.getString("closed_at"));
                    row.put("openingCents", rs.getLong("opening_cents"));
                    row.put("countedCents", rs.getObject("counted_cents"));
                    row.put("expectedCents", rs.getObject("expected_cents"));
                    row.put("differenceCents", rs.getObject("difference_cents"));
                    row.put("status", rs.getString("status"));
                    row.put("notes", rs.getString("notes"));
                    return row;
                }, filter == null ? new Object[] { gymId, safeLimit } : new Object[] { gymId, filter, safeLimit });
        return Map.of("items", items);
    }

    @GetMapping("/current")
    public Map<String, Object> current() {
        long gymId = TenantContext.requireGymId();
        List<Map<String, Object>> rows = jdbc.query("""
                select id, manager_id, opened_at, opening_cents from cash_shifts
                where gym_id = ? and status = 'open' order by opened_at desc limit 1""",
                (rs, i) -> {
                    Map<String, Object> row = new LinkedHashMap<>();
                    row.put("id", rs.getLong("id"));
                    row.put("managerId", rs.getLong("manager_id"));
                    row.put("openedAt", rs.getString("opened_at"));
                    row.put("openingCents", rs.getLong("opening_cents"));
                    return row;
                }, gymId);
        if (rows.isEmpty()) {
            return Map.of("open", false);
        }
        Map<String, Object> shift = rows.get(0);
        shift.put("open", true);
        shift.putAll(summary(gymId, ((Number) shift.get("id")).longValue()));
        return shift;
    }

    @PostMapping("/open")
    @Transactional
    public Map<String, Object> open(@RequestBody(required = false) OpenRequest request) {
        TenantContext.requireRole("ADMIN", "MANAGER");
        long gymId = TenantContext.requireGymId();
        Integer open = jdbc.queryForObject(
                "select count(*) from cash_shifts where gym_id = ? and status = 'open'", Integer.class, gymId);
        if (open != null && open > 0) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Ya hay una caja abierta en esta sede");
        }
        long opening = request == null || request.openingCents() == null ? 0 : request.openingCents();
        var keys = new org.springframework.jdbc.support.GeneratedKeyHolder();
        jdbc.update(connection -> {
            var ps = connection.prepareStatement("""
                    insert into cash_shifts (gym_id, manager_id, opened_at, opening_cents, status)
                    values (?, ?, ?, ?, 'open')""", new String[] { "id" });
            ps.setLong(1, gymId);
            ps.setLong(2, TenantContext.requireUserId());
            ps.setString(3, Dates.now());
            ps.setLong(4, opening);
            return ps;
        }, keys);
        long id = keys.getKey() == null ? -1 : keys.getKey().longValue();
        return jdbc.queryForMap("select id, opened_at, opening_cents, status from cash_shifts where id = ?", id);
    }

    @PostMapping("/{id}/close")
    @Transactional
    public Map<String, Object> close(@PathVariable("id") long id, @RequestBody CloseRequest request) {
        TenantContext.requireRole("ADMIN", "MANAGER");
        long gymId = TenantContext.requireGymId();
        if (request == null || request.countedCents() == null || request.countedCents() < 0) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "El monto contado es obligatorio");
        }
        Integer exists = jdbc.queryForObject(
                "select count(*) from cash_shifts where gym_id = ? and id = ? and status = 'open'",
                Integer.class, gymId, id);
        if (exists == null || exists == 0) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Caja abierta inexistente");
        }
        Map<String, Object> totals = summary(gymId, id);
        long expected = ((Number) totals.get("expectedCents")).longValue();
        long difference = request.countedCents() - expected;
        jdbc.update("""
                update cash_shifts set closed_at = ?, counted_cents = ?, expected_cents = ?, difference_cents = ?,
                  status = 'closed', notes = coalesce(?, notes), version = version + 1
                where gym_id = ? and id = ?""",
                Dates.now(), request.countedCents(), expected, difference, request.notes(), gymId, id);
        jdbc.update("insert into audit_log (gym_id, user_id, action, entity, entity_id, at) values (?, ?, ?, ?, ?, ?)",
                gymId, TenantContext.requireUserId(), "cash.close", "cash_shift", String.valueOf(id), Dates.now());

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("id", id);
        result.put("expectedCents", expected);
        result.put("countedCents", request.countedCents());
        result.put("differenceCents", difference);
        return result;
    }

    /** HU-14: un turno cerrado es inmutable; solo ADMIN puede corregirlo con motivo obligatorio. */
    @PostMapping("/{id}/correct")
    @Transactional
    public Map<String, Object> correct(@PathVariable("id") long id, @RequestBody Map<String, Object> request) {
        TenantContext.requireRole("ADMIN");
        long gymId = TenantContext.requireGymId();
        String reason = request == null || request.get("reason") == null
                ? "" : String.valueOf(request.get("reason")).trim();
        if (reason.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "El motivo de la correccion es obligatorio");
        }
        List<Map<String, Object>> rows = jdbc.query("""
                select id, manager_id, opened_at, closed_at, opening_cents, counted_cents, expected_cents,
                       difference_cents, status, notes
                from cash_shifts where gym_id = ? and id = ?""",
                (rs, i) -> {
                    Map<String, Object> row = new LinkedHashMap<>();
                    row.put("id", rs.getLong("id"));
                    row.put("managerId", rs.getLong("manager_id"));
                    row.put("openedAt", rs.getString("opened_at"));
                    row.put("closedAt", rs.getString("closed_at"));
                    row.put("openingCents", rs.getLong("opening_cents"));
                    row.put("countedCents", rs.getObject("counted_cents"));
                    row.put("expectedCents", rs.getObject("expected_cents"));
                    row.put("differenceCents", rs.getObject("difference_cents"));
                    row.put("status", rs.getString("status"));
                    row.put("notes", rs.getString("notes"));
                    return row;
                }, gymId, id);
        if (rows.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Caja inexistente");
        }
        Map<String, Object> shift = rows.get(0);
        if (!"closed".equals(shift.get("status"))) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Solo se corrigen turnos cerrados");
        }
        Long expected = shift.get("expectedCents") instanceof Number n ? n.longValue() : 0L;
        Long counted = shift.get("countedCents") instanceof Number n ? n.longValue() : null;
        if (request.get("countedCents") instanceof Number number) {
            counted = number.longValue();
            if (counted < 0) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Monto contado invalido");
            }
        }
        Long difference = counted == null ? null : counted - expected;
        String notes = (shift.get("notes") == null ? "" : shift.get("notes") + " | ")
                + "Correccion admin: " + reason;
        jdbc.update("""
                update cash_shifts set counted_cents = ?, difference_cents = ?, notes = ?, version = version + 1
                where gym_id = ? and id = ?""", counted, difference, notes, gymId, id);
        jdbc.update("""
                insert into audit_log (gym_id, user_id, action, entity, entity_id, detail, at)
                values (?, ?, ?, ?, ?, ?, ?)""",
                gymId, TenantContext.requireUserId(), "cash.correct", "cash_shift", String.valueOf(id),
                reason, Dates.now());
        Map<String, Object> result = new LinkedHashMap<>(detail(id));
        result.put("corrected", true);
        return result;
    }

    @GetMapping("/{id}")
    public Map<String, Object> detail(@PathVariable("id") long id) {
        long gymId = TenantContext.requireGymId();
        List<Map<String, Object>> rows = jdbc.query("""
                select id, manager_id, opened_at, closed_at, opening_cents, counted_cents, expected_cents,
                       difference_cents, status, notes
                from cash_shifts where gym_id = ? and id = ?""",
                (rs, i) -> {
                    Map<String, Object> row = new LinkedHashMap<>();
                    row.put("id", rs.getLong("id"));
                    row.put("managerId", rs.getLong("manager_id"));
                    row.put("openedAt", rs.getString("opened_at"));
                    row.put("closedAt", rs.getString("closed_at"));
                    row.put("openingCents", rs.getLong("opening_cents"));
                    row.put("countedCents", rs.getObject("counted_cents"));
                    row.put("expectedCents", rs.getObject("expected_cents"));
                    row.put("differenceCents", rs.getObject("difference_cents"));
                    row.put("status", rs.getString("status"));
                    row.put("notes", rs.getString("notes"));
                    return row;
                }, gymId, id);
        if (rows.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Caja inexistente");
        }
        return rows.get(0);
    }

    private Map<String, Object> summary(long gymId, long shiftId) {
        Map<String, Object> shift = jdbc.queryForMap(
                "select opening_cents, opened_at, closed_at from cash_shifts where gym_id = ? and id = ?",
                gymId, shiftId);
        long cashIn = jdbc.queryForObject("""
                select coalesce(sum(amount_cents), 0) from payments
                where gym_id = ? and shift_id = ? and method = 'cash' and status = 'approved'""",
                Long.class, gymId, shiftId);
        long otherIn = jdbc.queryForObject("""
                select coalesce(sum(amount_cents), 0) from payments
                where gym_id = ? and shift_id = ? and method <> 'cash' and status = 'approved'""",
                Long.class, gymId, shiftId);
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("cashInCents", cashIn);
        result.put("otherInCents", otherIn);
        result.put("expectedCents", ((Number) shift.get("opening_cents")).longValue() + cashIn);
        List<Map<String, Object>> payments = jdbc.query("""
                select p.id, p.user_id, u.first_name, u.last_name, p.amount_cents, p.method, p.status,
                       p.created_at, pl.name as plan_name
                from payments p join users u on u.id = p.user_id
                left join plans pl on pl.id = p.plan_id
                where p.gym_id = ? and p.shift_id = ? order by p.created_at""",
                (rs, i) -> {
                    Map<String, Object> row = new LinkedHashMap<>();
                    row.put("id", rs.getLong("id"));
                    row.put("userId", rs.getLong("user_id"));
                    row.put("firstName", rs.getString("first_name"));
                    row.put("lastName", rs.getString("last_name"));
                    row.put("amountCents", rs.getLong("amount_cents"));
                    row.put("method", rs.getString("method"));
                    row.put("status", rs.getString("status"));
                    row.put("createdAt", rs.getString("created_at"));
                    row.put("planName", rs.getString("plan_name"));
                    return row;
                }, gymId, shiftId);
        Map<String, Long> byMethod = new LinkedHashMap<>();
        for (Map<String, Object> payment : payments) {
            if (!"approved".equals(payment.get("status"))) {
                continue;
            }
            String method = String.valueOf(payment.get("method"));
            byMethod.merge(method, ((Number) payment.get("amountCents")).longValue(), Long::sum);
        }
        result.put("payments", payments);
        result.put("byMethod", byMethod);
        return result;
    }
}
