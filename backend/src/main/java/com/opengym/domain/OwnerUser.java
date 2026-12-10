package com.opengym.domain;

import java.io.Serializable;
import java.util.Objects;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.IdClass;
import jakarta.persistence.Table;

import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

/**
 * Miembro de un owner. El rol OWNER da acceso a todas las sedes de ese owner.
 * PK compuesta (owner_id, user_id), igual que en el esquema.
 */
@Entity
@Table(name = "owner_users")
@IdClass(OwnerUser.Key.class)
public class OwnerUser {

    public static class Key implements Serializable {

        private Long ownerId;
        private Long userId;

        public Long getOwnerId() {
            return ownerId;
        }

        public void setOwnerId(Long ownerId) {
            this.ownerId = ownerId;
        }

        public Long getUserId() {
            return userId;
        }

        public void setUserId(Long userId) {
            this.userId = userId;
        }

        @Override
        public boolean equals(Object other) {
            if (this == other) {
                return true;
            }
            if (!(other instanceof Key key)) {
                return false;
            }
            return Objects.equals(ownerId, key.ownerId) && Objects.equals(userId, key.userId);
        }

        @Override
        public int hashCode() {
            return Objects.hash(ownerId, userId);
        }
    }

    @Id
    @JdbcTypeCode(SqlTypes.INTEGER)
    @Column(name = "owner_id", nullable = false)
    private Long ownerId;

    @Id
    @JdbcTypeCode(SqlTypes.INTEGER)
    @Column(name = "user_id", nullable = false)
    private Long userId;

    @Column(name = "role", nullable = false)
    private String role = "OWNER";

    @Column(name = "created_at", nullable = false)
    private String createdAt;

    public Long getOwnerId() {
        return ownerId;
    }

    public void setOwnerId(Long ownerId) {
        this.ownerId = ownerId;
    }

    public Long getUserId() {
        return userId;
    }

    public void setUserId(Long userId) {
        this.userId = userId;
    }

    public String getRole() {
        return role;
    }

    public void setRole(String role) {
        this.role = role;
    }

    public String getCreatedAt() {
        return createdAt;
    }

    public void setCreatedAt(String createdAt) {
        this.createdAt = createdAt;
    }
}
