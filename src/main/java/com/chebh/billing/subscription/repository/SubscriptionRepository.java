package com.chebh.billing.subscription.repository;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import com.chebh.billing.subscription.domain.Subscription;
import com.chebh.billing.subscription.domain.SubscriptionStatus;

import jakarta.persistence.LockModeType;

public interface SubscriptionRepository extends JpaRepository<Subscription, UUID> {

	@Lock(LockModeType.PESSIMISTIC_WRITE)
	@Query("select s from Subscription s where s.id = :id")
	java.util.Optional<Subscription> findByIdForUpdate(@Param("id") UUID id);

	@Lock(LockModeType.PESSIMISTIC_WRITE)
	List<Subscription> findAllByStatusAndCurrentPeriodEndLessThanEqual(
			SubscriptionStatus status, OffsetDateTime dueAt);

	List<Subscription> findAllByStatusAndTrialEndsAtBetweenAndTrialReminderSentAtIsNull(
			SubscriptionStatus status, OffsetDateTime start, OffsetDateTime end);
}
