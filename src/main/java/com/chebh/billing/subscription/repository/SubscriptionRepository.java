package com.chebh.billing.subscription.repository;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;

import com.chebh.billing.subscription.domain.Subscription;
import com.chebh.billing.subscription.domain.SubscriptionStatus;

public interface SubscriptionRepository extends JpaRepository<Subscription, UUID> {

	List<Subscription> findAllByStatusAndCurrentPeriodEndLessThanEqual(
			SubscriptionStatus status, OffsetDateTime dueAt);

	List<Subscription> findAllByStatusAndTrialEndsAtBetweenAndTrialReminderSentAtIsNull(
			SubscriptionStatus status, OffsetDateTime start, OffsetDateTime end);
}
