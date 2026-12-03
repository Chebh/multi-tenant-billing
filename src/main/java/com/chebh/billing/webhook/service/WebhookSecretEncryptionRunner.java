package com.chebh.billing.webhook.service;

import java.util.List;
import java.util.UUID;

import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

@Component
public class WebhookSecretEncryptionRunner implements ApplicationRunner {

	private final JdbcTemplate jdbcTemplate;
	private final WebhookSecretCipher cipher;

	public WebhookSecretEncryptionRunner(JdbcTemplate jdbcTemplate, WebhookSecretCipher cipher) {
		this.jdbcTemplate = jdbcTemplate;
		this.cipher = cipher;
	}

	@Override
	public void run(ApplicationArguments args) {
		List<LegacySecret> legacySecrets = jdbcTemplate.query(
				"SELECT id, signing_secret FROM webhook_endpoints WHERE signing_secret NOT LIKE 'enc:v1:%'",
				(result, row) -> new LegacySecret(
						result.getObject("id", UUID.class), result.getString("signing_secret")));
		for (LegacySecret secret : legacySecrets) {
			jdbcTemplate.update(
					"UPDATE webhook_endpoints SET signing_secret = ?, updated_at = now(), version = version + 1 "
							+ "WHERE id = ? AND signing_secret = ?",
					cipher.encrypt(secret.value()), secret.id(), secret.value());
		}
	}

	private record LegacySecret(UUID id, String value) {
	}
}
