package com.opengym.owner;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import com.opengym.tenancy.TenantContext;
import com.opengym.util.Dates;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Vista de owner sobre sus sedes: listado y consolidado del mes. */
@RestController
@RequestMapping("/api/v1/owners/{ownerId}")
public class OwnersController {

    private final JdbcTemplate jdbc;

    public OwnersController(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @GetMapping("/gyms")
    public Map<String, Object> gyms() {
        long ownerId = TenantContext.require().ownerId();
        List<Map<String, Object>> items = jdbc.query("""
                select g.id, g.name, g.slug, g.timezone, g.currency, g.active,
                       (select count(*) from gym_users gu where gu.gym_id = g.id and gu.role = 'SOCIO'
                         and gu.active = 1) as socios,
                       (select count(*) from memberships m where m.gym_id = g.id and m.status = 'active'
                         and m.ends_on >= ?) as active_memberships,
                       (select count(*) from attendance a where a.gym_id = g.id
                         and a.check_out_at is null) as inside
                from gyms g where g.owner_id = ? order by g.name""",
                (rs, i) -> {
                    Map<String, Object> row = new LinkedHashMap<>();
                    row.put("id", rs.getLong("id"));
                    row.put("name", rs.getString("name"));
                    row.put("slug", rs.getString("slug"));
                    row.put("timezone", rs.getString("timezone"));
                    row.put("currency", rs.getString("currency"));
                    row.put("active", rs.getInt("active") == 1);
                    row.put("socios", rs.getInt("socios"));
                    row.put("activeMemberships", rs.getInt("active_memberships"));
                    row.put("inside", rs.getInt("inside"));
                    return row;
                }, Dates.today(), ownerId);
        return Map.of("total", items.size(), "items", items);
    }

    public record GymRequest(String name, String slug, String timezone, String currency, Integer graceDays,
            String address) {
    }

    @org.springframework.web.bind.annotation.PostMapping("/gyms")
    public Map<String, Object> createGym(@org.springframework.web.bind.annotation.RequestBody GymRequest request) {
        long ownerId = TenantContext.require().ownerId();
        if (request == null || request.name() == null || request.name().isBlank()
                || request.slug() == null || request.slug().isBlank()) {
            throw new org.springframework.web.server.ResponseStatusException(
                    org.springframework.http.HttpStatus.BAD_REQUEST, "name y slug son obligatorios");
        }
        String slug = request.slug().trim().toLowerCase().replaceAll("[^a-z0-9-]", "-");
        Integer exists = jdbc.queryForObject(
                "select count(*) from gyms where owner_id = ? and slug = ?", Integer.class, ownerId, slug);
        if (exists != null && exists > 0) {
            throw new org.springframework.web.server.ResponseStatusException(
                    org.springframework.http.HttpStatus.CONFLICT, "Ese slug ya existe en el owner");
        }
        var keys = new org.springframework.jdbc.support.GeneratedKeyHolder();
        jdbc.update(connection -> {
            var ps = connection.prepareStatement("""
                    insert into gyms (owner_id, name, slug, timezone, currency, grace_days, address, active, created_at)
                    values (?, ?, ?, ?, ?, ?, ?, 1, ?)""", new String[] { "id" });
            ps.setLong(1, ownerId);
            ps.setString(2, request.name().trim());
            ps.setString(3, slug);
            ps.setString(4, request.timezone() == null ? "America/Argentina/Buenos_Aires" : request.timezone());
            ps.setString(5, request.currency() == null ? "ARS" : request.currency());
            ps.setInt(6, request.graceDays() == null ? 3 : request.graceDays());
            ps.setString(7, request.address());
            ps.setString(8, Dates.now());
            return ps;
        }, keys);
        long gymId = keys.getKey() == null ? -1 : keys.getKey().longValue();
        return Map.of("id", gymId, "slug", slug, "name", request.name().trim());
    }

    @GetMapping("/summary")
    public Map<String, Object> summary() {
        long ownerId = TenantContext.require().ownerId();
        String monthStart = Dates.today().substring(0, 8) + "01";
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("ownerId", ownerId);
        body.put("gyms", jdbc.queryForObject(
                "select count(*) from gyms where owner_id = ?", Integer.class, ownerId));
        body.put("socios", jdbc.queryForObject("""
                select count(*) from gym_users gu join gyms g on g.id = gu.gym_id
                where g.owner_id = ? and gu.role = 'SOCIO' and gu.active = 1""", Integer.class, ownerId));
        body.put("monthIncomeCents", jdbc.queryForObject("""
                select coalesce(sum(p.amount_cents), 0) from payments p join gyms g on g.id = p.gym_id
                where g.owner_id = ? and p.status = 'approved' and p.created_at >= ?""",
                Long.class, ownerId, monthStart + "T00:00:00Z"));
        body.put("monthExpensesCents", jdbc.queryForObject("""
                select coalesce(sum(e.amount_cents), 0) from expenses e join gyms g on g.id = e.gym_id
                where g.owner_id = ? and e.expense_date >= ?""", Long.class, ownerId, monthStart));
        return body;
    }
}
