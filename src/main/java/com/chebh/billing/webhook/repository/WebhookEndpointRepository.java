package com.chebh.billing.webhook.repository;

import java.util.List;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;

import com.chebh.billing.webhook.domain.WebhookEndpoint;

public interface WebhookEndpointRepository extends JpaRepository<WebhookEndpoint, UUID> {

	List<WebhookEndpoint> findAllByEnabledTrueOrderByCreatedAtAsc();
}
