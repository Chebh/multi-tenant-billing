package com.chebh.billing.plan.repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;

import com.chebh.billing.plan.domain.Plan;

public interface PlanRepository extends JpaRepository<Plan, UUID> {

	List<Plan> findAllByOrderByNameAsc();

	Optional<Plan> findByCode(String code);

	boolean existsByCode(String code);
}
