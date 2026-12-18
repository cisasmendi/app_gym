package com.opengym.attendance;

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
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

/**
 * Acceso y asistencia: la entrada valida membresia (con dias de gracia de la sede) y
 * deja rastro en access_attempts, permitido o denegado.
 */
@RestController
@RequestMapping("/api/v1/gyms/{gymId}")
public class AttendanceController {

    public record EntryRequest(Long userId, String method, String dni) {
    }

    private final JdbcTemplate jdbc;

    public AttendanceController(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @PostMapping("/access/scan")
    @Transactional
    public Map<String, Object> scan(@RequestBody EntryRequest request) {
        TenantContext.requireRole("ADMIN", "MANAGER", "TRAINER");
        long gymId = TenantContext.requireGymId();
        Long actor = TenantContext.requireUserId();
        Long userId = resolveUser(gymId, request.userId(), request.dni());
        String method = request.method() == null ? "manual" : request.method();
        if (!List.of("manual", "facial").contains(method)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Método de acceso inválido");
        }
        String now = Dates.now();

        if (userId == null) {
            jdbc.update("insert into access_attempts (gym_id, user_id, at, method, result, message, authorized_by)"
                    + " values (?, null, ?, ?, 'unknown', ?, ?)",
                    gymId, now, method, "Usuario no identificado", actor);
            return Map.of("allowed", false, "result", "unknown", "message", "Usuario no identificado");
        }

        Map<String, Object> membership = currentMembership(gymId, userId);
        int grace = graceDays(gymId);
        String today = Dates.today();
        long daysLeft = membership == null ? 0 : Dates.daysBetween(today, (String) membership.get("endsOn"));
        boolean allowed = membership != null && daysLeft + grace >= 0;
        String message = membership == null ? "Sin membresía activa"
                : allowed ? "Acceso permitido" : "Membresía vencida";

        jdbc.update("insert into access_attempts (gym_id, user_id, at, method, result, message, authorized_by)"
                + " values (?, ?, ?, ?, ?, ?, ?)",
                gymId, userId, now, method, allowed ? "allowed" : "denied", message, actor);

        if (allowed) {
            Integer open = jdbc.queryForObject("select count(*) from attendance where gym_id = ? and user_id = ?"
                    + " and check_out_at is null", Integer.class, gymId, userId);
            if (open == null || open == 0) {
                jdbc.update("""
                        insert into attendance (gym_id, user_id, check_in_at, method_in, authorized_by, created_at)
                        values (?, ?, ?, ?, ?, ?)""", gymId, userId, now, method, actor, now);
            }
        }

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("allowed", allowed);
        result.put("result", allowed ? "allowed" : "denied");
        result.put("message", message);
        result.put("daysLeft", daysLeft);
        result.put("membership", membership);
        return result;
    }

    @PostMapping("/attendance/{id}/check-out")
    public Map<String, Object> checkOut(@PathVariable("id") long id, @RequestBody(required = false) EntryRequest request) {
        TenantContext.requireRole("ADMIN", "MANAGER", "TRAINER");
        long gymId = TenantContext.requireGymId();
        Long actor = TenantContext.requireUserId();
        Integer count = jdbc.queryForObject("select count(*) from attendance where gym_id = ? and id = ?"
                + " and check_out_at is null", Integer.class, gymId, id);
        if (count == null || count == 0) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Visita abierta inexistente");
        }
        String method = request == null || request.method() == null ? "manual" : request.method();
        jdbc.update("update attendance set check_out_at = ?, method_out = ? where gym_id = ? and id = ?",
                Dates.now(), method, gymId, id);
        jdbc.update("insert into audit_log (gym_id, user_id, action, entity, entity_id, at) values (?, ?, ?, ?, ?, ?)",
                gymId, actor, "attendance.checkout", "attendance", String.valueOf(id), Dates.now());
        return Map.of("ok", true, "id", id);
    }

    @GetMapping("/attendance/occupancy")
    public Map<String, Object> occupancy() {
        TenantContext.requireRole("ADMIN", "MANAGER", "TRAINER");
        long gymId = TenantContext.requireGymId();
        List<Map<String, Object>> inside = jdbc.query("""
                select a.id, a.user_id, u.first_name, u.last_name, a.check_in_at
                from attendance a join users u on u.id = a.user_id
                where a.gym_id = ? and a.check_out_at is null order by a.check_in_at""",
                (rs, i) -> {
                    Map<String, Object> row = new LinkedHashMap<>();
                    row.put("attendanceId", rs.getLong("id"));
                    row.put("userId", rs.getLong("user_id"));
                    row.put("firstName", rs.getString("first_name"));
                    row.put("lastName", rs.getString("last_name"));
                    row.put("checkInAt", rs.getString("check_in_at"));
                    return row;
                }, gymId);
        return Map.of("inside", inside.size(), "people", inside);
    }

    @GetMapping("/attendance/today")
    public Map<String, Object> today(@RequestParam(name = "limit", defaultValue = "50") int limit) {
        TenantContext.requireRole("ADMIN", "MANAGER", "TRAINER");
        long gymId = TenantContext.requireGymId();
        String from = Dates.today() + "T00:00:00Z";
        List<Map<String, Object>> rows = jdbc.query("""
                select a.id, a.user_id, u.first_name, u.last_name, a.check_in_at, a.check_out_at,
                       a.method_in, a.method_out
                from attendance a join users u on u.id = a.user_id
                where a.gym_id = ? and a.check_in_at >= ?
                order by a.check_in_at desc limit ?""",
                (rs, i) -> {
                    Map<String, Object> row = new LinkedHashMap<>();
                    row.put("id", rs.getLong("id"));
                    row.put("userId", rs.getLong("user_id"));
                    row.put("firstName", rs.getString("first_name"));
                    row.put("lastName", rs.getString("last_name"));
                    row.put("checkInAt", rs.getString("check_in_at"));
                    row.put("checkOutAt", rs.getString("check_out_at"));
                    row.put("methodIn", rs.getString("method_in"));
                    row.put("methodOut", rs.getString("method_out"));
                    return row;
                }, gymId, from, Math.min(Math.max(limit, 1), 200));
        return Map.of("items", rows);
    }

    @GetMapping("/attendance/members/{userId}")
    public Map<String, Object> history(@PathVariable("userId") Long userId,
            @RequestParam(name = "from", required = false) String from,
            @RequestParam(name = "to", required = false) String to,
            @RequestParam(name = "limit", defaultValue = "100") int limit) {

        long gymId = TenantContext.requireGymId();
        if ("SOCIO".equals(TenantContext.role())
                && !TenantContext.requireUserId().equals(userId)) {
            throw new TenantContext.ForbiddenException("Un socio solo puede ver su propia asistencia");
        }
        StringBuilder sql = new StringBuilder("""
                select id, check_in_at, check_out_at, method_in, method_out from attendance
                where gym_id = ? and user_id = ?""");
        List<Object> args = new ArrayList<>(List.of(gymId, userId));
        if (from != null && !from.isBlank()) {
            sql.append(" and check_in_at >= ?");
            args.add(from);
        }
        if (to != null && !to.isBlank()) {
            sql.append(" and check_in_at <= ?");
            args.add(to + "T23:59:59.999Z");
        }
        sql.append(" order by check_in_at desc limit ?");
        args.add(Math.min(Math.max(limit, 1), 500));
        List<Map<String, Object>> rows = jdbc.query(sql.toString(), (rs, i) -> {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("id", rs.getLong("id"));
            row.put("checkInAt", rs.getString("check_in_at"));
            row.put("checkOutAt", rs.getString("check_out_at"));
            row.put("methodIn", rs.getString("method_in"));
            row.put("methodOut", rs.getString("method_out"));
            return row;
        }, args.toArray());
        return Map.of("items", rows);
    }

    @GetMapping("/access/attempts")
    public Map<String, Object> attempts(@RequestParam(name = "limit", defaultValue = "30") int limit) {
        TenantContext.requireRole("ADMIN", "MANAGER", "TRAINER");
        long gymId = TenantContext.requireGymId();
        List<Map<String, Object>> rows = jdbc.query("""
                select a.id, a.user_id, u.first_name, u.last_name, a.at, a.method, a.result, a.message
                from access_attempts a left join users u on u.id = a.user_id
                where a.gym_id = ? order by a.at desc limit ?""",
                (rs, i) -> {
                    Map<String, Object> row = new LinkedHashMap<>();
                    row.put("id", rs.getLong("id"));
                    row.put("userId", rs.getObject("user_id"));
                    row.put("firstName", rs.getString("first_name"));
                    row.put("lastName", rs.getString("last_name"));
                    row.put("at", rs.getString("at"));
                    row.put("method", rs.getString("method"));
                    row.put("result", rs.getString("result"));
                    row.put("message", rs.getString("message"));
                    return row;
                }, gymId, Math.min(Math.max(limit, 1), 200));
        return Map.of("items", rows);
    }

    private Long resolveUser(long gymId, Long userId, String dni) {
        if (userId != null) {
            return userId;
        }
        if (dni == null || dni.isBlank()) {
            return null;
        }
        List<Long> ids = jdbc.queryForList(
                "select user_id from gym_users where gym_id = ? and dni = ?", Long.class, gymId, dni.trim());
        return ids.isEmpty() ? null : ids.get(0);
    }

    private Map<String, Object> currentMembership(long gymId, Long userId) {
        List<Map<String, Object>> rows = jdbc.query("""
                select m.id, m.plan_id, p.name as plan_name, m.ends_on
                from memberships m join plans p on p.id = m.plan_id
                where m.gym_id = ? and m.user_id = ? and m.status = 'active'
                order by m.ends_on desc limit 1""",
                (rs, i) -> {
                    Map<String, Object> row = new LinkedHashMap<>();
                    row.put("id", rs.getLong("id"));
                    row.put("planId", rs.getLong("plan_id"));
                    row.put("planName", rs.getString("plan_name"));
                    row.put("endsOn", rs.getString("ends_on"));
                    return row;
                }, gymId, userId);
        return rows.isEmpty() ? null : rows.get(0);
    }

    private int graceDays(long gymId) {
        Integer grace = jdbc.queryForObject("select grace_days from gyms where id = ?", Integer.class, gymId);
        return grace == null ? 0 : grace;
    }
}
