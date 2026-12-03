package com.chebh.billing.webhook.service;

import java.security.SecureRandom;
import java.util.Base64;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.chebh.billing.audit.service.AuditLogService;
import com.chebh.billing.shared.exception.ErrorCode;
import com.chebh.billing.webhook.domain.WebhookEndpoint;
import com.chebh.billing.webhook.domain.WebhookEventType;
import com.chebh.billing.webhook.repository.WebhookEndpointRepository;

@Service
public class WebhookService {

	public record Registration(WebhookEndpoint endpoint, String signingSecret) {
	}

	private static final SecureRandom RANDOM = new SecureRandom();

	private final WebhookEndpointRepository endpointRepository;
	private final WebhookUrlValidator urlValidator;
	private final WebhookSecretCipher secretCipher;
	private final AuditLogService auditLogService;

	public WebhookService(WebhookEndpointRepository endpointRepository, WebhookUrlValidator urlValidator,
			WebhookSecretCipher secretCipher,
			AuditLogService auditLogService) {
		this.endpointRepository = endpointRepository;
		this.urlValidator = urlValidator;
		this.secretCipher = secretCipher;
		this.auditLogService = auditLogService;
	}

	@Transactional
	public Registration create(String url, Set<WebhookEventType> events, int maxAttempts) {
		urlValidator.validate(url);
		if (events == null || events.isEmpty() || maxAttempts < 1 || maxAttempts > 20) {
			throw new com.chebh.billing.shared.exception.BusinessException(ErrorCode.VALIDATION_ERROR,
					"At least one event and a retry limit between 1 and 20 are required");
		}
		byte[] secretBytes = new byte[32];
		RANDOM.nextBytes(secretBytes);
		String secret = Base64.getUrlEncoder().withoutPadding().encodeToString(secretBytes);
		WebhookEndpoint endpoint = endpointRepository.save(
				new WebhookEndpoint(url, secretCipher.encrypt(secret), events, maxAttempts));
		auditLogService.record("webhook_endpoint.created", "webhook_endpoint", endpoint.getId());
		return new Registration(endpoint, secret);
	}

	@Transactional(readOnly = true)
	public List<WebhookEndpoint> list() {
		return endpointRepository.findAll();
	}

	@Transactional
	public void disable(UUID id) {
		WebhookEndpoint endpoint = endpointRepository.findById(id)
				.orElseThrow(() -> new com.chebh.billing.shared.exception.ResourceNotFoundException(
						ErrorCode.WEBHOOK_NOT_FOUND, "Webhook endpoint not found"));
		endpoint.disable();
		auditLogService.record("webhook_endpoint.disabled", "webhook_endpoint", endpoint.getId());
	}

}
