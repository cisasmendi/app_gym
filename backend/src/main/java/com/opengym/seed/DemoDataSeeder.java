package com.opengym.seed;

import java.time.Instant;
import java.util.List;

import com.opengym.domain.GymUser;
import com.opengym.domain.OwnerUser;
import com.opengym.domain.User;
import com.opengym.repository.GymUserRepository;
import com.opengym.repository.OwnerUserRepository;
import com.opengym.repository.UserRepository;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * Datos demo idempotentes: un owner con una sede y un usuario por rol.
 * Se apaga con app.demo.seed=false en producción.
 */
@Component
public class DemoDataSeeder implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(DemoDataSeeder.class);

    private final JdbcTemplate jdbc;
    private final UserRepository userRepository;
    private final OwnerUserRepository ownerUserRepository;
    private final GymUserRepository gymUserRepository;
    private final PasswordEncoder passwordEncoder;
    private final boolean enabled;
    private final String password;

    public DemoDataSeeder(
            JdbcTemplate jdbc,
            UserRepository userRepository,
            OwnerUserRepository ownerUserRepository,
            GymUserRepository gymUserRepository,
            PasswordEncoder passwordEncoder,
            @Value("${app.demo.seed:true}") boolean enabled,
            @Value("${app.demo.password:Demo1234!}") String password) {
        this.jdbc = jdbc;
        this.userRepository = userRepository;
        this.ownerUserRepository = ownerUserRepository;
        this.gymUserRepository = gymUserRepository;
        this.passwordEncoder = passwordEncoder;
        this.enabled = enabled;
        this.password = password;
    }

    @Override
    @Transactional
    public void run(ApplicationArguments args) {
        if (!enabled) {
            return;
        }
        String now = Instant.now().toString();

        Long ownerId = ensureOwner(now);
        Long gymId = ensureGym(ownerId, now);
        ensureSaasPlans(now);

        User owner = ensureUser("owner@demo.gym", "Dueño", "Demo", now);
        User admin = ensureUser("admin@demo.gym", "Admin", "Demo", now);
        User manager = ensureUser("manager@demo.gym", "Manager", "Demo", now);
        User trainer = ensureUser("trainer@demo.gym", "Trainer", "Demo", now);
        User socio = ensureUser("socio@demo.gym", "Socio", "Demo", now);

        ensureOwnerUser(ownerId, owner.getId(), now);
        ensureGymUser(gymId, admin.getId(), GymUser.Role.ADMIN, "30111222", now);
        ensureGymUser(gymId, manager.getId(), GymUser.Role.MANAGER, "30222333", now);
        ensureGymUser(gymId, trainer.getId(), GymUser.Role.TRAINER, "30333444", now);
        ensureGymUser(gymId, socio.getId(), GymUser.Role.SOCIO, "30444555", now);

        if (log.isInfoEnabled()) {
            log.info("Demo seed listo: owner={} gym={} usuarios=owner/admin/manager/trainer/socio", ownerId, gymId);
        }
    }

    private Long ensureOwner(String now) {
        List<Long> existing = jdbc.queryForList("select id from owners where slug = ?", Long.class, "demo");
        if (!existing.isEmpty()) {
            return existing.get(0);
        }
        jdbc.update("insert into owners (name, slug, status, created_at) values (?, ?, 'active', ?)",
                "openGym Demo", "demo", now);
        return jdbc.queryForObject("select id from owners where slug = ?", Long.class, "demo");
    }

    private Long ensureGym(Long ownerId, String now) {        List<Long> existing = jdbc.queryForList(
                "select id from gyms where owner_id = ? and slug = ?", Long.class, ownerId, "central");
        if (!existing.isEmpty()) {
            return existing.get(0);
        }
        jdbc.update("insert into gyms (owner_id, name, slug, created_at) values (?, ?, ?, ?)",
                ownerId, "Sede Central", "central", now);
        return jdbc.queryForObject(
                "select id from gyms where owner_id = ? and slug = ?", Long.class, ownerId, "central");
    }

    private void ensureSaasPlans(String now) {
        Integer count = jdbc.queryForObject("select count(*) from saas_plans", Integer.class);
        if (count != null && count > 0) {
            return;
        }
        jdbc.update("insert into saas_plans (name, price_cents, interval, features, active, created_at)"
                + " values (?, ?, 'monthly', ?, 1, ?)",
                "Básico", 2900000L, "1 sede, socios ilimitados", now);
        jdbc.update("insert into saas_plans (name, price_cents, interval, features, active, created_at)"
                + " values (?, ?, 'monthly', ?, 1, ?)",
                "Pro", 5900000L, "sedes ilimitadas, reportes avanzados, Mercado Pago", now);
    }

    private User ensureUser(String email, String firstName, String lastName, String now) {
        return userRepository.findByEmailIgnoreCase(email).orElseGet(() -> {
            User user = new User();
            user.setEmail(email);
            user.setPasswordHash(passwordEncoder.encode(password));
            user.setFirstName(firstName);
            user.setLastName(lastName);
            user.setStatus("active");
            user.setFailedAttempts(0);
            user.setCreatedAt(now);
            return userRepository.save(user);
        });
    }

    private void ensureOwnerUser(Long ownerId, Long userId, String now) {
        if (!ownerUserRepository.existsByOwnerIdAndUserId(ownerId, userId)) {
            OwnerUser link = new OwnerUser();
            link.setOwnerId(ownerId);
            link.setUserId(userId);
            link.setRole("OWNER");
            link.setCreatedAt(now);
            ownerUserRepository.save(link);
        }
    }

    private void ensureGymUser(Long gymId, Long userId, GymUser.Role role, String dni, String now) {
        if (gymUserRepository.existsByGymIdAndUserId(gymId, userId)) {
            return;
        }
        GymUser link = new GymUser();
        link.setGymId(gymId);
        link.setUserId(userId);
        link.setRole(role);
        link.setDni(dni);
        link.setStatus("active");
        link.setActive(true);
        link.setCreatedAt(now);
        gymUserRepository.save(link);
    }
}
