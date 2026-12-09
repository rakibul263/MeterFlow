package com.meterflow.customer.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

import java.time.Instant;
import java.util.UUID;

/**
 * Customer SaaS organization tenant aggregate persisted in {@code organizations}.
 */
@Entity
@Table(name = "organizations")
public class Organization {

    @Id
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @Column(name = "name", nullable = false, length = 150)
    private String name;

    @Column(name = "legal_name", length = 200)
    private String legalName;

    @Column(name = "slug", nullable = false, length = 120)
    private String slug;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 20)
    private OrganizationStatus status;

    @Column(name = "contact_email", nullable = false, length = 255)
    private String contactEmail;

    @Column(name = "contact_phone", length = 40)
    private String contactPhone;

    @Column(name = "country_code", length = 2)
    private String countryCode;

    @Column(name = "timezone", nullable = false, length = 64)
    private String timezone;

    @Version
    @Column(name = "version", nullable = false)
    private long version;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected Organization() {
    }

    public Organization(
            UUID id,
            String name,
            String legalName,
            String slug,
            String contactEmail,
            String contactPhone,
            String countryCode,
            String timezone,
            Instant now
    ) {
        this.id = id;
        this.name = name;
        this.legalName = legalName;
        this.slug = slug;
        this.status = OrganizationStatus.ACTIVE;
        this.contactEmail = contactEmail;
        this.contactPhone = contactPhone;
        this.countryCode = countryCode;
        this.timezone = timezone != null && !timezone.isBlank() ? timezone : "UTC";
        this.createdAt = now;
        this.updatedAt = now;
    }

    public UUID getId() {
        return id;
    }

    public String getName() {
        return name;
    }

    public String getLegalName() {
        return legalName;
    }

    public String getSlug() {
        return slug;
    }

    public OrganizationStatus getStatus() {
        return status;
    }

    public String getContactEmail() {
        return contactEmail;
    }

    public String getContactPhone() {
        return contactPhone;
    }

    public String getCountryCode() {
        return countryCode;
    }

    public String getTimezone() {
        return timezone;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }

    public boolean isActive() {
        return status == OrganizationStatus.ACTIVE;
    }

    public void updateProfile(
            String name,
            String legalName,
            String contactEmail,
            String contactPhone,
            String countryCode,
            String timezone,
            Instant now
    ) {
        if (name != null && !name.isBlank()) {
            this.name = name.trim();
        }
        if (legalName != null) {
            this.legalName = legalName.isBlank() ? null : legalName.trim();
        }
        if (contactEmail != null && !contactEmail.isBlank()) {
            this.contactEmail = contactEmail.trim().toLowerCase();
        }
        if (contactPhone != null) {
            this.contactPhone = contactPhone.isBlank() ? null : contactPhone.trim();
        }
        if (countryCode != null) {
            this.countryCode = countryCode.isBlank() ? null : countryCode.trim().toUpperCase();
        }
        if (timezone != null && !timezone.isBlank()) {
            this.timezone = timezone.trim();
        }
        this.updatedAt = now;
    }

    public void changeStatus(OrganizationStatus newStatus, Instant now) {
        this.status = newStatus;
        this.updatedAt = now;
    }
}
