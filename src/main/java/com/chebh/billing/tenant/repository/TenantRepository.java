package com.chebh.billing.tenant.repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;

import com.chebh.billing.tenant.domain.Tenant;
import com.chebh.billing.tenant.domain.TenantStatus;

public interface TenantRepository extends JpaRepository<Tenant, UUID> {

	boolean existsBySlug(String slug);

	Optional<Tenant> findBySlug(String slug);

	List<Tenant> findAllByStatus(TenantStatus status);
}
