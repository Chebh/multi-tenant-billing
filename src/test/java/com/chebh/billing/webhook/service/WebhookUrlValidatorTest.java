package com.chebh.billing.webhook.service;

import static org.junit.jupiter.api.Assertions.assertThrows;

import org.junit.jupiter.api.Test;

import com.chebh.billing.shared.exception.BusinessException;

class WebhookUrlValidatorTest {

	private final WebhookUrlValidator validator = new WebhookUrlValidator();

	@Test
	void rejectsInsecureAndLocalWebhookTargets() {
		assertThrows(BusinessException.class, () -> validator.validate("http://example.com/hook"));
		assertThrows(BusinessException.class, () -> validator.validate("https://127.0.0.1/hook"));
		assertThrows(BusinessException.class, () -> validator.validate("https://localhost/hook"));
	}

	@Test
	void rejectsReservedAndCarrierGradeNatAddresses() {
		assertThrows(BusinessException.class, () -> validator.validate("https://100.64.0.1/hook"));
		assertThrows(BusinessException.class, () -> validator.validate("https://192.0.2.1/hook"));
		assertThrows(BusinessException.class, () -> validator.validate("https://example.local/hook"));
	}
}
