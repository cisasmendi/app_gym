package com.opengym.media;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Set;

import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;

import com.opengym.tenancy.TenantContext;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpRange;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.jdbc.support.KeyHolder;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;

/**
 * Media por sede: se guarda cifrado AES-GCM en disco bajo el root configurado y se
 * referencia por media_assets. Sin transcodificacion: se valida mime y tamano, y se
 * sirve con Range sobre el contenido descifrado. Los archivos legacy sin magic se
 * sirven tal cual.
 */
@Service
public class MediaService {

    public record MediaInfo(long id, long gymId, String kind, String mime, long sizeBytes, String createdAt) {
    }

    private static final SecureRandom RANDOM = new SecureRandom();
    private static final byte[] MAGIC = "OGENC1".getBytes(StandardCharsets.US_ASCII);
    private static final int IV_LENGTH = 12;
    private static final int TAG_BITS = 128;

    private static final Map<String, String> EXTENSIONS = Map.of(
            "image/jpeg", ".jpg",
            "image/png", ".png",
            "image/webp", ".webp",
            "application/pdf", ".pdf",
            "video/mp4", ".mp4",
            "video/webm", ".webm",
            "video/quicktime", ".mov");

    private static final Set<String> KINDS = Set.of("photo", "video", "thumb", "face", "profile", "invoice");
    private static final Set<String> INVOICE_TYPES = Set.of(
            "application/pdf", "image/jpeg", "image/png", "image/webp");

    private final JdbcTemplate jdbc;
    private final Path root;
    private final long photoMaxBytes;
    private final long videoMaxBytes;
    private final Set<String> photoTypes;
    private final Set<String> videoTypes;
    private final SecretKeySpec encryptionKey;

    public MediaService(JdbcTemplate jdbc,
            @Value("${app.storage.root}") String root,
            @Value("${app.media.photo-max-bytes}") long photoMaxBytes,
            @Value("${app.media.video-max-bytes}") long videoMaxBytes,
            @Value("${app.media.photo-types}") List<String> photoTypes,
            @Value("${app.media.video-types}") List<String> videoTypes,
            @Value("${app.media.encryption-key:dev-only-media-encryption-key-change-me}") String encryptionKey) {
        this.jdbc = jdbc;
        this.root = Path.of(root).toAbsolutePath().normalize();
        this.photoMaxBytes = photoMaxBytes;
        this.videoMaxBytes = videoMaxBytes;
        this.photoTypes = Set.copyOf(photoTypes);
        this.videoTypes = Set.copyOf(videoTypes);
        try {
            byte[] keyBytes = MessageDigest.getInstance("SHA-256")
                    .digest(encryptionKey.getBytes(StandardCharsets.UTF_8));
            this.encryptionKey = new SecretKeySpec(keyBytes, "AES");
        } catch (Exception e) {
            throw new IllegalStateException("No se pudo inicializar la clave de media", e);
        }
    }

    public MediaInfo store(long gymId, MultipartFile file, String kind, Long userId) {
        if (!KINDS.contains(kind)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Tipo de media inválido: " + kind);
        }
        if (file == null || file.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Archivo vacío");
        }
        String mime = file.getContentType() == null ? "" : file.getContentType().toLowerCase();
        String extension = EXTENSIONS.get(mime);
        if (extension == null) {
            throw new ResponseStatusException(HttpStatus.UNSUPPORTED_MEDIA_TYPE, "Mime no soportado: " + mime);
        }
        boolean video = "video".equals(kind);
        boolean invoice = "invoice".equals(kind);
        if (video ? !videoTypes.contains(mime)
                : invoice ? !INVOICE_TYPES.contains(mime)
                        : !photoTypes.contains(mime)) {
            throw new ResponseStatusException(HttpStatus.UNSUPPORTED_MEDIA_TYPE, "Mime no permitido para " + kind);
        }
        long max = video ? videoMaxBytes : photoMaxBytes;
        if (file.getSize() > max) {
            throw new ResponseStatusException(HttpStatus.PAYLOAD_TOO_LARGE,
                    "Archivo supera el máximo de " + (max / 1024 / 1024) + " MB");
        }

        String key = gymId + "/" + Instant.now().toEpochMilli() + "-" + randomSuffix() + extension;
        Path target = root.resolve(key).normalize();
        if (!target.startsWith(root)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Ruta de almacenamiento inválida");
        }
        byte[] plain;
        try (InputStream in = file.getInputStream()) {
            plain = in.readAllBytes();
        } catch (IOException e) {
            throw new ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR, "No se pudo leer el archivo", e);
        }
        try {
            Files.createDirectories(target.getParent());
            Files.write(target, encrypt(plain), java.nio.file.StandardOpenOption.CREATE,
                    java.nio.file.StandardOpenOption.TRUNCATE_EXISTING);
        } catch (IOException e) {
            throw new ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR, "No se pudo guardar el archivo", e);
        }

        String now = Instant.now().toString();
        KeyHolder keys = new GeneratedKeyHolder();
        jdbc.update(connection -> {
            var ps = connection.prepareStatement("""
                    insert into media_assets (gym_id, kind, storage_key, mime, size_bytes, created_by, created_at)
                    values (?, ?, ?, ?, ?, ?, ?)""", new String[] { "id" });
            ps.setLong(1, gymId);
            ps.setString(2, kind);
            ps.setString(3, key);
            ps.setString(4, mime);
            ps.setLong(5, file.getSize());
            if (userId == null) {
                ps.setNull(6, java.sql.Types.INTEGER);
            } else {
                ps.setLong(6, userId);
            }
            ps.setString(7, now);
            return ps;
        }, keys);

        long id = keys.getKey() == null ? -1 : keys.getKey().longValue();
        return new MediaInfo(id, gymId, kind, mime, file.getSize(), now);
    }

    public MediaInfo find(long gymId, long id) {
        List<MediaInfo> rows = jdbc.query("""
                select id, gym_id, kind, mime, size_bytes, created_at
                from media_assets where gym_id = ? and id = ?""",
                (rs, i) -> new MediaInfo(rs.getLong("id"), rs.getLong("gym_id"), rs.getString("kind"),
                        rs.getString("mime"), rs.getLong("size_bytes"), rs.getString("created_at")),
                gymId, id);
        if (rows.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Media no encontrada");
        }
        return rows.get(0);
    }

    public ResponseEntity<?> stream(long gymId, long id, String rangeHeader) {
        MediaInfo info = find(gymId, id);
        String key = jdbc.queryForObject(
                "select storage_key from media_assets where gym_id = ? and id = ?", String.class, gymId, id);
        Path path = root.resolve(key).normalize();
        if (!path.startsWith(root) || !Files.exists(path)) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Archivo no encontrado en disco");
        }
        byte[] plain;
        try {
            plain = decrypt(Files.readAllBytes(path));
        } catch (IOException e) {
            throw new ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR, "No se pudo leer el archivo", e);
        }
        long length = plain.length;
        auditAccess(gymId, id, info.kind());

        if (rangeHeader == null || rangeHeader.isBlank()) {
            return ResponseEntity.ok()
                    .contentType(MediaType.parseMediaType(info.mime()))
                    .contentLength(length)
                    .header("Accept-Ranges", "bytes")
                    .body(plain);
        }

        List<HttpRange> ranges;
        try {
            ranges = HttpRange.parseRanges(rangeHeader);
        } catch (IllegalArgumentException e) {
            throw new ResponseStatusException(HttpStatus.REQUESTED_RANGE_NOT_SATISFIABLE, "Range inválido");
        }
        HttpRange range = ranges.isEmpty() ? HttpRange.createByteRange(0) : ranges.get(0);
        long start = range.getRangeStart(length);
        long end = range.getRangeEnd(length);
        if (start >= length) {
            throw new ResponseStatusException(HttpStatus.REQUESTED_RANGE_NOT_SATISFIABLE, "Range fuera de rango");
        }
        long maxChunk = 8L * 1024 * 1024;
        if (end - start + 1 > maxChunk) {
            end = start + maxChunk - 1;
        }
        byte[] chunk = Arrays.copyOfRange(plain, (int) start, (int) end + 1);
        return ResponseEntity.status(HttpStatus.PARTIAL_CONTENT)
                .contentType(MediaType.parseMediaType(info.mime()))
                .header("Accept-Ranges", "bytes")
                .header("Content-Range", "bytes " + start + "-" + (start + chunk.length - 1) + "/" + length)
                .body(chunk);
    }

    private byte[] encrypt(byte[] plain) {
        try {
            byte[] iv = new byte[IV_LENGTH];
            RANDOM.nextBytes(iv);
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.ENCRYPT_MODE, encryptionKey, new GCMParameterSpec(TAG_BITS, iv));
            byte[] ciphertext = cipher.doFinal(plain);
            byte[] out = new byte[MAGIC.length + IV_LENGTH + ciphertext.length];
            System.arraycopy(MAGIC, 0, out, 0, MAGIC.length);
            System.arraycopy(iv, 0, out, MAGIC.length, IV_LENGTH);
            System.arraycopy(ciphertext, 0, out, MAGIC.length + IV_LENGTH, ciphertext.length);
            return out;
        } catch (Exception e) {
            throw new ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR, "No se pudo cifrar el archivo", e);
        }
    }

    private byte[] decrypt(byte[] stored) {
        if (stored.length < MAGIC.length + IV_LENGTH
                || !Arrays.equals(Arrays.copyOf(stored, MAGIC.length), MAGIC)) {
            return stored;
        }
        try {
            byte[] iv = Arrays.copyOfRange(stored, MAGIC.length, MAGIC.length + IV_LENGTH);
            byte[] ciphertext = Arrays.copyOfRange(stored, MAGIC.length + IV_LENGTH, stored.length);
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.DECRYPT_MODE, encryptionKey, new GCMParameterSpec(TAG_BITS, iv));
            return cipher.doFinal(ciphertext);
        } catch (Exception e) {
            throw new ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR, "No se pudo descifrar el archivo", e);
        }
    }

    private void auditAccess(long gymId, long mediaId, String kind) {
        if (!Set.of("face", "profile", "invoice").contains(kind)) {
            return;
        }
        Long userId = null;
        try {
            userId = TenantContext.requireUserId();
        } catch (IllegalStateException ignored) {
            // acceso interno sin tenant
        }
        jdbc.update("""
                insert into audit_log (gym_id, user_id, action, entity, entity_id, detail, at)
                values (?, ?, 'media.access', 'media', ?, ?, ?)""",
                gymId, userId, String.valueOf(mediaId), kind, Instant.now().toString());
    }

    public void delete(long gymId, long id) {
        MediaInfo info = find(gymId, id);
        String key = jdbc.queryForObject(
                "select storage_key from media_assets where gym_id = ? and id = ?", String.class, gymId, id);
        jdbc.update("update gym_users set photo_asset_id = null where photo_asset_id = ?", id);
        jdbc.update("update gym_exercises set photo_asset_id = null where photo_asset_id = ?", id);
        jdbc.update("update gym_exercises set video_asset_id = null where video_asset_id = ?", id);
        jdbc.update("update gym_exercises set thumb_asset_id = null where thumb_asset_id = ?", id);
        jdbc.update("update expenses set invoice_asset_id = null where invoice_asset_id = ?", id);
        jdbc.update("delete from media_assets where gym_id = ? and id = ?", gymId, id);
        try {
            Files.deleteIfExists(root.resolve(key).normalize());
        } catch (IOException ignored) {
            // el registro ya no existe; el archivo huerfano se limpia aparte
        }
    }

    public boolean belongsToGym(long gymId, long mediaId) {
        Integer count = jdbc.queryForObject(
                "select count(*) from media_assets where gym_id = ? and id = ?", Integer.class, gymId, mediaId);
        return count != null && count > 0;
    }

    public Long createdBy(long gymId, long mediaId) {
        List<Long> rows = jdbc.query("select created_by from media_assets where gym_id = ? and id = ?",
                (rs, i) -> rs.getObject("created_by") instanceof Number number ? number.longValue() : null,
                gymId, mediaId);
        return rows.isEmpty() ? null : rows.get(0);
    }

    private static String randomSuffix() {
        byte[] bytes = new byte[8];
        RANDOM.nextBytes(bytes);
        return java.util.HexFormat.of().formatHex(bytes);
    }
}
