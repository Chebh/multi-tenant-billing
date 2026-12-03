package com.chebh.billing.subscription.repository;

import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;

import com.chebh.billing.subscription.domain.SubscriptionItem;

public interface SubscriptionItemRepository extends JpaRepository<SubscriptionItem, UUID> {

	Optional<SubscriptionItem> findBySubscriptionId(UUID subscriptionId);
}
