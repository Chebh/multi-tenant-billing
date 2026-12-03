package com.chebh.billing.tenant.domain;

import java.time.OffsetDateTime;
import java.util.UUID;

import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import jakarta.persistence.Column;
import jakarta.persistence.Convert;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.PrePersist;
import jakarta.persistence.PreUpdate;
import jakarta.persistence.Table;

@Entity
@Table(name = "tenants")
public class Tenant {

	@Id
	@GeneratedValue(strategy = GenerationType.UUID)
	private UUID id;

	@Column(nullable = false)
	private String name;

	@Column(nullable = false, unique = true, length = 100)
	private String slug;

	@Column(nullable = false, length = 100)
	private String timezone;

	@JdbcTypeCode(SqlTypes.CHAR)
	@Column(nullable = false, length = 3, columnDefinition = "char(3)")
	private String currency;

	@Convert(converter = TenantStatusConverter.class)
	@Column(nullable = false, length = 32)
	private TenantStatus status;

	@Column(name = "created_at", nullable = false, updatable = false)
	private OffsetDateTime createdAt;

	@Column(name = "updated_at", nullable = false)
	private OffsetDateTime updatedAt;

	protected Tenant() {
	}

	public Tenant(String name, String slug, String timezone, String currency) {
		this.name = name;
		this.slug = slug;
		this.timezone = timezone;
		this.currency = currency;
		this.status = TenantStatus.ACTIVE;
	}

	@PrePersist
	protected void onCreate() {
		OffsetDateTime now = OffsetDateTime.now();
		createdAt = now;
		updatedAt = now;
	}

	@PreUpdate
	protected void onUpdate() {
		updatedAt = OffsetDateTime.now();
	}

	public UUID getId() {
		return id;
	}

	public String getName() {
		return name;
	}

	public String getSlug() {
		return slug;
	}

	public String getTimezone() {
		return timezone;
	}

	public String getCurrency() {
		return currency;
	}

	public TenantStatus getStatus() {
		return status;
	}

	public OffsetDateTime getCreatedAt() {
		return createdAt;
	}

	public OffsetDateTime getUpdatedAt() {
		return updatedAt;
	}

	public void update(String name, String slug, String timezone, String currency) {
		this.name = name;
		this.slug = slug;
		this.timezone = timezone;
		this.currency = currency;
	}

	public void setStatus(TenantStatus status) {
		this.status = status;
	}
}
