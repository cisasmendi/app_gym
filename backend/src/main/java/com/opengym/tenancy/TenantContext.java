package com.opengym.tenancy;

/**
 * Tenant activo del request. Se setea en {@link TenantFilter} y se limpia al terminar.
 * Toda consulta de negocio debe usar {@link #requireGymId()} en lugar de aceptar un gymId del cliente.
 */
public final class TenantContext {

    public record Tenant(Long userId, Long ownerId, Long gymId, String role) {
    }

    private static final ThreadLocal<Tenant> CURRENT = new ThreadLocal<>();

    private TenantContext() {
    }

    public static void set(Tenant tenant) {
        CURRENT.set(tenant);
    }

    public static Tenant get() {
        return CURRENT.get();
    }

    public static Tenant require() {
        Tenant tenant = CURRENT.get();
        if (tenant == null) {
            throw new IllegalStateException("No hay tenant activo en este request");
        }
        return tenant;
    }

    public static Long requireGymId() {
        Long gymId = require().gymId();
        if (gymId == null) {
            throw new IllegalStateException("El request no esta scoped a un gym");
        }
        return gymId;
    }

    public static Long requireUserId() {
        return require().userId();
    }

    public static String role() {
        return require().role();
    }

    public static boolean hasRole(String... roles) {
        String current = require().role();
        if ("OWNER".equals(current)) {
            return true;
        }
        for (String role : roles) {
            if (role.equals(current)) {
                return true;
            }
        }
        return false;
    }

    public static void requireRole(String... roles) {
        if (!hasRole(roles)) {
            throw new ForbiddenException("Rol insuficiente para esta operación");
        }
    }

    public static class ForbiddenException extends RuntimeException {
        public ForbiddenException(String message) {
            super(message);
        }
    }

    public static void clear() {
        CURRENT.remove();
    }
}
