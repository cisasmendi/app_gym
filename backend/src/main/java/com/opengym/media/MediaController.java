package com.opengym.media;

import com.opengym.tenancy.TenantContext;

import org.springframework.core.io.Resource;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

/**
 * Subida y streaming de media de la sede. El gym sale del path y se valida contra los
 * claims en TenantFilter; nunca se acepta un gym_id del cliente.
 */
@RestController
@RequestMapping("/api/v1/gyms/{gymId}/media")
public class MediaController {

    private final MediaService mediaService;

    public MediaController(MediaService mediaService) {
        this.mediaService = mediaService;
    }

    @PostMapping
    public MediaService.MediaInfo upload(
            @RequestParam(name = "kind", defaultValue = "photo") String kind,
            @RequestParam("file") MultipartFile file) {

        TenantContext.requireRole("ADMIN", "MANAGER", "TRAINER");
        return mediaService.store(TenantContext.requireGymId(), file, kind, TenantContext.requireUserId());
    }

    @GetMapping("/{id}")
    public ResponseEntity<?> stream(
            @PathVariable("id") long id,
            @RequestHeader(value = "Range", required = false) String range) {

        long gymId = TenantContext.requireGymId();
        MediaService.MediaInfo info = mediaService.find(gymId, id);
        if (("face".equals(info.kind()) || "profile".equals(info.kind())) && "SOCIO".equals(TenantContext.role())) {
            Long owner = mediaService.createdBy(gymId, id);
            if (owner == null || !owner.equals(TenantContext.requireUserId())) {
                throw new TenantContext.ForbiddenException("La foto pertenece a otro socio");
            }
        }
        return mediaService.stream(gymId, id, range);
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<Void> delete(@PathVariable("id") long id) {
        TenantContext.requireRole("ADMIN");
        mediaService.delete(TenantContext.requireGymId(), id);
        return ResponseEntity.noContent().build();
    }
}
