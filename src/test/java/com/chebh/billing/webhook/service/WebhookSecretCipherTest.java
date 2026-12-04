package com.chebh.billing.webhook.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.nio.charset.StandardCharsets;
import java.util.Base64;

import org.junit.jupiter.api.Test;

class WebhookSecretCipherTest {

	private static final String CURRENT_KEY = Base64.getEncoder()
			.encodeToString("01234567890123456789012345678901".getBytes(StandardCharsets.UTF_8));
	private static final String PREVIOUS_KEY = Base64.getEncoder()
			.encodeToString("abcdefghijklmnopqrstuvwx12345678".getBytes(StandardCharsets.UTF_8));

	private final WebhookSecretCipher cipher = new WebhookSecretCipher(CURRENT_KEY, "");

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

	@Test
	void decryptsWithPreviousKeyAfterRotationAndEncryptsWithCurrentKey() {
		WebhookSecretCipher beforeRotation = new WebhookSecretCipher(PREVIOUS_KEY, "");
		String oldCiphertext = beforeRotation.encrypt("existing-endpoint-secret");
		WebhookSecretCipher afterRotation = new WebhookSecretCipher(CURRENT_KEY, PREVIOUS_KEY);

		assertEquals("existing-endpoint-secret", afterRotation.decrypt(oldCiphertext));
		String newCiphertext = afterRotation.encrypt("new-endpoint-secret");
		assertEquals("new-endpoint-secret", new WebhookSecretCipher(CURRENT_KEY, "").decrypt(newCiphertext));
		assertThrows(IllegalStateException.class, () -> new WebhookSecretCipher(CURRENT_KEY, "").decrypt(oldCiphertext));
	}
}
