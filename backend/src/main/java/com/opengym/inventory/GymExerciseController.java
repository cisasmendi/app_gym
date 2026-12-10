package com.opengym.inventory;

import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import com.opengym.media.MediaService;
import com.opengym.tenancy.TenantContext;

import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

/**
 * Inventario por ejercicio disponible en la sede (no por unidad de maquina).
 * Admin, manager y trainer cargan; solo admin borra.
 */
@RestController
@RequestMapping("/api/v1/gyms/{gymId}/exercises")
public class GymExerciseController {

    public record ExerciseRequest(
            String catalogExerciseId,
            String name,
            String machineName,
            Boolean available,
            String notes,
            Long photoAssetId,
            Long videoAssetId,
            Long thumbAssetId) {
    }

    private final JdbcTemplate jdbc;
    private final MediaService mediaService;

    public GymExerciseController(JdbcTemplate jdbc, MediaService mediaService) {
        this.jdbc = jdbc;
        this.mediaService = mediaService;
    }

    @GetMapping
    public Map<String, Object> list(
            @RequestParam(name = "q", required = false) String q,
            @RequestParam(name = "available", required = false) Boolean available) {

        long gymId = TenantContext.requireGymId();
        StringBuilder sql = new StringBuilder("""
                select ge.id, ge.catalog_exercise_id, ge.name_override, ge.machine_name, ge.available,
                       ge.notes, ge.photo_asset_id, ge.video_asset_id, ge.thumb_asset_id, ge.created_at,
                       ge.updated_at, coalesce(ge.name_override, i.name, e.name) as display_name,
                       e.body_part, e.target, e.equipment
                from gym_exercises ge
                left join catalog_exercises e on e.id = ge.catalog_exercise_id
                left join catalog_exercise_i18n i on i.exercise_id = ge.catalog_exercise_id and i.lang = 'es'
                where ge.gym_id = ?""");
        List<Object> args = new ArrayList<>(List.of(gymId));
        if (q != null && !q.isBlank()) {
            sql.append(" and (lower(coalesce(ge.name_override, i.name, e.name, ge.machine_name, '')) like ?)")
                    .append(" or lower(coalesce(ge.machine_name, '')) like ?");
            args.add("%" + q.trim().toLowerCase() + "%");
            args.add("%" + q.trim().toLowerCase() + "%");
        }
        if (available != null) {
            sql.append(" and ge.available = ").append(available ? "1" : "0");
        }
        sql.append(" order by display_name");

        List<Map<String, Object>> rows = jdbc.query(sql.toString(), (rs, i) -> {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("id", rs.getLong("id"));
            row.put("catalogExerciseId", rs.getString("catalog_exercise_id"));
            row.put("name", rs.getString("display_name"));
            row.put("machineName", rs.getString("machine_name"));
            row.put("available", rs.getInt("available") == 1);
            row.put("notes", rs.getString("notes"));
            row.put("photoAssetId", rs.getObject("photo_asset_id"));
            row.put("videoAssetId", rs.getObject("video_asset_id"));
            row.put("thumbAssetId", rs.getObject("thumb_asset_id"));
            row.put("bodyPart", rs.getString("body_part"));
            row.put("target", rs.getString("target"));
            row.put("equipment", rs.getString("equipment"));
            row.put("createdAt", rs.getString("created_at"));
            row.put("updatedAt", rs.getString("updated_at"));
            return row;
        }, args.toArray());

        return Map.of("total", rows.size(), "items", rows);
    }

    @PostMapping
    public Map<String, Object> create(@RequestBody ExerciseRequest request) {
        TenantContext.requireRole("ADMIN", "MANAGER", "TRAINER");
        long gymId = TenantContext.requireGymId();
        validateAssets(gymId, request);
        if (request.catalogExerciseId() != null && !request.catalogExerciseId().isBlank()) {
            Integer exists = jdbc.queryForObject(
                    "select count(*) from catalog_exercises where id = ?", Integer.class,
                    request.catalogExerciseId());
            if (exists == null || exists == 0) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Ejercicio de catálogo inexistente");
            }
        } else if (request.name() == null || request.name().isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Indicá catalogExerciseId o name para un ejercicio propio");
        }

        String now = Instant.now().toString();
        org.springframework.jdbc.support.KeyHolder keys = new org.springframework.jdbc.support.GeneratedKeyHolder();
        Integer duplicates = jdbc.queryForObject("""
                select count(*) from gym_exercises where gym_id = ?
                  and catalog_exercise_id is not null and catalog_exercise_id = ?""",
                Integer.class, gymId, blankToNull(request.catalogExerciseId()));
        if (duplicates != null && duplicates > 0) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Ese ejercicio ya está en el inventario de la sede");
        }
        try {
            jdbc.update(connection -> {
                var ps = connection.prepareStatement("""
                        insert into gym_exercises
                          (gym_id, catalog_exercise_id, name_override, machine_name, available, notes,
                           photo_asset_id, video_asset_id, thumb_asset_id, created_by, created_at)
                        values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)""", new String[] { "id" });
                ps.setLong(1, gymId);
                ps.setString(2, blankToNull(request.catalogExerciseId()));
                ps.setString(3, blankToNull(request.name()));
                ps.setString(4, blankToNull(request.machineName()));
                ps.setInt(5, request.available() == null || request.available() ? 1 : 0);
                ps.setString(6, blankToNull(request.notes()));
                setNullableLong(ps, 7, request.photoAssetId());
                setNullableLong(ps, 8, request.videoAssetId());
                setNullableLong(ps, 9, request.thumbAssetId());
                ps.setLong(10, TenantContext.requireUserId());
                ps.setString(11, now);
                return ps;
            }, keys);
        } catch (org.springframework.dao.DataAccessException e) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Ese ejercicio ya está en el inventario de la sede");
        }

        long id = keys.getKey() == null ? -1 : keys.getKey().longValue();
        return findOne(gymId, id);
    }

    @PutMapping("/{id}")
    public Map<String, Object> update(@PathVariable("id") long id, @RequestBody ExerciseRequest request) {
        TenantContext.requireRole("ADMIN", "MANAGER", "TRAINER");
        long gymId = TenantContext.requireGymId();
        requireOwned(gymId, id);
        validateAssets(gymId, request);

        jdbc.update("""
                update gym_exercises set
                  name_override = coalesce(?, name_override),
                  machine_name = coalesce(?, machine_name),
                  available = coalesce(?, available),
                  notes = coalesce(?, notes),
                  photo_asset_id = coalesce(?, photo_asset_id),
                  video_asset_id = coalesce(?, video_asset_id),
                  thumb_asset_id = coalesce(?, thumb_asset_id),
                  updated_at = ?,
                  version = version + 1
                where gym_id = ? and id = ?""",
                blankToNull(request.name()),
                blankToNull(request.machineName()),
                request.available() == null ? null : (request.available() ? 1 : 0),
                blankToNull(request.notes()),
                request.photoAssetId(),
                request.videoAssetId(),
                request.thumbAssetId(),
                Instant.now().toString(),
                gymId, id);

        return findOne(gymId, id);
    }

    @DeleteMapping("/{id}")
    public Map<String, Object> delete(@PathVariable("id") long id) {
        TenantContext.requireRole("ADMIN");
        long gymId = TenantContext.requireGymId();
        requireOwned(gymId, id);
        Integer used = jdbc.queryForObject(
                "select count(*) from routine_items ri join routine_days rd on rd.id = ri.routine_day_id"
                        + " join routines r on r.id = rd.routine_id"
                        + " where ri.gym_exercise_id = ? and r.status <> 'archived'",
                Integer.class, id);
        if (used != null && used > 0) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "El ejercicio está en rutinas activas o borradores; archivá esas rutinas primero");
        }
        jdbc.update("delete from gym_exercises where gym_id = ? and id = ?", gymId, id);
        return Map.of("deleted", id);
    }

    private void validateAssets(long gymId, ExerciseRequest request) {
        for (Long mediaId : new Long[] { request.photoAssetId(), request.videoAssetId(), request.thumbAssetId() }) {
            if (mediaId != null && !mediaService.belongsToGym(gymId, mediaId)) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                        "El media " + mediaId + " no pertenece a esta sede");
            }
        }
    }

    private void requireOwned(long gymId, long id) {
        Integer count = jdbc.queryForObject(
                "select count(*) from gym_exercises where gym_id = ? and id = ?", Integer.class, gymId, id);
        if (count == null || count == 0) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Ejercicio de inventario inexistente");
        }
    }

    private Map<String, Object> findOne(long gymId, long id) {
        Map<String, Object> result = list(null, null);
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> items = (List<Map<String, Object>>) result.get("items");
        return items.stream().filter(row -> Long.valueOf(id).equals(row.get("id"))).findFirst()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "No encontrado"));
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

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value;
    }
}
