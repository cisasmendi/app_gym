package com.opengym.users;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import com.opengym.domain.GymUser;
import com.opengym.domain.User;
import com.opengym.repository.GymUserRepository;
import com.opengym.repository.UserRepository;
import com.opengym.tenancy.TenantContext;
import com.opengym.util.Dates;

import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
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
 * Alta y edicion de usuarios de la sede. El usuario es global; el rol vive en gym_users.
 * Un socio puede existir en varias sedes con el mismo email.
 */
@RestController
@RequestMapping("/api/v1/gyms/{gymId}/users")
public class GymUsersController {

    public record CreateUserRequest(String email, String password, String firstName, String lastName,
            String phone, String dni, String role, String birthDate) {
    }

    public record UpdateUserRequest(String firstName, String lastName, String phone, String birthDate,
            String status, Boolean active, String dni) {
    }

    private final JdbcTemplate jdbc;
    private final UserRepository userRepository;
    private final GymUserRepository gymUserRepository;
    private final PasswordEncoder passwordEncoder;

    public GymUsersController(JdbcTemplate jdbc, UserRepository userRepository,
            GymUserRepository gymUserRepository, PasswordEncoder passwordEncoder) {
        this.jdbc = jdbc;
        this.userRepository = userRepository;
        this.gymUserRepository = gymUserRepository;
        this.passwordEncoder = passwordEncoder;
    }

    @GetMapping
    public Map<String, Object> list(
            @RequestParam(name = "role", required = false) String role,
            @RequestParam(name = "q", required = false) String q,
            @RequestParam(name = "active", required = false) Boolean active) {

        TenantContext.requireRole("ADMIN", "MANAGER", "TRAINER");
        long gymId = TenantContext.requireGymId();
        StringBuilder sql = new StringBuilder("""
                select gu.user_id, u.email, u.first_name, u.last_name, u.phone, u.birth_date, u.status,
                       gu.role, gu.dni, gu.active, gu.created_at
                from gym_users gu join users u on u.id = gu.user_id
                where gu.gym_id = ?""");
        List<Object> args = new ArrayList<>(List.of(gymId));
        if (role != null && !role.isBlank()) {
            if (!List.of("ADMIN", "MANAGER", "TRAINER", "SOCIO").contains(role)) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Rol inválido");
            }
            sql.append(" and gu.role = ?");
            args.add(role);
        }
        if (active != null) {
            sql.append(" and gu.active = ").append(active ? "1" : "0");
        }
        if (q != null && !q.isBlank()) {
            sql.append(" and (lower(u.first_name) like ? or lower(u.last_name) like ? or lower(u.email) like ?")
                    .append(" or u.phone like ? or gu.dni like ?)");
            String like = "%" + q.trim().toLowerCase() + "%";
            args.add(like);
            args.add(like);
            args.add(like);
            args.add(like);
            args.add(like);
        }
        sql.append(" order by u.last_name, u.first_name");

        List<Map<String, Object>> items = jdbc.query(sql.toString(), (rs, i) -> {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("userId", rs.getLong("user_id"));
            row.put("email", rs.getString("email"));
            row.put("firstName", rs.getString("first_name"));
            row.put("lastName", rs.getString("last_name"));
            row.put("phone", rs.getString("phone"));
            row.put("birthDate", rs.getString("birth_date"));
            row.put("status", rs.getString("status"));
            row.put("role", rs.getString("role"));
            row.put("dni", rs.getString("dni"));
            row.put("active", rs.getInt("active") == 1);
            row.put("since", rs.getString("created_at"));
            return row;
        }, args.toArray());

        return Map.of("total", items.size(), "items", items);
    }

    @PostMapping
    @Transactional
    public Map<String, Object> create(@RequestBody CreateUserRequest request) {
        TenantContext.requireRole("ADMIN", "MANAGER");
        long gymId = TenantContext.requireGymId();
        if (request == null || request.email() == null || request.email().isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "El email es obligatorio");
        }
        if (request.password() == null || request.password().length() < 8) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "La contraseña debe tener al menos 8 caracteres");
        }
        String role = request.role() == null ? "SOCIO" : request.role();
        if (!List.of("SOCIO", "TRAINER", "MANAGER").contains(role)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Rol inválido: ADMIN se gestiona aparte");
        }
        if (!"SOCIO".equals(TenantContext.role()) && "ADMIN".equals(role)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "No se puede crear otro ADMIN");
        }
        User user = userRepository.findByEmailIgnoreCase(request.email().trim()).orElse(null);
        if (user != null && gymUserRepository.existsByGymIdAndUserId(gymId, user.getId())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Ese email ya está en la sede");
        }
        if (user == null) {
            user = new User();
            user.setEmail(request.email().trim().toLowerCase());
            user.setPasswordHash(passwordEncoder.encode(request.password()));
            user.setFirstName(request.firstName());
            user.setLastName(request.lastName());
            user.setPhone(request.phone());
            user.setBirthDate(request.birthDate());
            user.setStatus("active");
            user.setFailedAttempts(0);
            user.setCreatedAt(Dates.now());
            user = userRepository.save(user);
        }

        if (request.dni() != null && !request.dni().isBlank()) {
            Integer dniTaken = jdbc.queryForObject(
                    "select count(*) from gym_users where gym_id = ? and dni = ?", Integer.class,
                    gymId, request.dni().trim());
            if (dniTaken != null && dniTaken > 0) {
                throw new ResponseStatusException(HttpStatus.CONFLICT, "Ese DNI ya existe en la sede");
            }
        }

        GymUser link = new GymUser();
        link.setGymId(gymId);
        link.setUserId(user.getId());
        link.setRole(GymUser.Role.valueOf(role));
        link.setDni(request.dni());
        link.setStatus("active");
        link.setActive(true);
        link.setCreatedAt(Dates.now());
        gymUserRepository.save(link);

        jdbc.update("insert into audit_log (gym_id, user_id, action, entity, entity_id, at) values (?, ?, ?, ?, ?, ?)",
                gymId, TenantContext.requireUserId(), "user.create", "user", String.valueOf(user.getId()),
                Dates.now());

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("userId", user.getId());
        result.put("email", user.getEmail());
        result.put("role", role);
        return result;
    }

    @PatchMapping("/{userId}")
    @Transactional
    public Map<String, Object> update(@PathVariable("userId") Long userId, @RequestBody UpdateUserRequest request) {
        TenantContext.requireRole("ADMIN", "MANAGER", "TRAINER");
        long gymId = TenantContext.requireGymId();
        GymUser link = gymUserRepository.findByGymIdAndUserId(gymId, userId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Usuario no pertenece a la sede"));
        if ("SOCIO".equals(TenantContext.role()) && !"SOCIO".equals(link.getRole().name())) {
            throw new TenantContext.ForbiddenException("Un socio no puede editar a otro socio");
        }

        User user = userRepository.findById(userId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Usuario inexistente"));
        if (request.firstName() != null) {
            user.setFirstName(request.firstName());
        }
        if (request.lastName() != null) {
            user.setLastName(request.lastName());
        }
        if (request.phone() != null) {
            user.setPhone(request.phone());
        }
        if (request.birthDate() != null) {
            user.setBirthDate(request.birthDate());
        }
        if (request.status() != null) {
            user.setStatus(request.status());
        }
        userRepository.save(user);

        if (request.active() != null) {
            link.setActive(request.active());
            gymUserRepository.save(link);
        }
        if (request.dni() != null && !request.dni().isBlank()) {
            jdbc.update("update gym_users set dni = ?, version = version + 1 where gym_id = ? and user_id = ?",
                    request.dni().trim(), gymId, userId);
        }
        return Map.of("ok", true, "userId", userId);
    }

    @PostMapping("/{userId}/activate")
    public Map<String, Object> activate(@PathVariable("userId") Long userId) {
        return setActive(userId, true);
    }

    @PostMapping("/{userId}/deactivate")
    public Map<String, Object> deactivate(@PathVariable("userId") Long userId) {
        return setActive(userId, false);
    }

    private Map<String, Object> setActive(Long userId, boolean active) {
        TenantContext.requireRole("ADMIN", "MANAGER");
        long gymId = TenantContext.requireGymId();
        Integer exists = jdbc.queryForObject(
                "select count(*) from gym_users where gym_id = ? and user_id = ?", Integer.class, gymId, userId);
        if (exists == null || exists == 0) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Usuario no pertenece a la sede");
        }
        jdbc.update("""
                update gym_users set active = ?, status = ?, version = version + 1
                where gym_id = ? and user_id = ?""",
                active ? 1 : 0, active ? "active" : "inactive", gymId, userId);
        jdbc.update("insert into audit_log (gym_id, user_id, action, entity, entity_id, at) values (?, ?, ?, ?, ?, ?)",
                gymId, TenantContext.requireUserId(), active ? "user.activate" : "user.deactivate",
                "user", String.valueOf(userId), Dates.now());
        return Map.of("ok", true, "userId", userId, "active", active);
    }
}
