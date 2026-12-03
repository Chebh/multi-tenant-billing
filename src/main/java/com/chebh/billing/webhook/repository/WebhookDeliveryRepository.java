package com.chebh.billing.webhook.repository;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;

import com.chebh.billing.webhook.domain.DeliveryStatus;
import com.chebh.billing.webhook.domain.WebhookDelivery;

public interface WebhookDeliveryRepository extends JpaRepository<WebhookDelivery, UUID> {

	List<WebhookDelivery> findAllByOrderByCreatedAtDesc();

	List<WebhookDelivery> findAllByStatusAndNextAttemptAtLessThanEqualOrderByNextAttemptAtAsc(
			DeliveryStatus status, OffsetDateTime dueAt);
}
