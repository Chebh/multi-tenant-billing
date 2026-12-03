package com.chebh.billing.webhook.domain;

import java.util.Arrays;
import java.util.Set;
import java.util.stream.Collectors;

import org.hibernate.annotations.SQLRestriction;

import com.chebh.billing.shared.domain.BaseEntity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;

@Entity
@Table(name = "webhook_endpoints")
@SQLRestriction("deleted = false")
public class WebhookEndpoint extends BaseEntity {

	@Column(nullable = false, columnDefinition = "text")
	private String url;

	@Column(nullable = false)
	private boolean enabled = true;

	@Column(name = "signing_secret", nullable = false, length = 128)
	private String signingSecret;

	@Column(name = "subscribed_events", nullable = false, columnDefinition = "text")
	private String subscribedEvents;

	@Column(name = "max_attempts", nullable = false)
	private int maxAttempts = 8;

	protected WebhookEndpoint() {
	}

	public WebhookEndpoint(String url, String signingSecret, Set<WebhookEventType> eventTypes, int maxAttempts) {
		this.url = url;
		this.signingSecret = signingSecret;
		this.subscribedEvents = eventTypes.stream().map(WebhookEventType::eventName)
				.sorted().collect(Collectors.joining(","));
		this.maxAttempts = maxAttempts;
	}

	public String getUrl() {
		return url;
	}

	public boolean isEnabled() {
		return enabled;
	}

	public String getSigningSecret() {
		return signingSecret;
	}

	public int getMaxAttempts() {
		return maxAttempts;
	}

	public boolean subscribesTo(WebhookEventType eventType) {
		return Arrays.asList(subscribedEvents.split(",")).contains(eventType.eventName());
	}

	public Set<String> getSubscribedEvents() {
		return Arrays.stream(subscribedEvents.split(",")).filter(value -> !value.isBlank())
				.collect(Collectors.toUnmodifiableSet());
	}

	public void disable() {
		enabled = false;
	}
}
