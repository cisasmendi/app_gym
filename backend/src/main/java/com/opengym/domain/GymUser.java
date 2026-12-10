package com.opengym.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

/**
 * Vinculo usuario-sede con el rol que tiene en esa sede. Un socio puede estar en varios gyms.
 * Los datos sensibles (consentimiento, historia clinica) no viajan en listados de staff.
 */
@Entity
@Table(name = "gym_users")
public class GymUser {

    public enum Role {
        ADMIN,
        MANAGER,
        TRAINER,
        SOCIO
    }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @JdbcTypeCode(SqlTypes.INTEGER)
    private Long id;

    @JdbcTypeCode(SqlTypes.INTEGER)
    @Column(name = "gym_id", nullable = false)
    private Long gymId;

    @JdbcTypeCode(SqlTypes.INTEGER)
    @Column(name = "user_id", nullable = false)
    private Long userId;

    @Enumerated(EnumType.STRING)
    @Column(name = "role", nullable = false)
    private Role role;

    @Column(name = "dni")
    private String dni;

    @Column(name = "status", nullable = false)
    private String status = "active";

    @Column(name = "active", nullable = false)
    private Boolean active = true;

    @Column(name = "consent_at")
    private String consentAt;

    @Column(name = "consent_version")
    private String consentVersion;

    @JdbcTypeCode(SqlTypes.INTEGER)
    @Column(name = "photo_asset_id")
    private Long photoAssetId;

    @Column(name = "medical_conditions")
    private String medicalConditions;

    @Column(name = "medications")
    private String medications;

    @Column(name = "allergies")
    private String allergies;

    @Column(name = "medical_notes")
    private String medicalNotes;

    @Column(name = "medical_updated_at")
    private String medicalUpdatedAt;

    @Column(name = "created_at", nullable = false)
    private String createdAt;

    @Version
    @Column(name = "version", nullable = false)
    private Integer version;

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public Long getGymId() {
        return gymId;
    }

    public void setGymId(Long gymId) {
        this.gymId = gymId;
    }

    public Long getUserId() {
        return userId;
    }

    public void setUserId(Long userId) {
        this.userId = userId;
    }

    public Role getRole() {
        return role;
    }

    public void setRole(Role role) {
        this.role = role;
    }

    public String getDni() {
        return dni;
    }

    public void setDni(String dni) {
        this.dni = dni;
    }

    public String getStatus() {
        return status;
    }

    public void setStatus(String status) {
        this.status = status;
    }

    public Boolean getActive() {
        return active;
    }

    public void setActive(Boolean active) {
        this.active = active;
    }

    public String getConsentAt() {
        return consentAt;
    }

    public void setConsentAt(String consentAt) {
        this.consentAt = consentAt;
    }

    public String getConsentVersion() {
        return consentVersion;
    }

    public void setConsentVersion(String consentVersion) {
        this.consentVersion = consentVersion;
    }

    public Long getPhotoAssetId() {
        return photoAssetId;
    }

    public void setPhotoAssetId(Long photoAssetId) {
        this.photoAssetId = photoAssetId;
    }

    public String getMedicalConditions() {
        return medicalConditions;
    }

    public void setMedicalConditions(String medicalConditions) {
        this.medicalConditions = medicalConditions;
    }

    public String getMedications() {
        return medications;
    }

    public void setMedications(String medications) {
        this.medications = medications;
    }

    public String getAllergies() {
        return allergies;
    }

    public void setAllergies(String allergies) {
        this.allergies = allergies;
    }

    public String getMedicalNotes() {
        return medicalNotes;
    }

    public void setMedicalNotes(String medicalNotes) {
        this.medicalNotes = medicalNotes;
    }

    public String getMedicalUpdatedAt() {
        return medicalUpdatedAt;
    }

    public void setMedicalUpdatedAt(String medicalUpdatedAt) {
        this.medicalUpdatedAt = medicalUpdatedAt;
    }

    public String getCreatedAt() {
        return createdAt;
    }

    public void setCreatedAt(String createdAt) {
        this.createdAt = createdAt;
    }

    public Integer getVersion() {
        return version;
    }
}
