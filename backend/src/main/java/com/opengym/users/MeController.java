package com.opengym.users;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import com.opengym.domain.User;
import com.opengym.media.MediaService;
import com.opengym.repository.UserRepository;
import com.opengym.tenancy.TenantContext;
import com.opengym.util.Dates;

import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;

/**
 * Autoservicio del socio (y de cualquier miembro de la sede sobre sus propios datos):
 * perfil, historia clinica, consentimiento y fotos faciales/perfil apoyadas en media_assets.
 * El usuario y la sede salen del token/path, nunca del body.
 */
@RestController
@RequestMapping("/api/v1/gyms/{gymId}/me")
public class MeController {

    public record ProfileRequest(String firstName, String lastName, String phone, String email,
            String birthDate) {
    }

    public record MedicalRequest(String medicalConditions, String medications, String allergies,
            String medicalNotes) {
    }

    private static final int MAX_FACE_PHOTOS = 5;
    private static final int MAX_CLINICAL_LENGTH = 2000;

    private final JdbcTemplate jdbc;
    private final UserRepository userRepository;
    private final MediaService mediaService;

    public MeController(JdbcTemplate jdbc, UserRepository userRepository, MediaService mediaService) {
        this.jdbc = jdbc;
        this.userRepository = userRepository;
        this.mediaService = mediaService;
    }

    @GetMapping
    public Map<String, Object> profile() {
        long gymId = TenantContext.requireGymId();
        long userId = TenantContext.requireUserId();
        Map<String, Object> row = profileRow(gymId, userId);
        if (row == null) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Usuario no pertenece a la sede");
        }
        return row;
    }

    @PatchMapping
    @Transactional
    public Map<String, Object> updateProfile(@RequestBody ProfileRequest request) {
        long gymId = TenantContext.requireGymId();
        long userId = TenantContext.requireUserId();
        if (profileRow(gymId, userId) == null) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Usuario no pertenece a la sede");
        }
        User user = userRepository.findById(userId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Usuario inexistente"));

        if (request != null) {
            if (request.email() != null) {
                String email = request.email().trim().toLowerCase();
                if (email.isEmpty()) {
                    throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "El email no puede quedar vacio");
                }
                if (!email.equalsIgnoreCase(user.getEmail())) {
                    User existing = userRepository.findByEmailIgnoreCase(email).orElse(null);
                    if (existing != null && !existing.getId().equals(userId)) {
                        throw new ResponseStatusException(HttpStatus.CONFLICT, "Ese email ya esta en uso");
                    }
                    user.setEmail(email);
                }
            }
            if (request.firstName() != null) {
                user.setFirstName(blankToNull(request.firstName()));
            }
            if (request.lastName() != null) {
                user.setLastName(blankToNull(request.lastName()));
            }
            if (request.phone() != null) {
                user.setPhone(blankToNull(request.phone()));
            }
            if (request.birthDate() != null) {
                user.setBirthDate(blankToNull(request.birthDate()));
            }
            userRepository.saveAndFlush(user);
        }
        audit(gymId, userId, "profile.update", "user", String.valueOf(userId));
        return profileRow(gymId, userId);
    }

    @GetMapping("/medical")
    public Map<String, Object> medical() {
        long gymId = TenantContext.requireGymId();
        long userId = TenantContext.requireUserId();
        Map<String, Object> row = medicalRow(gymId, userId);
        if (row == null) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Usuario no pertenece a la sede");
        }
        return row;
    }

    @PutMapping("/medical")
    @Transactional
    public Map<String, Object> updateMedical(@RequestBody MedicalRequest request) {
        long gymId = TenantContext.requireGymId();
        long userId = TenantContext.requireUserId();
        if (medicalRow(gymId, userId) == null) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Usuario no pertenece a la sede");
        }
        String now = Dates.now();
        MedicalRequest body = request == null ? new MedicalRequest(null, null, null, null) : request;
        jdbc.update("""
                update gym_users set
                  medical_conditions = ?, medications = ?, allergies = ?, medical_notes = ?,
                  medical_updated_at = ?, version = version + 1
                where gym_id = ? and user_id = ?""",
                cleanClinical(body.medicalConditions()),
                cleanClinical(body.medications()),
                cleanClinical(body.allergies()),
                cleanClinical(body.medicalNotes()),
                now, gymId, userId);
        audit(gymId, userId, "medical.update", "user", String.valueOf(userId));
        return medicalRow(gymId, userId);
    }

    @GetMapping("/photos")
    public Map<String, Object> photos() {
        long gymId = TenantContext.requireGymId();
        long userId = TenantContext.requireUserId();
        List<Map<String, Object>> items = jdbc.query("""
                select id, kind, mime, size_bytes, created_at from media_assets
                where gym_id = ? and created_by = ? and kind in ('face', 'profile')
                order by created_at desc, id desc""",
                (rs, i) -> {
                    Map<String, Object> row = new LinkedHashMap<>();
                    long id = rs.getLong("id");
                    row.put("id", id);
                    row.put("kind", rs.getString("kind"));
                    row.put("mime", rs.getString("mime"));
                    row.put("sizeBytes", rs.getLong("size_bytes"));
                    row.put("createdAt", rs.getString("created_at"));
                    row.put("url", "/api/v1/gyms/" + gymId + "/media/" + id);
                    return row;
                }, gymId, userId);
        long faceCount = items.stream().filter(item -> "face".equals(item.get("kind"))).count();
        Long profilePhotoId = jdbc.query("""
                select photo_asset_id from gym_users where gym_id = ? and user_id = ?""",
                rs -> rs.next() && rs.getObject("photo_asset_id") instanceof Number number
                        ? number.longValue() : null, gymId, userId);
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("items", items);
        body.put("faceCount", faceCount);
        body.put("maxFacePhotos", MAX_FACE_PHOTOS);
        body.put("profilePhotoId", profilePhotoId == null ? null : profilePhotoId);
        return body;
    }

    @PostMapping("/photos")
    @Transactional
    public Map<String, Object> uploadPhoto(@RequestParam("kind") String kind,
            @RequestParam("file") MultipartFile file) {
        long gymId = TenantContext.requireGymId();
        long userId = TenantContext.requireUserId();
        if (!"face".equals(kind) && !"profile".equals(kind)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Tipo de foto invalido: " + kind);
        }
        Map<String, Object> member = memberRow(gymId, userId);
        if (member == null) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Usuario no pertenece a la sede");
        }
        Long faceCount = jdbc.queryForObject("""
                select count(*) from media_assets
                where gym_id = ? and created_by = ? and kind = 'face'""",
                Long.class, gymId, userId);
        if ("face".equals(kind) && faceCount != null && faceCount >= MAX_FACE_PHOTOS) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Ya tenes " + MAX_FACE_PHOTOS + " fotos faciales; el maximo es " + MAX_FACE_PHOTOS);
        }

        MediaService.MediaInfo stored = mediaService.store(gymId, file, kind, userId);
        long newId = stored.id();
        Long oldProfileId = null;
        if ("profile".equals(kind)) {
            oldProfileId = member.get("photoAssetId") instanceof Number number ? number.longValue() : null;
            jdbc.update("""
                    update gym_users set photo_asset_id = ?, version = version + 1
                    where gym_id = ? and user_id = ?""", newId, gymId, userId);
            if (oldProfileId != null && oldProfileId != newId) {
                mediaService.delete(gymId, oldProfileId);
            }
        } else {
            jdbc.update("""
                    update gym_users set
                      consent_at = coalesce(consent_at, ?),
                      consent_version = case when consent_at is null then coalesce(?, consent_version, 'v1')
                                             else consent_version end,
                      status = case when status = 'pending_photos' then 'active' else status end,
                      version = version + 1
                    where gym_id = ? and user_id = ?""",
                    Dates.now(), gymConsentVersion(gymId), gymId, userId);
        }
        audit(gymId, userId, "photos.upload", "user", String.valueOf(userId));
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("id", stored.id());
        body.put("gymId", stored.gymId());
        body.put("kind", stored.kind());
        body.put("mime", stored.mime());
        body.put("sizeBytes", stored.sizeBytes());
        body.put("createdAt", stored.createdAt());
        body.put("faceCount", "face".equals(kind) ? (faceCount == null ? 1 : faceCount + 1) : faceCount);
        return body;
    }

    @DeleteMapping("/photos/{id}")
    @Transactional
    public Map<String, Object> deletePhoto(@PathVariable("id") long id) {
        long gymId = TenantContext.requireGymId();
        long userId = TenantContext.requireUserId();
        Integer own = jdbc.queryForObject("""
                select count(*) from media_assets
                where gym_id = ? and id = ? and created_by = ? and kind in ('face', 'profile')""",
                Integer.class, gymId, id, userId);
        if (own == null || own == 0) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Foto inexistente");
        }
        mediaService.delete(gymId, id);
        audit(gymId, userId, "photos.delete", "media", String.valueOf(id));
        return Map.of("ok", true, "id", id);
    }

    @PostMapping("/consent/withdraw")
    @Transactional
    public Map<String, Object> withdrawConsent() {
        long gymId = TenantContext.requireGymId();
        long userId = TenantContext.requireUserId();
        if (memberRow(gymId, userId) == null) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Usuario no pertenece a la sede");
        }
        List<Long> faceIds = jdbc.queryForList("""
                select id from media_assets
                where gym_id = ? and created_by = ? and kind = 'face'""",
                Long.class, gymId, userId);
        for (Long mediaId : faceIds) {
            mediaService.delete(gymId, mediaId);
        }
        jdbc.update("""
                update gym_users set consent_at = null, consent_version = null,
                  status = 'pending_photos', version = version + 1
                where gym_id = ? and user_id = ?""", gymId, userId);
        audit(gymId, userId, "consent.withdraw", "user", String.valueOf(userId));
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("ok", true);
        body.put("removed", faceIds.size());
        body.put("consentAt", null);
        body.put("status", "pending_photos");
        return body;
    }

    /**
     * HU-28: el socio elimina su cuenta y datos. Borra fotos faciales/perfil, anonimiza la
     * identidad global y conserva los registros contables/asistencias asociados al userId.
     */
    @DeleteMapping
    @Transactional
    public Map<String, Object> deleteAccount() {
        long gymId = TenantContext.requireGymId();
        long userId = TenantContext.requireUserId();
        if (!"SOCIO".equals(TenantContext.role())) {
            throw new TenantContext.ForbiddenException("Solo un socio puede eliminar su cuenta desde la app");
        }
        Map<String, Object> member = memberRow(gymId, userId);
        if (member == null) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Usuario no pertenece a la sede");
        }
        List<Long> mediaIds = new ArrayList<>(jdbc.queryForList("""
                select id from media_assets
                where gym_id = ? and created_by = ? and kind in ('face', 'profile')""",
                Long.class, gymId, userId));
        Object profileId = member.get("photoAssetId");
        if (profileId instanceof Number number) {
            long pid = number.longValue();
            if (!mediaIds.contains(pid)) {
                mediaIds.add(pid);
            }
        }
        for (Long mediaId : mediaIds) {
            try {
                mediaService.delete(gymId, mediaId);
            } catch (ResponseStatusException ignored) {
                // la referencia ya podia estar borrada
            }
        }
        String now = Dates.now();
        String anonymousEmail = "deleted-" + userId + "-" + System.currentTimeMillis() + "@deleted.local";
        jdbc.update("""
                update users set email = ?, first_name = 'Usuario', last_name = 'Eliminado',
                  phone = null, birth_date = null, password_hash = '!', status = 'deleted',
                  failed_attempts = 0, locked_until = null
                where id = ?""", anonymousEmail, userId);
        jdbc.update("""
                update gym_users set active = 0, status = 'deleted', consent_at = null, consent_version = null,
                  photo_asset_id = null, medical_conditions = null, medications = null, allergies = null,
                  medical_notes = null, medical_updated_at = null, version = version + 1
                where gym_id = ? and user_id = ?""", gymId, userId);
        jdbc.update("update refresh_tokens set revoked_at = ? where user_id = ? and revoked_at is null",
                now, userId);
        audit(gymId, userId, "account.delete", "user", String.valueOf(userId));
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("ok", true);
        result.put("deleted", true);
        result.put("removedMedia", mediaIds.size());
        return result;
    }

    private Map<String, Object> profileRow(long gymId, long userId) {
        List<Map<String, Object>> rows = jdbc.query("""
                select u.id, u.email, u.first_name, u.last_name, u.phone, u.birth_date, u.created_at,
                       gu.role, gu.dni, gu.active, gu.status as member_status,
                       gu.consent_at, gu.consent_version, gu.photo_asset_id,
                       gu.medical_conditions, gu.medications, gu.allergies, gu.medical_notes,
                       gu.medical_updated_at
                from users u
                join gym_users gu on gu.user_id = u.id and gu.gym_id = ?
                where u.id = ?""",
                (rs, i) -> {
                    Map<String, Object> row = new LinkedHashMap<>();
                    row.put("userId", rs.getLong("id"));
                    row.put("email", rs.getString("email"));
                    row.put("firstName", rs.getString("first_name"));
                    row.put("lastName", rs.getString("last_name"));
                    row.put("phone", rs.getString("phone"));
                    row.put("birthDate", rs.getString("birth_date"));
                    row.put("createdAt", rs.getString("created_at"));
                    row.put("role", rs.getString("role"));
                    row.put("dni", rs.getString("dni"));
                    row.put("active", rs.getInt("active") == 1);
                    row.put("status", rs.getString("member_status"));
                    row.put("consentAt", rs.getString("consent_at"));
                    row.put("consentVersion", rs.getString("consent_version"));
                    Object photo = rs.getObject("photo_asset_id");
                    row.put("photoAssetId", photo instanceof Number number ? number.longValue() : null);
                    row.put("medicalConditions", rs.getString("medical_conditions"));
                    row.put("medications", rs.getString("medications"));
                    row.put("allergies", rs.getString("allergies"));
                    row.put("medicalNotes", rs.getString("medical_notes"));
                    row.put("medicalUpdatedAt", rs.getString("medical_updated_at"));
                    return row;
                }, gymId, userId);
        return rows.isEmpty() ? null : rows.get(0);
    }

    private Map<String, Object> medicalRow(long gymId, long userId) {
        List<Map<String, Object>> rows = jdbc.query("""
                select medical_conditions, medications, allergies, medical_notes, medical_updated_at
                from gym_users where gym_id = ? and user_id = ?""",
                (rs, i) -> {
                    Map<String, Object> row = new LinkedHashMap<>();
                    row.put("medicalConditions", rs.getString("medical_conditions"));
                    row.put("medications", rs.getString("medications"));
                    row.put("allergies", rs.getString("allergies"));
                    row.put("medicalNotes", rs.getString("medical_notes"));
                    row.put("medicalUpdatedAt", rs.getString("medical_updated_at"));
                    return row;
                }, gymId, userId);
        return rows.isEmpty() ? null : rows.get(0);
    }

    private Map<String, Object> memberRow(long gymId, long userId) {
        List<Map<String, Object>> rows = jdbc.query("""
                select status, consent_at, consent_version, photo_asset_id
                from gym_users where gym_id = ? and user_id = ?""",
                (rs, i) -> {
                    Map<String, Object> row = new LinkedHashMap<>();
                    row.put("status", rs.getString("status"));
                    row.put("consentAt", rs.getString("consent_at"));
                    row.put("consentVersion", rs.getString("consent_version"));
                    Object photo = rs.getObject("photo_asset_id");
                    row.put("photoAssetId", photo instanceof Number number ? number.longValue() : null);
                    return row;
                }, gymId, userId);
        return rows.isEmpty() ? null : rows.get(0);
    }

    private String gymConsentVersion(long gymId) {
        List<String> rows = jdbc.queryForList(
                "select consent_version from gyms where id = ?", String.class, gymId);
        return rows.isEmpty() ? null : rows.get(0);
    }

    private void audit(long gymId, long userId, String action, String entity, String entityId) {
        jdbc.update("insert into audit_log (gym_id, user_id, action, entity, entity_id, at) values (?, ?, ?, ?, ?, ?)",
                gymId, userId, action, entity, entityId, Dates.now());
    }

    private static String cleanClinical(String value) {
        if (value == null) {
            return null;
        }
        String text = value.trim();
        if (text.isEmpty()) {
            return null;
        }
        return text.length() > MAX_CLINICAL_LENGTH ? text.substring(0, MAX_CLINICAL_LENGTH) : text;
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }
}
