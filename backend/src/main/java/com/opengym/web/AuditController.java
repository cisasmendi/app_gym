package com.opengym.web;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import com.opengym.tenancy.TenantContext;

import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

/** Lectura del registro de auditoria de la sede (solo ADMIN). */
@RestController
@RequestMapping("/api/v1/gyms/{gymId}/audit")
public class AuditController {

    private final JdbcTemplate jdbc;

    public AuditController(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @GetMapping
    public Map<String, Object> list(
            @RequestParam(name = "action", required = false) String action,
            @RequestParam(name = "entity", required = false) String entity,
            @RequestParam(name = "limit", defaultValue = "50") int limit) {

        TenantContext.requireRole("ADMIN");
        long gymId = TenantContext.requireGymId();
        int size = Math.max(1, Math.min(limit, 200));
        StringBuilder sql = new StringBuilder("""
                select a.id, a.user_id, a.action, a.entity, a.entity_id, a.detail, a.at,
                       u.first_name, u.last_name
                from audit_log a
                left join users u on u.id = a.user_id
                where a.gym_id = ?""");
        List<Object> args = new ArrayList<>(List.of(gymId));
        if (action != null && !action.isBlank()) {
            sql.append(" and a.action = ?");
            args.add(action.trim());
        }
        if (entity != null && !entity.isBlank()) {
            sql.append(" and a.entity = ?");
            args.add(entity.trim());
        }
        sql.append(" order by a.at desc, a.id desc limit ?");
        args.add(size);

        List<Map<String, Object>> items = jdbc.query(sql.toString(), (rs, i) -> {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("id", rs.getLong("id"));
            row.put("userId", rs.getObject("user_id"));
            row.put("userName", ((rs.getString("first_name") == null ? "" : rs.getString("first_name")) + " "
                    + (rs.getString("last_name") == null ? "" : rs.getString("last_name"))).trim());
            row.put("action", rs.getString("action"));
            row.put("entity", rs.getString("entity"));
            row.put("entityId", rs.getString("entity_id"));
            row.put("detail", rs.getString("detail"));
            row.put("at", rs.getString("at"));
            return row;
        }, args.toArray());

        Map<String, Object> body = new LinkedHashMap<>();
        body.put("items", items);
        body.put("count", items.size());
        return body;
    }
}
