package com.opengym.gym;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import com.opengym.tenancy.TenantContext;

import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

/** Configuracion de la sede: identidad, zona horaria, moneda, gracia y consentimiento. */
@RestController
@RequestMapping("/api/v1/gyms/{gymId}")
public class GymController {

    public record SettingsRequest(String name, String timezone, String currency, Integer graceDays,
            String consentVersion, String address, Boolean active) {
    }

    private final JdbcTemplate jdbc;

    public GymController(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @GetMapping
    public Map<String, Object> get() {
        long gymId = TenantContext.requireGymId();
        List<Map<String, Object>> rows = jdbc.query("""
                select id, owner_id, name, slug, timezone, currency, grace_days, consent_version, address,
                       active, created_at from gyms where id = ?""",
                (rs, i) -> {
                    Map<String, Object> row = new LinkedHashMap<>();
                    row.put("id", rs.getLong("id"));
                    row.put("ownerId", rs.getLong("owner_id"));
                    row.put("name", rs.getString("name"));
                    row.put("slug", rs.getString("slug"));
                    row.put("timezone", rs.getString("timezone"));
                    row.put("currency", rs.getString("currency"));
                    row.put("graceDays", rs.getInt("grace_days"));
                    row.put("consentVersion", rs.getString("consent_version"));
                    row.put("address", rs.getString("address"));
                    row.put("active", rs.getInt("active") == 1);
                    row.put("createdAt", rs.getString("created_at"));
                    return row;
                }, gymId);
        if (rows.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Sede inexistente");
        }
        return rows.get(0);
    }

    @PatchMapping
    public Map<String, Object> update(@RequestBody SettingsRequest request) {
        TenantContext.requireRole("ADMIN", "MANAGER");
        long gymId = TenantContext.requireGymId();
        if (request.graceDays() != null && (request.graceDays() < 0 || request.graceDays() > 30)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "graceDays debe estar entre 0 y 30");
        }
        jdbc.update("""
                update gyms set name = coalesce(?, name), timezone = coalesce(?, timezone),
                  currency = coalesce(?, currency), grace_days = coalesce(?, grace_days),
                  consent_version = coalesce(?, consent_version), address = coalesce(?, address),
                  active = coalesce(?, active)
                where id = ?""",
                request.name(), request.timezone(), request.currency(), request.graceDays(),
                request.consentVersion(), request.address(),
                request.active() == null ? null : (request.active() ? 1 : 0), gymId);
        return get();
    }
}
