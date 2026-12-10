package com.opengym.trainer;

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
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

/**
 * Rutinas del trainer: dias e items que salen del inventario de la sede.
 * El socio solo puede leer las suyas; el trainer/admin/manager editan.
 */
@RestController
@RequestMapping("/api/v1/gyms/{gymId}")
public class RoutinesController {

    public record ItemRequest(Long gymExerciseId, Integer sets, String reps, Integer restSeconds,
            String loadNote, String tempo, String rpe, String notes) {
    }

    public record DayRequest(String label, String focus, Integer position, List<ItemRequest> items) {
    }

    public record RoutineRequest(Long socioUserId, Long trainerUserId, String name, String goal, String notes,
            String status, String validFrom, String validUntil, List<DayRequest> days) {
    }

    public record AssignmentRequest(Long trainerUserId, Long socioUserId, Boolean active) {
    }

    private final JdbcTemplate jdbc;

    public RoutinesController(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    // ---------------------------------------------------------- asignaciones

    @GetMapping("/trainer-assignments")
    public Map<String, Object> assignments(@RequestParam(name = "trainerUserId", required = false) Long trainerUserId,
            @RequestParam(name = "active", required = false) Boolean active) {

        long gymId = TenantContext.requireGymId();
        StringBuilder sql = new StringBuilder("""
                select a.id, a.trainer_user_id, a.socio_user_id, a.active, a.since,
                       t.first_name as trainer_first, t.last_name as trainer_last,
                       s.first_name as socio_first, s.last_name as socio_last
                from trainer_assignments a
                join users t on t.id = a.trainer_user_id
                join users s on s.id = a.socio_user_id
                where a.gym_id = ?""");
        List<Object> args = new ArrayList<>(List.of(gymId));
        if (trainerUserId != null) {
            sql.append(" and a.trainer_user_id = ?");
            args.add(trainerUserId);
        }
        if (active != null) {
            sql.append(" and a.active = ").append(active ? "1" : "0");
        }
        sql.append(" order by s.last_name, s.first_name");
        return Map.of("items", jdbc.query(sql.toString(), (rs, i) -> {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("id", rs.getLong("id"));
            row.put("trainerUserId", rs.getLong("trainer_user_id"));
            row.put("socioUserId", rs.getLong("socio_user_id"));
            row.put("active", rs.getInt("active") == 1);
            row.put("since", rs.getString("since"));
            row.put("trainerName", rs.getString("trainer_first") + " " + rs.getString("trainer_last"));
            row.put("socioName", rs.getString("socio_first") + " " + rs.getString("socio_last"));
            return row;
        }, args.toArray()));
    }

    @PostMapping("/trainer-assignments")
    @Transactional
    public Map<String, Object> assign(@RequestBody AssignmentRequest request) {
        TenantContext.requireRole("ADMIN", "MANAGER", "TRAINER");
        long gymId = TenantContext.requireGymId();
        if (request == null || request.trainerUserId() == null || request.socioUserId() == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "trainerUserId y socioUserId son obligatorios");
        }
        requireGymRole(gymId, request.trainerUserId(), "TRAINER");
        requireGymRole(gymId, request.socioUserId(), "SOCIO");
        Integer exists = jdbc.queryForObject("""
                select count(*) from trainer_assignments
                where gym_id = ? and trainer_user_id = ? and socio_user_id = ?""",
                Integer.class, gymId, request.trainerUserId(), request.socioUserId());
        if (exists != null && exists > 0) {
            jdbc.update("""
                    update trainer_assignments set active = ? where gym_id = ?
                      and trainer_user_id = ? and socio_user_id = ?""",
                    request.active() == null || request.active() ? 1 : 0,
                    gymId, request.trainerUserId(), request.socioUserId());
        } else {
            jdbc.update("""
                    insert into trainer_assignments (gym_id, trainer_user_id, socio_user_id, active, since)
                    values (?, ?, ?, 1, ?)""",
                    gymId, request.trainerUserId(), request.socioUserId(), Dates.now());
        }
        return Map.of("ok", true);
    }

    // --------------------------------------------------------------- rutinas

    @GetMapping("/routines")
    public Map<String, Object> routines(
            @RequestParam(name = "socioUserId", required = false) Long socioUserId,
            @RequestParam(name = "status", required = false) String status) {

        long gymId = TenantContext.requireGymId();
        Long actor = TenantContext.requireUserId();
        boolean socio = "SOCIO".equals(TenantContext.role());
        if (socio) {
            socioUserId = actor;
        }
        StringBuilder sql = new StringBuilder("""
                select r.id, r.socio_user_id, r.trainer_user_id, r.name, r.goal, r.notes, r.status,
                       r.valid_from, r.valid_until, r.created_at, r.updated_at,
                       s.first_name as socio_first, s.last_name as socio_last
                from routines r join users s on s.id = r.socio_user_id
                where r.gym_id = ?""");
        List<Object> args = new ArrayList<>(List.of(gymId));
        if (socioUserId != null) {
            sql.append(" and r.socio_user_id = ?");
            args.add(socioUserId);
        }
        if (status != null && !status.isBlank()) {
            sql.append(" and r.status = ?");
            args.add(status);
        }
        sql.append(" order by r.created_at desc");
        return Map.of("items", jdbc.query(sql.toString(), (rs, i) -> {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("id", rs.getLong("id"));
            row.put("socioUserId", rs.getLong("socio_user_id"));
            row.put("trainerUserId", rs.getObject("trainer_user_id"));
            row.put("name", rs.getString("name"));
            row.put("goal", rs.getString("goal"));
            row.put("status", rs.getString("status"));
            row.put("validFrom", rs.getString("valid_from"));
            row.put("validUntil", rs.getString("valid_until"));
            row.put("createdAt", rs.getString("created_at"));
            row.put("socioName", rs.getString("socio_first") + " " + rs.getString("socio_last"));
            return row;
        }, args.toArray()));
    }

    @GetMapping("/routines/{id}")
    public Map<String, Object> routine(@PathVariable("id") long id) {
        long gymId = TenantContext.requireGymId();
        Map<String, Object> routine = findRoutine(gymId, id);
        authorizeRead(routine);

        List<Map<String, Object>> days = new ArrayList<>();
        List<Map<String, Object>> dayRows = jdbc.query("""
                select id, position, label, focus from routine_days where routine_id = ? order by position""",
                (rs, i) -> {
                    Map<String, Object> row = new LinkedHashMap<>();
                    row.put("id", rs.getLong("id"));
                    row.put("position", rs.getInt("position"));
                    row.put("label", rs.getString("label"));
                    row.put("focus", rs.getString("focus"));
                    return row;
                }, id);

        for (Map<String, Object> day : dayRows) {
            long dayId = ((Number) day.get("id")).longValue();
            day.put("items", jdbc.query("""
                    select ri.id, ri.position, ri.gym_exercise_id, ri.sets, ri.reps, ri.rest_seconds,
                           ri.load_note, ri.tempo, ri.rpe, ri.notes,
                           coalesce(ge.name_override, ci.name, ce.name, ge.machine_name) as exercise_name,
                           ge.machine_name
                    from routine_items ri
                    join gym_exercises ge on ge.id = ri.gym_exercise_id
                    left join catalog_exercises ce on ce.id = ge.catalog_exercise_id
                    left join catalog_exercise_i18n ci on ci.exercise_id = ge.catalog_exercise_id and ci.lang = 'es'
                    where ri.routine_day_id = ? order by ri.position""",
                    (rs, i) -> {
                        Map<String, Object> row = new LinkedHashMap<>();
                        row.put("id", rs.getLong("id"));
                        row.put("gymExerciseId", rs.getLong("gym_exercise_id"));
                        row.put("name", rs.getString("exercise_name"));
                        row.put("machineName", rs.getString("machine_name"));
                        row.put("sets", rs.getObject("sets"));
                        row.put("reps", rs.getString("reps"));
                        row.put("restSeconds", rs.getObject("rest_seconds"));
                        row.put("loadNote", rs.getString("load_note"));
                        row.put("tempo", rs.getString("tempo"));
                        row.put("rpe", rs.getString("rpe"));
                        row.put("notes", rs.getString("notes"));
                        return row;
                    }, dayId));
            days.add(day);
        }
        routine.put("days", days);
        return routine;
    }

    @PostMapping("/routines")
    @Transactional
    public Map<String, Object> createRoutine(@RequestBody RoutineRequest request) {
        TenantContext.requireRole("ADMIN", "MANAGER", "TRAINER");
        long gymId = TenantContext.requireGymId();
        Long actor = TenantContext.requireUserId();
        if (request == null || request.socioUserId() == null || request.name() == null || request.name().isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "socioUserId y name son obligatorios");
        }
        requireGymRole(gymId, request.socioUserId(), "SOCIO");
        if (request.trainerUserId() != null) {
            requireGymRole(gymId, request.trainerUserId(), "TRAINER");
        }
        String now = Dates.now();
        Long trainerId = request.trainerUserId() == null && "TRAINER".equals(TenantContext.role()) ? actor
                : request.trainerUserId();
        String status = request.status() == null ? "draft" : request.status();
        if (!List.of("draft", "active", "archived").contains(status)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Estado de rutina inválido");
        }

        var keys = new org.springframework.jdbc.support.GeneratedKeyHolder();
        final Long trainerFinal = trainerId;
        jdbc.update(connection -> {
            var ps = connection.prepareStatement("""
                    insert into routines (gym_id, socio_user_id, trainer_user_id, name, goal, notes, status,
                       valid_from, valid_until, created_at, updated_at)
                    values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)""", new String[] { "id" });
            ps.setLong(1, gymId);
            ps.setLong(2, request.socioUserId());
            if (trainerFinal == null) {
                ps.setNull(3, java.sql.Types.INTEGER);
            } else {
                ps.setLong(3, trainerFinal);
            }
            ps.setString(4, request.name().trim());
            ps.setString(5, request.goal());
            ps.setString(6, request.notes());
            ps.setString(7, status);
            ps.setString(8, request.validFrom());
            ps.setString(9, request.validUntil());
            ps.setString(10, now);
            ps.setString(11, now);
            return ps;
        }, keys);
        long routineId = keys.getKey() == null ? -1 : keys.getKey().longValue();

        writeDays(gymId, routineId, request.days());
        return routine(routineId);
    }

    @PutMapping("/routines/{id}")
    @Transactional
    public Map<String, Object> updateRoutine(@PathVariable("id") long id, @RequestBody RoutineRequest request) {
        TenantContext.requireRole("ADMIN", "MANAGER", "TRAINER");
        long gymId = TenantContext.requireGymId();
        findRoutine(gymId, id);
        String status = request.status();
        if (status != null && !List.of("draft", "active", "archived").contains(status)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Estado de rutina inválido");
        }
        jdbc.update("""
                update routines set name = coalesce(?, name), goal = coalesce(?, goal), notes = coalesce(?, notes),
                  status = coalesce(?, status), valid_from = coalesce(?, valid_from),
                  valid_until = coalesce(?, valid_until), updated_at = ?, version = version + 1
                where gym_id = ? and id = ?""",
                request.name(), request.goal(), request.notes(), status, request.validFrom(),
                request.validUntil(), Dates.now(), gymId, id);

        if (request.days() != null) {
            jdbc.update("delete from routine_items where routine_day_id in"
                    + " (select id from routine_days where routine_id = ?)", id);
            jdbc.update("delete from routine_days where routine_id = ?", id);
            writeDays(gymId, id, request.days());
        }
        jdbc.update("update routines set updated_at = ? where id = ?", Dates.now(), id);
        return routine(id);
    }

    private void writeDays(long gymId, long routineId, List<DayRequest> days) {
        if (days == null) {
            return;
        }
        int position = 0;
        for (DayRequest day : days) {
            if (day.label() == null || day.label().isBlank()) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Cada día necesita un label");
            }
            int dayPosition = day.position() == null ? position : day.position();
            var dayKeys = new org.springframework.jdbc.support.GeneratedKeyHolder();
            final int dayPos = dayPosition;
            jdbc.update(connection -> {
                var ps = connection.prepareStatement(
                        "insert into routine_days (routine_id, position, label, focus) values (?, ?, ?, ?)",
                        new String[] { "id" });
                ps.setLong(1, routineId);
                ps.setInt(2, dayPos);
                ps.setString(3, day.label().trim());
                ps.setString(4, day.focus());
                return ps;
            }, dayKeys);
            long dayId = dayKeys.getKey() == null ? -1 : dayKeys.getKey().longValue();
            position++;

            List<ItemRequest> items = day.items() == null ? List.of() : day.items();
            int itemPos = 0;
            for (ItemRequest item : items) {
                requireGymExercise(gymId, item.gymExerciseId());
                jdbc.update("""
                        insert into routine_items (routine_day_id, position, gym_exercise_id, sets, reps,
                           rest_seconds, load_note, tempo, rpe, notes)
                        values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)""",
                        dayId, itemPos++, item.gymExerciseId(), item.sets(), item.reps(), item.restSeconds(),
                        item.loadNote(), item.tempo(), item.rpe(), item.notes());
            }
        }
    }

    // -------------------------------------------------------------- sesiones

    @PostMapping("/workout-sessions")
    public Map<String, Object> startSession(@RequestBody Map<String, Object> request) {
        long gymId = TenantContext.requireGymId();
        Long actor = TenantContext.requireUserId();
        Long socioId = request.get("socioUserId") instanceof Number number ? number.longValue() : actor;
        if ("SOCIO".equals(TenantContext.role()) && !actor.equals(socioId)) {
            throw new TenantContext.ForbiddenException("Un socio solo registra sus propias sesiones");
        }
        Long dayId = request.get("routineDayId") instanceof Number number ? number.longValue() : null;
        var keys = new org.springframework.jdbc.support.GeneratedKeyHolder();
        jdbc.update(connection -> {
            var ps = connection.prepareStatement("""
                    insert into workout_sessions (gym_id, socio_user_id, routine_day_id, started_at, notes)
                    values (?, ?, ?, ?, ?)""", new String[] { "id" });
            ps.setLong(1, gymId);
            ps.setLong(2, socioId);
            if (dayId == null) {
                ps.setNull(3, java.sql.Types.INTEGER);
            } else {
                ps.setLong(3, dayId);
            }
            ps.setString(4, Dates.now());
            ps.setString(5, request.get("notes") instanceof String notes ? notes : null);
            return ps;
        }, keys);
        return Map.of("sessionId", keys.getKey() == null ? -1 : keys.getKey().longValue());
    }

    @PostMapping("/workout-sessions/{id}/finish")
    public Map<String, Object> finishSession(@PathVariable("id") long id,
            @RequestBody(required = false) Map<String, Object> request) {

        long gymId = TenantContext.requireGymId();
        Integer exists = jdbc.queryForObject(
                "select count(*) from workout_sessions where gym_id = ? and id = ?", Integer.class, gymId, id);
        if (exists == null || exists == 0) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Sesión inexistente");
        }
        String notes = request != null && request.get("notes") instanceof String value ? value : null;
        jdbc.update("update workout_sessions set finished_at = ?, notes = coalesce(?, notes) where id = ?",
                Dates.now(), notes, id);
        return Map.of("ok", true, "id", id);
    }

    // --------------------------------------------------------------- helpers

    private Map<String, Object> findRoutine(long gymId, long id) {
        List<Map<String, Object>> rows = jdbc.query("""
                select id, socio_user_id, trainer_user_id, name, goal, notes, status, valid_from, valid_until,
                       created_at, updated_at
                from routines where gym_id = ? and id = ?""",
                (rs, i) -> {
                    Map<String, Object> row = new LinkedHashMap<>();
                    row.put("id", rs.getLong("id"));
                    row.put("socioUserId", rs.getLong("socio_user_id"));
                    row.put("trainerUserId", rs.getObject("trainer_user_id"));
                    row.put("name", rs.getString("name"));
                    row.put("goal", rs.getString("goal"));
                    row.put("notes", rs.getString("notes"));
                    row.put("status", rs.getString("status"));
                    row.put("validFrom", rs.getString("valid_from"));
                    row.put("validUntil", rs.getString("valid_until"));
                    row.put("createdAt", rs.getString("created_at"));
                    row.put("updatedAt", rs.getString("updated_at"));
                    return row;
                }, gymId, id);
        if (rows.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Rutina inexistente");
        }
        return rows.get(0);
    }

    private void authorizeRead(Map<String, Object> routine) {
        if (!"SOCIO".equals(TenantContext.role())) {
            return;
        }
        long actor = TenantContext.requireUserId();
        Object socioId = routine.get("socioUserId");
        if (!(socioId instanceof Number number) || number.longValue() != actor) {
            throw new TenantContext.ForbiddenException("La rutina pertenece a otro socio");
        }
    }

    private void requireGymRole(long gymId, long userId, String role) {
        Integer exists = jdbc.queryForObject(
                "select count(*) from gym_users where gym_id = ? and user_id = ? and role = ?",
                Integer.class, gymId, userId, role);
        if (exists == null || exists == 0) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "El usuario " + userId + " no tiene rol " + role + " en esta sede");
        }
    }

    private void requireGymExercise(long gymId, Long gymExerciseId) {
        if (gymExerciseId == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Cada ítem necesita gymExerciseId");
        }
        Integer exists = jdbc.queryForObject(
                "select count(*) from gym_exercises where gym_id = ? and id = ? and available = 1",
                Integer.class, gymId, gymExerciseId);
        if (exists == null || exists == 0) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "El ejercicio " + gymExerciseId + " no está disponible en esta sede");
        }
    }
}
