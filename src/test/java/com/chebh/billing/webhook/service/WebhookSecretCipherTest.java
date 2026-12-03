package com.chebh.billing.webhook.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;

import java.nio.charset.StandardCharsets;
import java.util.Base64;

import org.junit.jupiter.api.Test;

class WebhookSecretCipherTest {

	private final WebhookSecretCipher cipher = new WebhookSecretCipher(Base64.getEncoder()
			.encodeToString("01234567890123456789012345678901".getBytes(StandardCharsets.UTF_8)));

	@Test
	void encryptsAndDecryptsWithRandomizedCiphertext() {
		String secret = "a-webhook-signing-secret";

		String first = cipher.encrypt(secret);
		String second = cipher.encrypt(secret);

		assertNotEquals(secret, first);
		assertNotEquals(first, second);
		assertEquals(secret, cipher.decrypt(first));
	}

	@Test
	void readsLegacyPlaintextUntilItIsMigrated() {
		assertEquals("legacy-secret", cipher.decrypt("legacy-secret"));
	}
}
